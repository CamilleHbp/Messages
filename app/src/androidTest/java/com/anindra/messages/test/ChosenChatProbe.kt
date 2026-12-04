package com.anindra.messages.test

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.anindra.messages.MainActivity

class ChosenChatProbe : Instrumentation() {
    private lateinit var args: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    private fun eventually(description: String, check: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 40_000
        do {
            if (check()) return
            SystemClock.sleep(250)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Missing $description. Visible labels: " + roots().flatMap { labels(it) }.joinToString())
    }

    private fun roots() = (listOfNotNull(uiAutomation.rootInActiveWindow) +
        uiAutomation.windows.mapNotNull { it.root }).distinct()

    private fun labels(root: AccessibilityNodeInfo): List<String> = buildList {
        root.text?.let { add(it.toString()) }
        root.contentDescription?.let { add(it.toString()) }
        for (i in 0 until root.childCount) root.getChild(i)?.let { addAll(labels(it)) }
    }

    private fun node(root: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        root ?: return null
        if (root.text?.toString() == text || root.contentDescription?.toString() == text) return root
        for (i in 0 until root.childCount) node(root.getChild(i), text)?.let { return it }
        return null
    }

    private fun see(label: String) = eventually(label) { roots().any { node(it, label) != null } }

    private fun click(label: String, long: Boolean = false) {
        eventually("action $label") {
            var next = roots().firstNotNullOfOrNull { node(it, label) }
            while (next != null) {
                val actionable = if (long) next.isLongClickable else next.isClickable
                if (actionable && next.isEnabled) return@eventually next.performAction(
                    if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
                )
                next = next.parent
            }
            false
        }
    }

    private fun open(id: Long) {
        targetContext.startActivity(Intent(targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("open_conversation_address", args.getString("number"))
            .putExtra("notification_conversation_id", id))
    }

    override fun onStart() {
        runOnMainSync {}
        uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val result = runCatching {
            val group = requireNotNull(args.getString("group")).toLong()
            val direct = requireNotNull(args.getString("direct")).toLong()
            val marker = requireNotNull(args.getString("marker"))
            open(group)
            see("Earlier$marker")
            if (args.getString("mode") == "shortcut") {
                val manager = requireNotNull(targetContext.getSystemService(ShortcutManager::class.java))
                val key = "chosen-chat-$group"
                click("More options")
                click("Add launcher shortcut")
                eventually("published group shortcut") { manager.dynamicShortcuts.any { it.id == key } }
                check(manager.dynamicShortcuts.none { it.id == "chosen-chat-$direct" })
                val published = requireNotNull(manager.dynamicShortcuts.first { it.id == key }.intent)
                open(direct)
                see("Direct$marker")
                targetContext.startActivity(published.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                see("Earlier$marker")
                click("More options")
                click("Remove launcher shortcut")
                eventually("removed group shortcut") { manager.dynamicShortcuts.none { it.id == key } }
            } else {
                click("Later$marker", long = true)
                see("1")
                click("More options")
                click("Select all")
                see("2")
                click("More options")
                click("Copy transcript")
                val clipboard = requireNotNull(targetContext.getSystemService(ClipboardManager::class.java))
                eventually("chronological attributed system clipboard transcript") {
                    val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    Regex("""\[[^\]]+\] [^\n]+: Earlier$marker\s+\[[^\]]+\] You: Later$marker""").containsMatchIn(text)
                }
            }
        }
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("chatTest", result.exceptionOrNull()?.stackTraceToString() ?: "PASS")
        })
    }
}
