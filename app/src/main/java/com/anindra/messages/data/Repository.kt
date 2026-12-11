package com.anindra.messages.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Log
import com.anindra.messages.sms.MmsTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.RandomAccessFile
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private const val DB_NAME = "messages.db"
private const val PRE_IMPORT_BACKUP_NAME = "pre_import_backup.db"
private const val IMPORT_TEMP_NAME = "import_temp.db"

/** How long a backup snapshot may sit in the cache before it is swept. */
private const val SNAPSHOT_TTL_MS = 60L * 60L * 1000L

/** Format label for an export, which always writes the PIN container. */
private const val PIN_FORMAT = "PIN"
private const val EXPORT_MODE = "none"

/** Format label for an SMS Import / Export archive, which has no BackupFormat. */
private const val SMS_IE_FORMAT = "sms-ie"
/**
 * How a backup file is encoded.
 *
 * [RAW] is a plain SQLite database, which is what an unencrypted backup is, and
 * what most of them are. It has to be told apart from [LEGACY] before any
 * decryption is attempted, because feeding a plaintext database to the keystore
 * cipher produces garbage rather than a clean failure.
 */
enum class BackupFormat { PIN, LEGACY, RAW }
enum class ImportMode { REPLACE, MERGE }

/** Rows written per transaction while streaming a large backup. */
private const val TAG_IMPORT = "BackupImport"

/** Rows written per transaction while streaming a large backup. */
private const val IMPORT_BATCH = 500

/** How often the importer reports progress, in records. */
private const val IMPORT_PROGRESS_EVERY = 250

/** Tag for the MMS provider-import trace; see com.anindra.messages.sms.MmsTrace. */
private const val TRACE = "MmsImport"

private const val DB_VERSION = 36
private const val PREFS_NAME = "messages_schema"
private const val PREF_HEAL_APPLIED = "heal_v1_applied"

class Db(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val schemaPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE conversations(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL,
                name TEXT NOT NULL,
                snippet TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0,
                last_is_me INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                archived_at INTEGER NOT NULL DEFAULT 0,
                blocked INTEGER NOT NULL DEFAULT 0,
                blocked_at INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT '',
                draft_date INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER NOT NULL DEFAULT 0,
                deleted_reason TEXT NOT NULL DEFAULT 'manual')"""
        )
        db.execSQL(
            """CREATE TABLE messages(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                conversation_id INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                is_me INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'sent',
                media_type TEXT NOT NULL DEFAULT 'text',
                media_uri TEXT NOT NULL DEFAULT '',
                rich_parts TEXT,
                audio_part_ids TEXT,
                photo_part_ids TEXT,
                photo_uris TEXT,
                mms_recipients TEXT,
                reactions TEXT NOT NULL DEFAULT '',
                sys_id INTEGER NOT NULL DEFAULT 0,
                transport TEXT NOT NULL DEFAULT 'sms',
                delivered_at INTEGER NOT NULL DEFAULT 0,
                locked INTEGER NOT NULL DEFAULT 0,
                sub_id INTEGER NOT NULL DEFAULT -1,
                deleted_at INTEGER NOT NULL DEFAULT 0,
                blocked_reason TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL("CREATE INDEX idx_messages_conversation ON messages(conversation_id)")
        db.execSQL("CREATE INDEX idx_messages_conv_ts ON messages(conversation_id, timestamp)")
        db.execSQL("CREATE UNIQUE INDEX idx_messages_sys_id ON messages(transport, sys_id) WHERE sys_id>0")
        db.execSQL("CREATE INDEX idx_conversations_list ON conversations(deleted_at, pinned, timestamp)")
        db.execSQL("CREATE INDEX idx_conversations_archived ON conversations(archived) WHERE deleted_at=0")
        db.execSQL(
            """CREATE TABLE blocked_numbers(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                number TEXT NOT NULL UNIQUE,
                timestamp INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE scheduled_messages(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                conversation_id INTEGER NOT NULL,
                sub_id INTEGER NOT NULL DEFAULT -1,
                edit_revision INTEGER NOT NULL DEFAULT 0)"""
        )
        ScheduledPhotos.createTable(db)
        db.execSQL("CREATE INDEX idx_scheduled_timestamp ON scheduled_messages(timestamp)")
        db.execSQL(
            """CREATE TABLE conversation_notifications(
                conversation_id INTEGER PRIMARY KEY REFERENCES conversations(id) ON DELETE CASCADE,
                notifications_enabled INTEGER NOT NULL DEFAULT 1)"""
        )
        db.execSQL(
            """CREATE TABLE participants(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                normalized_destination TEXT NOT NULL UNIQUE,
                send_destination TEXT NOT NULL,
                display_destination TEXT NOT NULL,
                comparable_destination TEXT NOT NULL,
                country_code TEXT NOT NULL DEFAULT '',
                sub_id INTEGER NOT NULL DEFAULT -1)"""
        )
        db.execSQL("ALTER TABLE conversations ADD COLUMN group_title TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE conversations ADD COLUMN group_title_custom INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE messages ADD COLUMN address TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE conversations ADD COLUMN composer TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE messages ADD COLUMN recipient_sends TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE messages ADD COLUMN sms_error INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE messages ADD COLUMN mms_http_status INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE conversations ADD COLUMN preferred_reply_sim INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE conversations ADD COLUMN group_mms INTEGER NOT NULL DEFAULT 0")
        createConversationRecipients(db)
        createMessageProviderIds(db)
    }

    /**
     * Which provider rows a local message owns.
     *
     * `messages.sys_id` can only hold one, which is true for a 1:1 and false for
     * a group: sending one message to N members puts N rows in the Sent box,
     * and sync used to adopt the first onto the local row and then import the
     * rest as brand-new messages — so every group text appeared N times.
     *
     * `messages.sys_id` stays as the *primary* provider row so every existing
     * path keeps working; this table holds the full set.
     */
    private fun createMessageProviderIds(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS message_provider_ids(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
                transport TEXT NOT NULL,
                sys_id INTEGER NOT NULL,
                UNIQUE(transport, sys_id))"""
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_msg_provider_ids_msg ON message_provider_ids(message_id)"
        )
        db.execSQL(
            """INSERT OR IGNORE INTO message_provider_ids(message_id, transport, sys_id)
               SELECT id, transport, sys_id FROM messages WHERE sys_id>0"""
        )
    }

    /**
     * Who a conversation goes to. `conversations.address` stays as the primary
     * recipient so every existing 1:1 conversation keeps working untouched; a
     * conversation is a group once this table holds more than one row.
     */
    private fun createConversationRecipients(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS conversation_recipients(
                conversation_id INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
                address TEXT NOT NULL,
                PRIMARY KEY(conversation_id, address))"""
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_conv_recipients_address ON conversation_recipients(address)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE messages ADD COLUMN reactions TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE conversations ADD COLUMN draft TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conversations ADD COLUMN draft_date INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                """CREATE TABLE blocked_numbers(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    number TEXT NOT NULL UNIQUE,
                    timestamp INTEGER NOT NULL)"""
            )
            db.execSQL(
                """CREATE TABLE scheduled_messages(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    address TEXT NOT NULL,
                    body TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    conversation_id INTEGER NOT NULL,
                    sub_id INTEGER NOT NULL DEFAULT -1)"""
            )
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE messages ADD COLUMN sys_id INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 7) {
            db.execSQL(
                "DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE address LIKE '+1555123000_')"
            )
            db.execSQL("DELETE FROM conversations WHERE address LIKE '+1555123000_'")
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN deleted_at INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 9) {
            db.execSQL(
                """CREATE TABLE conversation_notifications(
                    conversation_id INTEGER PRIMARY KEY REFERENCES conversations(id) ON DELETE CASCADE,
                    notifications_enabled INTEGER NOT NULL DEFAULT 1)"""
            )
        }
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE messages ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 11) {
            dedupeSysIds(db)
        }
        if (oldVersion < 12) {
            db.execSQL("ALTER TABLE messages ADD COLUMN sub_id INTEGER NOT NULL DEFAULT -1")
        }
        if (oldVersion < 13) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_conv_ts ON messages(conversation_id, timestamp)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_list ON conversations(deleted_at, pinned, timestamp)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_archived ON conversations(archived) WHERE deleted_at=0")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_scheduled_timestamp ON scheduled_messages(timestamp)")
        }
        if (oldVersion < 14) {
            db.execSQL("ALTER TABLE messages ADD COLUMN deleted_at INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 15) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS participants(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    normalized_destination TEXT NOT NULL UNIQUE,
                    send_destination TEXT NOT NULL,
                    display_destination TEXT NOT NULL,
                    comparable_destination TEXT NOT NULL,
                    country_code TEXT NOT NULL DEFAULT '',
                    sub_id INTEGER NOT NULL DEFAULT -1)"""
            )
        }
        if (oldVersion < 16) {
            db.execSQL("ALTER TABLE messages ADD COLUMN transport TEXT NOT NULL DEFAULT 'sms'")
            db.execSQL("DROP INDEX IF EXISTS idx_messages_sys_id")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_messages_sys_id " +
                    "ON messages(transport, sys_id) WHERE sys_id>0"
            )
        }
        if (oldVersion < 17) {
            db.execSQL("ALTER TABLE messages ADD COLUMN delivered_at INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 18) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN deleted_reason TEXT NOT NULL DEFAULT 'manual'")
        }
        if (oldVersion < 19) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN blocked INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 20) {
            db.execSQL("ALTER TABLE messages ADD COLUMN blocked_reason TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 21) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN blocked_at INTEGER NOT NULL DEFAULT 0")
            // Seed from the conversation's own activity so an already-blocked
            // sender gets a full window from the upgrade rather than being
            // purged the moment it is first seen.
            db.execSQL("UPDATE conversations SET blocked_at=timestamp WHERE blocked=1 AND blocked_at=0")
        }
        if (oldVersion < 22) {
            createConversationRecipients(db)
            // Every existing conversation starts as its own single recipient, so
            // 1:1 chats keep sending exactly where they did before.
            db.execSQL(
                """INSERT OR IGNORE INTO conversation_recipients(conversation_id, address)
                   SELECT id, address FROM conversations WHERE deleted_at=0"""
            )
        }
        if (oldVersion < 23) {
            // Every existing conversation is 1:1, so no group titles yet; they
            // are filled in the moment a second person is added.
            db.execSQL("ALTER TABLE conversations ADD COLUMN group_title TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 24) {
            // Who sent each message. Blank means the conversation's own address
            // (1:1 chats, and everything sent by the user).
            db.execSQL("ALTER TABLE messages ADD COLUMN address TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 25) {
            // A group message owns one provider row per recipient; messages.
            // sys_id can only record one of them. Creating the table also
            // backfills every id already linked.
            createMessageProviderIds(db)
        }
        if (oldVersion < 26) {
            dropConversationAddressUnique(db)
        }
        if (oldVersion < 27) {
            healInflatedTimestamps(db)
        }
        if (oldVersion < 36) {
            db.execSQL("ALTER TABLE conversations ADD COLUMN archived_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE conversations SET archived_at=? WHERE archived=1", arrayOf(System.currentTimeMillis()))
        }
        if (oldVersion < 35) db.execSQL("ALTER TABLE scheduled_messages ADD COLUMN edit_revision INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 34) ScheduledPhotos.createTable(db)
        if (oldVersion < 34) db.execSQL("ALTER TABLE messages ADD COLUMN mms_http_status INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 33) db.execSQL("ALTER TABLE messages ADD COLUMN audio_part_ids TEXT")
        if (oldVersion < 35) db.execSQL("ALTER TABLE messages ADD COLUMN mms_recipients TEXT")
        if (oldVersion < 34) db.execSQL("ALTER TABLE messages ADD COLUMN rich_parts TEXT")
        if (oldVersion < 32) db.execSQL("ALTER TABLE messages ADD COLUMN photo_part_ids TEXT")
        if (oldVersion < 33) db.execSQL("ALTER TABLE messages ADD COLUMN photo_uris TEXT")
        if (oldVersion < 32) db.execSQL("ALTER TABLE conversations ADD COLUMN preferred_reply_sim INTEGER NOT NULL DEFAULT -1")
        if (oldVersion < 33) db.execSQL("ALTER TABLE conversations ADD COLUMN group_mms INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 30) db.execSQL("ALTER TABLE messages ADD COLUMN recipient_sends TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 29) db.execSQL("ALTER TABLE conversations ADD COLUMN composer TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 31) db.execSQL("ALTER TABLE messages ADD COLUMN sms_error INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 28) {
            // A group name the user typed must survive, while the default name
            // should grow when a member is added. Track which is which; existing
            // groups default to "auto" (0).
            db.execSQL("ALTER TABLE conversations ADD COLUMN group_title_custom INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Repairs timestamps that were written in the wrong unit.
     *
     * Two directions, both from the provider being read without normalising:
     * an MMS whose `date` was already milliseconds got scaled twice and landed
     * in the year 58000, sorting above every real message forever (#317); and
     * an SMS `date` in seconds was stored unscaled, so it read as 1970. The
     * list orders by timestamp, so either one hides other conversations.
     *
     * Both tables are fixed in place rather than deriving the conversation value
     * from its messages: a conversation with nothing left would yield NULL, and
     * `timestamp` is NOT NULL -- that crash was caught on device, not guessed.
     */
    private fun healInflatedTimestamps(db: SQLiteDatabase) {
        val floor = MmsSupport.timestampMillisecondsFloor()
        // Order matters. Seconds are scaled up first, which would otherwise put
        // them above the floor and have the very next statement divide them
        // straight back -- leaving the table exactly as it was.
        db.execSQL("UPDATE messages SET timestamp=timestamp*1000 WHERE timestamp<$floor")
        db.execSQL("UPDATE conversations SET timestamp=timestamp*1000 WHERE timestamp<$floor")
        // Milliseconds multiplied a second time, landing in the year 58000.
        db.execSQL(
            "UPDATE messages SET timestamp=timestamp/1000 WHERE timestamp>${floor * 1000}"
        )
        db.execSQL(
            "UPDATE conversations SET timestamp=timestamp/1000 WHERE timestamp>${floor * 1000}"
        )
    }

    /**
     * Rebuilds `conversations` without UNIQUE on `address`.
     *
     * That constraint was standing in for "a conversation is its own lookup
     * key", which is true of a 1:1 but not of a group: starting a group from a
     * chat gives the new thread the same primary contact, and uniqueness made
     * that impossible. Two rows may now share an address, and the inbound
     * lookup ([conversationIdForAddressBlocking]) resolves the tie by
     * preferring the 1:1, which is the thread a bare SMS from that person
     * almost certainly means.
     *
     * SQLite cannot drop a column constraint in place, hence the rebuild.
     */
    private fun dropConversationAddressUnique(db: SQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS idx_conversations_list")
        db.execSQL("DROP INDEX IF EXISTS idx_conversations_archived")
        db.execSQL("ALTER TABLE conversations RENAME TO conversations_preunique")
        db.execSQL(
            """CREATE TABLE conversations(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                address TEXT NOT NULL,
                name TEXT NOT NULL,
                snippet TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0,
                last_is_me INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                blocked INTEGER NOT NULL DEFAULT 0,
                blocked_at INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT '',
                draft_date INTEGER NOT NULL DEFAULT 0,
                deleted_at INTEGER NOT NULL DEFAULT 0,
                deleted_reason TEXT NOT NULL DEFAULT 'manual',
                group_title TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL(
            """INSERT INTO conversations(
                   id, address, name, snippet, timestamp, unread_count, last_is_me,
                   archived, blocked, blocked_at, pinned, draft, draft_date,
                   deleted_at, deleted_reason, group_title)
               SELECT id, address, name, snippet, timestamp, unread_count, last_is_me,
                   archived, blocked, blocked_at, pinned, draft, draft_date,
                   deleted_at, deleted_reason, group_title
               FROM conversations_preunique"""
        )
        db.execSQL("DROP TABLE conversations_preunique")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_list ON conversations(deleted_at, pinned, timestamp)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_conversations_archived ON conversations(archived) WHERE deleted_at=0")
    }

    /** Collapses rows that share a system-provider id (legacy double-imports,
     *  e.g. duplicated OTP texts), drops the unlinked local twin of any already
     *  linked message, then enforces uniqueness going forward. */
    private fun dedupeSysIds(db: SQLiteDatabase) {
        db.execSQL(
            """DELETE FROM messages WHERE sys_id>0 AND id NOT IN
               (SELECT MIN(id) FROM messages WHERE sys_id>0 GROUP BY sys_id)"""
        )
        db.execSQL(
            """DELETE FROM messages WHERE sys_id=0 AND EXISTS(
               SELECT 1 FROM messages m WHERE m.sys_id>0
                 AND m.conversation_id=messages.conversation_id
                 AND m.body=messages.body AND m.is_me=messages.is_me
                 AND ABS(m.timestamp-messages.timestamp)<86400000)"""
        )
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        var exists = false
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (c.getString(nameIdx) == column) { exists = true; break }
            }
        }
        return exists
    }

    override fun onOpen(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS conversation_notifications(
                conversation_id INTEGER PRIMARY KEY REFERENCES conversations(id) ON DELETE CASCADE,
                notifications_enabled INTEGER NOT NULL DEFAULT 1)"""
        )
        // The ALTER/INDEX healing below only needs to run once per install; running
        // it on every DB open rebuilds the unique index over the whole messages
        // table (and re-throws exceptions) on the main thread at app start.
        if (schemaPrefs.getBoolean(PREF_HEAL_APPLIED, false)) return
        if (!hasColumn(db, "messages", "locked")) {
            try {
                db.execSQL("ALTER TABLE messages ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
            } catch (_: android.database.sqlite.SQLiteException) {
            }
        }
        try {
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_messages_sys_id " +
                    "ON messages(transport, sys_id) WHERE sys_id>0"
            )
        } catch (_: android.database.sqlite.SQLiteException) {
        }
        if (!hasColumn(db, "messages", "sub_id")) {
            try {
                db.execSQL("ALTER TABLE messages ADD COLUMN sub_id INTEGER NOT NULL DEFAULT -1")
            } catch (_: android.database.sqlite.SQLiteException) {
            }
        }
        schemaPrefs.edit().putBoolean(PREF_HEAL_APPLIED, true).apply()
    }
}

class Repository(private val context: Context) {

    private var db = Db(context)
    val settings = SettingsStore(context)
    @Volatile private var dbThread: Thread? = null
    private val dbExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "Messages database").also { dbThread = it }
    }
    private val ioDispatcher = kotlinx.coroutines.Dispatchers.IO

    /** Runs the block on a single dedicated IO thread; the result is returned
     *  synchronously to the caller. Used by receiver/UI paths that need DB
     *  access but cannot suspend. The shared executor serializes writes so we
     *  never collide with concurrent [notifyChanged] listeners. */
    private fun <T> runOnIo(block: () -> T): T {
        if (Thread.currentThread() === dbThread) return block()
        val future = java.util.concurrent.CompletableFuture<T>()
        dbExecutor.execute {
            try { future.complete(block()) } catch (t: Throwable) { future.completeExceptionally(t) }
        }
        return future.get()
    }

    @Volatile var viewedConversationId: Long = 0L

    fun isConversationVisible(id: Long): Boolean =
        com.anindra.messages.sms.NotificationPolicy.skipForOpenThread(
            com.anindra.messages.sms.ForegroundTracker.isAppInForeground, id == viewedConversationId
        )


    /** Same as [runOnIo] but coroutine-friendly: suspends on the same single
     *  executor. Preferred over [runOnIo] from `viewModelScope`/composables. */
    private suspend inline fun <T> runOnIoAsync(crossinline block: () -> T): T =
        kotlinx.coroutines.withContext(ioDispatcher) {
            kotlinx.coroutines.suspendCancellableCoroutine<T> { cont ->
                dbExecutor.execute {
                    if (cont.isActive) {
                        try { cont.resumeWith(kotlin.runCatching { block() }) }
                        catch (t: Throwable) { cont.resumeWith(kotlin.Result.failure(t)) }
                    }
                }
            }
        }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    private val _initialSyncDone = MutableStateFlow(settings.firstImportDone)

    /** True when the UI may skip the loading state. */
    val initialSyncDone: StateFlow<Boolean> = _initialSyncDone.asStateFlow()

    private val _initialSyncProgress = MutableStateFlow<Float?>(null)

    /** Null = idle; 0..1 = fraction imported this pass. */
    val initialSyncProgress: StateFlow<Float?> = _initialSyncProgress.asStateFlow()

    // One IO thread — overlapping onResume calls can't double-import
    private val syncExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val notifyThread = HandlerThread("repo-notify").apply { start() }
    private val notifyHandler = Handler(notifyThread.looper)
    private val notifyRunnable = Runnable { listeners.forEach { it() } }

    fun observeChatShortcuts() {
        val refresh: () -> Unit = {
            try {
                com.anindra.messages.ChatShortcuts.refresh(context, ::conversationByIdBlocking)
            } catch (_: IllegalStateException) {
                // Android makes launcher shortcuts unavailable while the user is locked.
            }
        }
        listeners += refresh
        notifyHandler.post { refresh() }
    }

    fun notifyChanged() {
        notifyHandler.removeCallbacks(notifyRunnable)
        notifyHandler.postDelayed(notifyRunnable, 100)
    }

    private fun <T> observe(block: () -> T): Flow<T> = callbackFlow {
        val update: () -> Unit = { trySend(block()) }
        listeners += update
        trySend(block())
        awaitClose { listeners.remove(update) }
    }.flowOn(Dispatchers.IO).distinctUntilChanged()

    fun conversations(): Flow<List<Conversation>> = observe {
        val out = mutableListOf<Conversation>()
        db.readableDatabase.rawQuery(
            """SELECT c.id,c.address,c.name,c.snippet,c.timestamp,c.unread_count,c.last_is_me,
               c.archived,c.blocked,c.pinned,c.draft,c.draft_date,c.deleted_at,
               COALESCE(p.display_destination, c.address), c.group_title, $RECIPIENT_COUNT, c.preferred_reply_sim, c.group_mms
               FROM conversations c
               LEFT JOIN participants p ON p.normalized_destination = c.address
               WHERE c.deleted_at=0 AND (c.blocked=1 OR c.draft<>'' OR c.composer<>'' OR
                   NOT EXISTS (SELECT 1 FROM messages m WHERE m.conversation_id=c.id AND m.blocked_reason!='') OR
                   EXISTS (SELECT 1 FROM messages m WHERE m.conversation_id=c.id AND m.deleted_at=0))
               ORDER BY c.pinned DESC, c.timestamp DESC""",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Conversation(
                        id = c.getLong(0),
                        address = c.getString(1),
                        name = c.getString(2),
                        snippet = c.getString(3),
                        timestamp = c.getLong(4),
                        unreadCount = c.getInt(5),
                        isMe = c.getInt(6) == 1,
                        archived = c.getInt(7) == 1,
                        blocked = c.getInt(8) == 1,
                        pinned = c.getInt(9) == 1,
                        draft = c.getString(10),
                        draftDate = c.getLong(11),
                        deletedAt = c.getLong(12),
                        display = c.getString(13),
                        groupTitle = c.getString(14).orEmpty(),
                        recipientCount = c.getInt(15),
                        preferredReplySim = c.getInt(16),
                        groupMms = c.getInt(17) != 0
                    )
                )
            }
        }
        out
    }

    fun conversationByIdFlow(id: Long): Flow<Conversation?> = observe {
        var out: Conversation? = null
        db.readableDatabase.rawQuery(
            """SELECT c.id,c.address,c.name,c.snippet,c.timestamp,c.unread_count,c.last_is_me,
               c.archived,c.pinned,c.draft,c.draft_date,c.deleted_at,
               COALESCE(p.display_destination, c.address), c.group_title, $RECIPIENT_COUNT, c.preferred_reply_sim, c.group_mms, c.blocked
               FROM conversations c
               LEFT JOIN participants p ON p.normalized_destination = c.address
               WHERE c.id=? AND c.deleted_at=0""",
            arrayOf(id.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                out = Conversation(
                    id = c.getLong(0),
                    address = c.getString(1),
                    name = c.getString(2),
                    snippet = c.getString(3),
                    timestamp = c.getLong(4),
                    unreadCount = c.getInt(5),
                    isMe = c.getInt(6) == 1,
                    archived = c.getInt(7) == 1,
                    pinned = c.getInt(8) == 1,
                    draft = c.getString(9),
                    draftDate = c.getLong(10),
                    deletedAt = c.getLong(11),
                    display = c.getString(12),
                    groupTitle = c.getString(13).orEmpty(),
                    recipientCount = c.getInt(14),
                    preferredReplySim = c.getInt(15),
                    groupMms = c.getInt(16) != 0, blocked = c.getInt(17) != 0
                )
            }
        }
        out
    }

    fun trashedConversations(): Flow<List<Conversation>> = observe {
        val out = mutableListOf<Conversation>()
        db.readableDatabase.rawQuery(
            """SELECT c.id,c.address,c.name,c.snippet,c.timestamp,c.unread_count,c.last_is_me,
               c.archived,c.pinned,c.draft,c.draft_date,c.deleted_at,
               COALESCE(p.display_destination, c.address),c.deleted_reason
               FROM conversations c
               LEFT JOIN participants p ON p.normalized_destination = c.address
               WHERE c.deleted_at>0 ORDER BY c.deleted_at DESC""",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Conversation(
                        id = c.getLong(0),
                        address = c.getString(1),
                        name = c.getString(2),
                        snippet = c.getString(3),
                        timestamp = c.getLong(4),
                        unreadCount = c.getInt(5),
                        isMe = c.getInt(6) == 1,
                        archived = c.getInt(7) == 1,
                        pinned = c.getInt(8) == 1,
                        draft = c.getString(9),
                        draftDate = c.getLong(10),
                        deletedAt = c.getLong(11),
                        display = c.getString(12),
                        deletedReason = c.getString(13) ?: TrashReason.MANUAL
                    )
                )
            }
        }
        out
    }

    fun messages(conversationId: Long, limit: Int = Int.MAX_VALUE, offset: Int = 0): Flow<List<Message>> = observe {
        val out = mutableListOf<Message>()
        db.readableDatabase.rawQuery(
            """SELECT id,body,timestamp,is_me,status,media_type,media_uri,reactions,locked,sub_id,
               transport,delivered_at,address,recipient_sends,sms_error,photo_part_ids,photo_uris,audio_part_ids,mms_http_status,rich_parts FROM messages
               WHERE conversation_id=? AND deleted_at=0 ORDER BY timestamp DESC LIMIT ? OFFSET ?""",
            arrayOf(conversationId.toString(), limit.toString(), offset.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Message(
                        id = c.getLong(0),
                        conversationId = conversationId,
                        body = c.getString(1),
                        timestamp = c.getLong(2),
                        isMe = c.getInt(3) == 1,
                        status = c.getString(4),
                        mediaType = c.getString(5),
                        mediaUri = c.getString(6),
                        reactions = parseReactions(c.getString(7)),
                        locked = c.getInt(8) == 1,
                        subId = c.getInt(9),
                        transport = c.getString(10),
                        deliveredAt = c.getLong(11),
                        address = c.getString(12).orEmpty(),
                        recipientSends = RecipientSend.decode(c.getString(13)),
                        smsError = c.getInt(14),
                        imagePartIds = decodePhotoPartIds(c.getString(15)),
                        storedPhotoUris = PhotoUris.decode(c.getString(16)),
                        mmsHttpStatus = c.getInt(c.getColumnIndexOrThrow("mms_http_status")),
                        richParts = RichPart.decode(c.getString(c.getColumnIndexOrThrow("rich_parts"))),
                        audioPartIds = decodePhotoPartIds(c.getString(17))
                    )
                )
            }
        }
        out.reversed()
    }

    /**
     * Conversations with at least one non-deleted message whose body contains
     * [query], case-insensitively — the home list's global message search, so a
     * word buried in an old message still surfaces its thread. Returns an empty
     * set for a blank query.
     */
    fun conversationIdsMatchingMessage(query: String, hideLinks: Boolean): Flow<Set<Long>> = observe {
        val out = mutableSetOf<Long>()
        if (query.isNotBlank()) {
            val like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            // The LIKE is only a cheap prefilter: the visibility rule (a locked
            // body never surfaces, hidden links match only redacted text)
            // lives in MessageSearch, so SQL cannot quietly disagree with it.
            db.readableDatabase.rawQuery(
                "SELECT DISTINCT conversation_id, body, locked FROM messages WHERE deleted_at=0 " +
                    "AND body LIKE ? ESCAPE '\\'",
                arrayOf(like)
            ).use { c ->
                while (c.moveToNext()) {
                    if (MessageSearch.matchesVisible(
                            c.getString(1).orEmpty(), query, c.getInt(2) == 1, hideLinks
                        )
                    ) out += c.getLong(0)
                }
            }
        }
        out
    }

    /** Ids of [conversationId]'s messages whose *visible* body matches, oldest
     *  first. An in-chat search has to reach a hit older than the loaded
     *  window — the home list surfaces the thread, so the chat must be able to
     *  reach the message. Blank query matches nothing. */
    fun messageIdsMatching(conversationId: Long, query: String, hideLinks: Boolean): Flow<List<Long>> = observe {
        val out = mutableListOf<Long>()
        if (query.isNotBlank()) {
            val like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            db.readableDatabase.rawQuery(
                "SELECT id, body, locked FROM messages WHERE conversation_id=? AND deleted_at=0 " +
                    "AND body LIKE ? ESCAPE '\\' ORDER BY id ASC",
                arrayOf(conversationId.toString(), like)
            ).use { c ->
                while (c.moveToNext()) {
                    if (MessageSearch.matchesVisible(
                            c.getString(1).orEmpty(), query, c.getInt(2) == 1, hideLinks
                        )
                    ) out += c.getLong(0)
                }
            }
        }
        out
    }

    fun messageCount(conversationId: Long): Int = runOnIo {
        var count = 0
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE conversation_id=? AND deleted_at=0",
            arrayOf(conversationId.toString())
        ).use { if (it.moveToFirst()) count = it.getInt(0) }
        count
    }

    fun totalConversationCount(): Int = runOnIo {
        var count = 0
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM conversations WHERE deleted_at=0", null
        ).use { if (it.moveToFirst()) count = it.getInt(0) }
        count
    }

    fun totalMessageCount(): Int = runOnIo {
        var count = 0
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE deleted_at=0", null
        ).use { if (it.moveToFirst()) count = it.getInt(0) }
        count
    }

    fun messageCountFlow(conversationId: Long): Flow<Int> = observe {
        var count = 0
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE conversation_id=? AND deleted_at=0",
            arrayOf(conversationId.toString())
        ).use { if (it.moveToFirst()) count = it.getInt(0) }
        count
    }

    /** True when two stored addresses identify the same person despite formatting
     *  differences (e.g. "+15551234567" vs "15551234567", the issue #183 case).
     *  Delegates to [AddressIdentity.samePerson]: digit-run comparison for
     *  numbers, exact (case-insensitive) match for alphanumeric sender IDs. */
    private fun samePerson(a: String, b: String): Boolean = AddressIdentity.samePerson(a, b)

    private fun matchConversationId(database: SQLiteDatabase, address: String, activeOnly: Boolean = false): Long? {
        if (address.isBlank()) return null
        val where = if (activeOnly) "WHERE deleted_at=0" else ""
        database.rawQuery("SELECT id, address FROM conversations $where", null).use { c ->
            while (c.moveToNext()) {
                if (samePerson(c.getString(1), address)) return c.getLong(0)
            }
        }
        return null
    }

    private fun findConversationForAddress(address: String): Long? =
        matchConversationId(db.readableDatabase, address)

    /** Canonical identity for same-person checks: E.164 when the address is a
     *  valid phone number, else the address unchanged (alphanumeric sender IDs
     *  such as "A1 SRB" must never be reduced to their digits — issue #207). */
    private fun canonical(address: String): String =
        AddressIdentity.canonical(address, PhoneNumberUtils.region())

    /** Inserts/refreshes the participant row (display form, country, SIM) for a
     *  canonical address. No-op for non-phone addresses (alphanumeric senders). */
    private fun upsertParticipant(database: SQLiteDatabase, address: String, subId: Int = -1) {
        if (!PhoneNumberUtils.isLikelyPhoneNumber(address)) return
        val region = PhoneNumberUtils.region()
        val e164 = PhoneNumberUtils.toE164(address, region) ?: return
        database.execSQL(
            """INSERT INTO participants(
                  normalized_destination,send_destination,display_destination,
                  comparable_destination,country_code,sub_id)
               VALUES(?,?,?,?,?,?)
               ON CONFLICT(normalized_destination) DO UPDATE SET
                  send_destination=excluded.send_destination,
                  display_destination=excluded.display_destination,
                  country_code=excluded.country_code,
                  sub_id=excluded.sub_id""",
            arrayOf<Any>(e164, e164, PhoneNumberUtils.displayFor(e164, region),
                e164.lowercase(), PhoneNumberUtils.regionFor(e164), subId)
        )
    }

    /**
     * The conversation for [address], creating a private one if there is none.
     *
     * Used by the new-chat picker: picking a person means messaging *them*, so
     * a group that happens to carry their address is never the answer.
     */
    fun getOrCreateConversation(address: String, displayName: String? = null): Long =
        getOrCreateConversationBlocking(address, displayName, privateOnly = true)

    fun getOrCreateConversationBlocking(
        address: String,
        displayName: String? = null,
        subId: Int = -1,
        kind: InboundKind = InboundKind.NORMAL,
        privateOnly: Boolean = false
    ): Long = runOnIo {
        // Store one canonical spelling per person: every incoming spelling
        // (E.164, national, formatted) maps to the same conversation row.
        val target = canonical(address).ifEmpty { address }
        var convoId = -1L
        // A 1:1 wins outright: a group started from this chat carries the same
        // address, and the private thread is the older, intended destination.
        //
        // `privateOnly` additionally forbids settling for a group. It is what
        // the new-chat picker needs: someone who only appears inside "Roadtrip"
        // has no private thread to find, and without this the query below still
        // returned that group -- ORDER BY puts groups last, but LIMIT 1 takes
        // one when there is nothing better. Inbound keeps the looser rule,
        // where a text from a group member with no 1:1 of their own belongs in
        // the group.
        val singleRecipient =
            "(SELECT count(*) FROM conversation_recipients r WHERE r.conversation_id=c.id)=1"
        db.writableDatabase.rawQuery(
            """SELECT c.id FROM conversations c
               WHERE c.address=? AND c.deleted_at=0
                 ${if (privateOnly) "AND $singleRecipient " else ""}
               ORDER BY $singleRecipient DESC, c.id ASC
               LIMIT 1""",
            arrayOf(target)
        ).use { c -> if (c.moveToFirst()) convoId = c.getLong(0) }
        if (convoId == -1L) {
            val alt = findConversationForAddress(target)
            if (alt != null && (!privateOnly || recipientCountBlocking(alt) <= 1)) convoId = alt
        }

        if (convoId == -1L) {
            val cv = ContentValues().apply {
                put("address", target)
                put("name", displayName ?: contactNameFor(target) ?: target)
            }
            convoId = db.writableDatabase.insert("conversations", null, cv)
            upsertParticipant(db.writableDatabase, target, subId)
            // Every conversation needs its own address as a recipient, or adding
            // a second person would build a group that drops the original.
            if (convoId > 0) {
                db.writableDatabase.execSQL(
                    "INSERT OR IGNORE INTO conversation_recipients(conversation_id, address) VALUES(?,?)",
                    arrayOf(convoId, target)
                )
            }
            notifyChanged()
        } else if (InboundIngest.restoresTrashedConversation(kind)) {
            // A trashed thread addressed by a new chat / incoming message must be
            // restored, or ChatScreen (which filters deleted_at=0) shows a blank
            // header and sends are rejected.
            val restored = db.writableDatabase.update(
                "conversations",
                ContentValues().apply { put("deleted_at", 0) },
                "id=? AND deleted_at>0",
                arrayOf(convoId.toString())
            )
            if (restored > 0) notifyChanged()
        }
        convoId
    }

    /**
     * Starts a **new** group thread with [addresses], rather than turning the
     * conversation they were added from into one.
     *
     * Adding people used to mutate the conversation in place, which silently
     * moved the whole private history with Sarah into the group — so a group
     * created from a 1:1 began as that conversation, history and all. A group
     * is a new thread that starts empty; the 1:1 stays exactly as it was.
     *
     * Both rows carry the same `conversations.address`, which is safe because
     * inbound attribution already resolves a 1:1 with the sender ahead of any
     * group (see [conversationForInbound]).
     *
     * Returns the new conversation id, or -1 if it could not be created.
     */
    fun createGroupFrom(conversationId: Long, addresses: List<String>): Long = runOnIo {
        val primaryRow = db.readableDatabase.rawQuery(
            "SELECT address, name FROM conversations WHERE id=?", arrayOf(conversationId.toString())
        ).use { c ->
            if (c.moveToFirst()) (c.getString(0) ?: "") to (c.getString(1) ?: "") else null
        } ?: return@runOnIo -1L
        val primary = primaryRow.first
        val wanted = addresses.map { it.trim() }
            .filter { it.isNotEmpty() && it != primary }
            .distinct()
        if (wanted.isEmpty()) return@runOnIo -1L

        val target = canonical(primary).ifEmpty { primary }
        val cv = ContentValues().apply {
            put("address", target)
            put("name", primaryRow.second)
            put("snippet", "")
            put("timestamp", System.currentTimeMillis())
            put("last_is_me", 0)
        }
        val newId = db.writableDatabase.insert("conversations", null, cv)
        if (newId <= 0) return@runOnIo -1L
        upsertParticipant(db.writableDatabase, target)
        db.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO conversation_recipients(conversation_id, address) VALUES(?,?)",
            arrayOf(newId, target)
        )
        for (a in wanted) {
            val t = canonical(a).ifEmpty { a }
            upsertParticipant(db.writableDatabase, t)
            db.writableDatabase.execSQL(
                "INSERT OR IGNORE INTO conversation_recipients(conversation_id, address) VALUES(?,?)",
                arrayOf(newId, t)
            )
        }
        ensureGroupTitle(newId)
        notifyChanged()
        newId
    }

    suspend fun conversationByIdSuspend(id: Long): Conversation? = runOnIoAsync { conversationByIdBlocking(id) }

    private fun conversationByIdBlocking(id: Long): Conversation? {
        var found: Conversation? = null
        db.readableDatabase.rawQuery(
            """SELECT c.id,c.address,c.name,c.snippet,c.timestamp,c.unread_count,c.last_is_me,
               c.archived,c.pinned,c.draft,c.draft_date,
               COALESCE(p.display_destination, c.address), c.group_title, $RECIPIENT_COUNT, c.preferred_reply_sim, c.group_mms, c.blocked
               FROM conversations c
               LEFT JOIN participants p ON p.normalized_destination = c.address
               WHERE c.id=? AND c.deleted_at=0""",
            arrayOf(id.toString())
        ).use { c ->
            if (c.moveToFirst()) found = Conversation(
                id = c.getLong(0),
                address = c.getString(1),
                name = c.getString(2),
                snippet = c.getString(3),
                timestamp = c.getLong(4),
                unreadCount = c.getInt(5),
                isMe = c.getInt(6) == 1,
                archived = c.getInt(7) == 1,
                pinned = c.getInt(8) == 1,
                draft = c.getString(9),
                draftDate = c.getLong(10),
                display = c.getString(11),
                groupTitle = c.getString(12).orEmpty(),
                recipientCount = c.getInt(13),
                preferredReplySim = c.getInt(14),
                groupMms = c.getInt(15) != 0, blocked = c.getInt(16) != 0
            )
        }
        return found
    }

    /**
     * Who a conversation goes to, primary recipient first. Falls back to the
     * conversation's own `address` so a conversation with no rows here (a
     * brand-new one, or one predating the migration) still sends somewhere.
     */
    suspend fun conversationRecipients(conversationId: Long): List<String> =
        runOnIoAsync { recipientsBlocking(conversationId) }

    suspend fun eligibleMmsRecipients(conversationId: Long): List<String> = runOnIoAsync {
        filterMmsRecipients(recipientsBlocking(conversationId))
    }

    private fun filterMmsRecipients(members: List<String>): List<String> {
        val blocked = db.readableDatabase.rawQuery("SELECT number FROM blocked_numbers", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        return MmsSupport.eligibleRecipients(members, blocked, PhoneNumberUtils.region())
    }

    suspend fun mmsRecipientsForSend(message: Message): List<String>? = runOnIoAsync { mmsRecipientsForSendBlocking(message) }

    private fun mmsRecipientsForSendBlocking(message: Message): List<String>? {
        val database = db.writableDatabase
        val args = arrayOf(message.id.toString())
        val (snapshot, providerId) = database.rawQuery(
            "SELECT mms_recipients,sys_id FROM messages WHERE id=?", args
        ).use { if (!it.moveToFirst()) return null else it.getString(0) to it.getLong(1) }
        val original = when {
            snapshot != null -> PhotoUris.decode(snapshot)
            providerId > 0 -> runCatching {
                context.contentResolver.query(android.net.Uri.parse("content://mms/$providerId/addr"),
                    arrayOf("address"), "type=151", null, null)?.use { rows ->
                    buildList { while (rows.moveToNext()) rows.getString(0)?.let(::add) }
                }.orEmpty()
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            else -> recipientsBlocking(message.conversationId).also {
                // Older local-only failures never recorded their destination list.
                if (message.status == "failed" && it.size > 1) return null
            }
        }
        val eligible = filterMmsRecipients(original)
        if (snapshot == null && original.isNotEmpty()) database.execSQL(
            "UPDATE messages SET mms_recipients=? WHERE id=? AND mms_recipients IS NULL",
            arrayOf(PhotoUris.encode(eligible.ifEmpty { original }), message.id)
        )
        return eligible
    }

    /** True once a conversation has more than one recipient. */
    suspend fun isGroup(conversationId: Long): Boolean =
        runOnIoAsync { recipientsBlocking(conversationId).size > 1 }

    private fun recipientsBlocking(conversationId: Long): List<String> {
        val out = mutableListOf<String>()
        db.readableDatabase.rawQuery(
            "SELECT address FROM conversation_recipients WHERE conversation_id=? ORDER BY rowid",
            arrayOf(conversationId.toString())
        ).use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
        if (out.isEmpty()) {
            db.readableDatabase.rawQuery(
                "SELECT address FROM conversations WHERE id=?", arrayOf(conversationId.toString())
            ).use { c -> if (c.moveToFirst()) out += c.getString(0) }
        }
        return out.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Adds [addresses] to the conversation, keeping its primary recipient.
     * Returns the addresses that were not already on the conversation.
     */
    suspend fun addParticipants(conversationId: Long, addresses: List<String>): List<String> =
        runOnIoAsync {
            val existing = recipientsBlocking(conversationId).toMutableSet()
            val added = mutableListOf<String>()
            for (raw in addresses) {
                val address = raw.trim()
                if (address.isEmpty()) continue
                upsertParticipant(db.writableDatabase, address)
                if (!existing.add(address)) continue
                added += address
                db.writableDatabase.execSQL(
                    "INSERT OR IGNORE INTO conversation_recipients(conversation_id, address) VALUES(?,?)",
                    arrayOf(conversationId, address)
                )
            }
            // A conversation that somehow lost its own recipient row would
            // otherwise become a group that no longer sends to its original
            // address, so put it back before anything else.
            val primary = db.readableDatabase.rawQuery(
                "SELECT address FROM conversations WHERE id=?", arrayOf(conversationId.toString())
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            if (primary != null && primary !in existing && added.isNotEmpty()) {
                db.writableDatabase.execSQL(
                    "INSERT OR IGNORE INTO conversation_recipients(conversation_id, address) VALUES(?,?)",
                    arrayOf(conversationId, primary)
                )
            }
            if (added.isNotEmpty()) {
                ensureGroupTitle(conversationId)
                notifyChanged()
            }
            added
        }

    /**
     * Gives a group its default name from its members. A name the user typed is
     * left alone; an automatic one is recomputed so it grows when someone is
     * added. A 1:1 conversation keeps its contact name.
     */
    private fun ensureGroupTitle(conversationId: Long) {
        val members = recipientsBlocking(conversationId)
        if (members.size <= 1) return
        val custom = db.readableDatabase.rawQuery(
            "SELECT group_title_custom FROM conversations WHERE id=?", arrayOf(conversationId.toString())
        ).use { c -> if (c.moveToFirst()) c.getInt(0) == 1 else false }
        if (custom) return
        val names = members.map { contactNameFor(it) ?: it }.take(3)
        val title = when {
            names.size <= 1 -> names.first()
            else -> names.dropLast(1).joinToString(", ") + " +" + names.last()
        }
        db.writableDatabase.update(
            "conversations",
            ContentValues().apply { put("group_title", title) },
            "id=?", arrayOf(conversationId.toString())
        )
    }

    /**
     * Where an inbound SMS from [address] belongs, or null when the caller
     * should create a 1:1 thread.
     *
     * A 1:1 with this sender always wins: if the user has a private thread with
     * them, a text from them almost certainly means that thread, not a group.
     * Failing that, the message goes to their group, but only when exactly one
     * group is possible -- an SMS names a sender, never a conversation, so this
     * refuses to guess between two.
     */
    suspend fun conversationForInbound(address: String): Long? =
        runOnIoAsync { conversationForInboundBlocking(address) }

    fun conversationForInboundBlocking(address: String): Long? =
        conversationIdForAddressBlocking(address) ?: soleGroupBlocking(address)

    /**
     * The conversation [address] names, or null when there is none.
     *
     * A group started from a 1:1 shares its primary contact's address, so this
     * may match more than one row. The single-recipient thread wins: it is the
     * private chat that predates the group, and a bare SMS from that person
     * means it rather than the group.
     */
    private fun conversationIdForAddressBlocking(address: String): Long? {
        var id: Long? = null
        db.readableDatabase.rawQuery(
            """SELECT c.id FROM conversations c
               WHERE c.address=? AND c.deleted_at=0
               ORDER BY (SELECT count(*) FROM conversation_recipients r
                          WHERE r.conversation_id=c.id)=1 DESC, c.id ASC
               LIMIT 1""",
            arrayOf(address)
        ).use { c -> if (c.moveToFirst()) id = c.getLong(0) }
        return id ?: matchConversationId(db.readableDatabase, address, activeOnly = true)
    }

    /**
     * The one group conversation [address] belongs to, or null if ambiguous.
     *
     * Compared by canonical identity rather than by string: the network can
     * deliver an address with or without a leading '+', and an exact match would
     * silently fail to attribute those messages.
     */
    fun soleGroupBlocking(address: String): Long? {
        val groups = mutableMapOf<Long, MutableList<String>>()
        db.readableDatabase.rawQuery(
            """SELECT r.conversation_id, r.address FROM conversation_recipients r
               JOIN conversations c ON c.id = r.conversation_id
               WHERE c.deleted_at = 0""",
            null
        ).use { c ->
            val idIdx = c.getColumnIndex("conversation_id")
            val addrIdx = c.getColumnIndex("address")
            while (c.moveToNext()) {
                groups.getOrPut(c.getLong(idIdx)) { mutableListOf() } += c.getString(addrIdx)
            }
        }
        return groups
            .filter { (_, members) -> members.size > 1 }
            .filter { (_, members) -> members.any { samePerson(it, address) } }
            .keys
            .singleOrNull()
    }

    /** How many people are in [conversationId]; 1 means it is a private chat. */
    fun recipientCountBlocking(conversationId: Long): Int =
        db.readableDatabase.rawQuery(
            "SELECT count(*) FROM conversation_recipients WHERE conversation_id=?",
            arrayOf(conversationId.toString())
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** A group's own name, or blank when the conversation is 1:1. */
    fun groupTitleBlocking(conversationId: Long): String =
        db.readableDatabase.rawQuery(
            "SELECT group_title FROM conversations WHERE id=?", arrayOf(conversationId.toString())
        ).use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" }

    /** Renames a group. Blank input clears it, restoring the default. */
    suspend fun setGroupTitle(conversationId: Long, title: String) = runOnIoAsync {
        val clean = title.trim()
        db.writableDatabase.update(
            "conversations",
            ContentValues().apply {
                put("group_title", clean)
                // A typed name must survive a later add; a blank one hands the
                // name back to the members.
                put("group_title_custom", if (clean.isEmpty()) 0 else 1)
            },
            "id=?", arrayOf(conversationId.toString())
        )
        if (clean.isEmpty()) ensureGroupTitle(conversationId)
        notifyChanged()
    }

    /**
     * Drops [address] from the conversation. The last remaining recipient
     * cannot be removed, so a conversation always has somewhere to send.
     * Returns true when a row was actually deleted.
     */
    suspend fun removeParticipant(conversationId: Long, address: String): Boolean =
        runOnIoAsync {
            if (recipientsBlocking(conversationId).size <= 1) return@runOnIoAsync false
            val removed = db.writableDatabase.delete(
                "conversation_recipients", "conversation_id=? AND address=?",
                arrayOf(conversationId.toString(), address)
            )
            if (removed > 0) notifyChanged()
            removed > 0
        }

    private fun outgoingSubscription(requested: Int): Int {
        if (requested >= 0) return requested
        return runCatching { android.telephony.SubscriptionManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(-1).coerceAtLeast(-1)
    }

    fun setGroupMms(conversationId: Long, enabled: Boolean) {
        db.writableDatabase.execSQL("UPDATE conversations SET group_mms=? WHERE id=?", arrayOf(if (enabled) 1 else 0, conversationId))
        notifyChanged()
    }

    /** Stores a text message as 'sending'; SmsStatusReceiver confirms the final state. */
    fun sendText(conversationId: Long, body: String, subId: Int = -1): Message? {
        val sendingSim = outgoingSubscription(subId)
        val chat = conversationByIdBlocking(conversationId) ?: return null
        val outgoing = prepareOutgoingText(body, settings.useSimpleCharacters, chat.recipientCount, chat.groupMms, settings.longTextMms) {
            com.anindra.messages.sms.SmsSender.manager(context, sendingSim).divideMessage(it).size
        }
        val clean = outgoing.body
        val transport = if (outgoing.useMms) MmsSupport.TRANSPORT_MMS else MmsSupport.TRANSPORT_SMS
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("conversation_id", conversationId)
            put("body", clean)
            put("timestamp", now)
            put("is_me", 1)
            put("status", "sending")
            put("media_type", "text")
            put("transport", transport)
            put("sub_id", sendingSim)
        }
        val id = db.writableDatabase.insertOrThrow("messages", null, cv)
        touchConversation(conversationId, clean, now, isMe = true)
        return Message(id, conversationId, clean, now, true, "sending", subId = sendingSim, transport = transport)
    }

    fun sendPhotos(conversationId: Long, photos: List<String>, caption: String, subId: Int, knownParts: List<RichPart> = emptyList()): Message {
        require(photos.isNotEmpty())
        val images = mutableListOf<String>()
        val partsByUri = knownParts.associateBy { it.uri }
        val rich = photos.mapNotNull { uri ->
            partsByUri[uri] ?: when {
                RichPart.isCardFile(uri) -> RichPart(RichPart.CARD, uri)
                OutgoingVideo.isComposerVideo(uri) -> RichPart(RichPart.VIDEO, uri)
                else -> { images.add(uri); null }
            }
        }
        val type = if (images.isEmpty()) rich.first().kind else "image"
        val first = images.firstOrNull() ?: rich.first().uri
        val sendingSim = outgoingSubscription(subId)
        val now = System.currentTimeMillis()
        val clean = MessageBody.normalize(caption)
        val cv = ContentValues().apply {
            put("conversation_id", conversationId)
            put("body", clean)
            put("timestamp", now)
            put("is_me", 1)
            put("status", "sending")
            put("media_type", type)
            put("media_uri", first)
            put("rich_parts", RichPart.encode(rich))
            put("photo_uris", PhotoUris.encode(images))
            put("sub_id", sendingSim)
            put("transport", MmsSupport.TRANSPORT_MMS)
        }
        val id = db.writableDatabase.insertOrThrow("messages", null, cv)
        val snippet = when (type) {
            RichPart.VIDEO -> context.getString(com.anindra.messages.R.string.video_message)
            RichPart.CARD -> context.getString(com.anindra.messages.R.string.mms_contact_card)
            else -> "Photo"
        }
        touchConversation(conversationId, snippet, now, isMe = true)
        return Message(id, conversationId, clean, now, true, "sending", type, first, subId = sendingSim,
            transport = MmsSupport.TRANSPORT_MMS, storedPhotoUris = images, richParts = rich)
    }

    /**
     * Points a sent picture at the copy the provider holds for it.
     *
     * [sendPhotos] stores the URI the picker returned. That grant lasts only as
     * long as the app's process, so after the app is closed and reopened the
     * bubble has nothing to read and shows an empty black box. The provider's
     * own copy of the picture (the part of the outbox row) is readable by the
     * default SMS app for as long as the message exists, and it is the same
     * place a received or imported MMS picture is read from.
     */
    fun adoptProviderImage(messageId: Long, outboxRowId: Long) {
        if (messageId <= 0 || outboxRowId <= 0) return
        val ids = runCatching {
            context.contentResolver.query(
                android.net.Uri.parse("content://mms/$outboxRowId/part"),
                arrayOf("_id", "ct"), null, null, "seq ASC, _id ASC"
            )?.use { cursor ->
                buildList<Long> {
                    while (cursor.moveToNext()) {
                        if (MmsSupport.isImage(cursor.getString(1).orEmpty())) add(cursor.getLong(0))
                    }
                }
            }
        }.getOrNull().orEmpty()
        if (ids.isEmpty()) return
        val photos = ids.map { "content://mms/part/$it" }
        db.writableDatabase.execSQL(
            "UPDATE messages SET media_uri=?,photo_uris=?,photo_part_ids=? WHERE id=? AND media_type='image'",
            arrayOf(photos.first(), PhotoUris.encode(photos), ids.joinToString(","), messageId)
        )
    }

    /**
     * Links an app message to the provider row it is being sent as.
     *
     * [sendPhotos] stores the message with no `sys_id`, and a sent MMS reaches
     * the provider's sent box, where [importProviderMms] would import it as a
     * second message (the same picture twice in the chat). Recording the
     * provider row here makes the next sync recognise it as already present.
     *
     * The mapping table is written too, not just the column: this app reads it
     * for chat deletion and for import dedupe, so a link that only filled the
     * column would fix the duplicate on screen and then leak the provider row
     * back as a fresh 1:1 after the chat was deleted.
     */
    fun linkMmsRow(messageId: Long, sysId: Long) {
        if (messageId <= 0 || sysId <= 0) return
        db.writableDatabase.execSQL(
            "UPDATE messages SET sys_id=?, transport=? WHERE id=?",
            arrayOf<Any?>(sysId, MmsSupport.TRANSPORT_MMS, messageId)
        )
        runCatching {
            db.writableDatabase.execSQL(
                """INSERT OR IGNORE INTO message_provider_ids(message_id, transport, sys_id)
                   VALUES(?,?,?)""",
                arrayOf<Any?>(messageId, MmsSupport.TRANSPORT_MMS, sysId)
            )
        }.onFailure {
            MmsTrace.w(TRACE, "could not record provider row $sysId for message $messageId", it)
        }
        notifyChanged()
    }

    private fun touchConversation(conversationId: Long, snippet: String, ts: Long, isMe: Boolean) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET snippet=?,timestamp=?,unread_count=0,last_is_me=?,deleted_at=0 WHERE id=?",
            arrayOf<Any?>(snippet, ts, if (isMe) 1 else 0, conversationId)
        )
        notifyChanged()
    }

    data class StoredIncoming(val conversationId: Long, val messageId: Long)

    fun setPreferredReplySim(conversationId: Long, subId: Int) = runOnIo {
        db.writableDatabase.execSQL("UPDATE conversations SET preferred_reply_sim=? WHERE id=?", arrayOf(subId, conversationId))
        notifyChanged()
    }

    /** Store an incoming SMS and return its exact row and conversation. [sysId] links the row to
     *  its system-provider copy so the next sync skips it instead of duplicating.
     *  [subId] is the SIM subscription id for dual-SIM display. */
    fun receiveMessage(
        address: String,
        body: String,
        sysId: Long = 0L,
        subId: Int = -1,
        markUnread: Boolean = true
    ): StoredIncoming {
        val now = System.currentTimeMillis()
        val clean = MessageBody.normalize(body)
        val convoId = conversationForInboundBlocking(address)
            ?: getOrCreateConversationBlocking(address, null, subId)

        val messageId = db.writableDatabase.insertOrThrow("messages", null, ContentValues().apply {
            put("conversation_id", convoId)
            put("body", clean)
            put("timestamp", now)
            put("is_me", 0)
            put("status", "received")
            put("sys_id", sysId)
            put("transport", MmsSupport.TRANSPORT_SMS)
            put("sub_id", subId)
            put("address", address)
        })
        db.writableDatabase.execSQL(
            """UPDATE conversations SET snippet=?,timestamp=?,last_is_me=0,
               unread_count=unread_count+? WHERE id=?""",
            arrayOf<Any?>(clean, now, if (markUnread && !isConversationVisible(convoId)) 1 else 0, convoId)
        )
        returnArchivedOnReply(db.writableDatabase, convoId, now)
        notifyChanged()
        return StoredIncoming(convoId, messageId)
    }

    /** Stores a keyword-blocked message soft-deleted, so it is listed under
     *  Spam & blocked → Messages rather than the conversation. No notification
     *  and no unread badge, and a trashed conversation stays trashed. */
    fun receiveBlockedMessage(address: String, body: String, sysId: Long = 0L, subId: Int = -1,
                              kind: InboundKind = InboundKind.BLOCKED_KEYWORD): Long {
        val now = System.currentTimeMillis()
        val clean = MessageBody.normalize(body)
        val convoId =
            getOrCreateConversationBlocking(address, null, subId, kind, privateOnly = kind == InboundKind.UNKNOWN_SENDER)
        db.writableDatabase.execSQL(
            """INSERT INTO messages(conversation_id,body,timestamp,is_me,status,sys_id,transport,sub_id,
               deleted_at,blocked_reason) VALUES(?,?,?,?,?,?,?,?,?,?)""",
            arrayOf<Any?>(
                convoId, clean, now, 0, "received", sysId, MmsSupport.TRANSPORT_SMS, subId,
                now, requireNotNull(kind.folderReason)
            )
        )
        refreshConversationSnippetFor(convoId)
        notifyChanged()
        return convoId
    }

    /** Keyword-blocked messages shown under Spam & blocked → Messages. */
    fun blockedMessages(): Flow<List<BlockedMessage>> = observe {
        val out = mutableListOf<BlockedMessage>()
        db.readableDatabase.rawQuery(FolderRows.BLOCKED_SELECT, null).use { c ->
            while (c.moveToNext()) {
                val sender = c.getString(7).orEmpty().ifBlank { c.getString(FolderRows.COL_ADDRESS) }
                out.add(
                    FolderRows.blockedMessage(
                        id = c.getLong(FolderRows.COL_ID),
                        conversationId = c.getLong(FolderRows.COL_CONVERSATION_ID),
                        address = sender,
                        name = if (sender == c.getString(FolderRows.COL_ADDRESS)) c.getString(FolderRows.COL_NAME) else sender,
                        body = c.getString(FolderRows.COL_BODY),
                        timestamp = c.getLong(FolderRows.COL_TIMESTAMP),
                        blockedReason = c.getString(FolderRows.COL_BLOCKED_REASON)
                    )
                )
            }
        }
        out
    }

    /** Re-insert a blocked message the user undid a delete on. The row has to come
     *  back soft-deleted with its original reason, or it would surface in the
     *  normal conversation instead of the blocked folder. */
    fun restoreBlockedMessage(
        conversationId: Long,
        body: String,
        timestamp: Long,
        blockedReason: String
    ) {
        db.writableDatabase.execSQL(
            """INSERT INTO messages(conversation_id,body,timestamp,is_me,status,deleted_at,blocked_reason)
               VALUES(?,?,?,0,'received',?,?)""",
            arrayOf(conversationId, body, timestamp, System.currentTimeMillis(), blockedReason)
        )
        notifyChanged()
    }

    /** Delete a blocked conversation and the blocked messages in it, and drop the
     *  block so later mail from that sender is no longer diverted. */
    fun deleteBlockedConversation(conversationId: Long, address: String) {
        db.writableDatabase.execSQL(
            "DELETE FROM messages WHERE conversation_id=? AND blocked_reason!=''",
            arrayOf(conversationId)
        )
        db.writableDatabase.execSQL(
            "UPDATE conversations SET blocked=0,blocked_at=0,unread_count=0 WHERE id=?",
            arrayOf(conversationId)
        )
        if (isNumberBlocked(address)) unblockNumber(address)
        notifyChanged()
    }

    /** Put a caught message back into its conversation. Clearing blocked_reason is
     *  what makes it visible again, since the folder lists only rows that still
     *  carry one. */
    fun returnBlockedMessageToChat(messageId: Long) {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val conversationId = database.rawQuery(
                "SELECT conversation_id FROM messages WHERE id=? AND blocked_reason!=''", arrayOf(messageId.toString())
            ).use { if (!it.moveToFirst()) return else it.getLong(0) }
            database.execSQL("UPDATE messages SET deleted_at=0,blocked_reason='' WHERE id=?", arrayOf(messageId))
            database.execSQL("UPDATE conversations SET deleted_at=0 WHERE id=? AND deleted_at>0", arrayOf(conversationId))
            refreshConversationSnippetFor(conversationId)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
    }

    fun deleteAllBlockedMessages() {
        db.writableDatabase.execSQL("DELETE FROM messages WHERE blocked_reason!=''")
        notifyChanged()
    }

    /** Drop every blocked sender, emptying the Conversations tab. */
    fun unblockAllNumbers() {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET blocked=0,blocked_at=0,unread_count=0 WHERE blocked=1"
        )
        db.writableDatabase.execSQL("DELETE FROM blocked_numbers")
        invalidateBlockedNumbers()
        notifyChanged()
    }

    fun deleteBlockedMessage(messageId: Long) {
        db.writableDatabase.execSQL(
            "DELETE FROM messages WHERE id=? AND blocked_reason!=''",
            arrayOf(messageId)
        )
        notifyChanged()
    }

    /** Manually deleted messages kept in Trash → Messages. Keyword-blocked rows
     *  are excluded: they live in Spam & blocked → Messages instead. */
    fun trashedMessages(): Flow<List<TrashedMessage>> = observe {
        val out = mutableListOf<TrashedMessage>()
        db.readableDatabase.rawQuery(FolderRows.TRASHED_SELECT, null).use { c ->
            while (c.moveToNext()) {
                out.add(
                    FolderRows.trashedMessage(
                        id = c.getLong(FolderRows.COL_ID),
                        conversationId = c.getLong(FolderRows.COL_CONVERSATION_ID),
                        address = c.getString(FolderRows.COL_ADDRESS),
                        name = c.getString(FolderRows.COL_NAME),
                        body = c.getString(FolderRows.COL_BODY),
                        timestamp = c.getLong(FolderRows.COL_TIMESTAMP),
                        deletedAt = c.getLong(FolderRows.COL_DELETED_AT)
                    )
                )
            }
        }
        out
    }

    /** Permanently removes a trashed message. */
    fun deleteMessageForeverSuspend(messageId: Long) = runOnIo {
        db.writableDatabase.execSQL("DELETE FROM messages WHERE id=?", arrayOf(messageId))
        notifyChanged()
    }

    /** Permanently removes every message-level trash entry. */
    fun emptyMessageTrashSuspend() = runOnIo {
        db.writableDatabase.execSQL("DELETE FROM messages WHERE deleted_at>0 AND blocked_reason=''")
        notifyChanged()
    }

    /** Stores an SMS from a blocked number in the "Spam & blocked" folder:
     *  the conversation is flagged blocked, unread stays 0 and no notification
     *  is posted. Unblocking returns the conversation to the inbox. A trashed
     *  conversation stays trashed, as for a blocked keyword. */
    fun receiveSpamMessage(address: String, body: String, sysId: Long = 0L, subId: Int = -1): Long {
        val now = System.currentTimeMillis()
        val clean = MessageBody.normalize(body)
        val convoId = getOrCreateConversationBlocking(address, null, subId, InboundKind.BLOCKED_NUMBER)
        db.writableDatabase.execSQL(
            """INSERT INTO messages(conversation_id,body,timestamp,is_me,status,sys_id,transport,sub_id)
               VALUES(?,?,?,?,?,?,?,?)""",
            arrayOf<Any?>(convoId, clean, now, 0, "received", sysId, MmsSupport.TRANSPORT_SMS, subId)
        )
        db.writableDatabase.execSQL(
            """UPDATE conversations SET snippet=?,timestamp=?,last_is_me=0,
               unread_count=0,blocked=1,
               blocked_at=CASE WHEN blocked_at>0 THEN blocked_at ELSE ? END WHERE id=?""",
            arrayOf<Any?>(clean, now, now, convoId)
        )
        notifyChanged()
        return convoId
    }

    fun markReadSuspend(conversationId: Long) {
        setReadSuspend(conversationId, read = true)
    }

    /** [read] false restores the unread badge, which a swipe undo needs. */
    fun setReadSuspend(conversationId: Long, read: Boolean) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET unread_count=? WHERE id=?",
            arrayOf<Any>(if (read) 0 else 1, conversationId)
        )
        notifyChanged()
    }

    fun setLockedSuspend(messageId: Long, locked: Boolean) {
        db.writableDatabase.execSQL(
            "UPDATE messages SET locked=? WHERE id=?",
            arrayOf(if (locked) 1 else 0, messageId)
        )
        refreshSnippetForLockToggle(messageId)
        notifyChanged()
    }

    /** Recomputes a conversation's snippet/timestamp/last_is_me from its newest
     *  non-deleted message, honouring the "@Lock" masking for a locked latest
     *  message. Falls back to an empty snippet when nothing is left. */
    private fun refreshConversationSnippetFor(conversationId: Long) {
        var body = ""
        var mediaType = "text"
        var locked = false
        var isMe = false
        var ts = 0L
        var found = false
        db.readableDatabase.rawQuery(
            """SELECT body,media_type,locked,is_me,timestamp FROM messages
               WHERE conversation_id=? AND deleted_at=0
               ORDER BY timestamp DESC, id DESC LIMIT 1""",
            arrayOf(conversationId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                body = c.getString(0)
                mediaType = c.getString(1)
                locked = c.getInt(2) == 1
                isMe = c.getInt(3) == 1
                ts = c.getLong(4)
                found = true
            }
        }
        val snippet = when {
            !found -> ""
            locked -> "@Lock"
            mediaType == "text" -> body
            mediaType == "image" -> "Photo"
            mediaType == RichPart.VIDEO || mediaType == RichPart.CARD -> attachmentDescription(body, mediaType)
            mediaType == "audio" -> "Voice message"
            else -> "Attachment"
        }
        db.writableDatabase.execSQL(
            "UPDATE conversations SET snippet=?, timestamp=?, last_is_me=? WHERE id=?",
            arrayOf<Any?>(snippet, if (found) ts else 0L, if (isMe) 1 else 0, conversationId.toString())
        )
    }

    /** Hides ([deleted]=true) or restores a single message. Soft delete keeps the
     *  row so the home-list preview can be recomputed and so a later system sync
     *  does not re-import it (sync dedupes on sys_id, which stays present). */
    private fun setMessageDeleted(messageId: Long, deleted: Boolean) {
        var convoId = -1L
        db.readableDatabase.rawQuery(
            "SELECT conversation_id FROM messages WHERE id=?",
            arrayOf(messageId.toString())
        ).use { c -> if (c.moveToFirst()) convoId = c.getLong(0) }
        if (convoId == -1L) return
        db.writableDatabase.execSQL(
            "UPDATE messages SET deleted_at=? WHERE id=?",
            arrayOf(if (deleted) System.currentTimeMillis() else 0L, messageId)
        )
        refreshConversationSnippetFor(convoId)
        notifyChanged()
    }

    fun deleteMessageSuspend(messageId: Long) = runOnIo { setMessageDeleted(messageId, true) }

    fun restoreMessageSuspend(messageId: Long) = runOnIo { setMessageDeleted(messageId, false) }

    /** If [messageId] is the newest message in its conversation, rewrite that
     *  row's snippet so a locked latest message doesn't leak on the home list
     *  (lock → "@Lock", unlock → the message content). */
    private fun refreshSnippetForLockToggle(messageId: Long) {
        var convoId = -1L
        db.readableDatabase.rawQuery(
            "SELECT conversation_id FROM messages WHERE id=?",
            arrayOf(messageId.toString())
        ).use { c -> if (c.moveToFirst()) convoId = c.getLong(0) }
        if (convoId == -1L) return
        val newestId = db.readableDatabase.rawQuery(
            """SELECT id FROM messages WHERE conversation_id=? AND deleted_at=0
               ORDER BY timestamp DESC, id DESC LIMIT 1""",
            arrayOf(convoId.toString())
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else -1L }
        if (newestId != messageId) return
        refreshConversationSnippetFor(convoId)
    }

    private fun returnArchivedOnReply(database: SQLiteDatabase, id: Long, received: Long,
        incoming: Boolean = true, kind: InboundKind = InboundKind.NORMAL, mms: Boolean = false) {
        if (ReplyArchivePolicy.canReturn(settings.returnArchivedOnReply, incoming, kind)) database.execSQL(
            """UPDATE conversations SET archived=0,archived_at=0 WHERE id=? AND archived=1
               AND blocked=0 AND deleted_at=0 AND archived_at<=?""", arrayOf(id, ReplyArchivePolicy.arrivalCutoff(received, mms))
        )
    }

    fun setArchivedSuspend(conversationId: Long, archived: Boolean) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET archived=?,archived_at=? WHERE id=?",
            arrayOf(if (archived) 1 else 0, if (archived) System.currentTimeMillis() else 0L, conversationId)
        )
        notifyChanged()
    }

    fun markInboxRead(confirmed: List<Conversation>) {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            database.compileStatement(
                """UPDATE conversations SET unread_count=0 WHERE id=? AND timestamp=?
                   AND unread_count=? AND archived=0 AND blocked=0 AND deleted_at=0"""
            ).use { update ->
                for (conversation in confirmed) {
                    update.bindLong(1, conversation.id)
                    update.bindLong(2, conversation.timestamp)
                    update.bindLong(3, conversation.unreadCount.toLong())
                    update.executeUpdateDelete()
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
    }

    /** Moves a conversation to trash (soft delete); messages are kept for restore. */
    fun trashConversationSuspend(conversationId: Long) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET deleted_at=?,deleted_reason=? WHERE id=?",
            arrayOf(System.currentTimeMillis().toString(), TrashReason.MANUAL, conversationId.toString())
        )
        notifyChanged()
    }

    /** Moves a conversation to trash once it has nothing left to show: no
     *  non-deleted messages and no draft worth keeping. Otherwise a no-op, so it
     *  is safe to call on every exit from a chat. A group is never trash this
     *  way — it is a thread the user built deliberately. */
    fun trashConversationIfEmptySuspend(conversationId: Long) {
        // Return the values from the query lambda instead of capturing mutable
        // locals: the capture hides the assignment from static analysis (CodeQL
        // saw `remaining` as always 0 -> java/constant-comparison).
        data class Liveness(
            val remaining: Int,
            val pending: Int,
            val draft: String,
            val recipients: Int
        )
        val liveness = db.readableDatabase.rawQuery(
            """SELECT (SELECT COUNT(*) FROM messages WHERE conversation_id=? AND deleted_at=0),
                      (SELECT COUNT(*) FROM scheduled_messages WHERE conversation_id=?),
                      draft,
                      (SELECT COUNT(*) FROM conversation_recipients WHERE conversation_id=?)
               FROM conversations WHERE id=? AND deleted_at=0 AND composer=''""",
            arrayOf(
                conversationId.toString(), conversationId.toString(),
                conversationId.toString(), conversationId.toString()
            )
        ).use { c ->
            if (!c.moveToFirst()) return
            Liveness(c.getInt(0), c.getInt(1), c.getString(2) ?: "", c.getInt(3))
        }
        // A draft only keeps the chat around while drafts are actually surfaced;
        // a leftover column value from when the feature was on must not.
        // A queued message is content the user is waiting on. It lives in its own
        // table, so without counting it the chat looks empty the moment the draft
        // is cleared on scheduling and the conversation vanishes from the list.
        // A group with members stays too: it was created on purpose and has not
        // been written to yet, so an empty group must not vanish on the way out.
        if (ConversationLiveness.keepAlive(
                liveness.remaining, liveness.pending, liveness.draft, liveness.recipients
            )
        ) return
        db.writableDatabase.execSQL(
            "UPDATE conversations SET deleted_at=?,deleted_reason=? WHERE id=?",
            arrayOf(System.currentTimeMillis().toString(), TrashReason.MANUAL, conversationId.toString())
        )
        notifyChanged()
    }

    fun restoreFromTrashSuspend(conversationId: Long) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET deleted_at=0 WHERE id=?",
            arrayOf(conversationId.toString())
        )
        notifyChanged()
    }

    fun emptyTrashSuspend() {
        val trashed = mutableListOf<Long>()
        db.readableDatabase.rawQuery("SELECT id FROM conversations WHERE deleted_at>0", null)
            .use { c -> while (c.moveToNext()) trashed.add(c.getLong(0)) }
        purgeProviderMessages(trashed)
        db.writableDatabase.execSQL(
            "DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE deleted_at>0)"
        )
        db.writableDatabase.execSQL("DELETE FROM conversations WHERE deleted_at>0")
        notifyChanged()
    }

    /** Best-effort removal of permanently-deleted messages from the system
     *  SMS/MMS provider, so the periodic [syncFromSystem] doesn't resurrect them.
     *  Needs default-SMS-app (or WRITE_SMS); skipped silently otherwise. */
    private fun purgeProviderMessages(conversationIds: List<Long>) {
        try {
            if (conversationIds.isEmpty()) return
            val ph = conversationIds.joinToString(",") { "?" }
            data class Purge(val transport: String, val sysId: Long)
            val ids = mutableSetOf<Purge>()
            // Every provider row the conversation owns, not just the one in
            // messages.sys_id: a group message writes one per recipient, and
            // deleting the chat must not leave the rest in the Sent box to be
            // re-imported as a new 1:1.
            db.readableDatabase.rawQuery(
                """SELECT p.transport, p.sys_id FROM message_provider_ids p
                   JOIN messages m ON m.id = p.message_id
                   WHERE m.conversation_id IN ($ph)""",
                conversationIds.map { it.toString() }.toTypedArray()
            ).use { c -> while (c.moveToNext()) ids.add(Purge(c.getString(0), c.getLong(1))) }
            ids.groupBy { it.transport }.forEach { (transport, messages) ->
                val uri = MmsSupport.providerUri(transport)?.let(android.net.Uri::parse) ?: return@forEach
                messages.map { it.sysId }.chunked(200).forEach { chunk ->
                    val placeholders = chunk.joinToString(",") { "?" }
                    context.contentResolver.delete(
                        uri,
                        "_id IN ($placeholders)",
                        chunk.map { it.toString() }.toTypedArray()
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("RepoSync", "Provider purge skipped: ${e.message}")
        }
    }
    /** Hard-deletes the selected [buckets] once they are older than their own
     *  window. Blocked senders and deleted chats are the only buckets that
     *  remove a conversation row; a keyword-blocked message is removed on its
     *  own, so a chat the user is not looking at is never taken away by the
     *  cleanup. */
    fun purgeRetainedSuspend(
        buckets: Set<RetentionBucket>,
        trashDays: Int,
        spamDays: Int
    ) {
        if (buckets.isEmpty()) return
        val now = System.currentTimeMillis()
        val stale = mutableListOf<Long>()

        if (RetentionBucket.TRASH in buckets) {
            val arg = argFor(RetentionBucket.TRASH, now, trashDays, spamDays)
            val sql = RetentionPolicy.sql(RetentionBucket.TRASH)
            db.readableDatabase.rawQuery(
                "SELECT id FROM conversations WHERE $sql", arg
            ).use { c -> while (c.moveToNext()) stale.add(c.getLong(0)) }
            db.writableDatabase.execSQL(
                "DELETE FROM messages WHERE conversation_id IN " +
                    "(SELECT id FROM conversations WHERE $sql)",
                arg
            )
            db.writableDatabase.execSQL("DELETE FROM conversations WHERE $sql", arg)
        }
        if (RetentionBucket.BLOCKED_SENDERS in buckets) {
            val arg = argFor(RetentionBucket.BLOCKED_SENDERS, now, trashDays, spamDays)
            val sql = RetentionPolicy.sql(RetentionBucket.BLOCKED_SENDERS)
            db.readableDatabase.rawQuery(
                "SELECT id FROM conversations WHERE $sql", arg
            ).use { c -> while (c.moveToNext()) stale.add(c.getLong(0)) }
            db.writableDatabase.execSQL(
                "DELETE FROM messages WHERE conversation_id IN " +
                    "(SELECT id FROM conversations WHERE $sql)",
                arg
            )
            db.writableDatabase.execSQL("DELETE FROM conversations WHERE $sql", arg)
        }
        if (RetentionBucket.KEYWORD_MESSAGES in buckets) {
            db.writableDatabase.execSQL(
                "DELETE FROM messages WHERE ${RetentionPolicy.KEYWORD_BLOCKED_SQL}",
                argFor(RetentionBucket.KEYWORD_MESSAGES, now, trashDays, spamDays)
            )
        }
        purgeProviderMessages(stale)
    }

    /** The lines a grouped notification should carry: only what the other person
     *  has sent and only what is still unread. A plain blocking read, because the
     *  notification is built on a receiver thread, not from a Flow. */
    fun notificationHistory(
        conversationId: Long,
        throughMessageId: Long,
        maxLines: Int
    ): List<com.anindra.messages.sms.NotificationLine> = runOnIo {
        var unread = 0
        db.readableDatabase.rawQuery(
            "SELECT unread_count FROM conversations WHERE id=?",
            arrayOf(conversationId.toString())
        ).use { c -> if (c.moveToFirst()) unread = c.getInt(0) }
        val out = mutableListOf<com.anindra.messages.sms.NotificationLine>()
        db.readableDatabase.rawQuery(
            "SELECT body,timestamp,media_type,media_uri FROM messages WHERE conversation_id=? AND deleted_at=0" +
                " AND is_me=0 AND (timestamp,id) <= (SELECT timestamp,id FROM messages WHERE id=?)" +
                " ORDER BY timestamp DESC, id DESC LIMIT ?",
            arrayOf(
                conversationId.toString(), throughMessageId.toString(),
                com.anindra.messages.sms.NotificationHistory
                    .takeCount(unread, maxLines).toString()
            )
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    com.anindra.messages.sms.NotificationLine(
                        text = attachmentDescription(c.getString(0).orEmpty(), c.getString(2)),
                        timestamp = c.getLong(1),
                        fromMe = false,
                        isImage = c.getString(2) == "image",
                        imageUri = c.getString(3)?.takeIf { it.isNotEmpty() }
                    )
                )
            }
        }
        out.reversed()
    }

    private fun attachmentDescription(caption: String, type: String): String =
        if (caption.isNotBlank()) caption else when (type) {
            "audio" -> context.getString(com.anindra.messages.R.string.audio_message)
            RichPart.CARD -> context.getString(com.anindra.messages.R.string.mms_contact_card)
            RichPart.VIDEO -> context.getString(com.anindra.messages.R.string.video_message)
            else -> caption
        }

    private fun argFor(
        bucket: RetentionBucket,
        now: Long,
        trashDays: Int,
        spamDays: Int
    ): Array<String> =
        arrayOf(RetentionPolicy.cutoffFor(bucket, now, trashDays, spamDays).toString())

    /** Permanently deletes a conversation and its messages. */
    fun deleteConversationSuspend(conversationId: Long) {
        purgeProviderMessages(listOf(conversationId))
        db.writableDatabase.execSQL(
            "DELETE FROM messages WHERE conversation_id=?", arrayOf(conversationId)
        )
        db.writableDatabase.execSQL(
            "DELETE FROM conversations WHERE id=?", arrayOf(conversationId)
        )
        notifyChanged()
    }

    fun setReactionsSuspend(messageId: Long, reactions: Map<String, Int>) {
        db.writableDatabase.execSQL(
            "UPDATE messages SET reactions=? WHERE id=?",
            arrayOf<Any?>(serializeReactions(reactions), messageId)
        )
        notifyChanged()
    }

    /**
     * Applies a reaction that arrived as text from another of our devices
     * (#188). Finds the newest message in the conversation whose body matches
     * the quoted snippet and toggles the emoji on it. Returns false when nothing
     * matches, so the caller stores the text as an ordinary message instead.
     */
    suspend fun applyIncomingReaction(
        address: String,
        emoji: String,
        snippet: String,
        added: Boolean
    ): Boolean = runOnIoAsync {
        val convoId = conversationIdForAddressBlocking(address) ?: return@runOnIoAsync false
        val like = snippet.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        var targetId = -1L
        var current = ""
        db.readableDatabase.rawQuery(
            "SELECT id,reactions FROM messages WHERE conversation_id=? AND deleted_at=0 " +
                "AND body LIKE ? ESCAPE '\\' ORDER BY timestamp DESC, id DESC LIMIT 1",
            arrayOf(convoId.toString(), like)
        ).use { c ->
            if (c.moveToFirst()) {
                targetId = c.getLong(0)
                current = c.getString(1)
            }
        }
        if (targetId < 0) return@runOnIoAsync false
        val map = parseReactions(current).toMutableMap()
        if (added) map[emoji] = (map[emoji] ?: 0) + 1 else map.remove(emoji)
        db.writableDatabase.execSQL(
            "UPDATE messages SET reactions=? WHERE id=?",
            arrayOf<Any?>(serializeReactions(map), targetId)
        )
        notifyChanged()
        true
    }

    fun markMessageStatusSuspend(messageId: Long, status: String, smsError: Int = 0, httpStatus: Int = 0) {
        if (status == "delivered") {
            db.writableDatabase.execSQL(
                "UPDATE messages SET status=?, delivered_at=?, sms_error=0, mms_http_status=0 WHERE id=?",
                arrayOf<Any?>(status, System.currentTimeMillis(), messageId)
            )
        } else {
            db.writableDatabase.execSQL(
                "UPDATE messages SET status=?, sms_error=?, mms_http_status=? WHERE id=?", arrayOf<Any?>(status, smsError, httpStatus, messageId)
            )
        }
        notifyChanged()
    }

    fun pinnedConversations(): Flow<List<Conversation>> = observe {
        val out = mutableListOf<Conversation>()
        db.readableDatabase.rawQuery(
            """SELECT c.id,c.address,c.name,c.snippet,c.timestamp,c.unread_count,c.last_is_me,
               c.archived,c.pinned,c.draft,c.draft_date,
               COALESCE(p.display_destination, c.address)
               FROM conversations c
               LEFT JOIN participants p ON p.normalized_destination = c.address
               WHERE c.pinned=1 ORDER BY c.timestamp DESC""",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Conversation(
                        id = c.getLong(0),
                        address = c.getString(1),
                        name = c.getString(2),
                        snippet = c.getString(3),
                        timestamp = c.getLong(4),
                        unreadCount = c.getInt(5),
                        isMe = c.getInt(6) == 1,
                        archived = c.getInt(7) == 1,
                        pinned = c.getInt(8) == 1,
                        draft = c.getString(9),
                        draftDate = c.getLong(10),
                        display = c.getString(11)
                    )
                )
            }
        }
        out
    }

    fun setPinnedSuspend(id: Long, pinned: Boolean) {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET pinned=? WHERE id=?",
            arrayOf(if (pinned) 1 else 0, id)
        )
        notifyChanged()
    }

    fun unpinAll() {
        db.writableDatabase.execSQL("UPDATE conversations SET pinned=0 WHERE pinned=1")
        notifyChanged()
    }

    internal fun composerRecords(): Map<Long, ComposerRecord> = runOnIo {
        db.readableDatabase.rawQuery(
            "SELECT id,composer FROM conversations WHERE composer<>'' AND deleted_at=0", null
        ).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), ComposerRecord.decode(cursor.getString(1))) }
        }
    }

    internal fun saveComposer(id: Long, record: ComposerRecord?) = runOnIo {
        db.writableDatabase.execSQL(
            "UPDATE conversations SET composer=?,draft=?,draft_date=? WHERE id=?",
            arrayOf(record?.encode().orEmpty(), record?.draft.orEmpty(), System.currentTimeMillis(), id)
        )
        notifyChanged()
    }

    /** Claim the exact saved composition and create its outgoing rows in the same transaction. */
    internal fun claimComposer(id: Long, record: ComposerRecord): List<Message> = runOnIo {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val claimed = database.compileStatement(
                "UPDATE conversations SET composer='',draft='' WHERE id=? AND composer=? AND deleted_at=0 AND blocked=0"
            ).use {
                it.bindLong(1, id)
                it.bindString(2, record.encode())
                it.executeUpdateDelete() == 1
            }
            if (!claimed) return@runOnIo emptyList()
            val rows = if (record.media.isEmpty()) {
                listOf(checkNotNull(sendText(id, record.draft, record.simId)))
            } else listOf(sendPhotos(id, record.media, record.draft.trim(), record.simId))
            database.setTransactionSuccessful()
            rows
        } finally {
            database.endTransaction()
        }
    }

    fun saveDraft(conversationId: Long, draft: String) {
        val now = System.currentTimeMillis()
        db.writableDatabase.execSQL(
            "UPDATE conversations SET draft=?,draft_date=? WHERE id=? AND composer=''",
            arrayOf<Any?>(draft, now, conversationId)
        )
        notifyChanged()
    }

    private val blockedLock = Any()
    @Volatile private var blockedKeys: Set<String>? = null

    private fun invalidateBlockedNumbers() = synchronized(blockedLock) { blockedKeys = null }

    private fun storedBlockedNumbers(database: SQLiteDatabase): List<String> =
        database.rawQuery("SELECT number FROM blocked_numbers", null).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }

    fun isNumberBlocked(number: String): Boolean {
        val region = PhoneNumberUtils.region()
        val key = BlockedNumberTransfer.key(number, region)
        val snapshot = blockedKeys ?: runOnIo {
            synchronized(blockedLock) {
                blockedKeys ?: storedBlockedNumbers(db.readableDatabase)
                    .mapTo(mutableSetOf()) { BlockedNumberTransfer.key(it, region) }
                    .also { blockedKeys = it }
            }
        }
        return key in snapshot
    }

    fun isAddressBlocked(address: String): Boolean = isNumberBlocked(address)

    fun conversationIdForAddress(address: String): Long? = runOnIo {
        conversationIdForAddressBlocking(address)
    }

    suspend fun getConversationNotificationsEnabled(conversationId: Long): Boolean = runOnIoAsync {
        var enabled = true
        db.readableDatabase.rawQuery(
            "SELECT notifications_enabled FROM conversation_notifications WHERE conversation_id=?",
            arrayOf(conversationId.toString())
        ).use { c ->
            if (c.moveToFirst()) enabled = c.getInt(0) == 1
        }
        enabled
    }

    fun conversationNotificationsEnabledFlow(conversationId: Long): Flow<Boolean> = observe {
        var enabled = true
        db.readableDatabase.rawQuery(
            "SELECT notifications_enabled FROM conversation_notifications WHERE conversation_id=?",
            arrayOf(conversationId.toString())
        ).use { c ->
            if (c.moveToFirst()) enabled = c.getInt(0) == 1
        }
        enabled
    }

    /** Synchronous variant for receivers already on a background thread. */
    fun getConversationNotificationsEnabledBlocking(conversationId: Long): Boolean = runOnIo {
        var enabled = true
        db.readableDatabase.rawQuery(
            "SELECT notifications_enabled FROM conversation_notifications WHERE conversation_id=?",
            arrayOf(conversationId.toString())
        ).use { c ->
            if (c.moveToFirst()) enabled = c.getInt(0) == 1
        }
        enabled
    }

    fun setConversationNotificationsEnabled(conversationId: Long, enabled: Boolean) {
        val cv = ContentValues().apply {
            put("conversation_id", conversationId)
            put("notifications_enabled", if (enabled) 1 else 0)
        }
        db.writableDatabase.insertWithOnConflict(
            "conversation_notifications", null, cv, SQLiteDatabase.CONFLICT_REPLACE
        )
        notifyChanged()
    }

    fun blockedNumbers(): Flow<List<BlockedNumber>> = observe {
        val out = mutableListOf<BlockedNumber>()
        db.readableDatabase.rawQuery(
            "SELECT id,number,timestamp FROM blocked_numbers ORDER BY timestamp DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    BlockedNumber(
                        id = c.getLong(0),
                        number = c.getString(1),
                        timestamp = c.getLong(2)
                    )
                )
            }
        }
        out
    }

    fun blockNumber(number: String) {
        importBlockedNumbers(listOf(number))
    }

    fun importBlockedNumbers(incoming: List<String>): Int = runOnIo {
        val database = db.writableDatabase
        val region = PhoneNumberUtils.region()
        database.beginTransaction()
        val added = try {
            val additions = BlockedNumberTransfer.additions(storedBlockedNumbers(database), incoming, region)
            for (number in additions) {
                database.execSQL("INSERT INTO blocked_numbers(number,timestamp) VALUES(?,?)",
                    arrayOf(number, System.currentTimeMillis()))
            }
            if (additions.isNotEmpty()) updateConversationBlocks(database, additions, region, true)
            database.setTransactionSuccessful()
            additions.size
        } finally {
            database.endTransaction()
        }
        if (added > 0) {
            invalidateBlockedNumbers()
            notifyChanged()
        }
        added
    }

    fun unblockNumber(number: String) = runOnIo {
        val database = db.writableDatabase
        val region = PhoneNumberUtils.region()
        val key = BlockedNumberTransfer.key(number, region)
        database.beginTransaction()
        try {
            storedBlockedNumbers(database).filter { BlockedNumberTransfer.key(it, region) == key }.forEach {
                database.delete("blocked_numbers", "number=?", arrayOf(it))
            }
            updateConversationBlocks(database, listOf(number), region, false)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        invalidateBlockedNumbers()
        notifyChanged()
    }

    private fun updateConversationBlocks(database: SQLiteDatabase, numbers: List<String>, region: String, blocked: Boolean) {
        val keys = numbers.mapTo(mutableSetOf()) { BlockedNumberTransfer.key(it, region) }
        val ids = database.rawQuery("SELECT id,address FROM conversations", null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    if (BlockedNumberTransfer.key(rows.getString(1), region) in keys) add(rows.getLong(0))
                }
            }
        }
        val since = if (blocked) System.currentTimeMillis() else 0L
        for (id in ids) database.execSQL("UPDATE conversations SET blocked=?,blocked_at=? WHERE id=?",
            arrayOf(if (blocked) 1 else 0, since, id))
    }

    fun scheduledMessages(): Flow<List<ScheduledMessage>> = observe {
        val out = mutableListOf<ScheduledMessage>()
        db.readableDatabase.rawQuery(
            "SELECT id,address,body,timestamp,conversation_id,sub_id,${ScheduledPhotos.COUNT},edit_revision FROM scheduled_messages ORDER BY timestamp ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ScheduledMessage(
                        id = c.getLong(0),
                        address = c.getString(1),
                        body = c.getString(2),
                        timestamp = c.getLong(3),
                        conversationId = c.getLong(4),
                        subId = c.getInt(5), photoCount = c.getInt(6), editRevision = c.getLong(7)
                    )
                )
            }
        }
        out
    }

    suspend fun restoreScheduledAlarms(armAlarm: (Long, Long) -> Unit) = runOnIoAsync {
        val database = db.writableDatabase
        // Serialize recovery with edits so an older snapshot cannot replace a rescheduled alarm.
        database.beginTransaction()
        try {
            database.rawQuery("SELECT id,timestamp FROM scheduled_messages", null).use { rows ->
                while (rows.moveToNext()) armAlarm(rows.getLong(0), rows.getLong(1))
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun addScheduledMessage(
        address: String,
        body: String,
        timestamp: Long,
        conversationId: Long,
        subId: Int,
        photos: List<Uri> = emptyList(),
        armAlarm: (Long) -> Unit = {}
    ): Long {
        require(address.isNotBlank()) { "Address must not be blank" }
        require(body.isNotBlank() || photos.isNotEmpty()) { "Message body must not be blank" }
        require(body.length <= 1600) { "Message body exceeds 1600 characters" }
        require(timestamp > System.currentTimeMillis()) { "Scheduled time must be in the future" }
        val cv = ContentValues().apply {
            put("address", address)
            put("body", body)
            put("timestamp", timestamp)
            put("conversation_id", conversationId)
            put("sub_id", if (photos.isEmpty()) subId else outgoingSubscription(subId))
        }
        val database = db.writableDatabase
        database.beginTransaction()
        val id = try {
            val inserted = database.insertOrThrow("scheduled_messages", null, cv)
            ScheduledPhotos.stage(context, database, inserted, photos)
            armAlarm(inserted)
            database.setTransactionSuccessful()
            inserted
        } finally {
            database.endTransaction()
        }
        notifyChanged()
        return id
    }

    fun deleteScheduledMessage(id: Long) {
        db.writableDatabase.execSQL("DELETE FROM scheduled_messages WHERE id=?", arrayOf(id))
        notifyChanged()
    }

    suspend fun scheduledMessageById(id: Long): ScheduledMessage? = runOnIoAsync {
        scheduledMessageByIdBlocking(id)
    }

    private fun scheduledMessageByIdBlocking(id: Long): ScheduledMessage? =
        db.readableDatabase.rawQuery(
            "SELECT id,address,body,timestamp,conversation_id,sub_id,${ScheduledPhotos.COUNT},edit_revision FROM scheduled_messages WHERE id=?",
            arrayOf(id.toString())
        ).use { c ->
            if (!c.moveToFirst()) return@use null
            ScheduledMessage(
                id = c.getLong(0),
                address = c.getString(1),
                body = c.getString(2),
                timestamp = c.getLong(3),
                conversationId = c.getLong(4),
                subId = c.getInt(5), photoCount = c.getInt(6), editRevision = c.getLong(7)
            )
        }

    suspend fun claimScheduledMessage(
        id: Long,
        dueAt: Long? = null
    ): Pair<ScheduledMessage, Message>? = runOnIoAsync {
        val database = db.writableDatabase
        // Claim and create the outgoing row together: alarm delivery and Send now
        // must never hand the same scheduled message to the radio twice.
        database.beginTransaction()
        val claimed = try {
            val row = scheduledMessageByIdBlocking(id) ?: return@runOnIoAsync null
            if (dueAt != null && row.timestamp > dueAt) return@runOnIoAsync null
            val stored = if (row.photoCount > 0) {
                val photos = ScheduledPhotos.restore(context, database, row.id)
                sendPhotos(row.conversationId, photos, row.body, row.subId)
            } else sendText(row.conversationId, row.body, row.subId)
                ?: error("Could not store scheduled message $id")
            check(database.delete("scheduled_messages", "id=?", arrayOf(id.toString())) == 1)
            database.setTransactionSuccessful()
            row to stored
        } finally {
            database.endTransaction()
        }
        notifyChanged()
        claimed
    }

    internal suspend fun scheduledThumbnail(row: ScheduledMessage, position: Int) = runOnIoAsync {
        ScheduledPhotos.thumbnail(context, db.readableDatabase, row, position)
    }

    internal suspend fun editScheduledMessage(original: ScheduledMessage, edit: ScheduledEdit,
        armAlarm: (ScheduledMessage) -> Unit): ScheduledEditResult = runOnIoAsync {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val current = scheduledMessageByIdBlocking(original.id) ?: return@runOnIoAsync ScheduledEditResult.GONE
            if (current != original) return@runOnIoAsync ScheduledEditResult.CHANGED
            if (!edit.validFor(original, System.currentTimeMillis())) return@runOnIoAsync ScheduledEditResult.FAILED
            val updated = original.copy(body = edit.body, timestamp = edit.timestamp,
                photoCount = edit.photos.size, editRevision = original.editRevision + 1)
            ScheduledPhotos.applyEdit(context, database, original, edit.photos)
            check(database.update("scheduled_messages", ContentValues().apply {
                put("body", updated.body)
                put("timestamp", updated.timestamp)
                put("edit_revision", updated.editRevision)
            }, "id=?", arrayOf(original.id.toString())) == 1)
            armAlarm(updated)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
        ScheduledEditResult.SAVED
    }

    fun updateScheduledMessage(
        id: Long,
        timestamp: Long,
        armAlarm: (ScheduledMessage) -> Unit = {}
    ) {
        require(timestamp > System.currentTimeMillis()) { "Scheduled time must be in the future" }
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val row = scheduledMessageByIdBlocking(id) ?: error("No scheduled message with id $id")
            val updated = database.update(
                "scheduled_messages",
                ContentValues().apply { put("timestamp", timestamp) },
                "id=?",
                arrayOf(id.toString())
            )
            require(updated > 0) { "No scheduled message with id $id" }
            // Replacing the alarm before committing keeps a failed permission
            // check from changing the visible time or consuming the old alarm.
            armAlarm(row.copy(timestamp = timestamp))
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
    }

    fun peekBackupFormat(context: Context, sourceUri: android.net.Uri): BackupFormat {
        return try {
            context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                val magic = ByteArray(16)
                val read = inp.read(magic)
                when {
                    read >= 4 && BackupCrypto.isPinMagic(magic.copyOf(4)) -> BackupFormat.PIN
                    // A SQLite database names itself in its first 16 bytes, so an
                    // unencrypted backup is recognisable without trying to
                    // decrypt it.
                    read == 16 && String(magic).startsWith("SQLite format 3") ->
                        BackupFormat.RAW
                    else -> BackupFormat.LEGACY
                }
            } ?: BackupFormat.LEGACY
        } catch (_: Exception) {
            BackupFormat.LEGACY
        }
    }

    /**
     * Writes an encrypted copy of the database to the configured location.
     *
     * Every `return false` used to be the same `false`, so a revoked SD-card
     * permission and a rejected PIN both reached the user as one generic
     * failure. Each early exit now carries the reason it took.
     */
    sealed interface ExportResult {
        data class Success(
            val fileName: String,
            val bytes: Long,
            /** Attempts made; >1 means a retry produced this file. */
            val attempts: Int = 1
        ) : ExportResult

        data class Error(
            val message: String,
            val attempts: Int = 1,
            /** Whether another attempt could plausibly have helped. */
            val transient: Boolean = false
        ) : ExportResult
    }

    fun backupDatabase(context: Context, pin: String): ExportResult {
        if (!BackupPolicy.isBackupAllowed(settings.privacyModeEnabled)) {
            return exportFailed("Backups are turned off while privacy mode is on", PIN_FORMAT)
        }
        if (!BackupCrypto.isValidPin(pin)) return exportFailed("PIN must be 4 digits or more", PIN_FORMAT)
        return writeBackup(context, PIN_FORMAT, ".enc") { snapshot, out ->
            snapshot.inputStream().use { inp -> BackupCrypto.encryptWithPin(inp, out, pin) }
        }
    }

    /**
     * Plaintext SQLite copy, readable outside the app (issue #292). The caller
     * must have warned the user first: this file is not encrypted.
     */
    fun backupDatabaseUnencrypted(context: Context): ExportResult {
        if (!BackupPolicy.isBackupAllowed(settings.privacyModeEnabled)) {
            return exportFailed("Backups are turned off while privacy mode is on", BackupFormat.RAW.name)
        }
        return writeBackup(context, BackupFormat.RAW.name, ".db") { snapshot, out ->
            snapshot.inputStream().use { inp -> inp.copyTo(out) }
        }
    }

    /**
     * Writes a verified snapshot to the configured location, retrying the
     * destination write with backoff.
     *
     * The live database is snapshotted once and the retries re-stream that
     * stable file, so a transient failure re-reads neither the moving database
     * nor (for an encrypted export) the cipher. Only a complete, non-empty write
     * is recorded as success; a partial destination file is deleted.
     */
    private fun writeBackup(
        context: Context,
        format: String,
        extension: String,
        writeBody: (java.io.File, java.io.OutputStream) -> Long
    ): ExportResult {
        val dbFile = context.getDatabasePath(DB_NAME)
        if (!dbFile.exists()) return exportFailed("No message database to back up yet", format)
        val snapshot = createSnapshot(dbFile)
            ?: return exportFailed("Could not snapshot the message database", format)
        try {
            if (!isValidSqliteFile(snapshot)) {
                return exportFailed("Backup snapshot is not a valid database", format)
            }
            try {
                BackupPhotos.embed(context, snapshot)
            } catch (e: Exception) {
                return exportFailed("Could not include message photos: ${e.message}", format)
            }
            val name = "messages_backup_${System.currentTimeMillis()}$extension"
            val target = createBackupTarget(context, name) ?: return exportFailed(
                if (settings.backupTreeUri.isNotEmpty()) "Cannot write to the chosen backup folder"
                else "Cannot write to Documents/Messages",
                format
            )
            val outcome = TransferRetry.run {
                // Debug-only: the regression script forces the first N attempts
                // to fail so the backoff path can be observed on a device.
                if (TransferRetry.consumeInjectedFailure()) {
                    throw IOException("injected backup failure on attempt $it")
                }
                context.contentResolver.openOutputStream(target)?.use { out ->
                    writeBody(snapshot, out)
                } ?: throw IOException("cannot open the backup file for writing")
            }
            return when (outcome) {
                is TransferRetry.Result.Success -> {
                    val written = outcome.value
                    if (written <= 0L) {
                        context.contentResolver.delete(target, null, null)
                        exportFailed("Backup file was written empty", format, outcome.attempts)
                    } else {
                        recordTransfer(
                            TransferOperation.EXPORT, format, EXPORT_MODE, true,
                            "Saved $name", attempts = outcome.attempts
                        )
                        ExportResult.Success(name, written, outcome.attempts)
                    }
                }
                is TransferRetry.Result.Failure -> {
                    // A half-written file must not masquerade as a backup.
                    context.contentResolver.delete(target, null, null)
                    exportFailed(
                        outcome.error.message ?: outcome.error.javaClass.simpleName,
                        format, outcome.attempts, outcome.transient
                    )
                }
            }
        } finally {
            snapshot.delete()
        }
    }

    /**
     * A stable copy of the live database to stream from, or null if it cannot be
     * made. Folds the journal into the main file first, matching the pre-prune
     * snapshot, so the copy is one coherent database rather than a file caught
     * mid-write.
     */
    private fun createSnapshot(dbFile: File): File? {
        val dir = File(context.cacheDir, "backup-snapshots")
        return try {
            dir.mkdirs()
            // Unique per run: a manual backup can overlap the periodic worker,
            // and two runs must never delete or stream each other's snapshot.
            val target = File.createTempFile("snapshot-", ".db", dir)
            // Sweep only snapshots old enough to be a previous crash's leftovers.
            val staleBefore = System.currentTimeMillis() - SNAPSHOT_TTL_MS
            dir.listFiles()?.forEach { if (it != target && it.lastModified() < staleBefore) it.delete() }
            val database = db.writableDatabase
            val supportsVacuumInto = database.rawQuery("SELECT sqlite_version()", null).use {
                it.moveToFirst()
                val version = it.getString(0).split('.')
                version[0].toInt() > 3 || version[0] == "3" && version[1].toInt() >= 27
            }
            if (supportsVacuumInto) {
                database.execSQL("VACUUM INTO ?", arrayOf(target.path))
            } else {
                database.disableWriteAheadLogging()
                database.beginTransaction()
                try {
                    dbFile.copyTo(target, overwrite = true)
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
            }
            target
        } catch (_: Exception) {
            null
        }
    }

    /** Opens the destination document in the configured location. */
    private fun createBackupTarget(context: Context, name: String): android.net.Uri? {
        val resolver = context.contentResolver
        val custom = settings.backupTreeUri.takeIf { it.isNotEmpty() }
        // A user-chosen location must never silently fall back to internal
        // storage: fail instead, so they know the backup did not go where
        // they asked (e.g. revoked SD-card access).
        return if (custom != null) {
            val treeUri = android.net.Uri.parse(custom)
            android.provider.DocumentsContract.createDocument(
                resolver,
                android.provider.DocumentsContract.buildDocumentUriUsingTree(
                    treeUri, android.provider.DocumentsContract.getTreeDocumentId(treeUri)
                ),
                "application/octet-stream",
                name
            )
        } else {
            resolver.insert(
                MediaStore.Files.getContentUri("external"),
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/Messages")
                }
            )
        }
    }

    private fun exportFailed(
        reason: String,
        format: String = PIN_FORMAT,
        attempts: Int = 1,
        transient: Boolean = false
    ): ExportResult.Error {
        recordTransfer(
            TransferOperation.EXPORT, format, EXPORT_MODE, false, reason, attempts = attempts
        )
        return ExportResult.Error(reason, attempts, transient)
    }


    sealed interface ImportResult {
        /** [merged] is the number of messages added, non-null only for a merge import. */
        data class Success(
            val merged: Int? = null,
            val attempts: Int = 1
        ) : ImportResult

        data class Error(
            val message: String,
            val attempts: Int = 1,
            /** Whether another attempt could plausibly have helped. */
            val transient: Boolean = false
        ) : ImportResult
    }

    /**
     * Why a message in an incoming backup was not written.
     *
     * The counts are the only record that a merge left rows behind. Without
     * them "merged 4,000" reads as a clean run when 600 were already there.
     */
    object Conflict {
        const val ALREADY_PRESENT = "already present"
        const val PROVIDER_ID_TAKEN = "provider id already used"
        const val PROVIDER_ID_DROPPED = "provider id from another device"
        const val CONVERSATION_MERGED = "conversation matched an existing one"
        const val CONVERSATION_UNRESOLVED = "conversation could not be matched"
        const val RECORD_UNREADABLE = "record could not be read"
        const val PART_TOO_LARGE = "attachment too large"
    }

    /**
     * How a streaming import went.
     *
     * [skipped] and [truncated] are reported rather than swallowed: a 50k backup
     * that silently loses records to a damaged line or an oversized photo is
     * worse than one that says so.
     */
    data class ImportReport(
        val added: Int,
        val seen: Int,
        val skipped: Int,
        val truncated: Boolean = false,
        /** Reason -> count; see [Conflict]. Empty for a run with nothing lost. */
        val conflicts: Map<String, Int> = emptyMap()
    )

    /** Bumps [reason] in a running tally, so each site reports its own loss. */
    private fun MutableMap<String, Int>.count(reason: String, by: Int = 1) {
        if (by <= 0) return
        this[reason] = (this[reason] ?: 0) + by
    }

    /**
     * Writes one run to the transfer log.
     *
     * Recorded here rather than in the ViewModel so every path that reaches the
     * database is logged, including the debug probes the regression scripts
     * drive — a script asserting on a conflict count depends on the same call
     * the UI makes.
     */
    private fun recordTransfer(
        operation: TransferOperation,
        format: String,
        mode: String,
        succeeded: Boolean,
        detail: String,
        added: Int = 0,
        seen: Int = 0,
        skipped: Int = 0,
        attempts: Int = 1,
        recovered: Boolean = false,
        conflicts: Map<String, Int> = emptyMap()
    ) {
        TransferLogStore.append(
            context,
            TransferEntry(
                timestamp = System.currentTimeMillis(),
                operation = operation,
                format = format,
                mode = mode,
                succeeded = succeeded,
                detail = if (attempts > 1) "$detail (after $attempts attempts)" else detail,
                added = added,
                seen = seen,
                skipped = skipped,
                attempts = attempts,
                recovered = recovered,
                conflicts = conflicts.filterValues { it > 0 }
            )
        )
    }

    fun importSmsIeFrom(
        context: Context,
        uri: android.net.Uri,
        mode: ImportMode = ImportMode.MERGE,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): ImportResult {
        val staged = SmsIeReader.stage(context, uri, context.cacheDir)
            ?: run {
                recordTransfer(
                    TransferOperation.IMPORT, SMS_IE_FORMAT, mode.name, false,
                    "Cannot read that backup file"
                )
                return ImportResult.Error("Cannot read that backup file")
            }
        return staged.use {
            val report = importStaged(staged, mode, onProgress)
            when {
                report.seen == 0 -> {
                    recordTransfer(
                        TransferOperation.IMPORT, SMS_IE_FORMAT, mode.name, false,
                        "No messages found in that backup"
                    )
                    ImportResult.Error("No messages found in that backup")
                }
                // Partial success is still success: a backup with one unreadable
                // record should not read as a total failure to the user.
                else -> {
                    // Mirror into the system SMS store, so the phone's own
                    // messaging app shows the imported history too. Without this
                    // an sms-ie import lives only here, and the user finds their
                    // backup missing from the app they actually use day to day.
                    pushLocalMessagesToProvider()
                    recordTransfer(
                        TransferOperation.IMPORT, SMS_IE_FORMAT, mode.name, true,
                        "Imported ${report.added} of ${report.seen} message(s)",
                        added = report.added,
                        seen = report.seen,
                        skipped = report.skipped,
                        conflicts = report.conflicts
                    )
                    ImportResult.Success(report.added)
                }
            }
        }
    }

    /**
     * Streams a staged backup into the database.
     *
     * Three things make this survive a 50k-message backup with images:
     *
     *  - records are read and written one at a time, in batches, so neither the
     *    message list nor the MMS payload is ever fully resident;
     *  - conversations are looked up through a map built once, instead of
     *    re-scanning the whole table per message, which was quadratic;
     *  - a record that fails to insert costs that record, not the batch and not
     *    the import. One bad row used to discard everything with it.
     */
    fun importStaged(
        staged: SmsIeReader.Staged,
        mode: ImportMode = ImportMode.MERGE,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): ImportReport {
        if (SmsIeBackupPolicy.clearsExisting(mode)) clearAllMessages()

        val database = db.writableDatabase
        val byAddress = HashMap<String, Long>()
        database.rawQuery("SELECT id, address FROM conversations", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val address = c.getString(1) ?: continue
                byAddress[address] = id
                // Also key the canonical spelling, so a backup written with a
                // different national/E.164 formatting still finds the thread.
                val canon = canonical(address)
                if (canon != address) byAddress.putIfAbsent(canon, id)
            }
        }

        val batch = ArrayList<SmsIeBackup.Message>(IMPORT_BATCH)
        var added = 0
        var seen = 0
        var skipped = 0
        var truncated = staged.skippedParts.isNotEmpty()
        val conflicts = LinkedHashMap<String, Int>()
        conflicts.count(Conflict.PART_TOO_LARGE, staged.skippedParts.size)
        // Only meaningful when merging. After a Replace the table is empty, so
        // seeding from it would cost a full scan to find nothing.
        val known = if (SmsIeBackupPolicy.clearsExisting(mode)) HashSet()
        else existingMessageKeys()

        fun flush() {
            if (batch.isEmpty()) return
            val rows = batch.sortedBy { it.timestamp }
            batch.clear()
            // Snapshot the shared tally so a retried batch starts from the state
            // before its rolled-back attempt rather than double-counting it.
            val baseAdded = added
            val baseSkipped = skipped
            val baseConflicts = LinkedHashMap(conflicts)
            val baseKnown = HashSet(known)
            val baseByAddress = HashMap(byAddress)
            val outcome = TransferRetry.run {
                added = baseAdded
                skipped = baseSkipped
                conflicts.clear()
                conflicts.putAll(baseConflicts)
                known.clear()
                known.addAll(baseKnown)
                byAddress.clear()
                byAddress.putAll(baseByAddress)
                database.beginTransaction()
                try {
                    for (msg in rows) {
                        val address = canonical(msg.address).ifEmpty { msg.address }
                        var cid = byAddress[address] ?: byAddress[msg.address]
                        if (cid == null) {
                            cid = database.insert("conversations", null, ContentValues().apply {
                                put("address", address)
                                put("name", contactNameFor(address) ?: address)
                            })
                            if (cid <= 0) {
                                skipped++
                                conflicts.count(Conflict.CONVERSATION_UNRESOLVED)
                                continue
                            }
                            byAddress[address] = cid
                        }
                        val transport = if (msg.isMms) MmsSupport.TRANSPORT_MMS else MmsSupport.TRANSPORT_SMS
                        val photos = msg.images.mapNotNull { image ->
                            val bytes = image.read()
                            if (bytes == null && !staged.wasSkipped(image.name)) {
                                truncated = true
                                conflicts.count(Conflict.RECORD_UNREADABLE)
                            }
                            bytes?.inputStream()?.use { BackupPhotos.saveImported(context, image.mime, it) }
                        }
                        val key = messageKey(address, msg.timestamp, msg.isMe, msg.body, transport)
                        val orderedPhotos = if (photos.isEmpty()) "" else PhotoUris.encode(photos)
                        if (key in known || !known.add(key + orderedPhotos)) {
                            skipped++
                            conflicts.count(Conflict.ALREADY_PRESENT)
                            continue
                        }
                        val row = database.insert("messages", null, ContentValues().apply {
                            put("conversation_id", cid)
                            put("body", msg.body)
                            put("timestamp", msg.timestamp)
                            put("is_me", if (msg.isMe) 1 else 0)
                            put("status", msg.status)
                            put("transport", transport)
                            put("media_type", if (photos.isNotEmpty()) "image" else "text")
                            put("media_uri", photos.firstOrNull().orEmpty())
                            if (photos.isNotEmpty()) put("photo_uris", PhotoUris.encode(photos))
                        })
                        if (row <= 0) {
                            skipped++
                            conflicts.count(Conflict.RECORD_UNREADABLE)
                            continue
                        }
                        if (!msg.isMe && !msg.read) {
                            database.execSQL(
                                "UPDATE conversations SET unread_count=unread_count+1 WHERE id=?",
                                arrayOf(cid)
                            )
                        }
                        upsertParticipant(database, address)
                        added++
                    }
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
            }
            if (outcome is TransferRetry.Result.Failure) {
                // A batch that keeps failing must not take the rest of the
                // import with it; the rows already written in it are lost, and
                // that is reported rather than hidden.
                added = baseAdded
                skipped = baseSkipped + rows.size
                conflicts.clear()
                conflicts.putAll(baseConflicts)
                conflicts.count(Conflict.RECORD_UNREADABLE, rows.size)
                Log.w(
                    "SmsIeImport",
                    "batch failed after ${outcome.attempts} attempt(s): ${outcome.error.message}"
                )
            }
        }

        SmsIeReader.forEachRecord(staged) { json ->
            val msg = SmsIeBackup.record(json) { name ->
                if (staged.wasSkipped(name)) null else staged.partBytes(name)
            }
            seen++
            if (msg == null) {
                skipped++
                conflicts.count(Conflict.RECORD_UNREADABLE)
            } else {
                batch.add(msg)
                if (batch.size >= IMPORT_BATCH) flush()
            }
            if (seen % IMPORT_PROGRESS_EVERY == 0) onProgress?.invoke(seen, 0)
        }
        flush()

        refreshConversationSnippets()
        reMigrateParticipants()
        notifyChanged()
        onProgress?.invoke(seen, seen)
        return ImportReport(added, seen, skipped, truncated, conflicts)
    }

    /**
     * Identity of a message for duplicate detection: the same conversation, the
     * same instant, the same direction, transport and text. Deliberately not the
     * provider id — that belongs to whichever device issued it.
     */
    private fun messageKey(
        address: String,
        timestamp: Long,
        isMe: Boolean,
        body: String,
        transport: String
    ): String = "$address|$timestamp|${if (isMe) 1 else 0}|$transport|$body"

    /** Keys for every message already stored, so a merge can skip repeats. */
    private fun existingMessageKeys(): HashSet<String> {
        val keys = HashSet<String>()
        val addressByConvo = HashMap<Long, String>()
        db.readableDatabase.rawQuery("SELECT id, address FROM conversations", null).use { c ->
            while (c.moveToNext()) addressByConvo[c.getLong(0)] = c.getString(1) ?: ""
        }
        db.readableDatabase.rawQuery(
            "SELECT conversation_id, timestamp, is_me, body, transport, photo_uris FROM messages", null
        ).use { c ->
            while (c.moveToNext()) {
                val address = addressByConvo[c.getLong(0)] ?: continue
                keys += messageKey(address, c.getLong(1), c.getInt(2) == 1, c.getString(3) ?: "", c.getString(4) ?: "") +
                    c.getString(5).orEmpty()
            }
        }
        return keys
    }

    /** Drops every stored message and conversation, leaving settings intact. */
    fun clearAllMessages() {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            database.execSQL("DELETE FROM messages")
            database.execSQL("DELETE FROM conversations")
            database.execSQL("DELETE FROM participants")
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
    }

    @Synchronized
    fun importDatabase(
        context: Context,
        sourceUri: android.net.Uri,
        pin: String?,
        mode: ImportMode = ImportMode.REPLACE,
        onProgress: (Int) -> Unit = {}
    ): ImportResult {
        val dbFile = context.getDatabasePath(DB_NAME)
        val backupFile = File(dbFile.parent, PRE_IMPORT_BACKUP_NAME)
        val tempFile = File(dbFile.parent, IMPORT_TEMP_NAME)
        try {
            val isPin = peekBackupFormat(context, sourceUri) == BackupFormat.PIN
            if (isPin && pin == null) {
                return ImportResult.Error("Backup is PIN-protected. Enter the PIN to import.")
            }
            // Stage the file first, and never touch the live DB until it is
            // verified. A plain SQLite backup is copied as-is: attempting to
            // decrypt it and then re-opening the source to recover was how a
            // perfectly good backup came back as "corrupted", because the second
            // read produced nothing and the check then saw an empty file.
            val format = peekBackupFormat(context, sourceUri)
            if (format == BackupFormat.PIN && pin == null) {
                return ImportResult.Error("Backup is PIN-protected. Enter the PIN to import.")
            }

            // A transient read failure is retried with backoff; a rejected PIN
            // is not, because no number of retries can change it.
            val staging = stageBackup(context, sourceUri, format, pin, tempFile)
            val staged: Boolean
            val attempts: Int
            when (staging) {
                is TransferRetry.Result.Success -> {
                    staged = staging.value
                    attempts = staging.attempts
                }
                is TransferRetry.Result.Failure -> {
                    tempFile.delete()
                    val reason = "Cannot open backup file"
                    recordTransfer(
                        TransferOperation.IMPORT, format.name, mode.name, false, reason,
                        attempts = staging.attempts
                    )
                    return ImportResult.Error(reason, staging.attempts, staging.transient)
                }
            }

            if (!staged) {
                tempFile.delete()
                val reason =
                    if (format == BackupFormat.PIN) "Wrong PIN or corrupted file"
                    else "Cannot decrypt this backup on this device"
                recordTransfer(
                    TransferOperation.IMPORT, format.name, mode.name, false, reason,
                    attempts = attempts
                )
                return ImportResult.Error(reason, attempts)
            }
            Log.i(
                TAG_IMPORT,
                "staged ${tempFile.length()} bytes from ${sourceUri.lastPathSegment} ($format)"
            )

            // Validate the temp file is a real SQLite database
            if (!isValidSqliteFile(tempFile)) {
                Log.e(
                    TAG_IMPORT,
                    "temp file is not a SQLite database: ${tempFile.length()} bytes " +
                        "header=${runCatching {
                            RandomAccessFile(tempFile, "r").use { raf ->
                                ByteArray(16).also { raf.readFully(it) }
                            }.joinToString("") { b -> "%02x".format(b) }
                        }.getOrNull()}"
                )
                tempFile.delete()
                recordTransfer(
                    TransferOperation.IMPORT, format.name, mode.name, false,
                    "Invalid or corrupted backup file", attempts = attempts
                )
                return ImportResult.Error("Invalid or corrupted backup file", attempts)
            }

            val verifiedRichUris = BackupPhotos.unpack(context, tempFile)

            if (mode == ImportMode.MERGE) {
                when (val merge = TransferRetry.run { mergeDatabase(tempFile, verifiedRichUris, onProgress) }) {
                    is TransferRetry.Result.Failure -> {
                        tempFile.delete()
                        val reason =
                            "Merge failed: ${merge.error.message ?: merge.error.javaClass.simpleName}"
                        recordTransfer(
                            TransferOperation.IMPORT, format.name, mode.name, false, reason,
                            attempts = merge.attempts
                        )
                        return ImportResult.Error(reason, merge.attempts, merge.transient)
                    }
                    is TransferRetry.Result.Success -> {
                        val merged = merge.value
                        tempFile.delete()
                        pushLocalMessagesToProvider()
                        reMigrateParticipants()
                        notifyChanged()
                        recordTransfer(
                            TransferOperation.IMPORT, format.name, mode.name, true,
                            "Merged ${merged.added} message(s)", added = merged.added,
                            attempts = attempts, conflicts = merged.conflicts
                        )
                        return ImportResult.Success(merged.added, attempts)
                    }
                }
            }

            // Backup current DB in case swap fails
            onProgress(countMessages(tempFile))
            dbFile.copyTo(backupFile, overwrite = true)

            // Close the shared DB, swap files, and reopen
            db.close()
            try {
                tempFile.renameTo(dbFile)
                if (!dbFile.exists()) {
                    // Restore from backup
                    backupFile.renameTo(dbFile)
                    db = Db(context)
                    invalidateBlockedNumbers()
                    recordTransfer(
                        TransferOperation.IMPORT, format.name, mode.name, false,
                        "Failed to replace database file", attempts = attempts
                    )
                    return ImportResult.Error("Failed to replace database file", attempts)
                }
                db = Db(context)
                invalidateBlockedNumbers()
                // A restored backup should be fully visible: lift any
                // conversations that were in the trash when the backup was made.
                db.writableDatabase.execSQL("UPDATE conversations SET deleted_at=0 WHERE deleted_at>0")
                db.writableDatabase.execSQL("UPDATE messages SET deleted_at=0")
                // Mirror the restored history into the system SMS store.
                pushLocalMessagesToProvider()
                reMigrateParticipants()
                // Clean up
                tempFile.delete()
                backupFile.delete()
                recordTransfer(
                    TransferOperation.IMPORT, format.name, mode.name, true,
                    "Restored backup", attempts = attempts
                )
                return ImportResult.Success(null, attempts)
            } catch (e: Exception) {
                // Restore backup on failure
                if (!dbFile.exists()) backupFile.renameTo(dbFile)
                db = Db(context)
                invalidateBlockedNumbers()
                tempFile.delete()
                val reason = "Database swap failed: ${e.message ?: e.javaClass.simpleName}"
                recordTransfer(
                    TransferOperation.IMPORT, format.name, mode.name, false, reason,
                    attempts = attempts
                )
                return ImportResult.Error(reason, attempts, TransferRetry.isTransient(e))
            }
        } catch (e: Exception) {
            tempFile.delete()
            val reason = "Import failed: ${e.message ?: e.javaClass.simpleName}"
            recordTransfer(TransferOperation.IMPORT, BackupFormat.RAW.name, mode.name, false, reason)
            return ImportResult.Error(reason, transient = TransferRetry.isTransient(e))
        }
    }

    /**
     * Reads the source into [tempFile], retrying a transient read failure.
     *
     * Returns false rather than throwing when the stream opened but the
     * container did not decode — a wrong PIN or a corrupt file — because that is
     * permanent and a retry would only re-reject it.
     */
    private fun stageBackup(
        context: Context,
        sourceUri: android.net.Uri,
        format: BackupFormat,
        pin: String?,
        tempFile: File
    ): TransferRetry.Result<Boolean> = TransferRetry.run {
        var decrypted = false
        val opened = context.contentResolver.openInputStream(sourceUri)?.use { inp ->
            FileOutputStream(tempFile).use { out ->
                when (format) {
                    BackupFormat.PIN -> decrypted = BackupCrypto.decryptWithPin(inp, out, pin!!)
                    BackupFormat.RAW -> {
                        inp.copyTo(out)
                        decrypted = true
                    }
                    // Legacy keystore-bound. A wrong or absent key fails the
                    // GCM tag, which is the correct outcome rather than
                    // silently importing an empty database.
                    BackupFormat.LEGACY -> decrypted = BackupCrypto.decrypt(inp, out)
                }
            }
            true
        }
        if (opened == null) throw IOException("cannot open backup file")
        decrypted
    }

    /**
     * Repairs the database if a REPLACE import died mid-swap.
     *
     * Called once at startup before anything opens the database. The importer
     * keeps the pre-import copy and the verified temp file beside the live
     * database until the swap is complete; if the live file is gone, one of
     * those is the whole history and is promoted back. If the live file is
     * healthy, the leftovers are just scratch and are removed.
     */
    fun recoverInterruptedImport() {
        val dbFile = context.getDatabasePath(DB_NAME)
        val preImport = File(dbFile.parent, PRE_IMPORT_BACKUP_NAME)
        val temp = File(dbFile.parent, IMPORT_TEMP_NAME)
        val liveExists = dbFile.isFile && dbFile.length() > 0L
        val action = ImportRecovery.decide(
            liveDatabaseExists = liveExists,
            preImportExists = preImport.isFile,
            tempIsValid = temp.isFile && isValidSqliteFile(temp)
        )
        when (action) {
            ImportRecovery.Action.RESTORE_PRE_IMPORT -> {
                val restored = runCatching { preImport.copyTo(dbFile, overwrite = true) }.isSuccess &&
                    dbFile.isFile && dbFile.length() > 0L
                if (restored) {
                    Log.w(TAG_IMPORT, "recovered an interrupted restore from $PRE_IMPORT_BACKUP_NAME")
                    recordTransfer(
                        TransferOperation.IMPORT, BackupFormat.RAW.name, "replace", true,
                        "Recovered an interrupted restore", recovered = true
                    )
                }
            }
            ImportRecovery.Action.PROMOTE_TEMP -> {
                val promoted = runCatching { temp.copyTo(dbFile, overwrite = true) }.isSuccess &&
                    dbFile.isFile && dbFile.length() > 0L
                if (promoted) {
                    Log.w(TAG_IMPORT, "completed an interrupted restore from $IMPORT_TEMP_NAME")
                    recordTransfer(
                        TransferOperation.IMPORT, BackupFormat.RAW.name, "replace", true,
                        "Completed an interrupted restore", recovered = true
                    )
                }
            }
            ImportRecovery.Action.NONE -> Unit
        }
        // Keep the pre-import copy if the live database is still broken, so the
        // next launch can try again rather than deleting the only history.
        val healthy = dbFile.isFile && dbFile.length() > 0L
        if (healthy) {
            temp.delete()
            preImport.delete()
        } else if (temp.isFile && !isValidSqliteFile(temp)) {
            temp.delete()
        }
    }


    /** Total message rows in a decrypted backup—shown as the target count for a replace import. */
    private fun countMessages(file: File): Int = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM messages", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        }
    } catch (_: Exception) {
        0
    }

    /** Merges the backup DB's conversations and messages into the live DB, keeping
     *  existing rows and adding only backup rows not already present. Returns the
     *  number of messages written. */
    private fun mergeDatabase(backupFile: File, verifiedRichUris: Set<String>, onProgress: (Int) -> Unit): MergeReport {
        val target = db.writableDatabase
        var added = 0
        val conflicts = LinkedHashMap<String, Int>()
        SQLiteDatabase.openDatabase(backupFile.path, null, SQLiteDatabase.OPEN_READONLY).use { backup ->
            // Ids this device's provider actually holds. A backup carries ids from
            // wherever it was made, and those mean nothing here.
            fun providerIds(uri: Uri): Set<Long> {
                val ids = HashSet<Long>()
                runCatching {
                    context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { c ->
                        while (c.moveToNext()) ids.add(c.getLong(0))
                    }
                }
                return ids
            }
            val liveSmsIds by lazy { providerIds(android.provider.Telephony.Sms.CONTENT_URI) }
            val liveMmsIds by lazy { providerIds(android.provider.Telephony.Mms.CONTENT_URI) }
            fun membership(database: SQLiteDatabase): Map<Long, Set<String>> {
                val rows = mutableMapOf<Long, MutableSet<String>>()
                if (backupHasTable(database, "conversation_recipients")) {
                    database.rawQuery("SELECT conversation_id,address FROM conversation_recipients ORDER BY rowid", null).use { c ->
                        while (c.moveToNext()) rows.getOrPut(c.getLong(0)) { linkedSetOf() }.add(canonical(c.getString(1)))
                    }
                }
                return rows
            }
            val sourceMembers = membership(backup)
            val convoMap = HashMap<Long, Long>()
            // Newest message per live conversation, refreshed only when merged rows are newer
            val newest = HashMap<Long, Triple<Long, String, Int>>()
            val unreadBump = HashMap<Long, Int>()
            target.beginTransaction()
            try {
                val targetMembers = membership(target)
                val privateChats = mutableMapOf<String, Long>()
                val groups = mutableMapOf<Set<String>, MutableList<Long>>()
                target.rawQuery("SELECT id,address FROM conversations ORDER BY id", null).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val members = targetMembers[id].orEmpty()
                        if (members.size > 1) groups.getOrPut(members) { mutableListOf() }.add(id)
                        else privateChats.putIfAbsent(canonical(c.getString(1)), id)
                    }
                }
                backup.rawQuery("SELECT * FROM conversations ORDER BY id", null).use { c ->
                    val idCol = c.getColumnIndexOrThrow("id")
                    val addrCol = c.getColumnIndexOrThrow("address")
                    val titleCol = c.getColumnIndex("group_title")
                    val customCol = c.getColumnIndex("group_title_custom")
                    val mmsCol = c.getColumnIndex("group_mms")
                    while (c.moveToNext()) {
                        val oldId = c.getLong(idCol)
                        val address = c.getString(addrCol)
                        val members = sourceMembers[oldId].orEmpty()
                        val isGroup = members.size > 1
                        val match = if (isGroup) groups[members]?.removeFirstOrNull()
                            else privateChats[canonical(address)] ?: privateChats.entries.firstOrNull { samePerson(it.key, address) }?.value
                        if (match != null) {
                            conflicts.count(Conflict.CONVERSATION_MERGED)
                            convoMap[oldId] = match
                            continue
                        }
                        val values = ContentValues().apply {
                            put("address", address)
                            for (name in listOf("name", "snippet", "draft")) put(name, c.getString(c.getColumnIndexOrThrow(name)))
                            for (name in listOf("timestamp", "unread_count", "last_is_me", "archived", "pinned", "draft_date"))
                                put(name, c.getLong(c.getColumnIndexOrThrow(name)))
                            if (getAsInteger("archived") == 1) {
                                val archivedAt = c.getColumnIndex("archived_at")
                                put("archived_at", if (archivedAt >= 0) c.getLong(archivedAt) else System.currentTimeMillis())
                            }
                            put("deleted_at", 0)
                            if (isGroup && titleCol >= 0) put("group_title", c.getString(titleCol))
                            if (isGroup && customCol >= 0) put("group_title_custom", c.getInt(customCol))
                            if (isGroup && mmsCol >= 0) put("group_mms", c.getInt(mmsCol))
                        }
                        val id = target.insert("conversations", null, values)
                        if (id <= 0) continue
                        for (member in members.ifEmpty { setOf(canonical(address)) }) {
                            target.execSQL("INSERT OR IGNORE INTO conversation_recipients VALUES(?,?)", arrayOf(id, member))
                            if (isGroup) upsertParticipant(target, member)
                        }
                        if (!isGroup) privateChats[canonical(address)] = id
                        convoMap[oldId] = id
                    }
                }

                val backupColumns = mutableSetOf<String>()
                backup.rawQuery("PRAGMA table_info(messages)", null).use { columns ->
                    while (columns.moveToNext()) backupColumns.add(columns.getString(1))
                }
                val messageQuery = LegacyBackupSchema.messagesQuery(backupColumns)
                backup.rawQuery(messageQuery, null).use { m ->
                    while (m.moveToNext()) {
                        val tId = convoMap[m.getLong(0)] ?: run {
                            conflicts.count(Conflict.CONVERSATION_UNRESOLVED)
                            continue
                        }
                        val body = m.getString(1)
                        val ts = m.getLong(2)
                        val isMe = m.getInt(3)
                        val transport = m.getString(LegacyBackupSchema.TRANSPORT_INDEX)
                        val richParts = RichPart.decode(m.getString(LegacyBackupSchema.RICH_PARTS_INDEX))
                        val restoredRich = RichPart.encode(richParts.filter { it.uri in verifiedRichUris })
                        val dup = target.rawQuery(
                            """SELECT 1 FROM messages WHERE conversation_id=? AND timestamp=?
                               AND is_me=? AND body=? AND transport=? AND media_type=? AND media_uri=?
                               AND (?='' OR COALESCE(rich_parts,'')=?)
                               AND COALESCE(photo_uris,'')=? AND (?='sms' OR sys_id=?) LIMIT 1""",
                            arrayOf(tId.toString(), ts.toString(), isMe.toString(), body, transport,
                                m.getString(5), m.getString(6), restoredRich, restoredRich, m.getString(LegacyBackupSchema.PHOTO_URIS_INDEX).orEmpty(),
                                transport, m.getLong(8).toString())
                        ).use { q -> q.moveToFirst() }
                        if (dup) {
                            conflicts.count(Conflict.ALREADY_PRESENT)
                            continue
                        }
                        // A provider id only means something on the device that
                        // issued it. Carrying it from a backup made on another
                        // phone leaves rows whose ids match nothing here, and the
                        // next reconcile then deletes the import as though the
                        // messages had been removed. Kept only when this device's
                        // provider really has the row.
                        val carried = m.getLong(8)
                        val liveProviderIds = if (transport == MmsSupport.TRANSPORT_MMS) liveMmsIds else liveSmsIds
                        val sysId = if (carried in liveProviderIds) carried else 0L
                        if (carried > 0 && sysId == 0L) conflicts.count(Conflict.PROVIDER_ID_DROPPED)
                        if (sysId > 0) {
                            val dupSys = target.rawQuery(
                                "SELECT 1 FROM messages WHERE transport=? AND sys_id=?",
                                arrayOf(transport, sysId.toString())
                            ).use { q -> q.moveToFirst() }
                            if (dupSys) {
                                conflicts.count(Conflict.PROVIDER_ID_TAKEN)
                                continue
                            }
                        }
                        val insertId = target.insert(
                            "messages", null,
                            ContentValues().apply {
                                put("conversation_id", tId)
                                put("body", body)
                                put("timestamp", ts)
                                put("is_me", isMe)
                                put("status", m.getString(4))
                                put("sms_error", m.getInt(LegacyBackupSchema.SMS_ERROR_INDEX))
                                put("mms_http_status", m.getInt(LegacyBackupSchema.MMS_HTTP_STATUS_INDEX))
                                put("media_type", m.getString(5))
                                put("media_uri", m.getString(6))
                                put("photo_uris", m.getString(LegacyBackupSchema.PHOTO_URIS_INDEX))
                                if (sysId > 0) {
                                    put("photo_part_ids", m.getString(LegacyBackupSchema.PHOTO_PART_IDS_INDEX))
                                    put("audio_part_ids", m.getString(LegacyBackupSchema.AUDIO_PART_IDS_INDEX))
                                    put("rich_parts", m.getString(LegacyBackupSchema.RICH_PARTS_INDEX))
                                } else if (restoredRich.isNotEmpty()) {
                                    put("rich_parts", restoredRich)
                                }
                                put("mms_recipients", m.getString(LegacyBackupSchema.MMS_RECIPIENTS_INDEX))
                                put("reactions", m.getString(7))
                                put("sys_id", sysId)
                                put("transport", transport)
                                put("locked", m.getInt(9))
                                put("sub_id", m.getInt(10))
                            }
                        )
                        if (insertId <= 0) continue
                        added++
                        onProgress(added)
                        // A refused insert (constraint, disk) is a lost message
                        // and used to look exactly like a successful merge.
                        if (insertId <= 0) {
                            conflicts.count(Conflict.RECORD_UNREADABLE)
                        }
                        if (isMe == 0) {
                            unreadBump[tId] = (unreadBump[tId] ?: 0) + 1
                        }
                        val snippet = when (m.getString(5)) {
                            "text" -> body
                            "image" -> "Photo"
                            "video" -> "Video"
                            "audio" -> "Voice message"
                            else -> "Attachment"
                        }
                        val cur = newest[tId]
                        if (cur == null || ts > cur.first) newest[tId] = Triple(ts, snippet, isMe)
                    }
                }

                for ((tId, n) in newest) {
                    target.execSQL(
                        "UPDATE conversations SET snippet=?,timestamp=?,last_is_me=? WHERE id=? AND timestamp<?",
                        arrayOf<Any?>(n.second, n.first, n.third, tId, n.first)
                    )
                }

                for ((tId, n) in unreadBump) {
                    target.execSQL(
                        "UPDATE conversations SET unread_count=unread_count+? WHERE id=?",
                        arrayOf<Any?>(n, tId)
                    )
                }

                backup.rawQuery("SELECT number,timestamp FROM blocked_numbers", null).use { c ->
                    while (c.moveToNext()) {
                        target.execSQL(
                            "INSERT OR IGNORE INTO blocked_numbers(number,timestamp) VALUES(?,?)",
                            arrayOf(c.getString(0), c.getLong(1))
                        )
                    }
                }

                // conversation_notifications arrived after v8, so a backup from an
                // older build simply does not have the table. Per-conversation
                // notification settings are then left at their default, which is
                // what a fresh conversation gets anyway.
                if (backupHasTable(backup, "conversation_notifications")) {
                    backup.rawQuery(
                        "SELECT conversation_id,notifications_enabled FROM conversation_notifications", null
                    ).use { c ->
                        while (c.moveToNext()) {
                            val tId = convoMap[c.getLong(0)] ?: continue
                            target.execSQL(
                                "INSERT OR IGNORE INTO conversation_notifications(conversation_id,notifications_enabled) VALUES(?,?)",
                                arrayOf<Any?>(tId, c.getInt(1))
                            )
                        }
                    }
                } else {
                    Log.i(TAG_IMPORT, "backup predates conversation_notifications; using defaults")
                }

                target.setTransactionSuccessful()
            } finally {
                target.endTransaction()
            }
        }
        invalidateBlockedNumbers()
        return MergeReport(added, conflicts)
    }

    /** What a merge wrote and what it had to leave alone. */
    data class MergeReport(val added: Int, val conflicts: Map<String, Int> = emptyMap())

    /** True when the incoming backup has the named table; older ones do not. */
    private fun backupHasTable(backup: SQLiteDatabase, name: String): Boolean =
        runCatching {
            backup.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",
                arrayOf(name)
            ).use { it.moveToFirst() }
        }.getOrDefault(false)

    private fun isValidSqliteFile(file: File): Boolean {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(16)
                raf.readFully(header)
                String(header).startsWith("SQLite format 3")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun updateRecipientSends(id: Long, sim: Int?, smsError: Int?,
        change: (List<RecipientSend>, String) -> List<RecipientSend>): Boolean {
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val (old, previousStatus) = database.rawQuery(
                "SELECT recipient_sends,status FROM messages WHERE id=? AND is_me=1 AND deleted_at=0 AND transport='sms'",
                arrayOf(id.toString())).use {
                if (!it.moveToFirst()) return false
                RecipientSend.decode(it.getString(0)) to it.getString(1)
            }
            val next = change(old, previousStatus)
            if (next == old) return false
            val status = RecipientSend.aggregate(next)
            database.update("messages", ContentValues().apply {
                put("recipient_sends", RecipientSend.encode(next))
                put("status", status)
                if (previousStatus != "delivered" && status == "delivered") put("delivered_at", System.currentTimeMillis())
                if (sim != null) put("sub_id", sim)
                if (smsError != null && next.singleOrNull()?.direct == true) put("sms_error", smsError)
            }, "id=?", arrayOf(id.toString()))
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
        return true
    }

    suspend fun claimSmsRecipients(id: Long, addresses: List<String>, retry: Boolean, sim: Int,
        direct: Boolean, parts: Int, reportsRequested: Boolean): List<RecipientSend> = runOnIoAsync {
        val claimed = mutableListOf<RecipientSend>()
        fun claim(address: String, attempt: Int) = RecipientSend(address, attempt, parts,
            direct = direct, reportsRequested = reportsRequested).also(claimed::add)
        val changed = updateRecipientSends(id, sim, 0) { old, previousStatus ->
            when {
                old.isEmpty() && previousStatus == (if (retry) "failed" else "sending") ->
                    addresses.distinct().map { claim(it, 1) }
                retry -> old.map {
                    if (it.direct == direct && it.failed && it.address in addresses) claim(it.address, it.attempt + 1) else it
                }
                else -> old
            }
        }
        if (changed) claimed else emptyList()
    }

    data class SmsResultEffects(val mirror: Boolean = false, val notifyFailed: Boolean = false)

    suspend fun recordSmsResult(id: Long, address: String, attempt: Int, part: Int, count: Int,
        sentError: Int? = null, reason: String = "", report: DeliveryReport? = null): SmsResultEffects = runOnIoAsync {
        var effects = SmsResultEffects()
        updateRecipientSends(id, null, sentError) { rows, _ ->
            rows.map { old ->
                if (old.address != address) old else {
                    val next = if (report != null) old.receipt(attempt, part, count, report)
                        else old.result(attempt, part, count, false, sentError == null, reason)
                    effects = SmsResultEffects(
                        mirror = old.sent.size < old.parts && next.sent.size == next.parts && !next.failed,
                        notifyFailed = old.direct && !old.failed && next.failed
                    )
                    next
                }
            }
        }
        effects
    }

    suspend fun recordLegacySmsResult(id: Long, sentError: Int?, report: DeliveryReport?): SmsResultEffects = runOnIoAsync {
        if (report != null && report != DeliveryReport.Delivered) return@runOnIoAsync SmsResultEffects()
        val database = db.writableDatabase
        database.beginTransaction()
        val previous: String
        val status = when {
            report == DeliveryReport.Delivered -> "delivered"
            sentError != null -> "failed"
            else -> "sent"
        }
        try {
            previous = database.rawQuery(
                """SELECT status FROM messages WHERE id=? AND is_me=1 AND deleted_at=0 AND transport='sms'
                   AND media_type='text' AND recipient_sends=''""", arrayOf(id.toString())
            ).use { if (it.moveToFirst()) it.getString(0) else return@runOnIoAsync SmsResultEffects() }
            if (previous != "sending" && !(previous == "sent" && status == "delivered"))
                return@runOnIoAsync SmsResultEffects()
            database.update("messages", ContentValues().apply {
                put("status", status)
                put("sms_error", sentError ?: 0)
                if (status == "delivered") put("delivered_at", System.currentTimeMillis())
            }, "id=?", arrayOf(id.toString()))
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        notifyChanged()
        SmsResultEffects(mirror = previous == "sending" && status != "failed", notifyFailed = status == "failed")
    }

    suspend fun splitOversizePhotos(msg: Message): List<Message> = runOnIoAsync {
        val photos = msg.photoUris
        if (photos.size < 2) return@runOnIoAsync emptyList()
        val recipients = mmsRecipientsForSendBlocking(msg)
        if (recipients.isNullOrEmpty()) {
            val error = if (recipients == null) MmsSupport.UNKNOWN_RECIPIENTS else MmsSupport.NO_ELIGIBLE_RECIPIENTS
            val changed = db.writableDatabase.update("messages", ContentValues().apply { put("sms_error", error) },
                "id=? AND status='failed' AND is_me=1 AND deleted_at=0 AND sms_error=?",
                arrayOf(msg.id.toString(), MmsSupport.PHOTOS_TOO_LARGE.toString()))
            if (changed > 0) notifyChanged()
            return@runOnIoAsync emptyList()
        }
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val claimed = database.update("messages", ContentValues().apply {
                put("status", "sending")
                put("sms_error", 0)
                put("mms_http_status", 0)
                put("media_uri", photos.first())
                put("photo_uris", PhotoUris.encode(photos.take(1)))
                putNull("photo_part_ids")
            }, "id=? AND status='failed' AND is_me=1 AND deleted_at=0 AND sms_error=?",
                arrayOf(msg.id.toString(), MmsSupport.PHOTOS_TOO_LARGE.toString()))
            if (claimed == 0) return@runOnIoAsync emptyList()
            val first = msg.copy(status = "sending", smsError = 0, imagePartIds = emptyList(),
                storedPhotoUris = photos.take(1), mediaUri = photos.first())
            val rows = listOf(first) + photos.drop(1).map { uri ->
                sendPhotos(msg.conversationId, listOf(uri), "", msg.subId).also { child ->
                    database.execSQL("UPDATE messages SET mms_recipients=? WHERE id=?",
                        arrayOf(PhotoUris.encode(recipients), child.id))
                }
            }
            database.setTransactionSuccessful()
            rows
        } finally {
            database.endTransaction()
        }
    }

    suspend fun claimFailedSend(id: Long, simId: Int): Boolean = runOnIoAsync {
        val changed = db.writableDatabase.update("messages", ContentValues().apply {
            put("status", "sending")
            put("sms_error", 0)
            put("mms_http_status", 0)
            put("sub_id", simId)
        }, "id=? AND is_me=1 AND status='failed' AND deleted_at=0", arrayOf(id.toString())) == 1
        if (changed) notifyChanged()
        changed
    }

    suspend fun messageByIdSuspend(messageId: Long): Message? = runOnIoAsync {
        var found: Message? = null
        db.readableDatabase.rawQuery(
            """SELECT conversation_id,body,timestamp,is_me,status,media_type,media_uri,reactions,sub_id,recipient_sends,sms_error,photo_part_ids,transport,photo_uris,audio_part_ids,mms_http_status,rich_parts
               FROM messages WHERE id=?""",
            arrayOf(messageId.toString())
        ).use { c ->
            if (c.moveToFirst()) found = Message(
                id = messageId,
                conversationId = c.getLong(0),
                body = c.getString(1),
                timestamp = c.getLong(2),
                isMe = c.getInt(3) == 1,
                status = c.getString(4),
                mediaType = c.getString(5),
                mediaUri = c.getString(6),
                reactions = parseReactions(c.getString(7)),
                subId = c.getInt(8),
                recipientSends = RecipientSend.decode(c.getString(9)),
                smsError = c.getInt(10),
                imagePartIds = decodePhotoPartIds(c.getString(11)),
                transport = c.getString(12),
                storedPhotoUris = PhotoUris.decode(c.getString(13)),
                mmsHttpStatus = c.getInt(c.getColumnIndexOrThrow("mms_http_status")),
                richParts = RichPart.decode(c.getString(c.getColumnIndexOrThrow("rich_parts"))),
                audioPartIds = decodePhotoPartIds(c.getString(14))
            )
        }
        found
    }

    suspend fun trashNotifiedMessage(conversationId: Long, messageId: Long): Boolean = runOnIoAsync {
        val affected = db.writableDatabase.update("messages", ContentValues().apply {
            put("deleted_at", System.currentTimeMillis())
        }, "id=? AND conversation_id=? AND is_me=0 AND deleted_at=0",
            arrayOf(messageId.toString(), conversationId.toString()))
        if (affected == 1) {
            refreshConversationSnippetFor(conversationId)
            notifyChanged()
        }
        affected == 1
    }

    fun classifyIncoming(address: String, body: String): InboundKind =
        InboundIngest.classify(isAddressBlocked(address), body, settings.blockedKeywords) {
            settings.screenUnknownSenders && SenderContacts.isAbsent(context, address)
        }

    private val contactCache = ContactNameCache()

    fun contactNameFor(address: String): String? =
        contactCache.getOrResolve(address) { lookupContactName(it) }

    /** Drops every cached contact name, so the next read re-queries Contacts. */
    fun invalidateContactNames() {
        contactCache.invalidate()
    }

    private fun lookupContactName(address: String): String? {
        if (address.isBlank()) return null
        queryPhoneLookup(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, address, null)
            ?.let { return it }
        return try {
            val dirs = context.contentResolver.query(
                android.provider.ContactsContract.Directory.ENTERPRISE_CONTENT_URI,
                arrayOf(android.provider.ContactsContract.Directory._ID),
                null, null, null
            )?.use { c ->
                val ids = mutableListOf<Long>()
                while (c.moveToNext()) ids.add(c.getLong(0))
                ids
            } ?: emptyList()
            dirs.filter { it != android.provider.ContactsContract.Directory.DEFAULT }
                .firstNotNullOfOrNull { dir ->
                    queryPhoneLookup(
                        android.provider.ContactsContract.PhoneLookup.ENTERPRISE_CONTENT_FILTER_URI,
                        address, dir
                    )
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryPhoneLookup(base: android.net.Uri, address: String, directoryId: Long?): String? {
        return try {
            var uri = android.net.Uri.withAppendedPath(base, android.net.Uri.encode(address))
            if (directoryId != null) {
                uri = uri.buildUpon().appendQueryParameter("directory", directoryId.toString()).build()
            }
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    /** Re-resolves display names from ContactsContract for all conversations. */
    fun refreshContactNames() {
        Thread {
            try {
                val ids = mutableListOf<Long>()
                val addresses = mutableListOf<String>()
                db.readableDatabase.rawQuery(
                    "SELECT id,address FROM conversations", null
                ).use { c ->
                    while (c.moveToNext()) {
                        ids.add(c.getLong(0))
                        addresses.add(c.getString(1))
                    }
                }
                // Resolve every contact (cached) up front, then issue a single
                // CASE-based UPDATE instead of N+1 SELECT/UPDATE round trips.
                val resolved = addresses.map { contactNameFor(it) ?: it }
                if (resolved.zip(addresses).all { (a, b) -> a == b }) {
                    // Names already match — skip the write entirely.
                    return@Thread
                }
                val cases = ids.zip(resolved)
                    .joinToString(" ") { (id, name) ->
                        "WHEN $id THEN ${android.database.DatabaseUtils.sqlEscapeString(name)}"
                    }
                val idsList = ids.joinToString(",")
                db.writableDatabase.execSQL(
                    "UPDATE conversations SET name = CASE id $cases END WHERE id IN ($idsList)"
                )
                notifyChanged()
            } catch (_: Exception) {
            }
        }.start()
    }

@Volatile private var syncRunning = false

    /** True until a sync that actually had SMS access completes. */
    val needsInitialImport: Boolean get() = !settings.firstImportDone

    /**
     * Records that [sysId] belongs to the row just inserted, which has no
     * handle until the insert's row id is read back.
     */
    private fun linkProviderId(db: Db, sysId: Long, transport: String) {
        db.readableDatabase.rawQuery(
            "SELECT id FROM messages WHERE transport=? AND sys_id=?",
            arrayOf(transport, sysId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                db.writableDatabase.execSQL(
                    """INSERT OR IGNORE INTO message_provider_ids(message_id, transport, sys_id)
                       VALUES(?,?,?)""",
                    arrayOf(c.getLong(0).toString(), transport, sysId.toString())
                )
            }
        }
    }

    /** Imports system SMS into the local DB, grouped by address, deduped by sys_id. */
    /**
     * Deletes local message rows whose provider row no longer exists.
     *
     * The local database is the app's own store, not a view of the provider, so
     * a delete performed by another app -- SMS Import / Export's "Wipe messages"
     * being the one users hit -- left every message still on screen even though
     * the phone had none of them.
     *
     * Only rows that came *from* the provider are considered: `sys_id = 0` marks
     * a row that only ever existed locally (an import, or a message this app
     * wrote while not being the default handler), and those must survive a
     * provider that has never heard of them.
     *
     * Returns true when anything was removed.
     */
    fun pruneMessagesMissingFromProvider(): Boolean {
        val resolver = context.contentResolver
        val live = HashSet<Long>()
        for ((uri, idColumn, transport) in PROVIDER_MESSAGE_SOURCES) {
            runCatching {
                resolver.query(
                    uri, arrayOf(idColumn), null, null, null
                )?.use { c ->
                    val i = c.getColumnIndex(idColumn)
                    if (i >= 0) while (c.moveToNext()) live.add(
                        ProviderPresence.key(transport, c.getLong(i))
                    )
                }
            }.onFailure {
                // Without permission the provider cannot be read, so nothing can
                // be proven missing. Guessing here would delete real messages.
                Log.w("RepoSync", "provider read failed, not pruning: ${it.message}")
                return false
            }
        }

        val database = db.writableDatabase
        val doomed = ArrayList<Long>()
        database.rawQuery("SELECT id, transport, sys_id FROM messages WHERE sys_id>0", null)
            .use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val transport = c.getString(1) ?: "sms"
                    // SMS and MMS have independent id spaces, so a row only counts
                    // as present if its own transport's id is still there.
                    if (live.contains(ProviderPresence.key(transport, c.getLong(2)))) continue
                    doomed.add(id)
                }
            }
        if (doomed.isEmpty()) return false

        // This deletes user data on the strength of the provider's state, and
        // the local copy is the only one left if the provider was emptied by
        // something else. A copy is taken first so the decision is reversible.
        backUpBeforePrune(doomed.size)

        database.beginTransaction()
        try {
            doomed.forEach { database.delete("messages", "id=?", arrayOf(it.toString())) }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        removeEmptiedConversations()
        Log.i("RepoSync", "pruned ${doomed.size} message(s) deleted outside the app")
        return true
    }

    /**
     * Snapshots the database before a prune removes anything.
     *
     * The prune decides to delete on the strength of what the system provider
     * currently holds, and the local rows are frequently the only surviving copy
     * -- that is exactly the case that made this necessary. If the reconcile is
     * ever wrong, the messages have to be recoverable, so the file is copied
     * aside first and the name says how many rows it was taken for.
     */
    private fun backUpBeforePrune(doomed: Int) {
        runCatching {
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.isFile) return
            // Fold the write-ahead log in first, or the copy is missing whatever
            // has not been checkpointed yet.
            runCatching { db.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).close() }
            val dir = File(context.filesDir, "prune-backups").apply { mkdirs() }
            val stamp = java.text.SimpleDateFormat(
                "yyyyMMdd-HHmmss", java.util.Locale.US
            ).format(java.util.Date())
            val target = File(dir, "before-prune-$stamp-$doomed.db")
            dbFile.copyTo(target, overwrite = true)
            // Keep the three most recent; each is a full copy of the history.
            dir.listFiles()
                ?.filter { it.name.startsWith("before-prune-") }
                ?.sortedByDescending { it.name }
                ?.drop(3)
                ?.forEach { runCatching { it.delete() } }
            Log.i("RepoSync", "database copied to ${target.name} before pruning $doomed row(s)")
        }.onFailure {
            // Not fatal: the prune is still correct. But say so, because this is
            // the difference between a reversible decision and an irreversible one.
            Log.w("RepoSync", "could not back up before prune: ${it.message}")
        }
    }

    private var providerObserver: android.database.ContentObserver? = null
    private var providerHandler: android.os.Handler? = null
    private val resyncRunnable = Runnable { syncFromSystem() }

    private val PROVIDER_MESSAGE_SOURCES = listOf(
        Triple(
            android.provider.Telephony.Sms.CONTENT_URI,
            android.provider.Telephony.Sms._ID,
            MmsSupport.TRANSPORT_SMS
        ),
        Triple(
            android.provider.Telephony.Mms.CONTENT_URI,
            android.provider.Telephony.Mms._ID,
            MmsSupport.TRANSPORT_MMS
        )
    )

    /**
     * Drops conversations left with no messages, so the list has no empty rows.
     *
     * A group is exempt: it is created as a new, deliberately empty thread, so
     * this running right after one is made would erase it and leave the user on
     * the details page for a chat that no longer exists. Deleting everything in
     * a group trashes it like any other conversation, which is the explicit way
     * to get rid of one.
     */
    private fun removeEmptiedConversations() {
        db.writableDatabase.execSQL(
            "DELETE FROM conversations WHERE deleted_at=0 AND id NOT IN " +
                "(SELECT DISTINCT conversation_id FROM messages) AND id NOT IN " +
                "(SELECT conversation_id FROM conversation_recipients " +
                " GROUP BY conversation_id HAVING count(*)>1)"
        )
    }

    /**
     * Watches the system SMS/MMS provider and re-syncs when another app changes it.
     *
     * Without this, a delete performed elsewhere -- SMS Import / Export's "Wipe
     * messages" is the one users hit -- was invisible until the app was
     * restarted, because the local database is a store of its own rather than a
     * view of the provider.
     *
     * Notifications are coalesced with a short debounce, because wiping a phone
     * produces one notification per deleted row and re-syncing on each of those
     * would be a great deal of work for the same end state.
     */
    fun observeProviderChanges() {
        if (providerObserver != null) return
        if (providerHandler == null) {
            providerHandler = android.os.Handler(android.os.Looper.getMainLooper())
        }
        val resolver = context.contentResolver
        val observer = object : android.database.ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                scheduleProviderResync()
            }
        }
        runCatching {
            for ((uri, _, _) in PROVIDER_MESSAGE_SOURCES) {
                resolver.registerContentObserver(uri, true, observer)
            }
        }.onFailure {
            Log.w("RepoSync", "could not observe provider: ${it.message}")
            return
        }
        providerObserver = observer
    }

    private fun scheduleProviderResync() {
        val handler = providerHandler ?: return
        handler.removeCallbacks(resyncRunnable)
        handler.postDelayed(resyncRunnable, PROVIDER_RESYNC_DEBOUNCE_MS)
    }

    private fun releaseProviderObserver() {
        providerObserver?.let {
            runCatching { context.contentResolver.unregisterContentObserver(it) }
        }
        providerObserver = null
    }

    private var contactsObserver: android.database.ContentObserver? = null
    private val contactRefreshRunnable = Runnable {
        // The stored name is only rewritten from a fresh lookup, so the cache
        // has to be dropped first or an edit within the TTL is invisible.
        invalidateContactNames()
        refreshContactNames()
    }

    /**
     * Watches Contacts so a rename, addition or deletion shows in the list right
     * away instead of waiting for a resume that clears the 5-minute refresh gate.
     *
     * Without this the app only re-resolved names on a resume more than five
     * minutes after the previous one, so a contact edited while the app was in
     * front (and the SMS provider untouched) kept its old name -- the reporter's
     * "20 minutes to 2 hours" in #317.
     */
    fun observeContactChanges() {
        if (contactsObserver != null) return
        if (providerHandler == null) {
            providerHandler = android.os.Handler(android.os.Looper.getMainLooper())
        }
        val resolver = context.contentResolver
        val observer = object : android.database.ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                scheduleContactRefresh()
            }
        }
        runCatching {
            resolver.registerContentObserver(
                android.provider.ContactsContract.Contacts.CONTENT_URI, true, observer
            )
            resolver.registerContentObserver(
                android.provider.ContactsContract.Data.CONTENT_URI, true, observer
            )
        }.onFailure {
            Log.w("RepoSync", "could not observe contacts: ${it.message}")
            return
        }
        contactsObserver = observer
    }

    private fun scheduleContactRefresh() {
        val handler = providerHandler ?: return
        handler.removeCallbacks(contactRefreshRunnable)
        handler.postDelayed(contactRefreshRunnable, CONTACT_REFRESH_DEBOUNCE_MS)
    }

    fun syncFromSystem() {
        if (syncRunning) return
        syncRunning = true
        syncExecutor.execute {
            try {
                val resolver = context.contentResolver
                val initial = needsInitialImport
                // Heal pre-fix alphanumeric sender rows before importing, so a
                // pending message from the same sender reuses the repaired thread
                // instead of creating a second one.
                var changed = repairAlphanumericSenders()
                android.util.Log.d("RepoSync", "Starting syncFromSystem")
                // Count first so the read phase (which can take a while on a phone
                // with a large provider) shows a moving bar instead of an apparently
                // frozen loading screen; the count is cheap and indexed.
                val total = try {
                    resolver.query(
                        android.provider.Telephony.Sms.CONTENT_URI,
                        arrayOf("COUNT(*)"), null, null, null
                    )?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0
                } catch (_: Exception) { 0 }
                if (initial && total > 0) _initialSyncProgress.value = 0f

                val cursor = resolver.query(
                    android.provider.Telephony.Sms.CONTENT_URI,
                    arrayOf(
                        android.provider.Telephony.Sms._ID,
                        android.provider.Telephony.Sms.ADDRESS,
                        android.provider.Telephony.Sms.BODY,
                        android.provider.Telephony.Sms.DATE,
                        android.provider.Telephony.Sms.TYPE,
                        android.provider.Telephony.Sms.SUBSCRIPTION_ID
                    ),
                    null, null,
                    android.provider.Telephony.Sms.DATE + " ASC"
                ) ?: run { android.util.Log.e("RepoSync", "Cursor is null — READ_SMS not granted?"); return@execute }

                data class SysSms(val sysId: Long, val body: String, val date: Long, val type: Int, val subId: Int)
                val byAddress = LinkedHashMap<String, MutableList<SysSms>>()
                var read = 0
                cursor.use { c ->
                    while (c.moveToNext()) {
                        val addr = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                        val body = c.getString(2) ?: continue
                        val date = c.getLong(3)
                        val type = c.getInt(4)
                        val subId = c.getInt(5)
                        if (type == android.provider.Telephony.Sms.MESSAGE_TYPE_DRAFT ||
                            type == android.provider.Telephony.Sms.MESSAGE_TYPE_OUTBOX
                        ) continue
                        byAddress.getOrPut(addr) { mutableListOf() }.add(
                            SysSms(c.getLong(0), body, date, type, subId)
                        )
                        read++
                        if (initial && total > 0) {
                            _initialSyncProgress.value = SyncProgress.read(read, total)
                        }
                    }
                }

                val incomingSysIds = byAddress.values.flatMapTo(mutableSetOf()) { list -> list.map { it.sysId } }
                val existing = mutableSetOf<Long>()
                incomingSysIds.chunked(500).forEach { chunk ->
                    val ph = chunk.joinToString(",") { "?" }
                    // From the mapping table, not messages.sys_id: a group
                    // message owns several provider rows and only one of them
                    // is recorded in that column.
                    db.readableDatabase.rawQuery(
                        "SELECT sys_id FROM message_provider_ids WHERE transport=? AND sys_id IN ($ph)",
                        arrayOf(MmsSupport.TRANSPORT_SMS) + chunk.map { it.toString() }
                    ).use { c -> while (c.moveToNext()) existing.add(c.getLong(0)) }
                }

                val pending = byAddress.values.sumOf { list -> list.count { it.sysId !in existing } }
                android.util.Log.d("RepoSync", "Loaded ${byAddress.size} addresses, $pending pending messages")
                if (pending > 0) _initialSyncProgress.value = if (initial) SyncProgress.READ_END else 0f

                var done = 0
                val batchSize = 50
                val pendingMessages = mutableListOf<Triple<String, Long, SysSms>>()
                val addrsWithPending = byAddress.entries.filter { (_, msgs) ->
                    msgs.any { it.sysId !in existing }
                }
                var resolved = 0
                addrsWithPending.forEach { (addr, msgs) ->
                    val cid = getOrCreateConversationBlocking(addr)
                    msgs.filter { it.sysId !in existing }.forEach { m ->
                        pendingMessages.add(Triple(addr, cid, m))
                    }
                    resolved++
                    if (initial) {
                        _initialSyncProgress.value = SyncProgress.resolve(resolved, addrsWithPending.size)
                    }
                }
                pendingMessages.chunked(batchSize).forEach { batch ->
                    db.writableDatabase.beginTransaction()
                    try {
                        for ((addr, cid, m) in batch) {
                            val isMe = m.type != android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX
                            var localId = -1L
                            db.readableDatabase.rawQuery(
                                """SELECT id FROM messages
                                   WHERE conversation_id=? AND transport=? AND sys_id=0 AND body=? AND is_me=?
                                     AND ABS(timestamp-?) < 86400000
                                   ORDER BY ABS(timestamp-?) LIMIT 1""",
                                arrayOf(cid.toString(), MmsSupport.TRANSPORT_SMS, m.body, if (isMe) "1" else "0",
                                    m.date.toString(), m.date.toString())
                            ).use { c -> if (c.moveToFirst()) localId = c.getLong(0) }

                            if (localId == -1L) {
                                    // A group send puts one provider row per
                                    // recipient on the wire, so by the time the
                                    // second is reached the first has already
                                    // claimed the only sys_id=0 row. Without this
                                    // second lookup every member beyond the first
                                    // arrived as a brand-new message, and one tap
                                    // showed N bubbles. The window is tight
                                    // because these rows are written in the same
                                    // send loop; 24h would swallow a genuine
                                    // repeat of the same text.
                                    db.readableDatabase.rawQuery(
                                        """SELECT id FROM messages
                                           WHERE conversation_id=? AND transport=? AND body=? AND is_me=?
                                             AND ABS(timestamp-?) < 120000
                                           ORDER BY ABS(timestamp-?) LIMIT 1""",
                                        arrayOf(cid.toString(), MmsSupport.TRANSPORT_SMS, m.body,
                                            if (isMe) "1" else "0", m.date.toString(), m.date.toString())
                                    ).use { c -> if (c.moveToFirst()) localId = c.getLong(0) }
                                }

                                try {
                                    if (localId != -1L) {
                                        db.writableDatabase.execSQL(
                                            """INSERT OR IGNORE INTO message_provider_ids(message_id, transport, sys_id)
                                               VALUES(?,?,?)""",
                                            arrayOf(localId.toString(), MmsSupport.TRANSPORT_SMS, m.sysId.toString())
                                        )
                                        // messages.sys_id keeps only the primary
                                        // row; the mapping table holds the rest.
                                        db.writableDatabase.execSQL(
                                            "UPDATE messages SET sys_id=? WHERE id=? AND sys_id=0",
                                            arrayOf(m.sysId.toString(), localId.toString())
                                        )
                                    } else {
                                        db.writableDatabase.execSQL(
                                            """INSERT INTO messages(conversation_id,body,timestamp,is_me,status,sys_id,transport,sub_id)
                                               VALUES(?,?,?,?,?,?,?,?)""",
                                            arrayOf<Any?>(cid, m.body, MmsSupport.milliseconds(m.date) ?: m.date * 1000, if (isMe) 1 else 0,
                                                when (m.type) {
                                                    android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX -> "received"
                                                    android.provider.Telephony.Sms.MESSAGE_TYPE_FAILED -> "failed"
                                                    else -> "sent"
                                                },
                                                m.sysId, MmsSupport.TRANSPORT_SMS, m.subId)
                                        )
                                        linkProviderId(db, m.sysId, MmsSupport.TRANSPORT_SMS)
                                        if (!isMe && settings.returnArchivedOnReply && classifyIncoming(addr, m.body) == InboundKind.NORMAL)
                                            returnArchivedOnReply(db.writableDatabase, cid, MmsSupport.milliseconds(m.date) ?: m.date * 1000)
                                    }
                                } catch (e: android.database.sqlite.SQLiteException) {
                                    android.util.Log.e("RepoSync", "INSERT failed: ${e.message}", e)
                                }
                            existing.add(m.sysId)
                            done++
                            _initialSyncProgress.value = SyncProgress.import(done, pending)
                            changed = true
                        }
                        db.writableDatabase.setTransactionSuccessful()
                    } finally {
                        db.writableDatabase.endTransaction()
                    }
                }

                if (importProviderMms().isNotEmpty()) changed = true

                val stale = db.readableDatabase.rawQuery(
                    """SELECT COUNT(*) FROM conversations
                       WHERE timestamp=0 AND id IN (SELECT DISTINCT conversation_id FROM messages)""",
                    null
                ).use { c -> c.moveToFirst() && c.getLong(0) > 0 }

                // Messages deleted in the system provider by another app -- most
                // often SMS Import / Export's "Wipe messages" -- have to come out
                // of the local database too. The sync only ever added rows, so
                // without this the app keeps showing messages that no longer
                // exist anywhere on the phone.
                if (pruneMessagesMissingFromProvider()) changed = true

                if (changed || stale) {
                    refreshConversationSnippets()
                    notifyChanged()
                }
                // Fold split threads off the sync thread: runOnIo would block the
                // single sync executor (future.get()) until the O(C²) heal finishes,
                // which on a phone with hundreds of threads delays the "Loading" UI.
                // Queued on the same executor so it stays serialized with imports.
                syncExecutor.execute { mergeSplitConversations() }
                settings.firstImportDone = true
            } catch (e: SecurityException) {
                // no SMS access yet — keep firstImportDone=false so grant re-imports
                android.util.Log.e("RepoSync", "syncFromSystem skipped: ${e.message}", e)
            } catch (e: Exception) {
                android.util.Log.e("RepoSync", "syncFromSystem failed: ${e.message}", e)
                settings.firstImportDone = true
            } finally {
                _initialSyncProgress.value = null
                _initialSyncDone.value = true
                syncRunning = false
            }
        }
    }

    /** One-shot heal for conversations whose stored address was reduced to bare
     *  digits before issue #207 ("A1 SRB" → "1"). The system provider still
     *  holds the original sender ID, so each affected conversation is
     *  re-addressed from the `sys_id`s of its messages. Idempotent; retries on
     *  the next sync when SMS access is still missing. Returns true when a row
     *  was rewritten. */
    private fun repairAlphanumericSenders(): Boolean {
        if (settings.alphanumericRepairDone) return false
        try {
            val byAddress = LinkedHashMap<String, MutableList<Long>>()
            context.contentResolver.query(
                android.provider.Telephony.Sms.CONTENT_URI,
                arrayOf(
                    android.provider.Telephony.Sms._ID,
                    android.provider.Telephony.Sms.ADDRESS
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val addr = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    if (addr.none { it.isLetter() }) continue
                    byAddress.getOrPut(addr) { mutableListOf() }.add(c.getLong(0))
                }
            }
            if (byAddress.isEmpty()) {
                settings.alphanumericRepairDone = true
                return false
            }
            var changed = false
            db.writableDatabase.beginTransaction()
            try {
                for ((addr, sysIds) in byAddress) {
                    val convoIds = mutableSetOf<Long>()
                    sysIds.chunked(500).forEach { chunk ->
                        val ph = chunk.joinToString(",") { "?" }
                        db.readableDatabase.rawQuery(
                            "SELECT DISTINCT conversation_id FROM messages WHERE transport=? AND sys_id IN ($ph)",
                            arrayOf(MmsSupport.TRANSPORT_SMS) + chunk.map { it.toString() }
                        ).use { q -> while (q.moveToNext()) convoIds.add(q.getLong(0)) }
                    }
                    for (cid in convoIds) {
                        val row = db.readableDatabase.rawQuery(
                            "SELECT address, name FROM conversations WHERE id=?",
                            arrayOf(cid.toString())
                        ).use { q ->
                            if (q.moveToFirst()) q.getString(0) to q.getString(1) else null
                        } ?: continue
                        val (oldAddr, _) = row
                        if (AddressIdentity.samePerson(oldAddr, addr)) continue
                        db.writableDatabase.execSQL(
                            """UPDATE conversations
                               SET address=?, name=CASE WHEN name=? THEN ? ELSE name END
                               WHERE id=?""",
                            arrayOf(addr, oldAddr, addr, cid.toString())
                        )
                        changed = true
                    }
                }
                db.writableDatabase.setTransactionSuccessful()
            } finally {
                db.writableDatabase.endTransaction()
            }
            settings.alphanumericRepairDone = true
            return changed
        } catch (e: SecurityException) {
            android.util.Log.e("RepoSync", "alphanumeric repair skipped: ${e.message}", e)
        } catch (e: Exception) {
            android.util.Log.e("RepoSync", "alphanumeric repair failed: ${e.message}", e)
        }
        return false
    }

    private fun decodePhotoPartIds(value: String?): List<Long> =
        value.orEmpty().split(',').mapNotNull { it.toLongOrNull()?.takeIf { id -> id > 0 } }

    private fun resolveMmsConversation(message: MmsProviderReader.Message, address: String, database: SQLiteDatabase): Long {
        val destinations = message.destinations.map(::canonical).filter(String::isNotBlank).toSet()
        val own = if (message.isMe) emptySet() else SimCards.load(context)
            .filter { message.subId < 0 || it.subscriptionId == message.subId }
            .mapNotNull { it.number }.map(::canonical).toSet()
        val members = if (message.isMe) destinations else (destinations - own) + address
        if (members.size > 1 && (message.isMe || own.isNotEmpty() || destinations.size > 1 || message.providerGroup)) {
            val groups = mutableMapOf<Long, MutableSet<String>>()
            database.rawQuery("""SELECT r.conversation_id,r.address FROM conversation_recipients r
                JOIN conversations c ON c.id=r.conversation_id WHERE c.deleted_at=0 AND
                r.conversation_id IN (SELECT conversation_id FROM conversation_recipients GROUP BY conversation_id HAVING count(*)>1)
                ORDER BY c.group_mms DESC,c.id ASC""", null).use { cursor ->
                while (cursor.moveToNext()) groups.getOrPut(cursor.getLong(0)) { mutableSetOf() }.add(canonical(cursor.getString(1)))
            }
            GroupMmsRouting.match(groups, members, address, !message.isMe && own.isEmpty())?.let { return it }
            if (message.isMe || own.isNotEmpty()) {
                val group = database.insertOrThrow("conversations", null, ContentValues().apply {
                    put("address", address)
                    put("name", contactNameFor(address) ?: address)
                })
                for (member in members) {
                    upsertParticipant(database, member, message.subId)
                    database.execSQL("INSERT OR IGNORE INTO conversation_recipients VALUES(?,?)", arrayOf(group, member))
                }
                ensureGroupTitle(group)
                return group
            }
        }
        val privateId = database.rawQuery("""SELECT c.id FROM conversations c WHERE c.address=? AND c.deleted_at=0
            AND (SELECT count(*) FROM conversation_recipients WHERE conversation_id=c.id)<=1 ORDER BY c.id LIMIT 1""",
            arrayOf(address)).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (privateId != null) return privateId
        val id = database.insertOrThrow("conversations", null, ContentValues().apply {
            put("address", address)
            put("name", contactNameFor(address) ?: address)
        })
        database.execSQL("INSERT OR IGNORE INTO conversation_recipients VALUES(?,?)", arrayOf(id, address))
        return id
    }

    private fun importProviderMms(): List<MmsSupport.InboundMms> {
        val existing = mutableSetOf<Long>()
        db.readableDatabase.rawQuery(
            """SELECT sys_id FROM messages WHERE transport='mms' AND sys_id>0
                AND NOT ((rich_parts IS NULL OR audio_part_ids IS NULL OR (photo_part_ids IS NULL AND media_type='image')) AND is_me=0
                         AND body LIKE '%additional/unsupported attachment(s) not displayed]')""", null)
            .use { cursor -> while (cursor.moveToNext()) existing.add(cursor.getLong(0)) }
        val imported = mutableListOf<MmsSupport.InboundMms>()
        // Counts of what the provider offered and what was taken, because the
        // difference is the whole duplicate story: a sent picture whose outbox
        // row was never linked is imported a second time, and the only evidence
        // is that "offered" grew while "linked" did not.
        var offered = 0
        var linked = 0
        val refreshed = mutableSetOf<Long>()
        MmsTrace.i(TRACE, "MMS import: ${existing.size} provider row(s) already linked")
        try {
            MmsProviderReader(context.contentResolver).read(existing) { message ->
                runOnIo {
                    offered++
                    val database = db.writableDatabase
                    database.beginTransaction()
                    try {
                        val existingRow = database.rawQuery(
                            "SELECT conversation_id,media_uri FROM messages WHERE transport='mms' AND sys_id=?",
                            arrayOf(message.id.toString())
                        ).use { if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null }
                        if (existingRow == null) {
                            val address = canonical(message.address).ifEmpty { message.address }
                            val kind = if (message.isMe) InboundKind.NORMAL else classifyIncoming(address, message.content.caption)
                            val cid = if (kind == InboundKind.NORMAL || kind == InboundKind.UNKNOWN_SENDER) resolveMmsConversation(message, address, database)
                                else getOrCreateConversationBlocking(address, subId = message.subId, kind = kind, privateOnly = true)
                            val localMessageId = database.insertOrThrow("messages", null, ContentValues().apply {
                                put("conversation_id", cid)
                                put("body", message.content.body)
                                put("timestamp", message.timestamp)
                                put("is_me", if (message.isMe) 1 else 0)
                                put("status", if (message.isMe) "sent" else "received")
                                put("sys_id", message.id)
                                put("transport", MmsSupport.TRANSPORT_MMS)
                                put("sub_id", message.subId)
                                put("media_type", message.content.mediaType)
                                put("rich_parts", RichPart.encode(message.content.richParts))
                                put("audio_part_ids", message.content.audioIds.joinToString(","))
                                if (kind.folderReason != null) {
                                    put("deleted_at", System.currentTimeMillis())
                                    put("blocked_reason", kind.folderReason)
                                }
                                put("photo_part_ids", message.content.imageIds.joinToString(","))
                                put("media_uri", message.content.imageId?.let { "content://mms/part/$it" } ?: "")
                                put("address", if (message.isMe) "" else address)
                            })
                            if (kind == InboundKind.BLOCKED_NUMBER) database.execSQL(
                                "UPDATE conversations SET blocked=1,unread_count=0,blocked_at=CASE WHEN blocked_at>0 THEN blocked_at ELSE ? END WHERE id=?",
                                arrayOf(System.currentTimeMillis(), cid)
                            )
                            if (!message.isMe && kind == InboundKind.NORMAL && !message.read && !isConversationVisible(cid)) database.execSQL(
                                "UPDATE conversations SET unread_count=unread_count+1 WHERE id=?", arrayOf(cid)
                            )
                            returnArchivedOnReply(database, cid, message.timestamp, !message.isMe, kind, mms = true)
                            refreshed.add(cid)
                            upsertParticipant(database, address, message.subId)
                            if (!message.isMe && kind == InboundKind.NORMAL) imported.add(
                                MmsSupport.InboundMms(
                                    address,
                                    attachmentDescription(message.content.body, message.content.mediaType),
                                    message.timestamp,
                                    imageUri = message.content.imageId?.let { "content://mms/part/$it" },
                                    conversationId = cid,
                                    messageId = localMessageId,
                                    subscriptionId = message.subId
                                )
                            )
                            MmsTrace.i(
                                TRACE,
                                "imported provider MMS row=${message.id} " +
                                    "mine=${message.isMe} media=${message.content.imageId != null} " +
                                    "sub=${message.subId} read=${message.read}"
                            )
                        } else {
                            val photos = message.content.imageIds
                            val (conversationId, oldUri) = existingRow
                            if (!message.isMe && photos.any { oldUri == "content://mms/part/$it" }) {
                                val updated = database.update("messages", ContentValues().apply {
                                    put("photo_part_ids", photos.joinToString(","))
                                    put("media_uri", "content://mms/part/${photos.first()}")
                                    put("body", message.content.body)
                                }, "transport='mms' AND sys_id=? AND photo_part_ids IS NULL AND media_uri=?",
                                    arrayOf(message.id.toString(), oldUri))
                                if (updated > 0) refreshed.add(conversationId)
                            }
                            if (!message.isMe) {
                                val updated = database.update("messages", ContentValues().apply {
                                    put("rich_parts", RichPart.encode(message.content.richParts))
                                    if (message.content.richParts.isNotEmpty()) {
                                        put("body", message.content.body)
                                        if (photos.isEmpty() && message.content.audioIds.isEmpty()) put("media_type", message.content.richParts.first().kind)
                                    }
                                }, "transport='mms' AND sys_id=? AND rich_parts IS NULL", arrayOf(message.id.toString()))
                                if (updated > 0) refreshed.add(conversationId)
                            }
                            if (!message.isMe) {
                                val updated = database.update("messages", ContentValues().apply {
                                    put("audio_part_ids", message.content.audioIds.joinToString(","))
                                    if (message.content.audioIds.isNotEmpty()) {
                                        put("body", message.content.body)
                                        if (photos.isEmpty()) put("media_type", "audio")
                                    }
                                }, "transport='mms' AND sys_id=? AND audio_part_ids IS NULL",
                                    arrayOf(message.id.toString()))
                                if (updated > 0) refreshed.add(conversationId)
                            }
                            linked++
                            MmsTrace.i(TRACE, "provider MMS row=${message.id} already present, skipped")
                        }
                        database.setTransactionSuccessful()
                    } finally {
                        database.endTransaction()
                    }
                }
            }
        } catch (e: Exception) {
            MmsTrace.w(TRACE, "MMS import incomplete after $offered row(s); retry on next sync", e)
        }
        refreshed.forEach { refreshConversationSnippetFor(it) }
        if (refreshed.isNotEmpty()) notifyChanged()
        MmsTrace.i(TRACE, "MMS import done: $offered offered, $imported.size imported, $linked already present")
        return imported
    }

    /** Imports MMS that finished downloading and returns the inbound messages
     *  that were new, so the caller can notify. Not wrapped in [runOnIo]:
     *  [importProviderMms] already serializes its writes on the same executor. */
    fun importDownloadedMms(): List<MmsSupport.InboundMms> {
        val imported = importProviderMms()
        // The rows were written straight to the database, so an open chat and
        // the conversation list only learn of them when told: without this a
        // picture that arrives while its chat is on screen stays invisible until
        // something else changes.
        if (imported.isNotEmpty()) notifyChanged()
        return imported
    }

    /** Re-runs [syncFromSystem] with the loading UI active. */
    fun requeryFromSystem() {
        if (syncRunning || !needsInitialImport) return
        _initialSyncDone.value = false
        syncFromSystem()
    }

    /** Recomputes snippet/timestamp/last_is_me from each conversation's newest message. */
    private fun refreshConversationSnippets() {
        db.writableDatabase.execSQL(
            """UPDATE conversations SET
                 snippet=COALESCE((SELECT CASE WHEN locked=1 THEN '@Lock' WHEN media_type='image' THEN 'Photo' ELSE body END FROM messages WHERE conversation_id=conversations.id AND deleted_at=0 ORDER BY timestamp DESC, id DESC LIMIT 1),''),
                 timestamp=COALESCE((SELECT MAX(timestamp) FROM messages WHERE conversation_id=conversations.id AND deleted_at=0),0),
                 last_is_me=COALESCE((SELECT is_me FROM messages WHERE conversation_id=conversations.id AND deleted_at=0 ORDER BY timestamp DESC LIMIT 1),0)
               WHERE id IN (SELECT DISTINCT conversation_id FROM messages WHERE deleted_at=0)"""
        )
    }

    /** Folds conversations that [samePerson] considers the same contact into the
     *  earliest one. Heals threads that were already split before the lookup fix
     *  (issue #183). Idempotent; ignores trashed conversations. */
    private fun mergeSplitConversations() {
        val convos = ArrayList<Triple<Long, String, Int>>()
        db.readableDatabase.rawQuery(
            "SELECT id, address, deleted_at FROM conversations ORDER BY id", null
        ).use { c -> while (c.moveToNext()) convos.add(Triple(c.getLong(0), c.getString(1), c.getInt(2))) }
        // A group is a thread in its own right, not a spelling variant of the
        // 1:1 it shares a contact with. Folding it in would delete the group and
        // hand its messages to the private chat, so groups are left alone on
        // both sides of the merge.
        val groups = HashSet<Long>()
        db.readableDatabase.rawQuery(
            "SELECT conversation_id FROM conversation_recipients GROUP BY conversation_id HAVING count(*)>1", null
        ).use { c -> while (c.moveToNext()) groups.add(c.getLong(0)) }
        val canon = convos.map { canonical(it.second) }
        val primary = HashMap<Long, Long>()
        for (i in convos.indices) {
            val a = convos[i]
            if (a.third != 0 || a.first in groups) { primary[a.first] = a.first; continue }
            var base = a.first
            for (j in 0 until i) {
                val b = convos[j]
                if (b.third != 0 || b.first in groups || primary[b.first] != b.first) continue
                val ca = canon[i]
                val same = samePerson(b.second, a.second) ||
                    (ca.isNotEmpty() && ca == canon[j])
                if (same) { base = primary.getValue(b.first); break }
            }
            primary[a.first] = base
        }
        val toMerge = primary.mapNotNull { (id, p) -> if (id == p) null else id to p }
        if (toMerge.isEmpty()) return

        db.writableDatabase.beginTransaction()
        try {
            for ((id, p) in toMerge) {
                val pDraft: String
                val pArchived: Int
                db.readableDatabase.rawQuery(
                    "SELECT draft, archived FROM conversations WHERE id=?", arrayOf(p.toString())
                ).use { c ->
                    if (c.moveToFirst()) { pDraft = c.getString(0) ?: ""; pArchived = c.getInt(1) }
                    else continue
                }
                val sDraft: String
                val sArchived: Int
                db.readableDatabase.rawQuery(
                    "SELECT draft, archived FROM conversations WHERE id=?", arrayOf(id.toString())
                ).use { c ->
                    if (c.moveToFirst()) { sDraft = c.getString(0) ?: ""; sArchived = c.getInt(1) }
                    else continue
                }
                db.writableDatabase.execSQL(
                    "UPDATE conversations SET draft=?, archived=?, archived_at=max(archived_at,(SELECT archived_at FROM conversations WHERE id=?)) WHERE id=?",
                    arrayOf<Any?>(if (pDraft.isEmpty()) sDraft else pDraft, if (pArchived == 1 || sArchived == 1) 1 else 0, id, p.toString())
                )
                db.writableDatabase.execSQL(
                    "UPDATE messages SET conversation_id=? WHERE conversation_id=?",
                    arrayOf(p.toString(), id.toString())
                )
                db.writableDatabase.execSQL(
                    """UPDATE conversation_notifications SET conversation_id=?
                       WHERE conversation_id=? AND NOT EXISTS(
                         SELECT 1 FROM conversation_notifications WHERE conversation_id=?)""",
                    arrayOf(p.toString(), id.toString(), p.toString())
                )
                db.writableDatabase.execSQL(
                    "DELETE FROM conversations WHERE id=?", arrayOf(id.toString())
                )
            }
            db.writableDatabase.setTransactionSuccessful()
        } finally {
            db.writableDatabase.endTransaction()
        }
        refreshConversationSnippets()
        notifyChanged()
    }

    @Volatile private var migrationStarted = false

    /** One-shot (per install) migration to canonical E.164 addresses:
     *  1. rewrites each phone-number conversation's address to its E.164 form,
     *  2. folds conversations whose spellings normalize to the same person,
     *  3. populates the participants table (display form, country, SIM),
     *  4. renames fallback names that still hold the old raw address.
     *  Re-runs its display pass when the device region changes (SIM/locale).
     *  Safe to call repeatedly; actual work happens once. */
    fun migrateParticipants() {
        if (migrationStarted) return
        migrationStarted = true
        runOnIo { runParticipantMigration() }
    }

    /** Imports bring in fresh (possibly raw) conversations; force a re-scan.
     *  Cheap in steady state: every address is already E.164, so the pass
     *  reduces to idempotent participant upserts. */
    fun reMigrateParticipants() {
        settings.participantsMigrated = false
        migrationStarted = true
        runOnIo { runParticipantMigration() }
    }

    private fun runParticipantMigration() {
        val region = PhoneNumberUtils.region()
        val firstRun = !settings.participantsMigrated
        val regionChanged = settings.phoneRegion.isNotBlank() && settings.phoneRegion != region

        if (!firstRun && !regionChanged) { settings.phoneRegion = region; return }

        if (regionChanged) {
            db.readableDatabase.rawQuery(
                "SELECT normalized_destination FROM participants", null
            ).use { c ->
                var updated = 0
                while (c.moveToNext()) {
                    val e164 = c.getString(0)
                    db.writableDatabase.execSQL(
                        "UPDATE participants SET display_destination=? WHERE normalized_destination=?",
                        arrayOf(PhoneNumberUtils.displayFor(e164, region), e164)
                    )
                    updated++
                }
            }
        }

        if (firstRun) {
            val convos = mutableListOf<Triple<Long, String, String>>()
            db.readableDatabase.rawQuery(
                """SELECT id, address, name FROM conversations c
                   WHERE (SELECT COUNT(*) FROM conversation_recipients r WHERE r.conversation_id=c.id) <= 1""", null
            ).use { c ->
                while (c.moveToNext()) {
                    convos.add(Triple(c.getLong(0), c.getString(1), c.getString(2)))
                }
            }
            // Group by canonical E.164; a group with >1 row means the same
            // person split across address spellings (issue #183, generalized).
            // Addresses that don't resolve to a number (alphanumeric IDs,
            // ambiguous locals) are left untouched — samePerson still
            // dedupes them at merge time.
            val byE164 = LinkedHashMap<String, MutableList<Triple<Long, String, String>>>()
            for (convo in convos) {
                val e164 = PhoneNumberUtils.toE164(convo.second, region) ?: continue
                byE164.getOrPut(e164) { mutableListOf() }.add(convo)
            }

            db.writableDatabase.beginTransaction()
            try {
                for ((e164, group) in byE164) {
                    // Primary: an already-canonical row, else the lowest id.
                    val primary = group.firstOrNull { it.second == e164 }
                        ?: group.minByOrNull { it.first }!!
                    for ((id, addr, _) in group) {
                        if (id == primary.first) {
                            if (addr != e164) {
                                db.writableDatabase.execSQL(
                                    """UPDATE conversations
                                       SET address=?, name=CASE WHEN name=? THEN ? ELSE name END
                                       WHERE id=?""",
                                    arrayOf(e164, addr, e164, id.toString())
                                )
                            }
                        } else {
                            db.writableDatabase.execSQL(
                                "UPDATE messages SET conversation_id=? WHERE conversation_id=?",
                                arrayOf(primary.first.toString(), id.toString())
                            )
                            db.writableDatabase.execSQL(
                                """UPDATE conversation_notifications SET conversation_id=?
                                   WHERE conversation_id=? AND NOT EXISTS(
                                     SELECT 1 FROM conversation_notifications WHERE conversation_id=?)""",
                                arrayOf(primary.first.toString(), id.toString(), primary.first.toString())
                            )
                            db.writableDatabase.execSQL(
                                "DELETE FROM conversations WHERE id=?", arrayOf(id.toString())
                            )
                        }
                    }
                    upsertParticipant(db.writableDatabase, e164)
                }
                // Blocked numbers keep their stored spelling; normalize + dedupe.
                db.readableDatabase.rawQuery(
                    "SELECT id, number FROM blocked_numbers", null
                ).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val num = c.getString(1)
                        val e164 = PhoneNumberUtils.toE164(num, region) ?: continue
                        if (e164 != num) {
                            val other = db.writableDatabase.rawQuery(
                                "SELECT id FROM blocked_numbers WHERE number=?", arrayOf(e164)
                            ).use { q -> if (q.moveToFirst()) q.getLong(0) else -1L }
                            if (other != -1L && other != id) {
                                db.writableDatabase.execSQL(
                                    "DELETE FROM blocked_numbers WHERE id=?", arrayOf(id.toString())
                                )
                            } else {
                                db.writableDatabase.execSQL(
                                    "UPDATE blocked_numbers SET number=? WHERE id=?",
                                    arrayOf(e164, id.toString())
                                )
                            }
                        }
                    }
                }
                db.writableDatabase.setTransactionSuccessful()
            } catch (e: Exception) {
                throw e
            } finally {
                db.writableDatabase.endTransaction()
            }
            settings.participantsMigrated = true
            refreshConversationSnippets()
            notifyChanged()
        }
        settings.phoneRegion = region
    }

    /** Writes an outgoing SMS into the system Sent box (required when default app)
     *  and links the new provider id to our local row, preventing re-import dups. */
    fun writeSentToSystem(address: String, body: String, subId: Int = -1, groupMessageId: Long? = null) {
        try {
            val now = System.currentTimeMillis()
            val cv = ContentValues().apply {
                put(android.provider.Telephony.Sms.ADDRESS, address)
                put(android.provider.Telephony.Sms.BODY, body)
                put(android.provider.Telephony.Sms.DATE, now)
                put(android.provider.Telephony.Sms.READ, 1)
                put(
                    android.provider.Telephony.Sms.TYPE,
                    android.provider.Telephony.Sms.MESSAGE_TYPE_SENT
                )
                if (subId > 0) put(android.provider.Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
            val sysId = context.contentResolver.insert(
                android.provider.Telephony.Sms.Sent.CONTENT_URI, cv
            )?.lastPathSegment?.toLongOrNull() ?: -1L
            if (sysId > 0) {
                if (groupMessageId != null) {
                    db.writableDatabase.execSQL("INSERT OR IGNORE INTO message_provider_ids(message_id,transport,sys_id) VALUES(?,'sms',?)",
                        arrayOf(groupMessageId, sysId))
                    db.writableDatabase.execSQL("UPDATE messages SET sys_id=? WHERE id=? AND sys_id=0",
                        arrayOf(sysId, groupMessageId))
                    return
                }
                // Pick the message we just created: same body+is_me+sys_id=0, most recent
                // for that conversation. The (conversation_id, timestamp DESC) index
                // makes this O(log n) rather than a full messages scan with ABS().
                val convoId = conversationIdForAddress(address) ?: return
                db.writableDatabase.execSQL(
                    """UPDATE messages SET sys_id=? WHERE id=(
                       SELECT id FROM messages
                       WHERE conversation_id=? AND transport='sms' AND media_type='text' AND sys_id=0 AND body=? AND is_me=1
                       ORDER BY timestamp DESC LIMIT 1)""",
                    arrayOf(sysId.toString(), convoId.toString(), body)
                )
            }
        } catch (_: Exception) {
        }
    }

    /** After a backup import, re-populates the system SMS provider so the rest of
     *  the phone (the phone's own messaging app, other SMS tools) mirrors the
     *  restored history. Best-effort: only possible while this app is the default
     *  handler; rows whose sys_id still exists in the provider are skipped, and
     *  freshly inserted rows get their new provider id written back locally so the
     *  next system sync does not duplicate them.
     *
     *  Only plain SMS is mirrored. Writing MMS into `content://mms` means building
     *  a multipart, uploading each part, then setting the message box, and doing
     *  that wrong leaves malformed entries in the user's system store -- so an
     *  imported MMS stays in this app only, which is deliberate rather than
     *  forgotten.
     *
     *  The existence check for already-mirrored rows is one query per row, which
     *  is a binder round trip each. For a 50k import that dominates the run, so
     *  the set of live provider ids is read once and membership tested in memory.
     */
    fun pushLocalMessagesToProvider() {
        try {
            val resolver = context.contentResolver
            val providerUri = android.provider.Telephony.Sms.CONTENT_URI

            // One read of the live ids, instead of a per-row existence query.
            val live = HashSet<Long>()
            runCatching {
                resolver.query(
                    providerUri, arrayOf(android.provider.Telephony.Sms._ID),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) live.add(c.getLong(0))
                }
            }.onFailure {
                // Without a readable provider nothing can be written anyway, and
                // a half-mirrored history is worse than none.
                Log.w("RepoMirror", "provider not readable, not mirroring: ${it.message}")
                return
            }

            val linked = ArrayList<Pair<Long, Long>>()
            var attempted = 0
            db.readableDatabase.rawQuery(
                "SELECT m.id, c.address, m.body, m.timestamp, m.is_me, m.status, m.sub_id, m.sys_id " +
                    "FROM messages m JOIN conversations c ON c.id = m.conversation_id " +
                    "WHERE m.deleted_at=0 AND m.transport='sms' AND m.media_type='text' AND m.media_uri=''",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val localId = c.getLong(0)
                    val existingSysId = c.getLong(7)
                    if (existingSysId > 0 && live.contains(existingSysId)) continue
                    val address = c.getString(1) ?: continue
                    val body = c.getString(2) ?: continue
                    val isMe = c.getInt(4) == 1
                    attempted++
                    val cv = ContentValues().apply {
                        put(android.provider.Telephony.Sms.ADDRESS, address)
                        put(android.provider.Telephony.Sms.BODY, body)
                        put(android.provider.Telephony.Sms.DATE, c.getLong(3))
                        put(android.provider.Telephony.Sms.READ, 1)
                        put(android.provider.Telephony.Sms.SEEN, 1)
                        put(
                            android.provider.Telephony.Sms.TYPE,
                            if (isMe) android.provider.Telephony.Sms.MESSAGE_TYPE_SENT
                            else android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX
                        )
                        val pStatus = when (c.getString(5)) {
                            "failed" -> android.provider.Telephony.Sms.STATUS_FAILED
                            "sent", "delivered" -> android.provider.Telephony.Sms.STATUS_COMPLETE
                            else -> 0
                        }
                        put(android.provider.Telephony.Sms.STATUS, pStatus)
                        val subId = c.getInt(6)
                        if (subId > 0) put(android.provider.Telephony.Sms.SUBSCRIPTION_ID, subId)
                    }
                    val sysId = resolver.insert(providerUri, cv)?.lastPathSegment?.toLongOrNull() ?: -1L
                    if (sysId > 0) {
                        live.add(sysId)
                        linked.add(localId to sysId)
                    }
                    // Written back in batches: one transaction per few hundred
                    // rather than one per row, because a 50k import otherwise
                    // spends most of its time committing.
                    if (linked.size >= MIRROR_FLUSH_EVERY) {
                        writeBackSysIds(linked)
                        linked.clear()
                    }
                }
            }
            writeBackSysIds(linked)
            Log.i("RepoMirror", "mirrored $attempted message(s) into the system SMS store")
        } catch (e: Exception) {
            Log.w("RepoMirror", "mirror failed: ${e.message}")
        }
    }

    /** Writes the new provider ids back so a later sync does not re-add the rows. */
    private fun writeBackSysIds(linked: List<Pair<Long, Long>>) {
        if (linked.isEmpty()) return
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            for ((localId, sysId) in linked) {
                database.execSQL(
                    "UPDATE messages SET sys_id=? WHERE id=?",
                    arrayOf(sysId.toString(), localId.toString())
                )
            }
            database.setTransactionSuccessful()
        } catch (e: SecurityException) {
            // Not the default SMS handler: writing to the provider is not
            // permitted, and the local history is unaffected either way.
            Log.w("RepoMirror", "mirror skipped (not the default SMS app): ${e.message}")
        } catch (e: Exception) {
            Log.w("RepoMirror", "mirror write-back failed: ${e.message}")
        } finally {
            database.endTransaction()
        }
    }

    companion object {
        private const val RECIPIENT_COUNT =
            "MAX(1, (SELECT COUNT(*) FROM conversation_recipients r WHERE r.conversation_id=c.id AND r.address!=''))"

        /**
         * A provider wipe emits one notification per deleted row, so the resync
         * is debounced rather than run per notification.
         */
        const val PROVIDER_RESYNC_DEBOUNCE_MS = 2_000L

        /**
         * A single contact edit writes the name row and the phone row, each with
         * its own notification, so the refresh is debounced to run once.
         */
        const val CONTACT_REFRESH_DEBOUNCE_MS = 500L

        /** Provider ids written back per transaction while mirroring a backup. */
        const val MIRROR_FLUSH_EVERY = 500

        fun serializeReactions(r: Map<String, Int>): String =
            r.entries.filter { it.value > 0 }
                .joinToString(",") { "${it.key}:${it.value}" }

        fun parseReactions(s: String): Map<String, Int> =
            if (s.isBlank()) emptyMap()
            else s.split(',').mapNotNull {
                val parts = it.split(':')
                if (parts.size == 2) parts[0] to (parts[1].toIntOrNull() ?: 0) else null
            }.filter { it.second > 0 }.toMap()
    }
}
