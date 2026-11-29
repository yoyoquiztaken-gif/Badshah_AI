package com.badshah.ai.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.badshah.ai.core.AutoSend

/**
 * 1) Lock fallback (GLOBAL_ACTION_LOCK_SCREEN).
 * 2) WhatsApp auto-send: only while AutoSend is armed (right after Badshah opened a chat with the text filled in),
 *    it looks for WhatsApp's Send button and taps it. Restricted to WhatsApp packages in accessibility_config.xml.
 */
class BadshahAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var instance: BadshahAccessibilityService? = null
    }

    private val h = Handler(Looper.getMainLooper())

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !AutoSend.isArmed()) return
        val pkg = event.packageName?.toString() ?: return
        if (!pkg.startsWith("com.whatsapp")) return
        val root = rootInActiveWindow ?: return
        val send = findSend(root, pkg) ?: return
        if (tap(send)) {
            AutoSend.sent()
            // leave the chat: back to the home screen so the phone is not stuck inside WhatsApp
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 900)
        }
    }

    private fun findSend(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull { it.isVisibleToUser }?.let { return it }
        // fallback for WhatsApp versions that changed the id: button whose description is exactly "Send"
        for (label in listOf("Send", "भेजें", "भेजो")) {
            root.findAccessibilityNodeInfosByText(label).firstOrNull {
                it.isVisibleToUser && it.contentDescription?.toString()?.trim().equals(label, ignoreCase = true)
            }?.let { return it }
        }
        return null
    }

    private fun tap(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }
}
