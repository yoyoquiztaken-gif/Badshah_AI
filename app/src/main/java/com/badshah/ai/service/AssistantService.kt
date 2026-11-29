package com.badshah.ai.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.badshah.ai.MainActivity
import com.badshah.ai.core.Assistant
import com.badshah.ai.ui.OrbState
import com.badshah.ai.ui.OrbView
import kotlin.math.abs

/**
 * Foreground microphone service: "Hey Badshah" wake loop + floating orb.
 * The persistent notification is the mic indicator. If ColorOS kills this service, the wake word is OFF - the app never pretends otherwise.
 */
class AssistantService : Service() {

    companion object {
        const val ACTION_STOP = "com.badshah.ai.STOP"
        const val ACTION_LISTEN = "com.badshah.ai.LISTEN"
        var running by mutableStateOf(false)
        @Volatile var instance: AssistantService? = null

        fun start(ctx: Context): Boolean {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
            ContextCompat.startForegroundService(ctx, Intent(ctx, AssistantService::class.java))
            return true
        }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, AssistantService::class.java)) }
        fun showOrb() { Assistant.main.post { instance?.addOrb() } }
        fun refreshOrb() { Assistant.main.post { instance?.let { if (Assistant.prefs.floatingOrb) it.addOrb() else it.removeOrb() } } }
    }

    private var orbView: OrbView? = null
    private var battery: BatteryWatcher? = null
    private var wm: WindowManager? = null
    private val orbListener: (OrbState) -> Unit = { s -> orbView?.state = s }
    private val levelListener: (Float) -> Unit = { l -> orbView?.level = l }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Assistant.init(this)
        instance = this
        Notifs.ensure(this)
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        running = true
        wm = getSystemService(WindowManager::class.java)
        Assistant.orbListeners.add(orbListener)
        Assistant.levelListeners.add(levelListener)
        if (Assistant.prefs.floatingOrb) addOrb()
        if (Assistant.prefs.wakeWord) Assistant.startWake()
        battery = BatteryWatcher(this).also { it.register() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_LISTEN -> Assistant.listenCommand()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        battery?.unregister()
        battery = null
        Assistant.stopWake()
        Assistant.orbListeners.remove(orbListener)
        Assistant.levelListeners.remove(levelListener)
        removeOrb()
        running = false
        instance = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val listen = PendingIntent.getService(this, 2, Intent(this, AssistantService::class.java).setAction(ACTION_LISTEN), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, AssistantService::class.java).setAction(ACTION_STOP), flags)
        val text = if (Assistant.prefs.wakeWord) "Mic ON: 'Hey Badshah' sun raha hoon" else "Floating orb active (mic sirf listen karte waqt)"
        @Suppress("DEPRECATION")
        return Notification.Builder(this, Notifs.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("BADSHAH AI")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_btn_speak_now, "Listen", listen)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .build()
    }

    // ---------- floating orb ----------
    fun addOrb() {
        if (orbView != null) return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Floating orb ke liye Overlay permission allow kijiye.", Toast.LENGTH_LONG).show()
            return
        }
        val dm = resources.displayMetrics
        val size = (84 * dm.density).toInt()
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dm.widthPixels - size) / 2
            y = (dm.heightPixels * 0.80f).toInt()
        }
        val v = OrbView(this)
        v.state = Assistant.orb

        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                startActivity(Intent(this@AssistantService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            }
            override fun onLongPress(e: MotionEvent) { Assistant.listenCommand() }
            override fun onDoubleTap(e: MotionEvent): Boolean { removeOrb(); return true }
        })
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        v.setOnTouchListener { _, ev ->
            gd.onTouchEvent(ev)
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = ev.rawX; ty = ev.rawY }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - tx
                    val dy = ev.rawY - ty
                    if (abs(dx) > 12 || abs(dy) > 12) {
                        lp.x = (sx + dx).toInt().coerceIn(0, dm.widthPixels - size)
                        lp.y = (sy + dy).toInt().coerceIn(0, dm.heightPixels - size)
                        try { wm?.updateViewLayout(v, lp) } catch (e: Exception) {}
                    }
                }
            }
            true
        }
        try {
            wm?.addView(v, lp)
            orbView = v
        } catch (e: Exception) {
            Toast.makeText(this, "Orb nahi dikh paya: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun removeOrb() {
        orbView?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
        orbView = null
    }
}
