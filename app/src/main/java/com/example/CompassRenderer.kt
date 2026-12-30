package com.example.floatingbpball

import android.graphics.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Nautical 3D Rose-Gold & Obsidian Compass Renderer (Pure Kotlin, Zero Permissions).
 *
 * - Liquid-damped magnetic heading rotation pointing true Magnetic North.
 * - Brushed rose-gold metallic bezel, 36 precision degree ticks, ruby-red 'N' cardinal,
 *   faceted 3D compass star needle, fixed top lubber triangle, and gyroscope crystal sheen.
 * - Single Tap toggles crisp digital degree & cardinal bearing readout (e.g. 042 deg NE).
 */
class CompassRenderer {

    private var showDigitalBearing = false

    private val dialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(65, 226, 178, 148)
    }
    private val minorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(95, 226, 232, 240)
    }
    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#F1D0B8")
    }
    private val northTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val cardinalTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2D4BA")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val needleShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(125, 0, 0, 0)
    }
    private val needleNorthLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E11D48")
    }
    private val needleNorthDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#9F1239")
    }
    private val needleSouthLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E2E8F0")
    }
    private val needleSouthDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#94A3B8")
    }
    private val lubberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F59E0B")
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E8BCA4")
    }
    private val capCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#1E293B")
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(205, 8, 13, 26)
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(160, 232, 188, 164)
    }
    private val bearingTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF7ED")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val crystalGlarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val nLeftPath = Path()
    private val nRightPath = Path()
    private val sLeftPath = Path()
    private val sRightPath = Path()
    private val lubberPath = Path()
    private val pillRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun toggleDigitalReadout() {
        showDigitalBearing = !showDigitalBearing
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        dialPaint.shader = RadialGradient(
            cx, cy - radius * 0.12f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#1A263C"),
                Color.parseColor("#0D1525"),
                Color.parseColor("#050911")
            ),
            floatArrayOf(0.0f, 0.58f, 1.0f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.068f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF1E6"),
                Color.parseColor("#D89B7E"),
                Color.parseColor("#6E4434"),
                Color.parseColor("#E8BCA4")
            ),
            floatArrayOf(0.0f, 0.34f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )

        vignettePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(135, 0, 0, 0)),
            floatArrayOf(0.0f, 0.72f, 1.0f),
            Shader.TileMode.CLAMP
        )

        crystalGlarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.65f,
            intArrayOf(Color.argb(88, 255, 255, 255), Color.argb(20, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 0.45f, 1.0f),
            Shader.TileMode.CLAMP
        )

        innerRingPaint.strokeWidth = radius * 0.016f
        minorTickPaint.strokeWidth = radius * 0.018f
        majorTickPaint.strokeWidth = radius * 0.036f
        pillBorderPaint.strokeWidth = radius * 0.018f

        northTextPaint.textSize = radius * 0.23f
        cardinalTextPaint.textSize = radius * 0.18f
        bearingTextPaint.textSize = radius * 0.21f

        val tip = radius * 0.50f
        val hw = radius * 0.105f
        nLeftPath.reset(); nLeftPath.moveTo(0f, -tip); nLeftPath.lineTo(-hw, 0f); nLeftPath.lineTo(0f, 0f); nLeftPath.close()
        nRightPath.reset(); nRightPath.moveTo(0f, -tip); nRightPath.lineTo(hw, 0f); nRightPath.lineTo(0f, 0f); nRightPath.close()
        sLeftPath.reset(); sLeftPath.moveTo(0f, tip); sLeftPath.lineTo(-hw, 0f); sLeftPath.lineTo(0f, 0f); sLeftPath.close()
        sRightPath.reset(); sRightPath.moveTo(0f, tip); sRightPath.lineTo(hw, 0f); sRightPath.lineTo(0f, 0f); sRightPath.close()

        val ly = cy - radius * 0.90f
        val lh = radius * 0.11f
        val lw = radius * 0.075f
        lubberPath.reset()
        lubberPath.moveTo(cx, ly + lh)
        lubberPath.lineTo(cx - lw, ly)
        lubberPath.lineTo(cx + lw, ly)
        lubberPath.close()

        val pw = radius * 0.92f
        val ph = radius * 0.34f
        pillRect.set(cx - pw * 0.5f, cy - ph * 0.5f, cx + pw * 0.5f, cy + ph * 0.5f)
    }

    fun draw(canvas: Canvas, clipPath: Path, azimuthDeg: Float, tiltX: Float, tiltY: Float) {
        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, dialPaint)
        canvas.drawCircle(cx, cy, radius * 0.54f, innerRingPaint)

        canvas.save()
        canvas.rotate(-azimuthDeg, cx, cy)

        val outerR = radius * 0.89f
        for (i in 0 until 36) {
            val deg = i * 10.0 - 90.0
            val rad = Math.toRadians(deg)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val isCardinal = (i % 9 == 0)
            val isInter = (i % 3 == 0)
            val innerR = when {
                isCardinal -> radius * 0.77f
                isInter -> radius * 0.80f
                else -> radius * 0.84f
            }
            val p = if (isCardinal || isInter) majorTickPaint else minorTickPaint
            canvas.drawLine(cx + cosA * outerR, cy + sinA * outerR, cx + cosA * innerR, cy + sinA * innerR, p)
        }

        val cardR = radius * 0.65f
        drawUprightLabel(canvas, "N", cx, cy - cardR, azimuthDeg, northTextPaint)
        drawUprightLabel(canvas, "E", cx + cardR, cy, azimuthDeg, cardinalTextPaint)
        drawUprightLabel(canvas, "S", cx, cy + cardR, azimuthDeg, cardinalTextPaint)
        drawUprightLabel(canvas, "W", cx - cardR, cy, azimuthDeg, cardinalTextPaint)

        canvas.save()
        canvas.translate(cx + radius * 0.02f, cy + radius * 0.03f)
        canvas.drawPath(nLeftPath, needleShadowPaint)
        canvas.drawPath(nRightPath, needleShadowPaint)
        canvas.drawPath(sLeftPath, needleShadowPaint)
        canvas.drawPath(sRightPath, needleShadowPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawPath(nLeftPath, needleNorthLight)
        canvas.drawPath(nRightPath, needleNorthDark)
        canvas.drawPath(sLeftPath, needleSouthLight)
        canvas.drawPath(sRightPath, needleSouthDark)
        canvas.restore()

        canvas.restore()

        canvas.drawCircle(cx, cy, radius * 0.085f, capPaint)
        canvas.drawCircle(cx, cy, radius * 0.042f, capCorePaint)
        canvas.drawPath(lubberPath, lubberPaint)

        if (showDigitalBearing) {
            val degInt = ((azimuthDeg.roundToInt() % 360) + 360) % 360
            val dir = cardinal8(degInt)
            val txt = String.format(Locale.US, "%03d°%s", degInt, dir)
            canvas.drawRoundRect(pillRect, pillRect.height() * 0.45f, pillRect.height() * 0.45f, pillBgPaint)
            canvas.drawRoundRect(pillRect, pillRect.height() * 0.45f, pillRect.height() * 0.45f, pillBorderPaint)
            val ty = pillRect.centerY() - (bearingTextPaint.descent() + bearingTextPaint.ascent()) * 0.5f
            canvas.drawText(txt, cx, ty, bearingTextPaint)
        }

        canvas.drawCircle(cx, cy, radius, vignettePaint)
        canvas.save()
        canvas.translate(
            cx - radius * 0.24f + tiltX * radius * 0.20f,
            cy - radius * 0.26f + tiltY * radius * 0.20f
        )
        canvas.drawCircle(0f, 0f, radius * 0.54f, crystalGlarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun drawUprightLabel(canvas: Canvas, text: String, x: Float, y: Float, counterRotDeg: Float, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(counterRotDeg)
        val ty = -(paint.descent() + paint.ascent()) * 0.5f
        canvas.drawText(text, 0f, ty, paint)
        canvas.restore()
    }

    private fun cardinal8(deg: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[((deg + 22) / 45) % 8]
    }
}
