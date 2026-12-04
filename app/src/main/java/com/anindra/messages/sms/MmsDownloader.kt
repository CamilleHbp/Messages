package com.anindra.messages.sms

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.anindra.messages.data.MmsProviderReader
import com.anindra.messages.data.MmsRetry
import com.anindra.messages.data.MmsSupport
import com.anindra.messages.mms.WspMmsCodec
import com.anindra.messages.mms.pdu.PduParser
import com.anindra.messages.mms.store.MmsBox
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Fetches incoming MMS from the carrier. Since KitKat the platform no longer
 * downloads MMS on the app's behalf: the default SMS app gets a
 * `WAP_PUSH_DELIVER` broadcast for an announced-but-empty message row and has to
 * call [android.telephony.SmsManager.downloadMultimediaMessage] itself. Until
 * that fetch happens the provider row stays `m_type=130` with no parts, which
 * is why an incoming MMS used to be dropped entirely.
 *
 * The platform owns the HTTP transaction, including the M-NotifyResp.ind
 * acknowledgement and the RetrieveConf write, so this app deliberately does not
 * send a second notification response. What the app does own is retry policy: a
 * missing data network and a message the carrier has discarded need very
 * different treatment, which a single fixed cooldown cannot express.
 */
internal object MmsDownloader {
    private const val TAG = "MmsDownload"
    private const val EXTRA_MMS_URI = "mms_uri"

    private const val EXTRA_TOKEN = "mms_attempt"
    private const val LEASE_MS = 15 * 60_000L
    private enum class Phase { InFlight, Backoff, Manual, Finished }
    private data class Attempt(val count: Int, val token: String, val phase: Phase, val due: Long)

    private val manual = MutableStateFlow<Set<Long>>(emptySet())
    val manualDownloads = manual.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences("mms_downloads", Context.MODE_PRIVATE)

    private fun attempt(context: Context, id: Long): Attempt? {
        val fields = prefs(context).getString(id.toString(), null)?.split('|') ?: return null
        return Attempt(fields[0].toInt(), fields[1], Phase.valueOf(fields[2]), fields[3].toLong())
    }

    private fun save(context: Context, id: Long, state: Attempt?) {
        val editor = prefs(context).edit()
        if (state == null) editor.remove(id.toString())
        else editor.putString(id.toString(), "${state.count}|${state.token}|${state.phase}|${state.due}")
        check(editor.commit()) { "Could not save MMS download progress" }
        manual.value = if (state?.phase == Phase.Manual) manual.value + id else manual.value - id
    }

    private fun name(id: Long, token: String?) =
        if (token == null) MmsStaging.nameFor(id) else "mms-recv-$id-$token.dat"

    /**
     * A notification arrived: store it, then fetch everything announced.
     *
     * With the app as default SMS handler nothing else files the announcement,
     * so a push that is not stored here is lost, and the sweep below would find
     * only what an earlier run left behind.
     */
    @Synchronized
    fun onWapPush(context: Context, data: ByteArray? = null, subscriptionId: Int = -1) {
        if (data != null) announce(context, data, subscriptionId)
        else MmsTrace.w(TAG, "WAP push without a PDU")
        requestPending(context)
    }

    /** Stores an announced message as an inbox row the sweep can pick up. */
    private fun announce(context: Context, data: ByteArray, subscriptionId: Int) {
        val notification = WspMmsCodec().parse(data)
        if (notification == null || !notification.isNotificationInd) {
            MmsTrace.w(TAG, "WAP push is not a readable MMS notification (${data.size} bytes)")
            return
        }
        val location = notification.contentLocation?.trim()
        // The carrier repeats a notification until it is answered, so one that
        // is already waiting must not be filed twice.
        val waiting = runCatching {
            MmsProviderReader(context.contentResolver).pendingDownloads()
                .any { it.contentLocation?.trim() == location && it.subscriptionId == subscriptionId }
        }.getOrDefault(false)
        if (waiting) {
            MmsTrace.i(TAG, "MMS notification already waiting, not stored again")
            return
        }
        val stored = MmsFacade.store(context).persist(notification, MmsBox.INBOX, subscriptionId)
        if (stored == null) MmsTrace.w(TAG, "MMS notification could not be stored")
        else MmsTrace.i(TAG, "MMS notification stored as $stored")
    }

    private fun retrieve(context: Context, rowId: Long, subscriptionId: Int, fileName: String): Int {
        val file = MmsStaging.file(context, fileName)
        if (!file.isFile) return MmsRetry.AUTO_RETRY
        val parser = PduParser(file.readBytes())
        val retrieved = parser.parse()
        val outcome = MmsRetry.retrieveOutcome(retrieved)
        if (outcome != MmsRetry.SUCCEEDED || retrieved == null) {
            MmsTrace.w(TAG, "MMS $rowId download could not be stored: status=${retrieved?.retrieveStatus}, ${parser.failureReason}")
            return outcome
        }
        val stored = MmsFacade.store(context).finishDownload(rowId, retrieved, subscriptionId)
        return if (stored) MmsRetry.SUCCEEDED else MmsRetry.AUTO_RETRY
    }

    @Synchronized
    fun requestPending(context: Context) {
        val rows = try {
            MmsProviderReader(context.contentResolver).pendingDownloads()
        } catch (e: Exception) {
            MmsTrace.w(TAG, "pending MMS query failed", e)
            return
        }
        val ids = rows.mapTo(mutableSetOf()) { it.id }
        for (key in prefs(context).all.keys) {
            val id = key.toLongOrNull() ?: continue
            if (id !in ids) forget(context, id)
        }
        MmsFacade.diagnostics.pendingSwept(rows.size)
        MmsTrace.i(TAG, "pending MMS notifications: ${rows.size}")
        for (row in rows) request(context, row)
    }

    @Synchronized
    fun retryManually(context: Context) {
        val rows = MmsProviderReader(context.contentResolver).pendingDownloads()
        for (row in rows) {
            if (attempt(context, row.id)?.phase == Phase.Manual) {
                save(context, row.id, null)
                request(context, row)
            }
        }
        manual.value = manual.value.intersect(rows.map { it.id }.toSet())
    }

    private fun forget(context: Context, id: Long) {
        attempt(context, id)?.let { MmsStaging.release(context, name(id, it.token)) }
        save(context, id, null)
    }

    private fun clearAnnouncement(context: Context, id: Long, state: Attempt) {
        save(context, id, state.copy(phase = Phase.Finished))
        if (MmsFacade.store(context).delete(Uri.parse(MmsSupport.messageContentUri(id)))) {
            forget(context, id)
        }
    }

    private fun request(context: Context, row: MmsSupport.PendingDownload) {
        val now = System.currentTimeMillis()
        val old = attempt(context, row.id)
        when (old?.phase) {
            Phase.Manual -> { manual.value += row.id; return }
            Phase.Finished -> { clearAnnouncement(context, row.id, old); return }
            Phase.InFlight, Phase.Backoff -> {
                if (old.due > now) {
                    schedule(context, row.id, old)
                    return
                }
                if (old.phase == Phase.InFlight) {
                    MmsStaging.release(context, name(row.id, old.token))
                    failed(context, row.id, old, MmsRetry.AUTO_RETRY)
                    return
                }
            }
            null -> Unit
        }
        val location = MmsSupport.downloadLocation(row.contentLocation) ?: return
        val state = Attempt((old?.count ?: 0) + 1, UUID.randomUUID().toString(), Phase.InFlight, now + LEASE_MS)
        save(context, row.id, state)
        schedule(context, row.id, state)
        val key = MmsSupport.messageContentUri(row.id)
        val fileName = name(row.id, state.token)
        MmsFacade.diagnostics.downloadRequested(row.id, location, state.count)
        try {
            val destination = MmsStaging.uriFor(context, fileName, write = true)
                ?: throw java.io.IOException("No writable MMS destination")
            val completion = PendingIntent.getBroadcast(
                context, 0,
                Intent(MmsDownloadReceiver.ACTION_DOWNLOAD_COMPLETE)
                    .setComponent(ComponentName(context, MmsDownloadReceiver::class.java))
                    .setData(Uri.parse("messages:download/${row.id}/${state.token}"))
                    .putExtra(EXTRA_MMS_URI, key)
                    .putExtra(EXTRA_TOKEN, state.token)
                    .putExtra(MmsDownloadReceiver.EXTRA_MMS_SUBSCRIPTION, row.subscriptionId),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            SmsSender.manager(context, row.subscriptionId).downloadMultimediaMessage(
                context, location, destination, null, completion
            )
            MmsTrace.i(TAG, "MMS download requested for $key from $location (attempt ${state.count}) into $destination")
        } catch (e: Exception) {
            MmsTrace.w(TAG, "MMS download request failed for $key", e)
            MmsStaging.release(context, fileName)
            failed(context, row.id, state, MmsRetry.AUTO_RETRY)
        }
    }

    private fun failed(context: Context, id: Long, state: Attempt, outcome: Int) {
        val key = MmsSupport.messageContentUri(id)
        if (outcome == MmsRetry.AUTO_RETRY && state.count < MmsRetry.MAX_AUTO_ATTEMPTS) {
            val delay = MmsRetry.delayFor(state.count)
            val next = state.copy(phase = Phase.Backoff, due = System.currentTimeMillis() + delay)
            save(context, id, next)
            schedule(context, id, next)
            MmsTrace.w(TAG, "MMS $key failed (code $outcome), retrying in ${delay}ms")
        } else {
            save(context, id, state.copy(phase = Phase.Manual, due = 0))
            MmsTrace.w(TAG, "MMS $key needs manual retry (code $outcome)")
        }
    }

    @Synchronized
    fun onComplete(context: Context, uri: String?, resultCode: Int, httpStatus: Int, subscriptionId: Int,
                   token: String?) {
        val id = uri?.substringAfterLast('/')?.toLongOrNull()?.takeIf { it > 0 } ?: return
        val current = attempt(context, id)
        if (token != null && (token != current?.token || current.phase != Phase.InFlight)) return
        val fileName = name(id, token)
        if (token == null && current != null) {
            MmsStaging.release(context, fileName)
            return
        }
        val row = MmsProviderReader(context.contentResolver).pendingDownloads().find { it.id == id }
        if (row == null) {
            MmsStaging.release(context, fileName)
            forget(context, id)
            return
        }
        val state = current ?: Attempt(1, UUID.randomUUID().toString(), Phase.InFlight, 0L)
        MmsFacade.diagnostics.downloadCompleted(id, resultCode, httpStatus)
        val transport = MmsRetry.classify(resultCode, httpStatus)
        val outcome = if (transport == MmsRetry.SUCCEEDED) {
            try {
                retrieve(context, id, row.subscriptionId.takeIf { it >= 0 } ?: subscriptionId, fileName)
            } catch (e: Exception) {
                MmsTrace.w(TAG, "MMS $id download could not be stored", e)
                MmsRetry.AUTO_RETRY
            }
        } else transport
        MmsStaging.release(context, fileName)
        if (outcome == MmsRetry.SUCCEEDED) {
            forget(context, id)
        } else if (outcome == MmsRetry.NO_RETRY && (transport == MmsRetry.SUCCEEDED ||
                (resultCode == android.telephony.SmsManager.MMS_ERROR_HTTP_FAILURE && httpStatus in setOf(404, 410)))) {
            clearAnnouncement(context, id, state)
        } else {
            failed(context, id, state, outcome)
        }
    }

    private fun schedule(context: Context, id: Long, state: Attempt) {
        val work = OneTimeWorkRequestBuilder<MmsDownloadRetryWorker>()
            .setInputData(workDataOf("row" to id))
            .setInitialDelay((state.due - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "mms-download-$id-${state.token}-${state.phase}", ExistingWorkPolicy.KEEP, work
        )
    }

    @Synchronized
    fun resume(context: Context, id: Long) {
        val row = MmsProviderReader(context.contentResolver).pendingDownloads().find { it.id == id }
        if (row == null) forget(context, id)
        else request(context, row)
    }
}

class MmsDownloadRetryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        MmsDownloader.resume(applicationContext, inputData.getLong("row", -1))
        Result.success()
    } catch (e: Exception) {
        MmsTrace.w("MmsDownload", "Could not check pending MMS download", e)
        Result.retry()
    }
}
