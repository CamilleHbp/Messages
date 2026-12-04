package com.anindra.messages.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.anindra.messages.R
import com.anindra.messages.data.ScheduledEdit
import com.anindra.messages.data.ScheduledEditResult
import com.anindra.messages.data.ScheduledMessage
import kotlinx.coroutines.launch

@Composable
internal fun ScheduledEditor(
    original: ScheduledMessage,
    thumbnail: suspend (ScheduledMessage, Int) -> Bitmap?,
    save: suspend (ScheduledMessage, ScheduledEdit) -> ScheduledEditResult,
    onDismiss: () -> Unit
) {
    var body by rememberSaveable(original.id) { mutableStateOf(original.body) }
    var time by rememberSaveable(original.id) { mutableLongStateOf(original.timestamp) }
    var photos by rememberSaveable(original.id) {
        mutableStateOf(ArrayList(List(original.photoCount) { it.toString() }))
    }
    var replacing by rememberSaveable { mutableIntStateOf(-1) }
    var changingTime by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ScheduledEditResult?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val add = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { picked ->
        photos = ArrayList(photos + picked.map(Uri::toString))
    }
    val replace = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null && replacing in photos.indices) {
            photos = ArrayList(photos).apply { set(replacing, picked.toString()) }
        }
        replacing = -1
    }
    val images = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    if (changingTime) {
        ReschedulePicker(time, onDone = { time = it; changingTime = false }, onDismiss = { changingTime = false })
        return
    }
    val edit = ScheduledEdit(body, time, photos)
    val canEdit = !saving && failure != ScheduledEditResult.GONE && failure != ScheduledEditResult.CHANGED
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.scheduled_edit_message)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                OutlinedTextField(body, { if (it.length <= 1600) body = it }, enabled = canEdit,
                    label = { Text(stringResource(R.string.text_placeholder)) }, maxLines = 5)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(photos) { index, token ->
                        val label = stringResource(R.string.photo_position, index + 1, photos.size)
                        Column {
                            val position = token.toIntOrNull()
                            if (position == null) {
                                AsyncImage(Uri.parse(token), label, Modifier.size(72.dp), contentScale = ContentScale.Crop)
                            } else {
                                val bitmap by produceState<Bitmap?>(null, original, position) {
                                    value = runCatching { thumbnail(original, position) }.getOrNull()
                                }
                                val image = bitmap
                                if (image != null) Image(image.asImageBitmap(), label, Modifier.size(72.dp), contentScale = ContentScale.Crop)
                                else Text(label, Modifier.heightIn(min = 40.dp))
                            }
                            TextButton(enabled = canEdit, onClick = { replacing = index; replace.launch(images) }) {
                                Text(stringResource(R.string.replace_review_photo))
                            }
                            TextButton(enabled = canEdit, onClick = { photos = ArrayList(photos).apply { removeAt(index) } }) {
                                Text(stringResource(R.string.remove_photo_position, index + 1, photos.size))
                            }
                        }
                    }
                }
                TextButton(enabled = canEdit, onClick = { add.launch(images) }) { Text(stringResource(R.string.scheduled_add_photos)) }
                Text(stringResource(R.string.chat_scheduled_for,
                    formatScheduledTime(time, is24HourFormat(context), context.resources.configuration.locales[0])))
                TextButton(enabled = canEdit, onClick = { changingTime = true }) { Text(stringResource(R.string.settings_scheduled_reschedule)) }
                failure?.let {
                    Text(stringResource(when (it) {
                        ScheduledEditResult.GONE -> R.string.schedule_gone
                        ScheduledEditResult.CHANGED -> R.string.scheduled_changed
                        else -> R.string.chat_schedule_failed
                    }), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canEdit && edit.validFor(original, System.currentTimeMillis()),
                onClick = {
                    saving = true
                    scope.launch {
                        val result = try { save(original, edit) } catch (_: Exception) { ScheduledEditResult.FAILED }
                        saving = false
                        if (result == ScheduledEditResult.SAVED) onDismiss() else failure = result
                    }
                }) { Text(stringResource(R.string.settings_save)) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(R.string.chat_cancel)) } }
    )
}
