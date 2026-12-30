package com.example.floatingbpball

import android.graphics.*

enum class MetallicFinish(
    val highlight: Int,
    val midLight: Int,
    val midDark: Int,
    val bounce: Int
) {
    CHAMPAGNE_GOLD(
        Color.parseColor("#FFF8E6"),
        Color.parseColor("#DFC078"),
        Color.parseColor("#6A5325"),
        Color.parseColor("#EAD39C")
    ),
    ROSE_GOLD(
        Color.parseColor("#FFF2EA"),
        Color.parseColor("#DE9F82"),
        Color.parseColor("#6C4030"),
        Color.parseColor("#ECC2AC")
    ),
    TITANIUM(
        Color.parseColor("#F8FAFC"),
        Color.parseColor("#94A3B8"),
        Color.parseColor("#2B3648"),
        Color.parseColor("#CBD5E1")
    ),
    EMERALD_GOLD(
        Color.parseColor("#FFF7E0"),
        Color.parseColor("#D4B46A"),
        Color.parseColor("#4B3C1C"),
        Color.parseColor("#9FE3C4")
    ),
    AMETHYST_GOLD(
        Color.parseColor("#FFF7E8"),
        Color.parseColor("#C792EA"),
        Color.parseColor("#3B1C54"),
        Color.parseColor("#EED6A0")
    ),
    OBSIDIAN_GLASS(
        Color.parseColor("#F1F5F9"),
        Color.parseColor("#7C8DA6"),
        Color.parseColor("#1E293B"),
        Color.parseColor("#E2C785")
    )
}

/**
 * Shared physical 3D watchmaker hardware renderer (zero runtime allocations in draw).
 * Gives every mode grounded contact shadow, deep recessed dial lip shadow,
 * domed sapphire crystal crescent reflection, and 4-layer machined metallic bezel.
 */
object Orb3DChrome {

    private val shadowAmbientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowDirectPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wellShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerLipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(215, 5, 8, 15)
    }
    private val bezelBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val chamferLightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerStepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(175, 4, 7, 14)
    }
    private val domeCrescentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeGlarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val domeBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pillTopHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val crescentRect = RectF()
    private val bounceRect = RectF()
    private val innerPillRect = RectF()

    /** Grounded two-stage 3D floating drop shadow beneath any orb mode. */
    fun drawGroundedShadow(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        shadowAmbientPaint.shader = RadialGradient(
            cx, cy + radius * 0.13f, radius * 1.18f,
            intArrayOf(Color.argb(130, 0, 0, 0), Color.argb(48, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.58f, 0.80f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy + radius * 0.13f, radius * 1.18f, shadowAmbientPaint)

        shadowDirectPaint.shader = RadialGradient(
            cx + radius * 0.04f, cy + radius * 0.09f, radius * 1.05f,
            intArrayOf(Color.argb(115, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.74f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx + radius * 0.04f, cy + radius * 0.09f, radius * 1.05f, shadowDirectPaint)
    }

    /** Deep recessed dial-well vignette + inner bezel lip shadow (call inside clipPath). */
    fun drawRecessedWellShadow(canvas: Canvas, cx: Float, cy: Float, radius: Float, depthAlpha: Int = 155) {
        wellShadowPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb((depthAlpha * 0.45f).toInt(), 0, 0, 0),
                Color.argb(depthAlpha, 0, 0, 0)
            ),
            floatArrayOf(0.0f, 0.66f, 0.86f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, wellShadowPaint)
    }

    /** Domed sapphire crystal glass optics: curved upper crescent + gyro specular + bottom rim bounce. */
    fun drawSapphireDome(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        tiltX: Float,
        tiltY: Float,
        intensity: Float = 1.0f
    ) {
        val alphaC = (64f * intensity).toInt().coerceIn(0, 120)
        // 1. Subtle curved upper-left domed glass crescent
        val cW = radius * 1.44f
        val cH = radius * 0.92f
        val cCy = cy - radius * 0.56f
        crescentRect.set(cx - cW * 0.5f, cCy - cH * 0.5f, cx + cW * 0.5f, cCy + cH * 0.5f)
        domeCrescentPaint.shader = LinearGradient(
            cx, cCy - cH * 0.5f, cx, cCy + cH * 0.45f,
            Color.argb(alphaC, 255, 255, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(crescentRect, domeCrescentPaint)

        // 2. Live gyroscope-reactive sapphire crystal specular spot
        val gx = cx - radius * 0.28f + tiltX * radius * 0.20f
        val gy = cy - radius * 0.30f + tiltY * radius * 0.20f
        val gr = radius * 0.52f
        domeGlarePaint.shader = RadialGradient(
            gx, gy, gr,
            intArrayOf(
                Color.argb((88f * intensity).toInt().coerceIn(0, 160), 255, 255, 255),
                Color.argb((22f * intensity).toInt().coerceIn(0, 60), 255, 255, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.0f, 0.45f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(gx, gy, gr, domeGlarePaint)

        // 3. Delicate warm lower-right internal crystal bounce arc
        val bR = radius * 0.89f
        bounceRect.set(cx - bR, cy - bR, cx + bR, cy + bR)
        domeBouncePaint.strokeWidth = (radius * 0.022f).coerceAtLeast(1.0f)
        domeBouncePaint.color = Color.argb((52f * intensity).toInt().coerceIn(0, 95), 255, 248, 232)
        canvas.drawArc(bounceRect, 22f, 62f, false, domeBouncePaint)
    }

    /** 4-layer physical machined 3D watchmaker bezel (call outside clipPath). */
    fun drawMachinedBezel(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        finish: MetallicFinish,
        tiltX: Float,
        tiltY: Float,
        thicknessFrac: Float = 0.072f
    ) {
        val bw = (radius * thicknessFrac).coerceAtLeast(2.0f)
        val rBody = radius - bw * 0.42f

        // Layer 1: Dark milled outer case lip
        outerLipPaint.strokeWidth = (bw * 0.34f).coerceAtLeast(1.0f)
        canvas.drawCircle(cx, cy, radius + outerLipPaint.strokeWidth * 0.15f, outerLipPaint)

        // Layer 2: Brushed metallic bezel body whose sheen rotates subtly with phone tilt
        val shiftX = tiltX * radius * 0.36f
        val shiftY = tiltY * radius * 0.36f
        bezelBodyPaint.strokeWidth = bw
        bezelBodyPaint.shader = LinearGradient(
            cx - radius + shiftX, cy - radius + shiftY,
            cx + radius + shiftX, cy + radius + shiftY,
            intArrayOf(finish.highlight, finish.midLight, finish.midDark, finish.bounce),
            floatArrayOf(0.0f, 0.32f, 0.70f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, rBody, bezelBodyPaint)

        // Layer 3: Razor-thin polished upper-left chamfer catchlight
        chamferLightPaint.strokeWidth = (bw * 0.22f).coerceAtLeast(0.9f)
        chamferLightPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(Color.argb(235, 255, 255, 255), Color.argb(35, 255, 255, 255), Color.argb(115, 255, 250, 235)),
            floatArrayOf(0.0f, 0.52f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius - bw * 0.10f, chamferLightPaint)

        // Layer 4: Inner machined case step-down shadow lip
        innerStepPaint.strokeWidth = (bw * 0.26f).coerceAtLeast(0.9f)
        canvas.drawCircle(cx, cy, radius - bw * 0.88f, innerStepPaint)
    }

    /** Sleek 3D beveled button pill (for Dice 1D..4D, LED 1..4 DIG, Mode Pills). */
    fun drawRaisedPill(
        canvas: Canvas,
        rect: RectF,
        borderColor: Int = Color.argb(195, 232, 206, 146),
        fillTop: Int = Color.parseColor("#1D283E"),
        fillBottom: Int = Color.parseColor("#080D18")
    ) {
        val r = rect.height() * 0.5f
        pillBgPaint.shader = LinearGradient(
            rect.centerX(), rect.top, rect.centerX(), rect.bottom,
            fillTop, fillBottom, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, pillBgPaint)

        val inset = (rect.height() * 0.08f).coerceAtLeast(1.0f)
        innerPillRect.set(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        pillTopHighlight.strokeWidth = (rect.height() * 0.055f).coerceAtLeast(0.8f)
        pillTopHighlight.shader = LinearGradient(
            rect.centerX(), rect.top, rect.centerX(), rect.bottom,
            Color.argb(110, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(innerPillRect, innerPillRect.height() * 0.5f, innerPillRect.height() * 0.5f, pillTopHighlight)

        pillBorderPaint.strokeWidth = (rect.height() * 0.075f).coerceAtLeast(1.0f)
        pillBorderPaint.color = borderColor
        canvas.drawRoundRect(rect, r, r, pillBorderPaint)
    }
}
