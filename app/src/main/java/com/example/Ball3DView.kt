package com.example.floatingbpball

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class OrbMode(val shortLabel: String) {
    GLOBE("EARTH"),
    CLOCK("CLOCK"),
    BP("B • P"),
    MOON("MOON"),
    BATTERY("POWER"),
    COMPASS("NORTH"),
    ZEN("ZEN");

    fun next(): OrbMode {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromName(name: String?): OrbMode =
            values().firstOrNull { it.name == name } ?: GLOBE
    }
}

class Ball3DView(
    context: Context,
    initialMode: OrbMode = OrbMode.GLOBE,
    private val onModeChanged: (OrbMode) -> Unit = {},
    private val onUserActivity: () -> Unit = {}
) : View(context) {

    var currentMode: OrbMode = initialMode
        private set

    private val randomEngine = EliteRandomEngine()
    private val globeRenderer = EarthGlobeRenderer(context.applicationContext)
    private val clockRenderer = AnalogueClockRenderer()
    private val moonRenderer = Moon3DRenderer(context.applicationContext)
    private val batteryRenderer = BatteryOrbRenderer(context.applicationContext)
    private val compassRenderer = CompassRenderer()
    private val zenRenderer = ZenOrbRenderer {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private val sensorController = OrbSensorController(context.applicationContext) {
        if (currentMode == OrbMode.BP && !isSpinning) {
            invalidate()
        }
    }

    private var angleDeg = 0f
    private var hasSpun = false
    private var isSpinning = false
    private var lastHalfTurnTick = -1
    private var spinAnimator: ValueAnimator? = null
    private val bpHistory = ArrayList<Boolean>(6)

    private var morphScale = 1f
    private var morphGlowAlpha = 0
    private var morphAnimator: ValueAnimator? = null
    private var modeLabelStartMs = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val labelVisible = (modeLabelStartMs > 0L && now - modeLabelStartMs < 1300L)

            when (currentMode) {
                OrbMode.GLOBE -> {
                    globeRenderer.renderFrame()
                    invalidate()
                    val delay = if (globeRenderer.isHighFpsNeeded() || labelVisible) 33L else 250L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.CLOCK -> {
                    invalidate()
                    val delay = if (clockRenderer.isTimerRunning || labelVisible) 50L else 100L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.MOON -> {
                    moonRenderer.renderFrame()
                    invalidate()
                    val delay = if (moonRenderer.isShowcasing() || labelVisible) 33L else 1000L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.BATTERY -> {
                    batteryRenderer.addSlosh(sensorController.consumeSloshImpulse())
                    invalidate()
                    mainHandler.postDelayed(this, 33L)
                }
                OrbMode.COMPASS -> {
                    invalidate()
                    mainHandler.postDelayed(this, 33L)
                }
                OrbMode.ZEN -> {
                    invalidate()
                    mainHandler.postDelayed(this, 33L)
                }
                OrbMode.BP -> {
                    if (labelVisible) {
                        invalidate()
                        mainHandler.postDelayed(this, 33L)
                    }
                }
            }
        }
    }

    private val colorRed = Color.parseColor("#9E1324")
    private val colorBlue = Color.parseColor("#0F3878")
    private val colorIdle = Color.parseColor("#1C242B")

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
    private val historyDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val historyRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(235, 255, 244, 210)
    }
    private val morphRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#F3DDA0")
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 8, 13, 24)
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f
        color = Color.argb(190, 232, 206, 146)
    }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF7E4")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.14f
    }

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f
    private val ovalRect = RectF()
    private val pillRect = RectF()
    private val clipPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sensorController.start()
        sensorController.setCompassActive(currentMode == OrbMode.COMPASS)
        if (currentMode == OrbMode.BATTERY) batteryRenderer.refreshBatteryNow()
        if (currentMode == OrbMode.ZEN) zenRenderer.onEnter()
        restartTicker()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(tickerRunnable)
        sensorController.stop()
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
            0f, 0f, radius * 0.44f,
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

        textPaint.textSize = radius * 0.92f
        textShadowPaint.textSize = radius * 0.92f
        historyRingPaint.strokeWidth = radius * 0.025f
        pillTextPaint.textSize = radius * 0.21f

        globeRenderer.updateMetrics(cx, cy, radius)
        clockRenderer.updateMetrics(cx, cy, radius)
        moonRenderer.updateMetrics(cx, cy, radius)
        batteryRenderer.updateMetrics(cx, cy, radius)
        compassRenderer.updateMetrics(cx, cy, radius)
        zenRenderer.updateMetrics(cx, cy, radius)
    }

    fun onSingleTap(touchX: Float = 0f, touchY: Float = 0f) {
        onUserActivity()
        when (currentMode) {
            OrbMode.GLOBE -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                globeRenderer.focusLocalTimezone()
                restartTicker()
            }
            OrbMode.CLOCK -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                clockRenderer.toggleFocusTimer()
                restartTicker()
            }
            OrbMode.BP -> {
                spin(touchX, touchY)
            }
            OrbMode.MOON -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                moonRenderer.triggerPhaseShowcase()
                restartTicker()
            }
            OrbMode.BATTERY -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                batteryRenderer.triggerSplash()
                invalidate()
            }
            OrbMode.COMPASS -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                compassRenderer.toggleDigitalReadout()
                invalidate()
            }
            OrbMode.ZEN -> {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                zenRenderer.toggleHapticCue()
                invalidate()
            }
        }
    }

    fun cycleMode() {
        onUserActivity()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        spinAnimator?.cancel()
        isSpinning = false
        mainHandler.removeCallbacks(tickerRunnable)

        currentMode = currentMode.next()
        onModeChanged(currentMode)
        modeLabelStartMs = SystemClock.elapsedRealtime()

        sensorController.setCompassActive(currentMode == OrbMode.COMPASS)

        when (currentMode) {
            OrbMode.GLOBE -> globeRenderer.renderFrame()
            OrbMode.MOON -> moonRenderer.renderFrame()
            OrbMode.BATTERY -> batteryRenderer.refreshBatteryNow()
            OrbMode.ZEN -> zenRenderer.onEnter()
            else -> {}
        }

        restartTicker()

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

    private fun restartTicker() {
        mainHandler.removeCallbacks(tickerRunnable)
        mainHandler.post(tickerRunnable)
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
        lastHalfTurnTick = (startAngle / 180f).toInt()

        spinAnimator?.cancel()
        spinAnimator = ValueAnimator.ofFloat(startAngle, endAngle).apply {
            duration = 2000L
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener { anim ->
                angleDeg = anim.animatedValue as Float
                val halfTurn = (angleDeg / 180f).toInt()
                if (halfTurn != lastHalfTurnTick) {
                    lastHalfTurnTick = halfTurn
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    isSpinning = false
                    angleDeg = targetRemainder
                    if (bpHistory.size >= 6) bpHistory.removeAt(0)
                    bpHistory.add(isBanker)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onUserActivity()
                    invalidate()
                }
            })
            start()
        }
    }

    fun cleanup() {
        mainHandler.removeCallbacks(tickerRunnable)
        sensorController.stop()
        spinAnimator?.cancel()
        morphAnimator?.cancel()
        globeRenderer.cleanup()
        moonRenderer.cleanup()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val tx = sensorController.tiltX
        val ty = sensorController.tiltY

        canvas.save()
        if (morphScale != 1f) {
            canvas.scale(morphScale, morphScale, cx, cy)
        }

        canvas.drawCircle(cx, cy + radius * 0.12f, radius * 1.12f, shadowPaint)

        when (currentMode) {
            OrbMode.GLOBE -> globeRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.CLOCK -> clockRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.BP -> drawBpOrb(canvas, tx, ty)
            OrbMode.MOON -> moonRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.BATTERY -> batteryRenderer.draw(canvas, clipPath, tx, ty, sensorController.liquidTiltRad)
            OrbMode.COMPASS -> compassRenderer.draw(canvas, clipPath, sensorController.azimuthDeg, tx, ty)
            OrbMode.ZEN -> zenRenderer.draw(canvas, clipPath, tx, ty)
        }

        if (morphGlowAlpha > 0) {
            morphRingPaint.alpha = morphGlowAlpha
            canvas.drawCircle(cx, cy, radius + 2f, morphRingPaint)
        }

        drawModeSwitchPill(canvas)

        canvas.restore()
    }

    private fun drawModeSwitchPill(canvas: Canvas) {
        if (modeLabelStartMs <= 0L) return
        val age = SystemClock.elapsedRealtime() - modeLabelStartMs
        if (age >= 1250L) {
            modeLabelStartMs = 0L
            return
        }
        val alphaFrac = when {
            age < 850L -> 1f
            else -> 1f - (age - 850f) / 400f
        }.coerceIn(0f, 1f)

        val label = currentMode.shortLabel
        val textW = pillTextPaint.measureText(label)
        val pw = (textW + radius * 0.34f).coerceAtMost(radius * 1.65f)
        val ph = radius * 0.36f
        val py = cy + radius * 0.56f
        pillRect.set(cx - pw * 0.5f, py - ph * 0.5f, cx + pw * 0.5f, py + ph * 0.5f)

        pillBgPaint.alpha = (215 * alphaFrac).toInt()
        pillBorderPaint.alpha = (195 * alphaFrac).toInt()
        pillTextPaint.alpha = (255 * alphaFrac).toInt()

        canvas.drawRoundRect(pillRect, ph * 0.5f, ph * 0.5f, pillBgPaint)
        canvas.drawRoundRect(pillRect, ph * 0.5f, ph * 0.5f, pillBorderPaint)
        val ty = pillRect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) * 0.5f
        canvas.drawText(label, cx, ty, pillTextPaint)
    }

    private fun drawBpOrb(canvas: Canvas, tiltX: Float, tiltY: Float) {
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
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f - radius * 0.04f
            canvas.translate(cx + offsetX, textY)
            canvas.scale(scaleX, 1f)
            val alpha = (min(1f, scaleX * 1.4f) * 255).toInt()
            textPaint.alpha = alpha
            textShadowPaint.alpha = (alpha * 0.5f).toInt()
            canvas.drawText(label, 2f, 3f, textShadowPaint)
            canvas.drawText(label, 0f, 0f, textPaint)
            canvas.restore()
        }

        if (bpHistory.isNotEmpty()) {
            val n = bpHistory.size
            val arcR = radius * 0.78f
            val stepDeg = 13.5
            val startDeg = 90.0 - (n - 1) * stepDeg * 0.5
            val dotR = radius * 0.062f
            for (i in 0 until n) {
                val deg = startDeg + i * stepDeg
                val aRad = Math.toRadians(deg)
                val dx = cx + cos(aRad).toFloat() * arcR
                val dy = cy + sin(aRad).toFloat() * arcR
                val isB = bpHistory[i]
                historyDotPaint.color = if (isB) Color.parseColor("#F43F5E") else Color.parseColor("#3B82F6")
                historyDotPaint.alpha = if (i == n - 1) 255 else 195
                canvas.drawCircle(dx, dy, if (i == n - 1) dotR * 1.15f else dotR, historyDotPaint)
                if (i == n - 1) {
                    canvas.drawCircle(dx, dy, dotR * 1.25f, historyRingPaint)
                }
            }
        }

        canvas.drawCircle(cx, cy, radius, shadingPaint)
        canvas.save()
        canvas.translate(
            cx - radius * 0.28f + tiltX * radius * 0.16f,
            cy - radius * 0.30f + tiltY * radius * 0.16f
        )
        canvas.drawCircle(0f, 0f, radius * 0.42f, specularPaint)
        canvas.restore()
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
