package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zen Box-Breathing Aurora Orb (Pure Kotlin, Zero External Dependencies).
 *
 * - Guides calm 4-4-4-4 box breathing (4s IN -> 4s HOLD -> 4s OUT -> 4s REST).
 * - Smoothly expands & glows luminous aurora teal on inhale, contracts & cools to deep
 *   serene indigo on exhale, with a delicate glowing perimeter arc tracking each 4s phase.
 * - Optional gentle haptic pulse at each 4-second phase transition (toggled via Single Tap).
 */
class ZenOrbRenderer(private val onPhaseTick: () -> Unit) {

    companion object {
        private const val PHASE_MS = 4000L
        private const val CYCLE_MS = PHASE_MS * 4L
    }

    var hapticCueEnabled: Boolean = true
        private set

    private var startElapsedMs: Long = 0L
    private var lastPhaseIndex: Int = -1
    private var tapFeedbackAlpha: Float = 0f

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(95, 165, 243, 252)
    }
    private val progressArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#A5F3FC")
    }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
    }
    private val cueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 240, 253, 250)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.14f
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 165, 243, 252)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }

    private val arcRect = RectF()
    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        startElapsedMs = SystemClock.elapsedRealtime()
        lastPhaseIndex = 0
    }

    fun toggleHapticCue() {
        hapticCueEnabled = !hapticCueEnabled
        tapFeedbackAlpha = 1f
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        ringPaint.strokeWidth = radius * 0.025f
        progressArcPaint.strokeWidth = radius * 0.048f
        cueTextPaint.textSize = radius * 0.28f
        subTextPaint.textSize = radius * 0.19f

        haloPaint.shader = RadialGradient(
            cx, cy, radius * 1.18f,
            intArrayOf(
                Color.argb(115, 45, 212, 191),
                Color.argb(45, 99, 102, 241),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.76f, 0.90f, 1.0f),
            Shader.TileMode.CLAMP
        )

        basePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.parseColor("#134E4A"),
                Color.parseColor("#1E1B4B"),
                Color.parseColor("#090D1F")
            ),
            floatArrayOf(0.0f, 0.62f, 1.0f),
            Shader.TileMode.CLAMP
        )

        auroraPaint.shader = RadialGradient(
            0f, 0f, radius * 0.85f,
            intArrayOf(
                Color.argb(185, 45, 212, 191),
                Color.argb(95, 129, 140, 248),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.0f, 0.52f, 1.0f),
            Shader.TileMode.CLAMP
        )

        specularPaint.shader = RadialGradient(
            0f, 0f, radius * 0.45f,
            intArrayOf(Color.argb(110, 240, 253, 250), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(150, 165, 243, 252),
            Color.argb(90, 167, 139, 250),
            Shader.TileMode.CLAMP
        )
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        if (startElapsedMs == 0L) onEnter()

        val elapsed = (now - startElapsedMs).coerceAtLeast(0L)
        val cyclePos = elapsed % CYCLE_MS
        val phaseIdx = (cyclePos / PHASE_MS).toInt().coerceIn(0, 3)
        val phaseFrac = (cyclePos % PHASE_MS).toFloat() / PHASE_MS.toFloat()

        val smoothT = (0.5 - 0.5 * cos(phaseFrac * PI)).toFloat()
        val breathLevel = when (phaseIdx) {
            0 -> smoothT
            1 -> 1f
            2 -> 1f - smoothT
            else -> 0f
        }

        if (phaseIdx != lastPhaseIndex) {
            lastPhaseIndex = phaseIdx
            if (hapticCueEnabled) {
                onPhaseTick()
            }
        }

        val cueLabel = when (phaseIdx) {
            0 -> "IN"
            1 -> "HOLD"
            2 -> "OUT"
            else -> "REST"
        }
        val secondsLeft = (4 - (phaseFrac * 4f).toInt()).coerceIn(1, 4)

        val breathScale = 0.89f + 0.11f * breathLevel
        val rNow = radius * breathScale

        haloPaint.alpha = (115 + (breathLevel * 125f).toInt()).coerceIn(100, 240)
        canvas.drawCircle(cx, cy, rNow * 1.15f, haloPaint)

        canvas.save()
        canvas.scale(breathScale, breathScale, cx, cy)
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, basePaint)

        val driftAng = (elapsed / 3200.0)
        val ax1 = cx + cos(driftAng).toFloat() * radius * 0.28f
        val ay1 = cy + sin(driftAng).toFloat() * radius * 0.28f
        auroraPaint.alpha = (135 + (breathLevel * 110f).toInt()).coerceIn(120, 245)
        canvas.save()
        canvas.translate(ax1, ay1)
        canvas.drawCircle(0f, 0f, radius * (0.68f + 0.22f * breathLevel), auroraPaint)
        canvas.restore()

        ringPaint.alpha = (55 + (breathLevel * 115f).toInt()).coerceIn(45, 175)
        canvas.drawCircle(cx, cy, radius * (0.42f + 0.28f * breathLevel), ringPaint)

        val cueY = cy - (cueTextPaint.descent() + cueTextPaint.ascent()) * 0.5f - radius * 0.09f
        canvas.drawText(cueLabel, cx, cueY, cueTextPaint)
        val subText = if (tapFeedbackAlpha > 0.05f) {
            tapFeedbackAlpha = (tapFeedbackAlpha - 0.025f).coerceAtLeast(0f)
            if (hapticCueEnabled) "PULSE ON" else "SILENT"
        } else {
            secondsLeft.toString()
        }
        val subY = cy + radius * 0.26f
        canvas.drawText(subText, cx, subY, subTextPaint)

        canvas.save()
        canvas.translate(
            cx - radius * 0.25f + tiltX * radius * 0.16f,
            cy - radius * 0.28f + tiltY * radius * 0.16f
        )
        canvas.drawCircle(0f, 0f, radius * 0.44f, specularPaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, rNow - 1f, rimPaint)
        val arcR = rNow - 1.2f
        arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
        canvas.drawArc(arcRect, -90f, phaseFrac * 360f, false, progressArcPaint)
    }
}
