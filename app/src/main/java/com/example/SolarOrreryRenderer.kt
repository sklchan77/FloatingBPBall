package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.sin

/**
 * Live Keplerian Solar Orrery Renderer (Pure Astronomical Math, Zero Assets).
 * Displays Mercury through Saturn orbiting the glowing Sun along champagne-gold ellipses
 * at their real live heliocentric positions. Single Tap toggles Inner / Full system zoom.
 */
class SolarOrreryRenderer {

    private var zoomedInner = false
    private var zoomFrac = 0f
    private var lastFrameMs = 0L

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(72, 232, 206, 146)
    }
    private val sunHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sunCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val planetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val planetGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val saturnRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(215, 240, 212, 152)
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(150, 226, 238, 255)
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 243, 218, 160)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.12f
    }

    private val trailRect = RectF()
    private val saturnOval = RectF()

    // Fixed starfield inside cosmos sphere
    private val starX = floatArrayOf(-0.62f, 0.54f, -0.38f, 0.70f, -0.18f, 0.34f, -0.74f, 0.12f, 0.44f, -0.52f)
    private val starY = floatArrayOf(-0.48f, -0.56f, 0.62f, 0.24f, -0.74f, 0.58f, 0.10f, 0.76f, -0.16f, 0.36f)
    private val starR = floatArrayOf(0.014f, 0.012f, 0.016f, 0.011f, 0.013f, 0.015f, 0.011f, 0.012f, 0.010f, 0.013f)

    private val planetColors = intArrayOf(
        Color.parseColor("#CBD5E1"), // Mercury
        Color.parseColor("#FDE68A"), // Venus
        Color.parseColor("#38BDF8"), // Earth
        Color.parseColor("#F87171"), // Mars
        Color.parseColor("#F59E0B"), // Jupiter
        Color.parseColor("#EED28C")  // Saturn
    )

    private var cachedPlanets: List<AstronomyUtils.PlanetPosition> = emptyList()
    private var lastPlanetUpdateMs = 0L

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun toggleZoom() {
        zoomedInner = !zoomedInner
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        bgPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.parseColor("#161D31"),
                Color.parseColor("#0A0F1F"),
                Color.parseColor("#03060E")
            ),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        sunHaloPaint.shader = RadialGradient(
            cx, cy, radius * 0.28f,
            intArrayOf(Color.argb(175, 251, 191, 36), Color.argb(45, 245, 158, 11), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )

        sunCorePaint.shader = RadialGradient(
            cx - radius * 0.02f, cy - radius * 0.02f, radius * 0.12f,
            intArrayOf(Color.parseColor("#FFFBEB"), Color.parseColor("#FCD34D"), Color.parseColor("#EA580C")),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.056f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF6DE"),
                Color.parseColor("#C9A85F"),
                Color.parseColor("#475569"),
                Color.parseColor("#E3CB8E")
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.56f,
            intArrayOf(Color.argb(54, 224, 242, 254), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        orbitPaint.strokeWidth = radius * 0.014f
        trailPaint.strokeWidth = radius * 0.026f
        saturnRingPaint.strokeWidth = radius * 0.022f
        badgePaint.textSize = radius * 0.145f
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrameMs == 0L) 0.033f else ((now - lastFrameMs) / 1000f).coerceIn(0.005f, 0.1f)
        lastFrameMs = now
        val targetZoom = if (zoomedInner) 1f else 0f
        zoomFrac += (targetZoom - zoomFrac) * (dt * 7f).coerceAtMost(1f)

        if (cachedPlanets.isEmpty() || now - lastPlanetUpdateMs > 10000L) {
            cachedPlanets = AstronomyUtils.computePlanets()
            lastPlanetUpdateMs = now
        }

        // Orbit radii normalized for Full (6 planets) vs Inner Zoom (4 planets)
        val fullRadii = floatArrayOf(0.24f, 0.36f, 0.49f, 0.62f, 0.76f, 0.89f)
        val innerRadii = floatArrayOf(0.29f, 0.47f, 0.66f, 0.85f, 1.18f, 1.48f)
        val pSizes = floatArrayOf(0.036f, 0.048f, 0.056f, 0.044f, 0.072f, 0.062f)

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Deep cosmos backdrop + delicate starfield
        canvas.drawCircle(cx, cy, radius, bgPaint)
        for (i in starX.indices) {
            canvas.drawCircle(cx + starX[i] * radius, cy + starY[i] * radius, starR[i] * radius, starPaint)
        }

        // 2. Orbit ellipses & live planets
        for (p in cachedPlanets) {
            val idx = p.orbitIndex
            val rFrac = fullRadii[idx] * (1f - zoomFrac) + innerRadii[idx] * zoomFrac
            val rOrb = radius * rFrac
            if (rFrac > 1.06f) continue

            orbitPaint.alpha = ((1f - ((rFrac - 0.88f) / 0.18f).coerceIn(0f, 1f)) * 75f).toInt()
            canvas.drawCircle(cx, cy, rOrb, orbitPaint)

            // Anti-clockwise astronomical ecliptic longitude (counter-clockwise from +X East)
            val angDeg = -Math.toDegrees(p.lonRad).toFloat()
            val angRad = Math.toRadians(angDeg.toDouble())
            val px = cx + cos(angRad).toFloat() * rOrb
            val py = cy + sin(angRad).toFloat() * rOrb
            val pr = radius * pSizes[idx]
            val col = planetColors[idx]

            // Glowing orbital wake trail behind each planet
            trailRect.set(cx - rOrb, cy - rOrb, cx + rOrb, cy + rOrb)
            trailPaint.color = col
            trailPaint.alpha = 115
            canvas.drawArc(trailRect, angDeg + 3f, 28f, false, trailPaint)

            // Subtle halo + solid jewel bead
            planetGlowPaint.color = col
            planetGlowPaint.alpha = 70
            canvas.drawCircle(px, py, pr * 1.9f, planetGlowPaint)

            if (idx == 5) {
                // Saturn's tilted golden ring!
                canvas.save()
                canvas.translate(px, py)
                canvas.rotate(-24f)
                saturnOval.set(-pr * 2.0f, -pr * 0.62f, pr * 2.0f, pr * 0.62f)
                canvas.drawOval(saturnOval, saturnRingPaint)
                canvas.restore()
            }

            planetPaint.color = col
            canvas.drawCircle(px, py, pr, planetPaint)
        }

        // 3. Glowing Golden Sun center
        canvas.drawCircle(cx, cy, radius * 0.28f, sunHaloPaint)
        canvas.drawCircle(cx, cy, radius * 0.115f, sunCorePaint)

        // Subtle zoom tag near bottom rim
        canvas.drawText(if (zoomedInner) "INNER" else "SOLAR", cx, cy + radius * 0.90f, badgePaint)

        // 4. Tilt crystal sheen
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }
}
