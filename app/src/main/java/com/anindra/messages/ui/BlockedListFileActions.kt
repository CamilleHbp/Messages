package com.anindra.messages.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.anindra.messages.R
import com.anindra.messages.data.BlockedListFile
import java.io.InputStream

@Composable
internal fun BlockedListFileActions(
    values: List<String>,
    fileName: String,
    read: (InputStream, Boolean) -> List<String>,
    onImport: suspend (List<String>) -> Int,
    added: Int,
    saved: Int,
    failed: Int
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var transferring by remember { mutableStateOf(false) }
    fun reportFailure() = Toast.makeText(context, failed, Toast.LENGTH_LONG).show()

    fun transfer(work: suspend () -> String) {
        scope.launch {
            transferring = true
            try {
                Toast.makeText(context, work(), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                reportFailure()
            } finally {
                transferring = false
            }
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer {
            val entries = withContext(Dispatchers.IO) {
                val json = context.isJsonBlockedList(uri)
                requireNotNull(context.contentResolver.openInputStream(uri)).use { read(it, json) }
            }
            context.getString(added, onImport(entries))
        }
    }
    fun write(uri: Uri?, json: Boolean) {
        if (uri != null) transfer {
            withContext(Dispatchers.IO) {
                val encoded = BlockedListFile.encode(values, json)
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(encoded) }
            }
            context.getString(saved)
        }
    }
    val saveText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { write(it, false) }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { write(it, true) }

    Row(Modifier.fillMaxWidth()) {
        TextButton(enabled = !transferring, onClick = {
            try { open.launch(arrayOf("text/plain", "application/json")) }
            catch (_: android.content.ActivityNotFoundException) { reportFailure() }
        }) { Text(stringResource(R.string.transfer_log_import)) }
        TextButton(enabled = !transferring && values.isNotEmpty(), onClick = {
            try {
                if (BlockedListFile.requiresJson(values)) saveJson.launch("$fileName.json")
                else saveText.launch("$fileName.txt")
            } catch (_: android.content.ActivityNotFoundException) { reportFailure() }
        }) { Text(stringResource(R.string.transfer_log_export)) }
    }
}

private fun Context.isJsonBlockedList(uri: Uri): Boolean {
    if (contentResolver.getType(uri) == "application/json") return true
    return contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        it.moveToFirst() && it.getString(0).orEmpty().endsWith(".json", ignoreCase = true)
    } == true
}
