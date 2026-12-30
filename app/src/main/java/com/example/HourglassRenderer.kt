package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

/**
 * 3D Flip-to-Reverse Golden Sand Hourglass (Zero Dependencies).
 * Flip your phone upside-down to smoothly reverse gravity and sand flow!
 * Single Tap cycles duration presets: 1m -> 3m -> 5m -> reset.
 */
class HourglassRenderer(private val onComplete: () -> Unit) {

    private val presetsSec = intArrayOf(60, 180, 300)
    private var presetIdx = 0
    private var progress = 0f // 0 = all sand in top (relative to orientation), 1 = all in bottom
    private var isFlipped = false
    private var finishedNotified = false
    private var lastFrameMs = 0L

    // Flowing sand grain stream pool (zero allocations in draw)
    private val grainCount = 26
    private val grainPhase = FloatArray(grainCount) { it.toFloat() / grainCount }
    private val grainJitter = FloatArray(grainCount) { sin(it * 7.3f) }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(38, 224, 242, 254)
    }
    private val glassOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(195, 243, 218, 160)
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#D4AF5A")
    }
    private val sandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FDE68A")
    }
    private val timeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FEF3C7")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val topBulbPath = Path()
    private val botBulbPath = Path()
    private val fullGlassPath = Path()
    private val capTopRect = RectF()
    private val capBotRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        lastFrameMs = SystemClock.elapsedRealtime()
    }

    fun cyclePresetOrReset() {
        if (progress > 0.05f && progress < 0.99f && !finishedNotified) {
            presetIdx = (presetIdx + 1) % presetsSec.size
        } else if (finishedNotified) {
            presetIdx = (presetIdx + 1) % presetsSec.size
        }
        progress = if (isFlipped) 1f else 0f
        finishedNotified = false
        lastFrameMs = SystemClock.elapsedRealtime()
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        bgPaint.shader = RadialGradient(
            cx, cy - radius * 0.1f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#2A1F14"),
                Color.parseColor("#14100C"),
                Color.parseColor("#060504")
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        sandPaint.shader = LinearGradient(
            cx - radius * 0.45f, cy - radius * 0.6f, cx + radius * 0.45f, cy + radius * 0.6f,
            Color.parseColor("#FDE68A"),
            Color.parseColor("#B45309"),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.062f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF6DE"),
                Color.parseColor("#D4AF5A"),
                Color.parseColor("#6B4F1F"),
                Color.parseColor("#EAD196")
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.56f,
            intArrayOf(Color.argb(66, 255, 251, 235), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        glassOutlinePaint.strokeWidth = radius * 0.032f
        timeTextPaint.textSize = radius * 0.19f

        val hw = radius * 0.44f
        val hh = radius * 0.62f
        val neck = radius * 0.06f

        topBulbPath.reset()
        topBulbPath.moveTo(cx - hw, cy - hh)
        topBulbPath.lineTo(cx + hw, cy - hh)
        topBulbPath.cubicTo(cx + hw, cy - hh * 0.28f, cx + neck, cy - hh * 0.16f, cx + neck, cy)
        topBulbPath.lineTo(cx - neck, cy)
        topBulbPath.cubicTo(cx - neck, cy - hh * 0.16f, cx - hw, cy - hh * 0.28f, cx - hw, cy - hh)
        topBulbPath.close()

        botBulbPath.reset()
        botBulbPath.moveTo(cx - neck, cy)
        botBulbPath.lineTo(cx + neck, cy)
        botBulbPath.cubicTo(cx + neck, cy + hh * 0.16f, cx + hw, cy + hh * 0.28f, cx + hw, cy + hh)
        botBulbPath.lineTo(cx - hw, cy + hh)
        botBulbPath.cubicTo(cx - hw, cy + hh * 0.28f, cx - neck, cy + hh * 0.16f, cx - neck, cy)
        botBulbPath.close()

        fullGlassPath.reset()
        fullGlassPath.addPath(topBulbPath)
        fullGlassPath.addPath(botBulbPath)

        val capW = hw * 1.18f
        val capH = radius * 0.085f
        capTopRect.set(cx - capW, cy - hh - capH * 0.8f, cx + capW, cy - hh + capH * 0.2f)
        capBotRect.set(cx - capW, cy + hh - capH * 0.2f, cx + capW, cy + hh + capH * 0.8f)
    }

    fun draw(canvas: Canvas, clipPath: Path, rawGy: Float, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrameMs == 0L) 0.033f else ((now - lastFrameMs) / 1000f).coerceIn(0.005f, 0.1f)
        lastFrameMs = now

        // Upside-down phone flips sand gravity!
        val flippedNow = rawGy < -2.2f
        if (flippedNow != isFlipped) {
            isFlipped = flippedNow
            finishedNotified = false
        }

        val durationSec = presetsSec[presetIdx].toFloat()
        val delta = dt / durationSec
        if (!isFlipped) {
            progress = (progress + delta).coerceIn(0f, 1f)
            if (progress >= 1f && !finishedNotified) {
                finishedNotified = true
                onComplete()
            }
        } else {
            progress = (progress - delta).coerceIn(0f, 1f)
            if (progress <= 0f && !finishedNotified) {
                finishedNotified = true
                onComplete()
            }
        }

        val flowing = if (!isFlipped) progress < 0.999f else progress > 0.001f
        val hh = radius * 0.62f

        // Chamber fill fractions
        val topFill = (1f - progress).coerceIn(0f, 1f)
        val botFill = progress.coerceIn(0f, 1f)

        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Subtle glass backdrop inside hourglass
        canvas.drawPath(fullGlassPath, glassFillPaint)

        // Top bulb golden sand
        if (topFill > 0.01f) {
            canvas.save()
            canvas.clipPath(topBulbPath)
            val topY = cy - topFill * hh * 0.92f
            canvas.drawRect(cx - radius * 0.5f, topY, cx + radius * 0.5f, cy, sandPaint)
            canvas.restore()
        }

        // Bottom bulb golden sand mound
        if (botFill > 0.01f) {
            canvas.save()
            canvas.clipPath(botBulbPath)
            val botBase = cy + hh
            val botH = botFill * hh * 0.90f
            val peakY = botBase - botH * 1.18f
            val mound = Path().apply {
                moveTo(cx - radius * 0.5f, botBase)
                lineTo(cx - radius * 0.5f, botBase - botH * 0.80f)
                quadTo(cx, peakY, cx + radius * 0.5f, botBase - botH * 0.80f)
                lineTo(cx + radius * 0.5f, botBase)
                close()
            }
            canvas.drawPath(mound, sandPaint)
            canvas.restore()
        }

        // Flowing animated sand grains through neck
        if (flowing) {
            val streamSpeed = 1.65f
            for (i in 0 until grainCount) {
                grainPhase[i] = (grainPhase[i] + dt * streamSpeed) % 1f
                val t = grainPhase[i]
                val gyPos = if (!isFlipped) {
                    cy + t * (hh * (1f - botFill * 0.72f))
                } else {
                    cy - t * (hh * (1f - topFill * 0.72f))
                }
                val gxPos = cx + grainJitter[i] * radius * 0.025f * (0.4f + t * 1.4f)
                grainPaint.alpha = (220 - abs(t - 0.5f) * 140).toInt().coerceIn(80, 235)
                canvas.drawCircle(gxPos, gyPos, radius * 0.018f, grainPaint)
            }
        }

        // Crisp hourglass outline + brass end caps
        canvas.drawPath(fullGlassPath, glassOutlinePaint)
        canvas.drawRoundRect(capTopRect, radius * 0.03f, radius * 0.03f, capPaint)
        canvas.drawRoundRect(capBotRect, radius * 0.03f, radius * 0.03f, capPaint)

        // Remaining time readout tucked cleanly at bottom rim
        val remainingSec = ((if (!isFlipped) 1f - progress else progress) * durationSec).toInt().coerceAtLeast(0)
        val mins = remainingSec / 60
        val secs = remainingSec % 60
        val label = String.format(Locale.US, "%d:%02d", mins, secs)
        canvas.drawText(label, cx, cy + radius * 0.85f, timeTextPaint)

        // Tilt specular sheen
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }
}
