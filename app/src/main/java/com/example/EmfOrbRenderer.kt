package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Magnetic Field (EMF) Plasma Orb (Zero Permissions).
 * Calm sapphire in ambient Earth field (~30-60 uT), flares electric violet & molten amber
 * near magnets, laptops, speakers, or chargers. Single Tap toggles live uT / Peak readout.
 */
class EmfOrbRenderer {

    private var showNumeric = true
    private var peakUt = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plasmaPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFF7ED")
    }
    private val valTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(195, 226, 232, 240)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.12f
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        peakUt = 0f
    }

    fun toggleNumeric() {
        showNumeric = !showNumeric
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        bgPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.parseColor("#111B33"),
                Color.parseColor("#080D1C"),
                Color.parseColor("#03060E")
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        ringPaint.strokeWidth = radius * 0.025f
        arcPaint.strokeWidth = radius * 0.072f
        rimPaint.strokeWidth = radius * 0.052f
        val ar = radius * 0.80f
        arcRect.set(cx - ar, cy - ar, cx + ar, cy + ar)

        valTextPaint.textSize = radius * 0.36f
        subTextPaint.textSize = radius * 0.145f

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.56f,
            intArrayOf(Color.argb(66, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    fun draw(canvas: Canvas, clipPath: Path, hasSensor: Boolean, magneticUt: Float, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val tSec = (now % 60000L) / 1000f

        if (hasSensor && magneticUt > peakUt) {
            peakUt = magneticUt
        }

        val norm = ((magneticUt - 20f) / 180f).coerceIn(0f, 1f)
        val peakNorm = ((peakUt - 20f) / 180f).coerceIn(0f, 1f)

        val coreColor = when {
            magneticUt < 70f -> Color.parseColor("#38BDF8")  // Calm Earth sapphire
            magneticUt < 140f -> Color.parseColor("#A855F7") // Elevated electric violet
            else -> Color.parseColor("#F59E0B")              // Strong magnet amber
        }

        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Pulsing magnetic field plasma waves
        if (hasSensor) {
            val pulseSpeed = 1.4f + norm * 3.8f
            for (k in 0 until 2) {
                val ph = (tSec * pulseSpeed * 0.5f + k * 0.5f) % 1f
                ringPaint.color = coreColor
                ringPaint.alpha = ((1f - ph) * (110f + norm * 120f)).toInt().coerceIn(0, 230)
                canvas.drawCircle(cx, cy, radius * (0.20f + ph * 0.62f), ringPaint)
            }

            plasmaPaint.shader = RadialGradient(
                cx, cy, radius * (0.48f + norm * 0.34f),
                intArrayOf(coreColor, Color.argb(65, Color.red(coreColor), Color.green(coreColor), Color.blue(coreColor)), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            plasmaPaint.alpha = (115 + norm * 115).toInt().coerceIn(90, 230)
            canvas.drawCircle(cx, cy, radius * 0.80f, plasmaPaint)

            // Outer 270-degree gauge arc
            arcPaint.color = Color.argb(55, 255, 255, 255)
            canvas.drawArc(arcRect, 135f, 270f, false, arcPaint)
            arcPaint.color = coreColor
            canvas.drawArc(arcRect, 135f, 270f * norm, false, arcPaint)

            // Peak-hold dot along arc
            val pkAng = Math.toRadians((135f + 270f * peakNorm).toDouble())
            val ar = radius * 0.80f
            canvas.drawCircle(cx + cos(pkAng).toFloat() * ar, cy + sin(pkAng).toFloat() * ar, radius * 0.048f, peakPaint)

            if (showNumeric) {
                val valStr = String.format(Locale.US, "%.0f", magneticUt)
                val valY = cy - (valTextPaint.descent() + valTextPaint.ascent()) * 0.5f - radius * 0.04f
                canvas.drawText(valStr, cx, valY, valTextPaint)
                canvas.drawText("µT", cx, cy + radius * 0.25f, subTextPaint)
                canvas.drawText(String.format(Locale.US, "PK %.0f", peakUt), cx, cy + radius * 0.62f, subTextPaint)
            }
        } else {
            canvas.drawText("NO", cx, cy - radius * 0.04f, valTextPaint)
            canvas.drawText("SENSOR", cx, cy + radius * 0.25f, subTextPaint)
        }

        // Tilt specular sheen
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore()
        canvas.restore()

        rimPaint.color = Color.argb(185, Color.red(coreColor), Color.green(coreColor), Color.blue(coreColor))
        canvas.drawCircle(cx, cy, radius - rimPaint.strokeWidth * 0.45f, rimPaint)
    }
}
