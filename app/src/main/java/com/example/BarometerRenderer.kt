package com.example.floatingbpball

import android.graphics.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

class BarometerRenderer {
    private var basePressureHpa = 0f
    private var initialRefHpa = 0f
    private var showAltitude = true

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.argb(155, 226, 232, 240) }
    private val majorTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#EED6A0") }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#F8FAFC") }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#D4AF5A") }
    private val valTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#93C5FD"); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.08f }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cx = 0f; private var cy = 0f; private var radius = 0f

    fun resetBaseline(currentHpa: Float) {
        if (currentHpa in 300f..1200f) basePressureHpa = currentHpa else showAltitude = !showAltitude
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx; this.cy = cy; this.radius = radius
        bgPaint.shader = RadialGradient(cx, cy - radius * 0.1f, radius * 1.15f, intArrayOf(Color.parseColor("#1E293B"), Color.parseColor("#0F172A"), Color.parseColor("#050911")), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        bezelPaint.strokeWidth = radius * 0.064f
        bezelPaint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, intArrayOf(Color.parseColor("#F1F5F9"), Color.parseColor("#94A3B8"), Color.parseColor("#334155"), Color.parseColor("#CBD5E1")), floatArrayOf(0f, 0.34f, 0.72f, 1f), Shader.TileMode.CLAMP)
        glarePaint.shader = RadialGradient(0f, 0f, radius * 0.54f, intArrayOf(Color.argb(56, 255, 255, 255), Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        tickPaint.strokeWidth = radius * 0.018f; majorTickPaint.strokeWidth = radius * 0.036f; needlePaint.strokeWidth = radius * 0.042f
        valTextPaint.textSize = radius * 0.25f; subTextPaint.textSize = radius * 0.145f
    }

    fun draw(canvas: Canvas, clipPath: Path, hasSensor: Boolean, hasReading: Boolean, hpa: Float, tiltX: Float, tiltY: Float) {
        if (hasReading && basePressureHpa == 0f) { basePressureHpa = hpa; initialRefHpa = hpa }
        canvas.save(); canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, bgPaint)

        val rOut = radius * 0.87f
        for (i in 0..14) {
            val rad = Math.toRadians(135.0 + i * (270.0 / 14.0))
            val isMajor = (i % 2 == 0)
            val rIn = if (isMajor) radius * 0.72f else radius * 0.79f
            canvas.drawLine(cx + cos(rad).toFloat() * rIn, cy + sin(rad).toFloat() * rIn, cx + cos(rad).toFloat() * rOut, cy + sin(rad).toFloat() * rOut, if (isMajor) majorTickPaint else tickPaint)
        }

        if (hasSensor && hasReading) {
            val needleDeg = 135f + ((hpa - 970f) / 70f).coerceIn(0f, 1f) * 270f
            canvas.save(); canvas.translate(cx, cy); canvas.rotate(needleDeg + 90f)
            canvas.drawLine(0f, radius * 0.14f, 0f, -radius * 0.66f, needlePaint)
            canvas.restore()
            canvas.drawCircle(cx, cy, radius * 0.08f, capPaint)

            val trendDelta = hpa - initialRefHpa
            val arrow = when { trendDelta > 0.35f -> "↑"; trendDelta < -0.35f -> "↓"; else -> "→" }
            val deltaM = if (basePressureHpa > 0f) 44330.0 * (1.0 - (hpa / basePressureHpa).toDouble().pow(0.1902949)) else 0.0
            canvas.drawText(String.format(Locale.US, "%.0f%s", hpa, arrow), cx, cy + radius * 0.44f, valTextPaint)
            canvas.drawText(if (showAltitude) String.format(Locale.US, "Δ%+.1fm", deltaM) else "hPa", cx, cy + radius * 0.66f, subTextPaint)
        } else if (hasSensor) {
            canvas.drawText("...", cx, cy + radius * 0.12f, valTextPaint)
            canvas.drawText("READING", cx, cy + radius * 0.42f, subTextPaint)
        } else {
            canvas.drawText("NO", cx, cy + radius * 0.05f, valTextPaint)
            canvas.drawText("BARO", cx, cy + radius * 0.35f, subTextPaint)
        }

        canvas.save(); canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.54f, glarePaint)
        canvas.restore(); canvas.restore()
        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }
}
