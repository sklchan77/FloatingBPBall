package com.example.floatingbpball

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class Ball3DView(context: Context) : View(context) {

    private val randomEngine = EliteRandomEngine()
    private var angleDeg = 0f
    private var hasSpun = false
    private var isSpinning = false
    private var spinAnimator: ValueAnimator? = null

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

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private val ovalRect = RectF()
    private val clipPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        radius = min(w, h) * 0.42f

        clipPath.reset()
        clipPath.addCircle(cx, cy, radius, Path.Direction.CW)

        // Soft drop shadow beneath the floating orb
        shadowPaint.shader = RadialGradient(
            cx, cy + radius * 0.14f, radius * 1.15f,
            intArrayOf(Color.argb(120, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.7f, 1.0f),
            Shader.TileMode.CLAMP
        )

        // 3D spherical lighting overlay tuned for rich dark jewel tones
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

        // Crisp glossy highlight on upper-left curve
        specularPaint.shader = RadialGradient(
            cx - radius * 0.32f, cy - radius * 0.36f, radius * 0.45f,
            intArrayOf(Color.argb(195, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )

        // Subtle silver-champagne reflective rim so the darker orb pops on any wallpaper
        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(165, 255, 255, 255),
            Color.argb(105, 226, 199, 133),
            Shader.TileMode.CLAMP
        )

        textPaint.textSize = radius * 0.95f
        textShadowPaint.textSize = radius * 0.95f
    }

    fun spin(touchX: Float = 0f, touchY: Float = 0f) {
        if (isSpinning) return
        isSpinning = true
        hasSpun = true
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        val isBanker = randomEngine.nextBankerOrPlayer(touchX, touchY) // true = B (Ruby), false = P (Sapphire)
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
            addListener(object : android.animation.AnimatorListenerAdapter() {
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
        spinAnimator?.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 1. Floating drop shadow
        canvas.drawCircle(cx, cy + radius * 0.12f, radius * 1.12f, shadowPaint)

        // 2. Calculate 3D rotation phase
        val rad = Math.toRadians(angleDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        // Smooth color transition between Deep Ruby (cosA = +1) and Deep Sapphire (cosA = -1)
        basePaint.color = if (!hasSpun) {
            colorIdle
        } else {
            val fraction = (cosA + 1f) / 2f
            blendColor(colorBlue, colorRed, fraction)
        }

        // 3. Draw base sphere
        canvas.drawCircle(cx, cy, radius, basePaint)

        // Clip interior 3D effects to sphere boundary
        canvas.save()
        canvas.clipPath(clipPath)

        // 4. Draw rotating 3D meridian lines to emphasize spherical spin
        for (i in 0 until 3) {
            val mRad = rad + (i * Math.PI / 3.0)
            val halfWidth = abs(cos(mRad).toFloat()) * radius
            ovalRect.set(cx - halfWidth, cy - radius, cx + halfWidth, cy + radius)
            canvas.drawOval(ovalRect, meridianPaint)
        }

        // 5. Draw 3D-projected letter wrapped onto the front/back hemisphere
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

        // 6. Apply 3D shading + glossy specular highlight
        canvas.drawCircle(cx, cy, radius, shadingPaint)
        canvas.drawCircle(cx - radius * 0.28f, cy - radius * 0.30f, radius * 0.38f, specularPaint)
        canvas.restore()

        // 7. Crisp glass-metallic edge rim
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
