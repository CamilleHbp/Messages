package com.anindra.messages.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anindra.messages.R
import com.anindra.messages.data.ContactCard
import com.anindra.messages.data.DownloadsStore
import com.anindra.messages.data.RichPart
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Context.copyPickedContact(uri: Uri): Uri? = runCatching {
    val card = contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
        if (!it.moveToFirst()) return null
        val number = it.getString(1)?.takeIf(String::isNotBlank) ?: return null
        ContactCard(it.getString(0).orEmpty().ifBlank { number }, listOf(number))
    } ?: return null
    val directory = File(filesDir, "composer-media").apply { mkdirs() }
    val file = File.createTempFile("contact-", ".vcf", directory)
    file.writeText(card.encode())
    FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
}.getOrNull()

private fun Context.editContact(card: ContactCard) {
    val data = ArrayList(card.phones.map { number ->
        ContentValues().apply {
            put(ContactsContract.Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
            put(Phone.NUMBER, number)
            put(Phone.TYPE, Phone.TYPE_OTHER)
        }
    })
    val intent = Intent(Intent.ACTION_INSERT).setType(ContactsContract.RawContacts.CONTENT_TYPE)
        .putExtra(ContactsContract.Intents.Insert.NAME, card.name)
        .putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, data)
        .putExtra("finishActivityOnSaveCompleted", true)
    runCatching { startActivity(intent) }.onFailure { Toast.makeText(this, R.string.card_unavailable, Toast.LENGTH_SHORT).show() }
}

@Composable
internal fun RichAttachment(part: RichPart, allowContactInsert: Boolean = true) {
    val context = LocalContext.current
    val uri = remember(part) { Uri.parse(part.uri) }
    if (part.kind == RichPart.CARD) {
        val cards by produceState<List<ContactCard>?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val inline = if (uri.authority == "mms") context.contentResolver.query(uri, arrayOf("text"), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0)?.takeIf(String::isNotBlank) else null
                    } else null
                    if (inline != null && inline.length <= ContactCard.MAX_BYTES) {
                        val decoded = inline.toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8)
                        ContactCard.parse(if ('\uFFFD' in decoded || inline.any { it.code > 255 }) inline else decoded)
                    } else context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = com.anindra.messages.mms.fit.AttachmentReader.readBounded(stream, ContactCard.MAX_BYTES.toLong())
                        bytes?.let { ContactCard.parse(it.toString(Charsets.UTF_8)) }
                    }.orEmpty()
                }.getOrDefault(emptyList())
            }
        }
        Column(Modifier.widthIn(max = 280.dp).padding(8.dp)) {
            Text(stringResource(R.string.mms_contact_card), style = MaterialTheme.typography.labelMedium)
            if (cards?.isEmpty() == true) Text(stringResource(R.string.card_unavailable))
            cards.orEmpty().forEach { card ->
                Text(card.name, style = MaterialTheme.typography.titleMedium)
                card.phones.forEach { Text(it) }
                if (allowContactInsert) TextButton(onClick = { context.editContact(card) }) { Text(stringResource(R.string.card_add)) }
            }
        }
    } else {
        var open by remember(uri) { mutableStateOf(false) }
        var saving by remember(uri) { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        Row {
            TextButton(onClick = { open = true }) { Text(stringResource(R.string.video_play)) }
            TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { DownloadsStore.saveVideo(context, uri) }
                    saving = false
                    Toast.makeText(context, if (ok) R.string.video_saved else R.string.video_save_failed, Toast.LENGTH_SHORT).show()
                }
            }) { Text(stringResource(R.string.video_save)) }
        }
        if (open) VideoPlayer(uri) { open = false }
    }
}

@Composable
internal fun VideoPlayer(uri: Uri, onDismiss: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    var view by remember(uri) { mutableStateOf<VideoView?>(null) }
    var ready by remember(uri) { mutableStateOf(false) }
    var playing by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    DisposableEffect(owner, uri) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) onDismiss()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            view?.stopPlayback()
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp)) {
                if (failed) Text(stringResource(R.string.video_failed))
                else AndroidView(modifier = Modifier.fillMaxWidth().height(220.dp), factory = { ctx ->
                    VideoView(ctx).apply {
                        view = this
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setOnCompletionListener { playing = false }
                        setOnPreparedListener {
                            ready = true
                            start()
                            playing = true
                        }
                        setVideoURI(uri)
                    }
                })
                Row {
                    if (!failed) TextButton(enabled = ready, onClick = {
                        if (playing) view?.pause() else view?.start()
                        playing = !playing
                    }) { Text(stringResource(if (playing) R.string.video_pause else R.string.video_resume)) }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_close)) }
                }
            }
        }
    }
}
