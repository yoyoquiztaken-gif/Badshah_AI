package com.badshah.ai.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.badshah.ai.core.Assistant

/** Speaks on its own when the battery is low (20/10/5 %) or full while charging. Runs while the Assistant service is ON. */
class BatteryWatcher(private val ctx: Context) : BroadcastReceiver() {
    private val thresholds = listOf(20, 10, 5)
    private var first = true
    private var lastLow = 101      // lowest threshold already announced
    private var fullSaid = false
    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        ContextCompat.registerReceiver(ctx, this, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun unregister() {
        if (!registered) return
        registered = false
        try { ctx.unregisterReceiver(this) } catch (e: Exception) { }
    }

    override fun onReceive(c: Context, i: Intent) {
        val raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (raw < 0 || scale <= 0) return
        val level = raw * 100 / scale
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val full = level >= 100 || status == BatteryManager.BATTERY_STATUS_FULL
        val stage = thresholds.filter { level <= it }.minOrNull() ?: 101

        if (first) {                       // first (sticky) reading: remember state, stay silent
            first = false
            lastLow = if (plugged) 101 else stage
            fullSaid = plugged && full
            return
        }
        if (!Assistant.prefs.batteryAlerts) return
        val owner = Assistant.prefs.owner

        if (plugged) {
            lastLow = 101
            if (full && !fullSaid) {
                fullSaid = true
                Assistant.announce("$owner, battery full ho gayi hai, 100 percent. Charger nikaal dijiye.")
            } else if (level < 95) fullSaid = false
        } else {
            fullSaid = false
            if (stage < lastLow) {
                lastLow = stage
                Assistant.announce("$owner, battery sirf $level percent bachi hai. Charger laga dijiye.")
            } else if (level > 25) lastLow = 101
        }
    }
}
