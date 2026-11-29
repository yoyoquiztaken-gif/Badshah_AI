package com.badshah.ai.service

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.badshah.ai.core.Assistant

/** WhatsApp (and other chosen apps) auto-read. Only sees what Android exposes in the notification. */
class BadshahNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile var instance: BadshahNotificationListener? = null
        @Volatile var lastReply: Notification.Action? = null
        @Volatile var lastSender: String = ""

        /** Pehle padhe ja chuke messages ki chaabi: wahi message dobara na bole (WhatsApp notification baar-baar repost karta hai). */
        private val seen = object : LinkedHashMap<String, Long>(64, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 80
        }

        // WhatsApp ka apna call-notification text (sirf yahi pattern call maana jata hai, kisi ka "call me" jaisa message nahi)
        private val callRe = Regex(
            "^(incoming|missed|ongoing)\\s+(group\\s+)?(voice|video)?\\s*call|^(इनकमिंग|मिस्ड|मिस)",
            RegexOption.IGNORE_CASE
        )
        private val ignoreCallRe = Regex("^(ongoing|calling|connecting|reconnecting|ringing)|चल रही|कॉल कर रहा", RegexOption.IGNORE_CASE)
        private val missedRe = Regex("missed|मिस", RegexOption.IGNORE_CASE)
        private val countRe = Regex("^\\d+\\s+(new\\s+)?messages?(\\s+from.*)?$", RegexOption.IGNORE_CASE)
    }

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try { handle(sbn) } catch (e: Exception) { /* never crash the listener */ }
    }

    private fun isNoise(title: String, text: String): Boolean {
        if (text.equals("Checking for new messages", true)) return true
        if (title.equals("WhatsApp", true) && (countRe.matches(text) || text.contains("new messages", true))) return true
        return false
    }

    private class Msg(val sender: String, val text: String, val time: Long)

    /** MessagingStyle se sabse naya asli message. Jab WhatsApp ek chat ke kai messages ek saath dikhata hai, EXTRA_TEXT mein sirf "3 new messages" aata hai. */
    @Suppress("DEPRECATION")
    private fun latestMessage(ex: Bundle): Msg? {
        val arr = try { ex.getParcelableArray(Notification.EXTRA_MESSAGES) } catch (e: Exception) { null } ?: return null
        val last = arr.lastOrNull() as? Bundle ?: return null
        val txt = last.getCharSequence("text")?.toString()?.trim().orEmpty()
        if (txt.isEmpty()) return null
        val sender = last.getCharSequence("sender")?.toString()?.trim().orEmpty()
        return Msg(sender, txt, last.getLong("time", 0L))
    }

    private fun handle(sbn: StatusBarNotification) {
        Assistant.init(applicationContext)
        val prefs = Assistant.prefs
        val pkg = sbn.packageName
        val watched = prefs.readApps.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (pkg !in watched) return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val rawText = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty()) return

        val isWa = pkg.startsWith("com.whatsapp")
        val owner = prefs.owner

        // ---- WhatsApp call (incoming / missed) ----
        if (isWa && (n.category == Notification.CATEGORY_CALL || callRe.containsMatchIn(rawText))) {
            if (!ignoreCallRe.containsMatchIn(rawText)) handleCall(title, rawText, owner)
            return
        }

        val m = latestMessage(ex)
        val text = (m?.text ?: rawText)
        if (text.isEmpty() || isNoise(title, text)) return

        // dedupe: same message dobara nahi
        val key = if (m != null && m.time > 0) "$pkg|$title|${m.time}|${m.text}" else "$pkg|$title|$text"
        val now = System.currentTimeMillis()
        synchronized(seen) {
            val prev = seen[key]
            if (prev != null && (m != null && m.time > 0 || now - prev < 6000)) return
            seen[key] = now
        }

        val app = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
        val isGroup = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        // group mein title = group ka naam, bhejne wala alag hota hai
        val who = if (isGroup && !m?.sender.isNullOrBlank()) "${m!!.sender} (${title})" else title
        Assistant.store.add("notif", "$app • $who", if (prefs.privacyMode) "(privacy mode: hidden)" else text)

        val action = n.actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
        if (action != null) { lastReply = action; lastSender = title }

        if (!prefs.autoRead) return
        if (isGroup && !prefs.readGroups) return
        val only = prefs.onlyContacts.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (only.isNotEmpty() && only.none { title.lowercase().contains(it) }) return

        val kind = if (isWa) "WhatsApp message" else "$app notification"
        val spokenWho = if (isGroup && !m?.sender.isNullOrBlank()) "${m!!.sender}, $title group mein," else title
        val msg = if (prefs.privacyMode) "$owner, $title ka $kind aaya hai."
        else "$owner, $spokenWho ka $kind aaya hai. Usne likha hai: ${text.take(300)}"
        if (action != null && !prefs.privacyMode && !isGroup) {
            // read it out, wait 2 seconds, then the mic opens once: speak a reply, or stay silent to skip
            Assistant.announceThenListen(msg)
        } else {
            Assistant.announce(msg)
        }
    }

    private fun handleCall(title: String, text: String, owner: String) {
        val prefs = Assistant.prefs
        val missed = missedRe.containsMatchIn(text)
        val video = text.contains("video", true) || text.contains("वीडियो")
        val key = "call|$title|${if (missed) "m" else "i"}"
        val now = System.currentTimeMillis()
        synchronized(seen) {
            val prev = seen[key]
            if (prev != null && now - prev < 20_000) return      // ring ke dauran WhatsApp notification refresh karta hai
            seen[key] = now
        }
        val kind = if (video) "WhatsApp video call" else "WhatsApp call"
        if (missed) {
            Assistant.store.add("notif", "WhatsApp • $title", "Missed ${if (video) "video " else ""}call")
            if (prefs.announceMissed) Assistant.announce("$owner, $title ka $kind miss ho gaya.")
        } else if (prefs.announceCaller) {
            Assistant.announceCall("$owner, $title ka $kind aa raha hai.")
        }
    }
}
