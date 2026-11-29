package com.badshah.ai.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

/** Siri-style orb: a glass sphere with flowing, screen-blended colour blobs. Used on Home and in the floating overlay. */
class OrbView(ctx: Context) : View(ctx) {
    var state: OrbState = OrbState.IDLE
    var level: Float = 0f

    private val twoPi = (2 * PI).toFloat()
    private var phase = 0f
    private var lv = 0f
    private var last = 0L

    private fun alpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private val saffron = 0xFFF59E0B.toInt()
    private val red = 0xFFEF4444.toInt()
    private val normal = intArrayOf(0xFFF59E0B.toInt(), 0xFFFFC857.toInt(), 0xFF2B7FD4.toInt(), 0xFF5AD1FF.toInt(), 0xFFFF7A18.toInt())
    private val error = intArrayOf(0xFFEF4444.toInt(), 0xFFFF8A65.toInt(), 0xFFB71C1C.toInt(), 0xFFFFB74D.toInt(), 0xFFEF4444.toInt())

    private fun makeBlobs(cols: IntArray): List<Paint> = cols.map { col ->
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(alpha(col, 235), alpha(col, 120), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
    }

    private val blobsNormal = makeBlobs(normal)
    private val blobsError = makeBlobs(error)

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0x88FFFFFF.toInt() }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val rect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private var bigR = 0f

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); last = 0L; anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        cx = w / 2f
        cy = h / 2f
        r = min(w, h) / 2f
        bigR = r * 0.60f
        glowPaint.shader = RadialGradient(
            cx, cy, r, intArrayOf(alpha(saffron, 110), alpha(0xFF2B7FD4.toInt(), 70), 0),
            floatArrayOf(0.45f, 0.75f, 1f), Shader.TileMode.CLAMP
        )
        basePaint.shader = RadialGradient(
            cx, cy, bigR, intArrayOf(0xFF0B2545.toInt(), 0xFF07111F.toInt()), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        edgePaint.shader = RadialGradient(
            cx, cy, bigR, intArrayOf(0, 0, 0x66FFFFFF), floatArrayOf(0f, 0.78f, 1f), Shader.TileMode.CLAMP
        )
        hiPaint.shader = RadialGradient(
            cx - bigR * 0.35f, cy - bigR * 0.5f, bigR * 0.6f, intArrayOf(0x88FFFFFF.toInt(), 0), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(c: Canvas) {
        if (r <= 0f) return
        val now = System.nanoTime()
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
        last = now
        lv += (level - lv) * 0.18f
        val st = state

        val speed = when (st) {
            OrbState.IDLE -> 0.35f
            OrbState.LISTENING -> 0.9f + lv * 1.6f
            OrbState.THINKING -> 2.6f
            OrbState.SPEAKING -> 1.4f
            OrbState.ERROR -> 0.8f
        }
        phase += dt * speed

        val amp = when (st) {
            OrbState.IDLE -> 0.28f
            OrbState.LISTENING -> 0.30f + 0.25f * lv
            OrbState.THINKING -> 0.20f
            OrbState.SPEAKING -> 0.30f + 0.12f * sin(phase * 3f)
            OrbState.ERROR -> 0.20f
        }
        val scale = when (st) {
            OrbState.IDLE -> 1f + 0.03f * sin(phase * 2f)
            OrbState.LISTENING -> 1f + 0.10f * lv
            OrbState.SPEAKING -> 1f + 0.06f * sin(phase * 4f)
            OrbState.THINKING -> 1f
            OrbState.ERROR -> 1f + 0.03f * sin(phase * 8f)
        }
        val sR = bigR * scale
        val accent = if (st == OrbState.ERROR) red else saffron

        // outer glow
        glowPaint.alpha = if (st == OrbState.IDLE) 150 else 255
        c.drawCircle(cx, cy, r, glowPaint)

        // listening ripples
        if (st == OrbState.LISTENING) {
            for (i in 0..2) {
                val q = (phase * 0.18f + i / 3f) % 1f
                ringPaint.color = alpha(accent, ((1f - q) * 170).toInt())
                c.drawCircle(cx, cy, sR + (r - sR) * q, ringPaint)
            }
        }

        // glass sphere with flowing colour
        c.save()
        path.reset()
        path.addCircle(cx, cy, sR, Path.Direction.CW)
        c.clipPath(path)
        c.drawCircle(cx, cy, sR, basePaint)
        val blobs = if (st == OrbState.ERROR) blobsError else blobsNormal
        for (i in blobs.indices) {
            val dir = if (i % 2 == 0) 1f else -1f
            val a = phase * (0.6f + 0.37f * i) * dir + i * twoPi / blobs.size
            val bx = cx + amp * sR * cos(a)
            val by = cy + amp * sR * sin(a * 1.27f + i)
            val br = sR * (0.62f + 0.10f * sin(phase * 0.9f + i * 1.7f)) * (if (st == OrbState.THINKING) 0.85f else 1f)
            c.save()
            c.translate(bx, by)
            c.scale(br, br)
            c.drawCircle(0f, 0f, 1f, blobs[i])
            c.restore()
        }
        c.drawCircle(cx, cy, sR, edgePaint)
        c.drawCircle(cx, cy, sR, hiPaint)
        c.restore()
        c.drawCircle(cx, cy, sR, rimPaint)

        // thinking: orbiting arcs
        if (st == OrbState.THINKING) {
            arcPaint.color = alpha(accent, 210)
            rect.set(cx - sR * 1.14f, cy - sR * 1.14f, cx + sR * 1.14f, cy + sR * 1.14f)
            val base = Math.toDegrees(phase.toDouble()).toFloat()
            for (i in 0..2) c.drawArc(rect, base + i * 120f, 70f, false, arcPaint)
        }
    }
}
