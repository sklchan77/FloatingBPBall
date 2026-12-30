package com.example.floatingbpball

import android.graphics.*
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

class SolarDialRenderer {
    private var showAltMode = false
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val horizonLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(120, 226, 232, 240) }
    private val sunMarkerGlow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sunMarkerCore = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#FEF08A") }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE68A"); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.12f
    }
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 186, 230, 253); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringRect = RectF()
    private var cx = 0f; private var cy = 0f; private var radius = 0f

    fun toggleReadout() { showAltMode = !showAltMode }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx; this.cy = cy; this.radius = radius
        bgPaint.shader = RadialGradient(cx, cy - radius * 0.1f, radius * 1.15f, intArrayOf(Color.parseColor("#18243E"), Color.parseColor("#0D1528"), Color.parseColor("#050912")), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        bezelPaint.strokeWidth = radius * 0.058f
        bezelPaint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, intArrayOf(Color.parseColor("#FFF4D8"), Color.parseColor("#E3A857"), Color.parseColor("#4B5563"), Color.parseColor("#FDE68A")), floatArrayOf(0f, 0.34f, 0.72f, 1f), Shader.TileMode.CLAMP)
        glarePaint.shader = RadialGradient(0f, 0f, radius * 0.54f, intArrayOf(Color.argb(56, 255, 255, 255), Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        bandPaint.strokeWidth = radius * 0.13f; horizonLinePaint.strokeWidth = radius * 0.016f
        val ar = radius * 0.77f; ringRect.set(cx - ar, cy - ar, cx + ar, cy + ar)
        titlePaint.textSize = radius * 0.14f; mainTextPaint.textSize = radius * 0.28f; subTextPaint.textSize = radius * 0.155f
    }

    private fun hourToAngleDeg(h: Double): Float = ((h - 12.0) * 15.0 - 90.0).toFloat()
    private fun sweepBetween(startH: Double, endH: Double): Float {
        var diff = (endH - startH) % 24.0; if (diff < 0.0) diff += 24.0; return (diff * 15.0).toFloat()
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val sch = AstronomyUtils.computeSolarDaySchedule()
        canvas.save(); canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, bgPaint)

        bandPaint.color = Color.parseColor("#1E293B"); canvas.drawArc(ringRect, 0f, 360f, false, bandPaint)
        bandPaint.color = Color.parseColor("#3B82F6"); canvas.drawArc(ringRect, hourToAngleDeg(sch.blueDawnHours), sweepBetween(sch.blueDawnHours, sch.sunriseHours), false, bandPaint)
        bandPaint.color = Color.parseColor("#F59E0B"); canvas.drawArc(ringRect, hourToAngleDeg(sch.sunriseHours), sweepBetween(sch.sunriseHours, sch.goldenEndAmHours), false, bandPaint)
        bandPaint.color = Color.parseColor("#7DD3FC"); canvas.drawArc(ringRect, hourToAngleDeg(sch.goldenEndAmHours), sweepBetween(sch.goldenEndAmHours, sch.goldenStartPmHours), false, bandPaint)
        bandPaint.color = Color.parseColor("#EA580C"); canvas.drawArc(ringRect, hourToAngleDeg(sch.goldenStartPmHours), sweepBetween(sch.goldenStartPmHours, sch.sunsetHours), false, bandPaint)
        bandPaint.color = Color.parseColor("#4338CA"); canvas.drawArc(ringRect, hourToAngleDeg(sch.sunsetHours), sweepBetween(sch.sunsetHours, sch.blueDuskHours), false, bandPaint)

        canvas.drawLine(cx - radius * 0.62f, cy, cx + radius * 0.62f, cy, horizonLinePaint)

        val ar = radius * 0.77f
        val sunRad = Math.toRadians(hourToAngleDeg(sch.currentLocalHours).toDouble())
        val sx = cx + cos(sunRad).toFloat() * ar; val sy = cy + sin(sunRad).toFloat() * ar
        sunMarkerGlow.shader = RadialGradient(sx, sy, radius * 0.21f, intArrayOf(Color.argb(220, 251, 191, 36), Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(sx, sy, radius * 0.21f, sunMarkerGlow)
        canvas.drawCircle(sx, sy, radius * 0.082f, sunMarkerCore)

        if (showAltMode) {
            canvas.drawText("ALT", cx, cy - radius * 0.22f, titlePaint)
            canvas.drawText(String.format(Locale.US, "%+.0f°", sch.currentSunAltDeg), cx, cy + radius * 0.12f, mainTextPaint)
            canvas.drawText("${formatHour(sch.sunriseHours)}/${formatHour(sch.sunsetHours)}", cx, cy + radius * 0.36f, subTextPaint)
        } else {
            val isDay = sch.currentLocalHours >= sch.sunriseHours && sch.currentLocalHours < sch.sunsetHours
            val targetH = if (isDay) sch.sunsetHours else sch.sunriseHours
            var remH = (targetH - sch.currentLocalHours) % 24.0; if (remH < 0.0) remH += 24.0
            val hh = remH.toInt(); val mm = ((remH - hh) * 60.0).toInt().coerceIn(0, 59)
            canvas.drawText(if (isDay) "SET" else "RISE", cx, cy - radius * 0.22f, titlePaint)
            canvas.drawText(String.format(Locale.US, "%dh%02d", hh, mm), cx, cy + radius * 0.12f, mainTextPaint)
            canvas.drawText(formatHour(targetH), cx, cy + radius * 0.36f, subTextPaint)
        }

        canvas.save(); canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.54f, glarePaint)
        canvas.restore(); canvas.restore()
        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun formatHour(h: Double): String {
        val hh = ((h.toInt() % 24) + 24) % 24
        val mm = ((h - h.toInt()) * 60.0).toInt().coerceIn(0, 59)
        return String.format(Locale.US, "%02d:%02d", hh, mm)
    }
}
