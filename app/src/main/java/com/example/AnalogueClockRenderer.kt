package com.example.floatingbpball

import android.graphics.*
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/**
 * Luxury Swiss-inspired Analogue Dress Watch Renderer (zero allocations in draw).
 * Features midnight sunburst dial, champagne-gold metallic bezel, 60 minute ticks,
 * applied baton indices with double-12 marker, faceted Dauphine hour/minute hands,
 * sweeping crimson second hand with counterweight, and domed sapphire crystal reflection.
 */
class AnalogueClockRenderer {

    private val calendar = Calendar.getInstance()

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
    private val crystalGlarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val hourPathLeft = Path()
    private val hourPathRight = Path()
    private val minPathLeft = Path()
    private val minPathRight = Path()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        // Midnight sapphire sunburst dial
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

        // Domed sapphire crystal edge depth
        vignettePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(135, 0, 0, 0)),
            floatArrayOf(0.0f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )

        // Subtle curved crystal sheen on upper-left quadrant
        crystalGlarePaint.shader = RadialGradient(
            cx - radius * 0.34f, cy - radius * 0.36f, radius * 0.72f,
            intArrayOf(Color.argb(90, 255, 255, 255), Color.argb(24, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 0.45f, 1.0f),
            Shader.TileMode.CLAMP
        )

        // Brushed champagne-gold / platinum metallic bezel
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

        innerRingPaint.strokeWidth = radius * 0.015f
        minuteTickPaint.strokeWidth = radius * 0.018f
        hourTickPaint.strokeWidth = radius * 0.036f
        majorTickPaint.strokeWidth = radius * 0.048f
        secondHandPaint.strokeWidth = radius * 0.028f
        secondShadowPaint.strokeWidth = radius * 0.032f

        // Prebuild faceted Dauphine hand geometry centered at (0,0) pointing up (-Y)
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

    fun draw(canvas: Canvas, clipPath: Path) {
        calendar.timeInMillis = System.currentTimeMillis()
        val hour = calendar.get(Calendar.HOUR)
        val minute = calendar.get(Calendar.MINUTE)
        val second = calendar.get(Calendar.SECOND)
        val millis = calendar.get(Calendar.MILLISECOND)

        val smoothSec = second + millis / 1000f
        val smoothMin = minute + smoothSec / 60f
        val smoothHour = hour + smoothMin / 60f

        val secAngle = smoothSec * 6f
        val minAngle = smoothMin * 6f
        val hourAngle = smoothHour * 30f

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Midnight sunburst dial
        canvas.drawCircle(cx, cy, radius, dialPaint)

        // Subtle inner chapter ring
        canvas.drawCircle(cx, cy, radius * 0.71f, innerRingPaint)

        // 2. 60 Minute ticks & 12 Champagne-Gold applied indices
        val outerR = radius * 0.89f
        for (i in 0 until 60) {
            val rad = Math.toRadians(i * 6.0 - 90.0)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()

            if (i == 0) {
                // Luxury double-baton at 12 o'clock
                val innerR = radius * 0.73f
                val sep = radius * 0.042f
                canvas.drawLine(cx - sep, cy - outerR, cx - sep, cy - innerR, majorTickPaint)
                canvas.drawLine(cx + sep, cy - outerR, cx + sep, cy - innerR, majorTickPaint)
            } else if (i % 15 == 0) {
                val innerR = radius * 0.73f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, majorTickPaint)
            } else if (i % 5 == 0) {
                val innerR = radius * 0.76f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, hourTickPaint)
            } else {
                val innerR = radius * 0.84f
                canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, minuteTickPaint)
            }
        }

        // 3. Faceted Dauphine Hour Hand
        drawFacetedHand(canvas, hourAngle, hourPathLeft, hourPathRight)

        // 4. Faceted Dauphine Minute Hand
        drawFacetedHand(canvas, minAngle, minPathLeft, minPathRight)

        // 5. Sweeping Ruby-Crimson Second Hand with Counterweight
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

        // 6. Central Champagne-Gold Pinion Cap
        canvas.drawCircle(cx, cy, radius * 0.068f, capGoldPaint)
        canvas.drawCircle(cx, cy, radius * 0.030f, capCenterPaint)

        // 7. Domed Sapphire Crystal Depth & Sheen
        canvas.drawCircle(cx, cy, radius, vignettePaint)
        canvas.drawCircle(cx - radius * 0.24f, cy - radius * 0.26f, radius * 0.56f, crystalGlarePaint)
        canvas.restore()

        // 8. Brushed Metallic Bezel Rim
        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun drawFacetedHand(canvas: Canvas, angleDeg: Float, leftPath: Path, rightPath: Path) {
        // Subtle 3D drop shadow
        canvas.save()
        canvas.translate(cx + radius * 0.022f, cy + radius * 0.032f)
        canvas.rotate(angleDeg)
        canvas.drawPath(leftPath, handShadowPaint)
        canvas.drawPath(rightPath, handShadowPaint)
        canvas.restore()

        // Two-tone polished Dauphine facets
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angleDeg)
        canvas.drawPath(leftPath, handMainPaint)
        canvas.drawPath(rightPath, handFacetPaint)
        canvas.restore()
    }
}
