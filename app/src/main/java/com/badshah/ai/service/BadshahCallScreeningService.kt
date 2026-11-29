package com.badshah.ai.service

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.SmsManager
import com.badshah.ai.core.CallDesk
import com.badshah.ai.data.Prefs
import com.badshah.ai.data.Store

/**
 * Incoming calls: announces the caller (CallDesk) and optionally answers with a greeting if you do not pick up.
 * Busy mode additionally silences the ring, logs the caller and optionally SMSes them.
 */
class BadshahCallScreeningService : CallScreeningService() {

    override fun onScreenCall(details: Call.Details) {
        val prefs = Prefs(this)
        val incoming = Build.VERSION.SDK_INT < 29 || details.callDirection == Call.Details.DIRECTION_INCOMING
        if (!incoming) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        val number = details.handle?.schemeSpecificPart ?: ""
        val name = lookupName(number)

        if (!prefs.busyMode) {
            // normal ringing: allow the call, then announce who is calling / arm the receptionist
            respondToCall(details, CallResponse.Builder().build())
            CallDesk.onIncoming(applicationContext, number, name)
            return
        }

        val store = Store.get(this)
        val now = System.currentTimeMillis()
        val recent = number.isNotBlank() && store.list("call", 20).any { it.body == number && now - it.ts < 600_000 }

        store.add("call", name ?: number.ifBlank { "Unknown" }, number)
        Notifs.post(this, (now % 100000).toInt(), "Busy mode: missed call", "${name ?: number.ifBlank { "Unknown number" }} ne call kiya")

        if (prefs.busySms && number.isNotBlank() && !recent &&
            checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            try {
                @Suppress("DEPRECATION")
                val sm = if (Build.VERSION.SDK_INT >= 31) getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                sm.sendTextMessage(number, null, prefs.busySmsText, null, null)
            } catch (e: Exception) { /* SMS is best-effort */ }
        }
        respondToCall(details, CallResponse.Builder().setSilenceCall(true).build())
        CallDesk.onIncoming(applicationContext, number, name)
    }

    private fun lookupName(number: String): String? {
        if (number.isBlank() || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }
}
