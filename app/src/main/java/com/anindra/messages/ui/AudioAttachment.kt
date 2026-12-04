package com.anindra.messages.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anindra.messages.R
import com.anindra.messages.data.DownloadsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object ClipPlayer {
    var playing by mutableStateOf<Uri?>(null)
        private set
    private var preparing = false
    private var current: Uri? = null
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var manager: AudioManager? = null

    fun release(uri: Uri? = current) {
        if (uri != current) return
        preparing = false
        current = null
        playing = null
        player?.release()
        player = null
        focus?.let { manager?.abandonAudioFocusRequest(it) }
        focus = null
        manager = null
    }

    fun toggle(context: Context, uri: Uri, error: () -> Unit) {
        try {
            if (current == uri && preparing) return
            if (playing == uri) {
                val mp = player ?: return
                if (mp.isPlaying) {
                    mp.pause()
                    playing = null
                    focus?.let { manager?.abandonAudioFocusRequest(it) }
                } else release(uri)
                return
            }
            if (current != uri) release()
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            val audio = context.getSystemService(AudioManager::class.java)
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
                    if (change < 0 && current == uri) release(uri)
                }.build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                error()
                return
            }
            focus = request
            manager = audio
            if (current == uri) {
                player?.start()
                playing = uri
                return
            }
            current = uri
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(attributes)
            preparing = true
            mp.setOnPreparedListener {
                if (player === it) {
                    preparing = false
                    it.start()
                    playing = uri
                }
            }
            mp.setOnCompletionListener { if (player === it) release(uri) }
            mp.setOnErrorListener { failed, _, _ ->
                if (player === failed) { release(uri); error() }
                true
            }
            mp.setDataSource(context, uri)
            mp.prepareAsync()
        } catch (_: Exception) {
            release()
            error()
        }
    }
}

@Composable
internal fun AudioAttachment(partId: Long, position: Int) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val uri = remember(partId) { Uri.parse("content://mms/part/$partId") }
    DisposableEffect(owner, uri) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) ClipPlayer.release(uri)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); ClipPlayer.release(uri) }
    }
    Row(horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = {
            ClipPlayer.toggle(context, uri) {
                Toast.makeText(context, R.string.audio_play_failed, Toast.LENGTH_SHORT).show()
            }
        }) {
            Text(stringResource(if (ClipPlayer.playing == uri) R.string.audio_pause else R.string.audio_play, position))
        }
        var saving by remember(partId) { mutableStateOf(false) }
        TextButton(enabled = !saving, onClick = {
            saving = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) { DownloadsStore.saveAudio(context, uri) }
                saving = false
                Toast.makeText(context, if (ok) R.string.audio_saved else R.string.audio_save_failed, Toast.LENGTH_SHORT).show()
            }
        }) { Text(stringResource(R.string.audio_save)) }
    }
}
