package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MetronomeRenderer(private val onBeat: (isAccent: Boolean) -> Unit) {
    private val bpmPresets = intArrayOf(60, 72, 88, 104, 120, 144, 168, 0)
    private var presetIdx = 2
    private var startMs = 0L
    private var lastBeatIndex = -1L
    private var pulseFlash = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.argb(95, 232, 206, 146)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.argb(145, 232, 206, 146)
    }
    private val rodPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#E8CA82")
    }
    private val bobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bobCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#BE123C") }
    private val pulseRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.parseColor("#FDE68A") }
    private val bpmTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF7E4"); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 232, 206, 146); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.14f
    }
    private val beatDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private var cx = 0f; private var cy = 0f; private var radius = 0f

    fun onEnter() { startMs = SystemClock.elapsedRealtime(); lastBeatIndex = -1L }
    fun cycleBpm() { presetIdx = (presetIdx + 1) % bpmPresets.size; startMs = SystemClock.elapsedRealtime(); lastBeatIndex = -1L; pulseFlash = 0.8f }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx; this.cy = cy; this.radius = radius
        bgPaint.shader = RadialGradient(
            cx, cy - radius * 0.1f, radius * 1.15f,
            intArrayOf(Color.parseColor("#2A221A"), Color.parseColor("#14110E"), Color.parseColor("#060504")),
            floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP
        )
        bezelPaint.strokeWidth = radius * 0.064f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(Color.parseColor("#FFF6DE"), Color.parseColor("#D4AF5A"), Color.parseColor("#6B4F1F"), Color.parseColor("#EAD196")),
            floatArrayOf(0f, 0.35f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        glarePaint.shader = RadialGradient(0f, 0f, radius * 0.56f, intArrayOf(Color.argb(60, 255, 251, 235), Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        arcPaint.strokeWidth = radius * 0.022f; tickPaint.strokeWidth = radius * 0.022f
        rodPaint.strokeWidth = radius * 0.036f; pulseRingPaint.strokeWidth = radius * 0.038f
        bpmTextPaint.textSize = radius * 0.28f; subTextPaint.textSize = radius * 0.135f
        val ar = radius * 0.72f
        arcRect.set(cx - ar, cy + radius * 0.58f - ar, cx + ar, cy + radius * 0.58f + ar)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        if (startMs == 0L) onEnter()
        val bpm = bpmPresets[presetIdx]
        val pivotY = cy + radius * 0.58f
        val rodLen = radius * 1.12f

        var angleDeg = 0f
        var activeBeatInBar = -1
        if (bpm > 0) {
            val beatPos = (now - startMs).coerceAtLeast(0L).toDouble() / (60000.0 / bpm)
            val beatIdx = beatPos.toLong()
            activeBeatInBar = (beatIdx % 4L).toInt()
            if (beatIdx != lastBeatIndex) {
                lastBeatIndex = beatIdx
                pulseFlash = 1f
                onBeat(activeBeatInBar == 0)
            }
            angleDeg = (sin(beatPos * PI - PI * 0.5) * 30.0).toFloat()
        }
        pulseFlash = (pulseFlash - 0.08f).coerceAtLeast(0f)

        canvas.save(); canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawArc(arcRect, -124f, 68f, false, arcPaint)
        for (i in -3..3) {
            val a = Math.toRadians(i * 10.0 - 90.0)
            canvas.drawLine(cx + cos(a).toFloat() * radius * 0.66f, pivotY + sin(a).toFloat() * radius * 0.66f, cx + cos(a).toFloat() * radius * 0.76f, pivotY + sin(a).toFloat() * radius * 0.76f, tickPaint)
        }

        canvas.save(); canvas.translate(cx, pivotY); canvas.rotate(angleDeg)
        canvas.drawLine(0f, 0f, 0f, -rodLen, rodPaint)
        val bobY = -rodLen * 0.74f; val bobR = radius * 0.135f
        bobPaint.shader = RadialGradient(-bobR * 0.3f, bobY - bobR * 0.3f, bobR * 1.4f, intArrayOf(Color.parseColor("#FFF4D2"), Color.parseColor("#C9A255"), Color.parseColor("#5A421A")), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, bobY, bobR, bobPaint); canvas.drawCircle(0f, bobY, bobR * 0.45f, bobCorePaint)
        canvas.restore()

        val dotY = cy + radius * 0.70f
        for (i in 0 until 4) {
            val dx = cx + (i - 1.5f) * radius * 0.22f
            val isOn = (i == activeBeatInBar)
            beatDotPaint.color = if (isOn) (if (i == 0) Color.parseColor("#F43F5E") else Color.parseColor("#FDE68A")) else Color.argb(75, 232, 206, 146)
            canvas.drawCircle(dx, dotY, if (isOn) radius * 0.056f else radius * 0.036f, beatDotPaint)
        }

        canvas.drawText(if (bpm > 0) bpm.toString() else "OFF", cx, cy - radius * 0.40f, bpmTextPaint)
        canvas.drawText("BPM", cx, cy - radius * 0.24f, subTextPaint)

        if (pulseFlash > 0.02f) {
            pulseRingPaint.alpha = (pulseFlash * 170f).toInt()
            canvas.drawCircle(cx, cy, radius * 0.94f, pulseRingPaint)
        }
        canvas.save(); canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore(); canvas.restore()
        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }
}
