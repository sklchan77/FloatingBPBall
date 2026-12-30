package com.example.floatingbpball

import android.graphics.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class LuxMeterRenderer {
    private var showPeak = false
    private var peakLux = 0f
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val peakDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val valTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.14f }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcRect = RectF()
    private var cx = 0f; private var cy = 0f; private var radius = 0f

    fun onEnter() { peakLux = 0f }
    fun togglePeak() { showPeak = !showPeak }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx; this.cy = cy; this.radius = radius
        arcPaint.strokeWidth = radius * 0.068f; bezelPaint.strokeWidth = radius * 0.056f
        val ar = radius * 0.80f; arcRect.set(cx - ar, cy - ar, cx + ar, cy + ar)
        valTextPaint.textSize = radius * 0.34f; subTextPaint.textSize = radius * 0.145f
    }

    private fun luxToNorm(lux: Float): Float = if (lux <= 0.5f) 0f else (log10(lux.toDouble()).toFloat() / 4.48f).coerceIn(0f, 1f)

    fun draw(canvas: Canvas, clipPath: Path, hasSensor: Boolean, lux: Float, tiltX: Float, tiltY: Float) {
        if (hasSensor && lux > peakLux) peakLux = lux
        val norm = luxToNorm(lux); val peakNorm = luxToNorm(peakLux)

        val coreColor: Int; val outerColor: Int; val textCol: Int
        when {
            lux < 18f -> { coreColor = Color.parseColor("#92400E"); outerColor = Color.parseColor("#1C0F08"); textCol = Color.parseColor("#FEF3C7") }
            lux < 150f -> { coreColor = Color.parseColor("#D97706"); outerColor = Color.parseColor("#2A1B0E"); textCol = Color.parseColor("#FFFBEB") }
            lux < 1200f -> { coreColor = Color.parseColor("#FDE68A"); outerColor = Color.parseColor("#475569"); textCol = Color.parseColor("#0F172A") }
            else -> { coreColor = Color.parseColor("#F0F9FF"); outerColor = Color.parseColor("#38BDF8"); textCol = Color.parseColor("#0C4A6E") }
        }

        orbPaint.shader = RadialGradient(cx - radius * 0.22f + tiltX * radius * 0.18f, cy - radius * 0.25f + tiltY * radius * 0.18f, radius * 1.25f, intArrayOf(coreColor, outerColor), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.save(); canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, orbPaint)

        if (hasSensor) {
            arcPaint.color = Color.argb(65, Color.red(textCol), Color.green(textCol), Color.blue(textCol))
            canvas.drawArc(arcRect, 135f, 270f, false, arcPaint)
            arcPaint.color = if (lux >= 150f) Color.parseColor("#0EA5E9") else Color.parseColor("#FBBF24")
            canvas.drawArc(arcRect, 135f, 270f * norm, false, arcPaint)
            val pAng = Math.toRadians((135f + 270f * peakNorm).toDouble())
            canvas.drawCircle(cx + cos(pAng).toFloat() * radius * 0.80f, cy + sin(pAng).toFloat() * radius * 0.80f, radius * 0.048f, peakDotPaint)

            valTextPaint.color = textCol; subTextPaint.color = textCol; subTextPaint.alpha = 195
            val fmt = when {
                lux >= 10000f -> String.format(Locale.US, "%.0fk", lux / 1000f)
                lux >= 1000f -> String.format(Locale.US, "%.1fk", lux / 1000f)
                else -> String.format(Locale.US, "%.0f", lux)
            }
            val ty = cy - (valTextPaint.descent() + valTextPaint.ascent()) * 0.5f - radius * 0.04f
            canvas.drawText(fmt, cx, ty, valTextPaint)
            canvas.drawText("LUX", cx, cy + radius * 0.25f, subTextPaint)
            if (showPeak) canvas.drawText(String.format(Locale.US, "PK %.0f", peakLux), cx, cy + radius * 0.62f, subTextPaint)
        } else {
            valTextPaint.color = Color.WHITE; subTextPaint.color = Color.LTGRAY
            canvas.drawText("NO", cx, cy - radius * 0.04f, valTextPaint)
            canvas.drawText("SENSOR", cx, cy + radius * 0.25f, subTextPaint)
        }
        Orb3DChrome.drawRecessedWellShadow(canvas, cx, cy, radius, 115)
        Orb3DChrome.drawSapphireDome(canvas, cx, cy, radius, tiltX, tiltY, 0.85f)
        canvas.restore()
        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, MetallicFinish.TITANIUM, tiltX, tiltY, 0.064f)
    }
}
