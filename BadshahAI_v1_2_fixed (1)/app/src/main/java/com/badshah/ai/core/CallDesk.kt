package com.badshah.ai.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import com.badshah.ai.service.Notifs

/**
 * Incoming call helper. Badshah KABHI call receive / reject nahi karta.
 *  1) Bolta hai kaun call kar raha hai (naam ya number).
 *  2) Call miss ho jaye (aapne uthayi nahi, ring ke baad kat gayi) to history mein save + notification,
 *     aur agar Settings mein ON hai to caller ko SMS: "WhatsApp par voice message bhej dijiye".
 *
 * Android caller ki awaaz record nahi karne deta bina call uthaye, isliye voice message ka sahi tareeka
 * ya to WhatsApp voice note hai (upar wala SMS) ya aapke SIM ka carrier voicemail (Settings > Calls se kholein).
 */
object CallDesk {
    @Volatile private var token = 0

    private const val IDLE = 0
    private const val RINGING = 1
    private const val OFFHOOK = 2
    private const val MIN_RING_MS = 8_000L      // isse chhoti ring = caller ne khud kaat di, SMS nahi
    private const val MAX_WATCH_MS = 90_000L

    fun onIncoming(ctx: Context, number: String, name: String?) {
        Assistant.init(ctx)
        val p = Assistant.prefs
        val who = displayName(number, name)
        if (p.announceCaller) Assistant.announceCall("${p.owner}, $who ka call aa raha hai.")
        if (p.missedCallSms || p.announceMissed) watch(ctx, number, who)
    }

    fun displayName(number: String, name: String?): String = when {
        !name.isNullOrBlank() -> name
        number.isBlank() -> "Unknown number"
        else -> number.filter { it.isDigit() }.takeLast(10).toCharArray().joinToString(" ")
    }

    @SuppressLint("MissingPermission")
    private fun callState(ctx: Context): Int {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                @Suppress("DEPRECATION")
                return when (ctx.getSystemService(TelephonyManager::class.java).callState) {
                    TelephonyManager.CALL_STATE_RINGING -> RINGING
                    TelephonyManager.CALL_STATE_OFFHOOK -> OFFHOOK
                    else -> IDLE
                }
            }
        } catch (e: Exception) { }
        return when (ctx.getSystemService(AudioManager::class.java).mode) {
            AudioManager.MODE_RINGTONE -> RINGING
            AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION -> OFFHOOK
            else -> IDLE
        }
    }

    /** Sirf dekhta hai ki call utha li gayi ya miss hui. Call ko chhoota nahi. */
    private fun watch(ctx: Context, number: String, who: String) {
        val my = ++token
        val start = System.currentTimeMillis()
        lateinit var tick: Runnable
        tick = Runnable {
            if (my != token) return@Runnable                       // nayi call aa gayi, purani watch band
            val now = System.currentTimeMillis()
            when (callState(ctx)) {
                OFFHOOK -> return@Runnable                          // aapne utha li: kuch nahi karna
                RINGING -> if (now - start < MAX_WATCH_MS) Assistant.main.postDelayed(tick, 1000)
                else -> {
                    if (now - start >= MIN_RING_MS) onMissed(ctx, number, who)
                }
            }
        }
        // ring shuru hone mein thoda time lagta hai: pehla check 1.5 sec baad
        Assistant.main.postDelayed(tick, 1500)
    }

    private fun onMissed(ctx: Context, number: String, who: String) {
        val p = Assistant.prefs
        if (!p.busyMode) Assistant.store.add("call", who, number)   // busy mode mein screening service pehle hi likh chuki hai
        Notifs.post(ctx, 7002, "Missed call", "$who ka call miss ho gaya.")
        if (p.announceMissed) Assistant.announce("${p.owner}, $who ka call miss ho gaya.")
        if (p.missedCallSms && number.isNotBlank() &&
            ctx.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                val parts = sm.divideMessage(p.missedCallSmsText)
                sm.sendMultipartTextMessage(number, null, parts, null, null)
                Notifs.post(ctx, 7003, "SMS bheja", "$who ko voice message ke liye SMS bhej diya.")
            } catch (e: Exception) { /* SMS best-effort */ }
        }
    }
}
