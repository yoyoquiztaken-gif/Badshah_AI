package com.badshah.ai.core

import com.badshah.ai.service.BadshahAccessibilityService

/**
 * "Turant bhejo": after we open a WhatsApp chat with the text pre-filled, the Accessibility service taps WhatsApp's Send button.
 * Android has no other legal way to press Send in another app.
 */
object AutoSend {
    private const val WINDOW_MS = 15_000L

    @Volatile private var armedAt = 0L
    @Volatile private var target = ""
    @Volatile private var done = false

    private val timeout = Runnable {
        if (!done && armedAt != 0L) {
            armedAt = 0L
            Assistant.announce("Message likh diya hai par Send button nahi mila. Aap Send dabaiye.")
        }
    }

    fun serviceReady() = BadshahAccessibilityService.instance != null

    fun arm(name: String): Boolean {
        if (!Assistant.prefs.autoSendWa || !serviceReady()) return false
        target = name
        done = false
        armedAt = System.currentTimeMillis()
        Assistant.main.removeCallbacks(timeout)
        Assistant.main.postDelayed(timeout, WINDOW_MS)
        return true
    }

    fun isArmed() = !done && armedAt != 0L && System.currentTimeMillis() - armedAt < WINDOW_MS

    /** Called by the accessibility service right after it tapped Send. */
    fun sent() {
        if (done) return
        done = true
        armedAt = 0L
        Assistant.main.removeCallbacks(timeout)
        Assistant.announce("$target ko message bhej diya.")
    }
}
