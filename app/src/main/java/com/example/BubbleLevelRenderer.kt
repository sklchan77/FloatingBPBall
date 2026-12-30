package com.example.floatingbpball

import android.graphics.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 3D Bullseye Optical Glass Spirit Level (Zero Dependencies).
 * Dark emerald fluid, concentric champagne-gold bullseye target rings,
 * haptic snap click at exact level (< 1.0 deg), single-tap numeric pitch/roll readout.
 */
class BubbleLevelRenderer(private val onLevelSnap: () -> Unit) {

    private var showNumeric = false
    private var wasLevel = false
    private var bx = 0f
    private var by = 0f

    private val fluidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(125, 232, 206, 146)
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(65, 232, 206, 146)
    }
    private val bubbleBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(215, 240, 253, 244)
    }
    private val bubbleSpecPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(210, 255, 255, 255)
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(210, 6, 18, 16)
    }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#ECFDF5")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun toggleNumeric() {
        showNumeric = !showNumeric
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        fluidPaint.shader = RadialGradient(
            cx, cy - radius * 0.1f, radius * 1.1f,
            intArrayOf(
                Color.parseColor("#0D5C46"),
                Color.parseColor("#07362A"),
                Color.parseColor("#031712")
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.068f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF4D8"),
                Color.parseColor("#C9A85F"),
                Color.parseColor("#5C4823"),
                Color.parseColor("#E3CB8E")
            ),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        vignettePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(145, 0, 0, 0)),
            floatArrayOf(0f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.65f,
            intArrayOf(Color.argb(72, 236, 253, 245), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        ringPaint.strokeWidth = radius * 0.022f
        crossPaint.strokeWidth = radius * 0.014f
        bubbleRimPaint.strokeWidth = radius * 0.024f
        pillTextPaint.textSize = radius * 0.19f

        val pw = radius * 1.24f
        val ph = radius * 0.30f
        val py = cy + radius * 0.56f
        pillRect.set(cx - pw * 0.5f, py - ph * 0.5f, cx + pw * 0.5f, py + ph * 0.5f)
    }

    fun draw(canvas: Canvas, clipPath: Path, rawGx: Float, rawGy: Float, rawGz: Float, tiltX: Float, tiltY: Float) {
        // Compute roll/pitch from gravity vector (air bubble rises opposite gravity!)
        val gNorm = hypot(rawGx, hypot(rawGy, rawGz)).coerceAtLeast(1f)
        val nx = (rawGx / gNorm).coerceIn(-1f, 1f)
        val ny = (rawGy / gNorm).coerceIn(-1f, 1f)

        val pitchDeg = Math.toDegrees(atan2(rawGy.toDouble(), hypot(rawGx, rawGz).toDouble())).toFloat()
        val rollDeg = Math.toDegrees(atan2(-rawGx.toDouble(), hypot(rawGy, rawGz).toDouble())).toFloat()
        val totalDeg = hypot(pitchDeg, rollDeg)
        val isLevel = totalDeg < 1.2f

        if (isLevel && !wasLevel) {
            onLevelSnap()
        }
        wasLevel = isLevel

        // Smooth liquid-damped bubble position
        val maxOff = radius * 0.64f
        val tx = (nx * 1.85f).coerceIn(-1f, 1f) * maxOff
        val ty = (-ny * 1.85f).coerceIn(-1f, 1f) * maxOff
        bx += (tx - bx) * 0.24f
        by += (ty - by) * 0.24f

        val dist = hypot(bx, by)
        if (dist > maxOff) {
            bx = bx / dist * maxOff
            by = by / dist * maxOff
        }

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Optical emerald fluid chamber
        canvas.drawCircle(cx, cy, radius, fluidPaint)

        // 2. Hairline crosshairs & concentric bullseye rings
        canvas.drawLine(cx - radius * 0.85f, cy, cx + radius * 0.85f, cy, crossPaint)
        canvas.drawLine(cx, cy - radius * 0.85f, cx, cy + radius * 0.85f, crossPaint)
        ringPaint.color = if (isLevel) Color.argb(235, 110, 231, 183) else Color.argb(130, 232, 206, 146)
        canvas.drawCircle(cx, cy, radius * 0.28f, ringPaint)
        ringPaint.color = Color.argb(90, 232, 206, 146)
        canvas.drawCircle(cx, cy, radius * 0.56f, ringPaint)

        // 3. Floating translucent air bubble
        val br = radius * 0.21f
        val px = cx + bx
        val py = cy + by
        bubbleBodyPaint.shader = RadialGradient(
            px - br * 0.25f, py - br * 0.25f, br * 1.2f,
            intArrayOf(
                if (isLevel) Color.argb(245, 209, 250, 229) else Color.argb(235, 254, 249, 195),
                if (isLevel) Color.argb(190, 16, 185, 129) else Color.argb(175, 163, 230, 53),
                if (isLevel) Color.argb(105, 5, 150, 105) else Color.argb(90, 101, 163, 13)
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(px, py, br, bubbleBodyPaint)
        canvas.drawCircle(px, py, br, bubbleRimPaint)
        canvas.drawCircle(px - br * 0.30f, py - br * 0.30f, br * 0.24f, bubbleSpecPaint)

        // 4. Optional crisp pitch / roll readout
        if (showNumeric) {
            val txt = String.format(Locale.US, "%+.0f° %+.0f°", abs(pitchDeg).let { if (pitchDeg < -0.5f) pitchDeg else if (pitchDeg > 0.5f) pitchDeg else 0f }, if (abs(rollDeg) < 0.5f) 0f else rollDeg)
            val pr = pillRect.height() * 0.45f
            canvas.drawRoundRect(pillRect, pr, pr, pillBgPaint)
            val tyText = pillRect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) * 0.5f
            canvas.drawText(txt, cx, tyText, pillTextPaint)
        }

        // 5. Crystal shading & tilt sheen
        canvas.drawCircle(cx, cy, radius, vignettePaint)
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.18f, cy - radius * 0.26f + tiltY * radius * 0.18f)
        canvas.drawCircle(0f, 0f, radius * 0.58f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }
}
