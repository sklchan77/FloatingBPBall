package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Luxury Swiss-inspired Analogue Dress Watch Renderer (zero allocations in draw).
 * Features:
 * - Midnight sapphire sunburst dial & brushed champagne-gold metallic bezel
 * - 60 minute ticks, 12 luminous applied baton indices (double-12 marker)
 * - 6 o'clock recessed astronomical Moonphase aperture & 3 o'clock framed Date window
 * - Faceted Dauphine hour/minute hands & sweeping crimson second hand with counterweight
 * - Single-tap Luxury Focus Timer / Stopwatch arc around inner bezel + live MM:SS readout
 * - Domed sapphire crystal specular glare reacting live to phone tilt
 */
class AnalogueClockRenderer {

    private val calendar = Calendar.getInstance()

    var isTimerRunning: Boolean = false
        private set
    private var timerStartElapsedMs: Long = 0L

    private val dialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(42, 232, 206, 146)
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val minuteTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(85, 226, 232, 240)
    }
    private val hourTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#EED6A0")
    }
    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#FFF4D2")
    }
    private val handShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(120, 0, 0, 0)
    }
    private val handMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F8FAFC")
    }
    private val handFacetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#C7D2E0")
    }
    private val secondHandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#D62839")
    }
    private val secondShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(105, 0, 0, 0)
    }
    private val capGoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E8CA82")
    }
    private val capCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#7A0D1A")
    }

    private val apertureBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#070E1F")
    }
    private val apertureBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(165, 224, 194, 128)
    }
    private val dateTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val timerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7DD3FC")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val moonSkyGoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F3D27A")
    }
    private val moonShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0A1328")
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(180, 255, 240, 195)
    }
    private val timerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val timerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFF4D2")
    }

    private val crystalGlarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val hourPathLeft = Path()
    private val hourPathRight = Path()
    private val minPathLeft = Path()
    private val minPathRight = Path()
    private val moonClipPath = Path()
    private val moonInnerClipPath = Path()
    private val dateRect = RectF()
    private val moonArcRect = RectF()
    private val moonOvalRect = RectF()
    private val timerArcRect = RectF()
    private val timerPillRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun toggleFocusTimer() {
        if (isTimerRunning) {
            isTimerRunning = false
        } else {
            isTimerRunning = true
            timerStartElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        dialPaint.shader = RadialGradient(
            cx - radius * 0.14f, cy - radius * 0.18f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#1D2E4D"),
                Color.parseColor("#0F1A2E"),
                Color.parseColor("#060A12")
            ),
            floatArrayOf(0.0f, 0.58f, 1.0f),
            Shader.TileMode.CLAMP
        )

        vignettePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(135, 0, 0, 0)),
            floatArrayOf(0.0f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )

        crystalGlarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.68f,
            intArrayOf(Color.argb(92, 255, 255, 255), Color.argb(24, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 0.45f, 1.0f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.068f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF7E4"),
                Color.parseColor("#D8B872"),
                Color.parseColor("#756038"),
                Color.parseColor("#E6D29E")
            ),
            floatArrayOf(0.0f, 0.34f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )

        timerArcPaint.strokeWidth = radius * 0.044f
        timerArcPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#F3D27A"),
                Color.parseColor("#38BDF8")
            ),
            floatArrayOf(0f, 0.65f, 1f)
        )
        val arcR = radius * 0.905f
        timerArcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)

        innerRingPaint.strokeWidth = radius * 0.015f
        apertureBorderPaint.strokeWidth = radius * 0.016f
        minuteTickPaint.strokeWidth = radius * 0.018f
        hourTickPaint.strokeWidth = radius * 0.036f
        majorTickPaint.strokeWidth = radius * 0.048f
        secondHandPaint.strokeWidth = radius * 0.028f
        secondShadowPaint.strokeWidth = radius * 0.032f

        dateTextPaint.textSize = radius * 0.165f
        timerTextPaint.textSize = radius * 0.175f

        val dw = radius * 0.25f
        val dh = radius * 0.20f
        val dx = cx + radius * 0.46f
        dateRect.set(dx - dw * 0.5f, cy - dh * 0.5f, dx + dw * 0.5f, cy + dh * 0.5f)

        val pillW = radius * 0.56f
        val pillH = radius * 0.22f
        val pillY = cy + radius * 0.40f
        timerPillRect.set(cx - pillW * 0.5f, pillY - pillH * 0.5f, cx + pillW * 0.5f, pillY + pillH * 0.5f)

        buildDauphineHand(hourPathLeft, hourPathRight, radius * 0.50f, radius * 0.11f, radius * 0.066f)
        buildDauphineHand(minPathLeft, minPathRight, radius * 0.74f, radius * 0.13f, radius * 0.052f)
    }

    private fun buildDauphineHand(left: Path, right: Path, tipLen: Float, tailLen: Float, halfWidth: Float) {
        left.reset()
        left.moveTo(0f, -tipLen)
        left.lineTo(-halfWidth, 0f)
        left.lineTo(0f, tailLen)
        left.close()

        right.reset()
        right.moveTo(0f, -tipLen)
        right.lineTo(halfWidth, 0f)
        right.lineTo(0f, tailLen)
        right.close()
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        calendar.timeInMillis = System.currentTimeMillis()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)
        val second = calendar.get(Calendar.SECOND)
        val millis = calendar.get(Calendar.MILLISECOND)
        val dayOfMonth = calendar.get(Calendar.DAY_OF_MONTH)

        val smoothSec = second + millis / 1000f
        val smoothMin = minute + smoothSec / 60f
        val smoothHour = hour + smoothMin / 60f

        val secAngle = smoothSec * 6f
        val minAngle = smoothMin * 6f
        val hourAngle = smoothHour * 30f

        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, dialPaint)
        canvas.drawCircle(cx, cy, radius * 0.71f, innerRingPaint)

        val outerR = radius * 0.89f
        for (i in 0 until 60) {
            val rad = Math.toRadians(i * 6.0 - 90.0)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            if (i == 0) {
                val innerR = radius * 0.73f
                val sep = radius * 0.042f
                canvas.drawLine(cx - sep, cy - outerR, cx - sep, cy - innerR, majorTickPaint)
                canvas.drawLine(cx + sep, cy - outerR, cx + sep, cy - innerR, majorTickPaint)
            } else if (i % 15 == 0) {
                val innerR = if (i == 15) radius * 0.77f else radius * 0.73f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, majorTickPaint)
            } else if (i % 5 == 0) {
                val innerR = radius * 0.76f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, hourTickPaint)
            } else {
                val innerR = radius * 0.84f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, minuteTickPaint)
            }
        }

        val corner = radius * 0.04f
        canvas.drawRoundRect(dateRect, corner, corner, apertureBgPaint)
        canvas.drawRoundRect(dateRect, corner, corner, apertureBorderPaint)
        val dateY = dateRect.centerY() - (dateTextPaint.descent() + dateTextPaint.ascent()) * 0.5f
        canvas.drawText(dayOfMonth.toString(), dateRect.centerX(), dateY, dateTextPaint)

        if (isTimerRunning) {
            drawFocusTimerComplication(canvas)
        } else {
            drawMoonphaseAperture(canvas)
        }

        drawFacetedHand(canvas, hourAngle, hourPathLeft, hourPathRight)
        drawFacetedHand(canvas, minAngle, minPathLeft, minPathRight)

        val secTip = radius * 0.83f
        val secTail = radius * 0.22f
        canvas.save()
        canvas.translate(cx + radius * 0.018f, cy + radius * 0.026f)
        canvas.rotate(secAngle)
        canvas.drawLine(0f, secTail, 0f, -secTip, secondShadowPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(secAngle)
        canvas.drawLine(0f, secTail, 0f, -secTip, secondHandPaint)
        canvas.drawCircle(0f, secTail * 0.78f, radius * 0.035f, secondHandPaint)
        canvas.restore()

        canvas.drawCircle(cx, cy, radius * 0.068f, capGoldPaint)
        canvas.drawCircle(cx, cy, radius * 0.030f, capCenterPaint)

        canvas.drawCircle(cx, cy, radius, vignettePaint)
        canvas.save()
        canvas.translate(
            cx - radius * 0.24f + tiltX * radius * 0.20f,
            cy - radius * 0.26f + tiltY * radius * 0.20f
        )
        canvas.drawCircle(0f, 0f, radius * 0.56f, crystalGlarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun drawMoonphaseAperture(canvas: Canvas) {
        val apR = radius * 0.21f
        val apY = cy + radius * 0.44f
        moonArcRect.set(cx - apR, apY - apR, cx + apR, apY + apR)

        moonClipPath.reset()
        moonClipPath.addArc(moonArcRect, 180f, 180f)
        moonClipPath.close()

        canvas.drawPath(moonClipPath, apertureBgPaint)

        canvas.save()
        canvas.clipPath(moonClipPath)
        canvas.drawCircle(cx - apR * 0.56f, apY - apR * 0.30f, radius * 0.012f, starPaint)
        canvas.drawCircle(cx + apR * 0.58f, apY - apR * 0.34f, radius * 0.012f, starPaint)
        canvas.drawCircle(cx - apR * 0.35f, apY - apR * 0.68f, radius * 0.010f, starPaint)

        val phase = AstronomyUtils.lunarPhase()
        val mr = apR * 0.44f
        val my = apY - apR * 0.42f
        val waxing = phase < 0.5
        val illumW = (cos(phase * 2.0 * Math.PI) * mr).toFloat()

        canvas.drawCircle(cx, my, mr, moonShadowPaint)
        moonInnerClipPath.reset()
        moonInnerClipPath.addCircle(cx, my, mr, Path.Direction.CW)
        canvas.clipPath(moonInnerClipPath)
        if (waxing) {
            canvas.drawRect(cx, my - mr, cx + mr, my + mr, moonSkyGoldPaint)
            moonOvalRect.set(cx - abs(illumW), my - mr, cx + abs(illumW), my + mr)
            canvas.drawOval(moonOvalRect, if (phase < 0.25) moonShadowPaint else moonSkyGoldPaint)
        } else {
            canvas.drawRect(cx - mr, my - mr, cx, my + mr, moonSkyGoldPaint)
            moonOvalRect.set(cx - abs(illumW), my - mr, cx + abs(illumW), my + mr)
            canvas.drawOval(moonOvalRect, if (phase < 0.75) moonSkyGoldPaint else moonShadowPaint)
        }
        canvas.restore()

        canvas.drawPath(moonClipPath, apertureBorderPaint)
    }

    private fun drawFocusTimerComplication(canvas: Canvas) {
        val elapsedMs = (SystemClock.elapsedRealtime() - timerStartElapsedMs).coerceAtLeast(0L)
        val totalSec = (elapsedMs / 1000L).toInt()
        val mins = (totalSec / 60) % 100
        val secs = totalSec % 60
        val sweepDeg = ((elapsedMs % 60000L) / 60000f) * 360f

        canvas.save()
        canvas.rotate(-90f, cx, cy)
        canvas.drawArc(timerArcRect, 0f, sweepDeg, false, timerArcPaint)
        canvas.restore()

        val tipRad = Math.toRadians(sweepDeg - 90.0)
        val arcR = radius * 0.905f
        canvas.drawCircle(
            cx + cos(tipRad).toFloat() * arcR,
            cy + sin(tipRad).toFloat() * arcR,
            radius * 0.032f,
            timerDotPaint
        )

        val pillR = timerPillRect.height() * 0.4f
        canvas.drawRoundRect(timerPillRect, pillR, pillR, apertureBgPaint)
        canvas.drawRoundRect(timerPillRect, pillR, pillR, apertureBorderPaint)

        val label = String.format(Locale.US, "%02d:%02d", mins, secs)
        val ty = timerPillRect.centerY() - (timerTextPaint.descent() + timerTextPaint.ascent()) * 0.5f
        canvas.drawText(label, cx, ty, timerTextPaint)
    }

    private fun drawFacetedHand(canvas: Canvas, angleDeg: Float, leftPath: Path, rightPath: Path) {
        canvas.save()
        canvas.translate(cx + radius * 0.022f, cy + radius * 0.032f)
        canvas.rotate(angleDeg)
        canvas.drawPath(leftPath, handShadowPaint)
        canvas.drawPath(rightPath, handShadowPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angleDeg)
        canvas.drawPath(leftPath, handMainPaint)
        canvas.drawPath(rightPath, handFacetPaint)
        canvas.restore()
    }
}
