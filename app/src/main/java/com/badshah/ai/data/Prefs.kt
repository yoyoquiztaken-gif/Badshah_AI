package com.badshah.ai.data

import android.content.Context
import android.content.SharedPreferences
import kotlin.reflect.KProperty

class PrefDelegate<T>(private val sp: SharedPreferences, private val key: String, private val def: T) {
    @Suppress("UNCHECKED_CAST")
    operator fun getValue(thisRef: Any?, p: KProperty<*>): T = when (def) {
        is Boolean -> sp.getBoolean(key, def) as T
        is Float -> sp.getFloat(key, def) as T
        is String -> (sp.getString(key, def) ?: def) as T
        else -> def
    }

    operator fun setValue(thisRef: Any?, p: KProperty<*>, v: T) {
        val e = sp.edit()
        when (v) {
            is Boolean -> e.putBoolean(key, v)
            is Float -> e.putFloat(key, v)
            is String -> e.putString(key, v)
            else -> {}
        }
        e.apply()
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("badshah_prefs", Context.MODE_PRIVATE)

    var owner by PrefDelegate(sp, "owner", "Sir")
    var lang by PrefDelegate(sp, "lang", "hi-IN")
    var countryCode by PrefDelegate(sp, "cc", "91")

    // Voice
    var speakReplies by PrefDelegate(sp, "speakReplies", true)
    var ttsRate by PrefDelegate(sp, "ttsRate", 1.0f)
    var ttsVolume by PrefDelegate(sp, "ttsVolume", 1.0f)
    var wakeWord by PrefDelegate(sp, "wakeWord", true)
    var floatingOrb by PrefDelegate(sp, "floatingOrb", true)

    // Notifications / WhatsApp
    var autoRead by PrefDelegate(sp, "autoRead", true)
    var readGroups by PrefDelegate(sp, "readGroups", false)
    var privacyMode by PrefDelegate(sp, "privacyMode", false)
    var silentMode by PrefDelegate(sp, "silentMode", false)
    var onlyContacts by PrefDelegate(sp, "onlyContacts", "")
    var readApps by PrefDelegate(sp, "readApps", "com.whatsapp,com.whatsapp.w4b")

    // Busy mode / receptionist
    var busyMode by PrefDelegate(sp, "busyMode", false)
    var busySms by PrefDelegate(sp, "busySms", false)
    var busySmsText by PrefDelegate(
        sp, "busySmsText",
        "Namaste! Main abhi busy hoon. Zaroori ho to message chhod dijiye, main jaldi wapas contact karunga. - BADSHAH AI"
    )

    // Male voice
    var ttsPitch by PrefDelegate(sp, "ttsPitch", 0.85f)
    var voiceName by PrefDelegate(sp, "voiceName", "")

    // Calls
    var announceCaller by PrefDelegate(sp, "announceCaller", true)
    var callSim by PrefDelegate(sp, "callSim", "1")
    var announceMissed by PrefDelegate(sp, "announceMissed", true)
    // Call uthana band: Badshah kabhi call receive nahi karta. Miss hone par sirf caller ko SMS (optional) + aapko notification.
    var missedCallSms by PrefDelegate(sp, "missedCallSms", false)
    var missedCallSmsText by PrefDelegate(
        sp, "missedCallSmsText",
        "Namaste! Manmohan sir abhi call nahi utha paaye. Kripya WhatsApp par apna voice message bhej dijiye, wo jaldi sunenge. - BADSHAH AI"
    )

    // Automation
    var batteryAlerts by PrefDelegate(sp, "batteryAlerts", true)
    var autoSendWa by PrefDelegate(sp, "autoSendWa", true)
    var confirmReply by PrefDelegate(sp, "confirmReply", false)

    // Optional online brain (free Gemini API key, user supplied)
    var geminiKey by PrefDelegate(sp, "geminiKey", "")
}
