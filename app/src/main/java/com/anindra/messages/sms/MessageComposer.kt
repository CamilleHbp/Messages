package com.anindra.messages.sms

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import com.anindra.messages.crash.CrashReporter
import com.anindra.messages.data.ComposerRecord
import com.anindra.messages.data.ComposerState
import com.anindra.messages.data.Repository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class MessageComposer(private val context: Context, private val repo: Repository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main +
        CoroutineExceptionHandler { _, error -> CrashReporter.record(context, error) })
    val compositions = mutableStateMapOf<Long, ComposerRecord>().apply { putAll(repo.composerRecords()) }
    val sendCountdowns = mutableStateMapOf<Long, Int>()
    private val timers = mutableMapOf<Long, Job>()

    fun startCountdowns() {
        compositions.clear()
        for ((id, stored) in repo.composerRecords()) {
            val now = System.currentTimeMillis()
            val hasAlarm = stored.state == ComposerState.QUEUED &&
                DelayedMessageSender.isArmed(context, id, stored.deadline)
            val record = stored.restored(now, hasAlarm)
            if (record != stored) repo.saveComposer(id, record)
            compositions[id] = record
            if (record.state == ComposerState.QUEUED) {
                if (!hasAlarm) DelayedMessageSender.schedule(context, id, record.deadline)
                startTimer(id, record)
            }
        }
    }

    fun stopCountdowns() {
        timers.values.forEach { it.cancel() }
        timers.clear()
        sendCountdowns.clear()
    }

    fun pendingSend(id: Long) = compositions[id]?.takeIf { it.state != ComposerState.DRAFT }

    private fun persist(id: Long, record: ComposerRecord?) {
        repo.saveComposer(id, record)
        if (record == null) compositions.remove(id) else compositions[id] = record
    }

    fun saveDraft(id: Long, text: String, media: List<Uri>, simId: Int) {
        if (pendingSend(id) != null) return
        val record = ComposerRecord(text, media.map(Uri::toString), simId)
        if (record == compositions[id]) return
        if (record.media.isEmpty() && record.draft.isEmpty()) persist(id, null) else persist(id, record)
    }

    fun cancelSend(id: Long): ComposerRecord? {
        val record = pendingSend(id) ?: return null
        persist(id, record.copy(state = ComposerState.DRAFT, deadline = 0))
        timers.remove(id)?.cancel()
        sendCountdowns.remove(id)
        DelayedMessageSender.cancel(context, id, record.deadline)
        return record
    }

    fun clear(id: Long) {
        cancelSend(id)
        if (id in compositions) persist(id, null)
    }

    fun submitMessage(id: Long, draft: String, media: List<Uri>, simId: Int) {
        if (pendingSend(id) != null || (draft.isBlank() && media.isEmpty())) return
        val seconds = repo.settings.sendDelay
        val record = ComposerRecord(
            draft, media.map(Uri::toString), simId, ComposerState.QUEUED,
            System.currentTimeMillis() + seconds * 1000L
        )
        persist(id, record)
        if (seconds <= 0) {
            dispatch(id, record)
        } else {
            DelayedMessageSender.schedule(context, id, record.deadline)
            startTimer(id, record)
        }
    }

    private fun startTimer(id: Long, record: ComposerRecord) {
        timers.remove(id)?.cancel()
        val end = SystemClock.elapsedRealtime() + record.remainingMillis(System.currentTimeMillis())
        timers[id] = scope.launch {
            while (compositions[id] == record) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    dispatch(id, record)
                    break
                }
                sendCountdowns[id] = ((left + 999) / 1000).toInt()
                delay((left - 1) % 1000 + 1)
            }
        }
    }

    suspend fun onAlarm(id: Long, deadline: Long) {
        val record = compositions[id]
        if (record == null || !record.matchesAlarm(deadline)) {
            DelayedMessageSender.cancel(context, id, deadline)
            return
        }
        if (record.remainingMillis(System.currentTimeMillis()) > 0) {
            DelayedMessageSender.schedule(context, id, deadline)
            return
        }
        dispatch(id, record)?.join()
    }

    fun sendNow(id: Long, queued: ComposerRecord) {
        if (queued.isCurrentQueuedSend(compositions[id])) dispatch(id, queued)
    }

    fun editReview(id: Long, previous: ComposerRecord, next: ComposerRecord) {
        if (previous.state == ComposerState.REVIEW && compositions[id] == previous) persist(id, next)
    }

    fun confirmReviewedSend(id: Long, reviewed: ComposerRecord) {
        if (reviewed.state == ComposerState.REVIEW && compositions[id] == reviewed) dispatch(id, reviewed)
    }

    private fun dispatch(id: Long, record: ComposerRecord): Job? {
        val rows = repo.claimComposer(id, record)
        sendCountdowns.remove(id)
        timers.remove(id)?.cancel()
        DelayedMessageSender.cancel(context, id, record.deadline)
        if (rows.isEmpty()) {
            val stored = repo.composerRecords()[id]
            if (stored == record) persist(id, record.copy(state = ComposerState.REVIEW))
            else if (stored == null) compositions.remove(id) else compositions[id] = stored
            return null
        }
        compositions.remove(id)
        val wakeLock = ReceiverWakeLock.acquire(context, "composer-dispatch")
        return scope.launch {
            try {
                val convo = repo.conversationByIdSuspend(id) ?: return@launch
                for (row in rows) {
                    if (row.mediaUri.isEmpty()) SmsSender.handOffText(context, repo, convo, row)
                    else SmsSender.handOffMedia(context, repo, convo, row)
                }
            } finally {
                wakeLock.safeRelease()
            }
        }
    }
}
