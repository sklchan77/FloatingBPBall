package com.example.floatingbpball

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class OrbMode {
    GLOBE,
    CLOCK,
    BP;

    fun next(): OrbMode = when (this) {
        GLOBE -> CLOCK
        CLOCK -> BP
        BP -> GLOBE
    }
}

class Ball3DView(context: Context) : View(context) {

    // Start directly on 3D Earth (Bob)
    var currentMode: OrbMode = OrbMode.GLOBE
        private set

    private val randomEngine = EliteRandomEngine()
    private val clockRenderer = AnalogueClockRenderer()
    private val globeRenderer = EarthGlobeRenderer(context.applicationContext)

    // BP 3D spin state
    private var angleDeg = 0f
    private var hasSpun = false
    private var isSpinning = false
    private var spinAnimator: ValueAnimator? = null

    // Smooth mode transition pulse animation
    private var morphScale = 1f
    private var morphGlowAlpha = 0
    private var morphAnimator: ValueAnimator? = null

    // Mode-aware background ticker (4Hz in Globe, 10Hz in Clock, 0% CPU in idle BP)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            when (currentMode) {
                OrbMode.CLOCK -> {
                    invalidate()
                    mainHandler.postDelayed(this, 100L) // Smooth 10Hz mechanical watch sweep
                }
                OrbMode.GLOBE -> {
                    globeRenderer.renderFrame()
                    invalidate()
                    mainHandler.postDelayed(this, 250L) // Butter-smooth 4Hz live Earth & Sun update
                }
                OrbMode.BP -> {
                    // Idle BP requires zero background polling
                }
            }
        }
    }

    // Luxury Dark Jewel Palette: Banker (Deep Ruby Crimson), Player (Deep Royal Sapphire), Idle (Obsidian)
    private val colorRed = Color.parseColor("#9E1324")
    private val colorBlue = Color.parseColor("#0F3878")
    private val colorIdle = Color.parseColor("#1C242B")

    // Reusable Paints (zero allocations in onDraw)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
    }
    private val meridianPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.argb(55, 255, 255, 255)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val textShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 0, 0, 0)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val morphRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#F3DDA0")
    }

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private val ovalRect = RectF()
    private val clipPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        mainHandler.removeCallbacks(tickerRunnable)
        if (currentMode != OrbMode.BP) {
            mainHandler.post(tickerRunnable)
        }
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(tickerRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        radius = min(w, h) * 0.42f

        clipPath.reset()
        clipPath.addCircle(cx, cy, radius, Path.Direction.CW)

        shadowPaint.shader = RadialGradient(
            cx, cy + radius * 0.14f, radius * 1.15f,
            intArrayOf(Color.argb(120, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.7f, 1.0f),
            Shader.TileMode.CLAMP
        )

        shadingPaint.shader = RadialGradient(
            cx - radius * 0.35f, cy - radius * 0.35f, radius * 1.45f,
            intArrayOf(
                Color.argb(85, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Color.argb(145, 0, 0, 0)
            ),
            floatArrayOf(0.0f, 0.46f, 1.0f),
            Shader.TileMode.CLAMP
        )

        specularPaint.shader = RadialGradient(
            cx - radius * 0.32f, cy - radius * 0.36f, radius * 0.45f,
            intArrayOf(Color.argb(195, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(165, 255, 255, 255),
            Color.argb(105, 226, 199, 133),
            Shader.TileMode.CLAMP
        )

        textPaint.textSize = radius * 0.95f
        textShadowPaint.textSize = radius * 0.95f

        clockRenderer.updateMetrics(cx, cy, radius)
        globeRenderer.updateMetrics(cx, cy, radius)
    }

    fun onSingleTap(touchX: Float = 0f, touchY: Float = 0f) {
        if (currentMode == OrbMode.BP) {
            spin(touchX, touchY)
        }
    }

    /**
     * Cycles infinitely on Long Press: 3D Earth -> Clock -> BP Ball -> 3D Earth
     */
    fun cycleMode() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        spinAnimator?.cancel()
        isSpinning = false
        mainHandler.removeCallbacks(tickerRunnable)

        currentMode = currentMode.next()

        if (currentMode == OrbMode.GLOBE) {
            globeRenderer.renderFrame()
        }

        if (currentMode != OrbMode.BP) {
            mainHandler.post(tickerRunnable)
        }

        // Elegant 320ms spring-like scale + champagne shimmer ring transition
        morphAnimator?.cancel()
        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator(2.0f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                morphScale = 0.84f + 0.16f * t
                morphGlowAlpha = ((1f - t) * 210f).toInt().coerceIn(0, 210)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    morphScale = 1f
                    morphGlowAlpha = 0
                    invalidate()
                }
            })
            start()
        }
    }

    private fun spin(touchX: Float, touchY: Float) {
        if (isSpinning) return
        isSpinning = true
        hasSpun = true
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        val isBanker = randomEngine.nextBankerOrPlayer(touchX, touchY)
        val startAngle = ((angleDeg % 360f) + 360f) % 360f
        val targetRemainder = if (isBanker) 0f else 180f
        val deltaToTarget = (targetRemainder - startAngle + 360f) % 360f
        val endAngle = startAngle + (360f * 5) + deltaToTarget

        spinAnimator?.cancel()
        spinAnimator = ValueAnimator.ofFloat(startAngle, endAngle).apply {
            duration = 2000L // Exact 2-second spin
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener { anim ->
                angleDeg = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    isSpinning = false
                    angleDeg = targetRemainder
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    invalidate()
                }
            })
            start()
        }
    }

    fun cleanup() {
        mainHandler.removeCallbacks(tickerRunnable)
        spinAnimator?.cancel()
        morphAnimator?.cancel()
        globeRenderer.cleanup()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        canvas.save()
        if (morphScale != 1f) {
            canvas.scale(morphScale, morphScale, cx, cy)
        }

        // Floating drop shadow common to all 3 orb modes
        canvas.drawCircle(cx, cy + radius * 0.12f, radius * 1.12f, shadowPaint)

        when (currentMode) {
            OrbMode.GLOBE -> globeRenderer.draw(canvas)
            OrbMode.CLOCK -> clockRenderer.draw(canvas, clipPath)
            OrbMode.BP -> drawBpOrb(canvas)
        }

        // Subtle champagne shimmer ring when switching modes
        if (morphGlowAlpha > 0) {
            morphRingPaint.alpha = morphGlowAlpha
            canvas.drawCircle(cx, cy, radius + 2f, morphRingPaint)
        }

        canvas.restore()
    }

    private fun drawBpOrb(canvas: Canvas) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        basePaint.color = if (!hasSpun) {
            colorIdle
        } else {
            val fraction = (cosA + 1f) / 2f
            blendColor(colorBlue, colorRed, fraction)
        }

        canvas.drawCircle(cx, cy, radius, basePaint)

        canvas.save()
        canvas.clipPath(clipPath)

        for (i in 0 until 3) {
            val mRad = rad + (i * Math.PI / 3.0)
            val halfWidth = abs(cos(mRad).toFloat()) * radius
            ovalRect.set(cx - halfWidth, cy - radius, cx + halfWidth, cy + radius)
            canvas.drawOval(ovalRect, meridianPaint)
        }

        val label: String
        val scaleX: Float
        val offsetX: Float

        if (!hasSpun) {
            label = "•"
            scaleX = 1f
            offsetX = 0f
        } else if (cosA >= 0f) {
            label = "B"
            scaleX = cosA
            offsetX = radius * 0.52f * sinA
        } else {
            label = "P"
            scaleX = -cosA
            offsetX = -radius * 0.52f * sinA
        }

        if (scaleX > 0.06f) {
            canvas.save()
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.translate(cx + offsetX, textY)
            canvas.scale(scaleX, 1f)
            val alpha = (min(1f, scaleX * 1.4f) * 255).toInt()
            textPaint.alpha = alpha
            textShadowPaint.alpha = (alpha * 0.5f).toInt()
            canvas.drawText(label, 2f, 3f, textShadowPaint)
            canvas.drawText(label, 0f, 0f, textPaint)
            canvas.restore()
        }

        canvas.drawCircle(cx, cy, radius, shadingPaint)
        canvas.drawCircle(cx - radius * 0.28f, cy - radius * 0.30f, radius * 0.38f, specularPaint)
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - 1f, rimPaint)
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(c1) * inv + Color.red(c2) * ratio).toInt()
        val g = (Color.green(c1) * inv + Color.green(c2) * ratio).toInt()
        val b = (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt()
        return Color.rgb(r, g, b)
    }
}
