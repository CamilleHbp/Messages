package com.anindra.messages

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.PersistableBundle
import com.anindra.messages.data.Conversation
import com.anindra.messages.sms.NotificationHelper

internal object ChatShortcuts {
    const val ACTION = "com.anindra.messages.OPEN_CHOSEN_CHAT"
    private const val PREFIX = "chosen-chat-"

    fun eligible(chat: Conversation?, address: String): Boolean =
        chat != null && !chat.blocked && chat.deletedAt == 0L && chat.address == address

    private fun manager(context: Context) = context.getSystemService(ShortcutManager::class.java)
    private fun key(id: Long) = "$PREFIX$id"
    private fun label(chat: Conversation) = chat.groupTitle.ifBlank { chat.name.ifBlank { chat.address } }
    fun chosen(context: Context, id: Long): Boolean =
        manager(context).dynamicShortcuts.any { it.id == key(id) }

    private fun info(context: Context, chat: Conversation): ShortcutInfo =
        ShortcutInfo.Builder(context, key(chat.id)).setShortLabel(label(chat))
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setExtras(PersistableBundle().apply { putString("address", chat.address) })
            .setIntent(Intent(context, MainActivity::class.java).apply {
                action = ACTION
                putExtra("open_conversation_address", chat.address)
                putExtra(NotificationHelper.EXTRA_CONVERSATION_ID, chat.id)
            }).build()

    @Synchronized fun set(context: Context, chat: Conversation, enable: Boolean): Boolean {
        val manager = manager(context)
        return runCatching {
            val ids = listOf(key(chat.id))
            if (!enable) {
                manager.disableShortcuts(ids)
                true
            } else if (chat.blocked || chat.deletedAt != 0L || manager.isRateLimitingActive ||
                manager.dynamicShortcuts.size + manager.manifestShortcuts.size >= manager.maxShortcutCountPerActivity) false
            else {
                val added = manager.addDynamicShortcuts(listOf(info(context, chat)))
                if (added) manager.enableShortcuts(ids)
                added
            }
        }.getOrDefault(false)
    }

    @Synchronized fun refresh(context: Context, find: (Long) -> Conversation?) {
        val manager = manager(context)
        val chosen = manager.dynamicShortcuts.filter { it.id.startsWith(PREFIX) }
        if (chosen.isEmpty()) return
        val invalid = mutableListOf<String>()
        val renamed = mutableListOf<ShortcutInfo>()
        for (shortcut in chosen) {
            val chat = shortcut.id.removePrefix(PREFIX).toLongOrNull()?.let(find)
            if (chat == null || !eligible(chat, shortcut.extras?.getString("address").orEmpty())) invalid += shortcut.id
            else if (label(chat) != shortcut.shortLabel?.toString()) renamed += info(context, chat)
        }
        if (invalid.isNotEmpty()) manager.disableShortcuts(invalid)
        if (renamed.isNotEmpty()) manager.updateShortcuts(renamed)
    }
}
