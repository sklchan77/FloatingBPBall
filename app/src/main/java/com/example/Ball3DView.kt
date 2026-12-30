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

enum class OrbMode(val shortLabel: String, val accentColor: Int, val isInnerRing: Boolean) {
    // Inner Ring: 8 Signature Modes (exact 45-degree octagonal symmetry)
    GLOBE("EARTH", Color.parseColor("#38BDF8"), true),
    CLOCK("CLOCK", Color.parseColor("#EED6A0"), true),
    BP("B • P", Color.parseColor("#F43F5E"), true),
    DICE("DICE", Color.parseColor("#FB7185"), true),
    LED("LED", Color.parseColor("#FBBF24"), true),
    HYPNO("HYPNO", Color.parseColor("#C084FC"), true),
    COSMOS("COSMOS", Color.parseColor("#F59E0B"), true),
    MOON("MOON", Color.parseColor("#CBD5E1"), true),

    // Outer Ring: 12 Horological Sensor & Math Modes (exact 12-hour watch symmetry)
    BATTERY("POWER", Color.parseColor("#10B981"), false),
    COMPASS("NORTH", Color.parseColor("#F59E0B"), false),
    ZEN("ZEN", Color.parseColor("#2DD4BF"), false),
    LEVEL("LEVEL", Color.parseColor("#34D399"), false),
    ORRERY("ORBIT", Color.parseColor("#FBBF24"), false),
    HOURGLASS("SAND", Color.parseColor("#F59E0B"), false),
    EMF("EMF", Color.parseColor("#A855F7"), false),
    MARBLE("MARBLE", Color.parseColor("#FB7185"), false),
    METRONOME("BEAT", Color.parseColor("#E8CA82"), false),
    SOLARDIAL("SUN", Color.parseColor("#FB923C"), false),
    LUX("LUX", Color.parseColor("#FEF08A"), false),
    BAROMETER("BARO", Color.parseColor("#60A5FA"), false);
}

class Ball3DView(
    context: Context,
    initialMode: OrbMode = OrbMode.GLOBE,
    private val onUserActivity: () -> Unit = {}
) : View(context) {

    var currentMode: OrbMode = initialMode
        private set

    private var isPausedForMenu = false

    // All 20 Renderers & Engines
    private val randomEngine = EliteRandomEngine()
    private val globeRenderer = EarthGlobeRenderer(context.applicationContext)
    private val clockRenderer = AnalogueClockRenderer()
    private val diceRenderer = Dice3DRenderer(
        randomEngine,
        onTick = { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
        onLand = { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    )
    private val ledRenderer = LedNumberRenderer(
        randomEngine,
        onTick = { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
        onLock = { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    )
    private val hypnoRenderer = HypnotizerRenderer()
    private val blackHoleRenderer = BlackHoleRenderer()
    private val moonRenderer = Moon3DRenderer(context.applicationContext)
    private val batteryRenderer = BatteryOrbRenderer(context.applicationContext)
    private val compassRenderer = CompassRenderer()
    private val zenRenderer = ZenOrbRenderer {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    private val levelRenderer = BubbleLevelRenderer {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    private val orreryRenderer = SolarOrreryRenderer()
    private val hourglassRenderer = HourglassRenderer {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    private val emfRenderer = EmfOrbRenderer()
    private val marbleRenderer = MarbleToyRenderer(randomEngine) {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
    private val metronomeRenderer = MetronomeRenderer { isAccent ->
        performHapticFeedback(
            if (isAccent) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.CLOCK_TICK
        )
    }
    private val solarDialRenderer = SolarDialRenderer()
    private val luxRenderer = LuxMeterRenderer()
    private val barometerRenderer = BarometerRenderer()

    private val sensorController = OrbSensorController(context.applicationContext) {
        if (currentMode == OrbMode.BP && !isSpinning && !isPausedForMenu) {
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
    private var transientBadgeText: String? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (isPausedForMenu) return

            val now = SystemClock.elapsedRealtime()
            val labelVisible = (modeLabelStartMs > 0L && now - modeLabelStartMs < 1300L)

            when (currentMode) {
                OrbMode.GLOBE -> {
                    globeRenderer.renderFrame()
                    invalidate()
                    val delay = if (globeRenderer.isHighFpsNeeded() || labelVisible) 33L else 50L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.CLOCK -> {
                    invalidate()
                    val delay = if (clockRenderer.isTimerRunning || labelVisible) 50L else 100L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.DICE -> {
                    if (sensorController.consumeShake()) diceRenderer.roll()
                    invalidate()
                    val delay = if (diceRenderer.isRollingNow() || labelVisible) 24L else 80L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.LED -> {
                    if (sensorController.consumeShake()) ledRenderer.roll()
                    invalidate()
                    val delay = if (ledRenderer.isRollingNow() || labelVisible) 33L else 120L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.HYPNO, OrbMode.COSMOS -> {
                    invalidate()
                    mainHandler.postDelayed(this, 33L)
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
                OrbMode.COMPASS,
                OrbMode.ZEN,
                OrbMode.LEVEL,
                OrbMode.HOURGLASS,
                OrbMode.EMF,
                OrbMode.MARBLE,
                OrbMode.METRONOME -> {
                    invalidate()
                    mainHandler.postDelayed(this, 33L)
                }
                OrbMode.ORRERY -> {
                    invalidate()
                    mainHandler.postDelayed(this, 50L)
                }
                OrbMode.SOLARDIAL -> {
                    invalidate()
                    val delay = if (labelVisible) 33L else 1000L
                    mainHandler.postDelayed(this, delay)
                }
                OrbMode.LUX -> {
                    invalidate()
                    mainHandler.postDelayed(this, 100L)
                }
                OrbMode.BAROMETER -> {
                    invalidate()
                    mainHandler.postDelayed(this, 250L)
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
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.6f }
    private val meridianPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = Color.argb(55, 255, 255, 255) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val textShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(140, 0, 0, 0); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val historyDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val historyRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(235, 255, 244, 210) }
    private val morphRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.5f; color = Color.parseColor("#F3DDA0") }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(215, 8, 13, 24) }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f; color = Color.argb(190, 232, 206, 146) }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFF7E4"); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.14f }

    private var cx = 0f; private var cy = 0f; private var radius = 0f
    private val ovalRect = RectF(); private val pillRect = RectF(); private val clipPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        sensorController.start()
        sensorController.configureForMode(currentMode)
        onEnterMode(currentMode)
        restartTicker()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(tickerRunnable)
        sensorController.stop()
        super.onDetachedFromWindow()
    }

    fun setPausedForMenu(paused: Boolean) {
        if (isPausedForMenu == paused) return
        isPausedForMenu = paused
        if (paused) mainHandler.removeCallbacks(tickerRunnable) else restartTicker()
    }

    /** Displays a crisp fading pill (e.g., live 175% during pinch-to-zoom). */
    fun showTransientBadge(text: String) {
        transientBadgeText = text
        modeLabelStartMs = SystemClock.elapsedRealtime()
        restartTicker()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f; cy = h / 2f; radius = min(w, h) * 0.36f
        clipPath.reset(); clipPath.addCircle(cx, cy, radius, Path.Direction.CW)

        shadowPaint.shader = RadialGradient(cx, cy + radius * 0.14f, radius * 1.15f, intArrayOf(Color.argb(120, 0, 0, 0), Color.TRANSPARENT), floatArrayOf(0.7f, 1.0f), Shader.TileMode.CLAMP)
        shadingPaint.shader = RadialGradient(cx - radius * 0.35f, cy - radius * 0.35f, radius * 1.45f, intArrayOf(Color.argb(85, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(145, 0, 0, 0)), floatArrayOf(0.0f, 0.46f, 1.0f), Shader.TileMode.CLAMP)
        specularPaint.shader = RadialGradient(0f, 0f, radius * 0.44f, intArrayOf(Color.argb(195, 255, 255, 255), Color.TRANSPARENT), floatArrayOf(0.0f, 1.0f), Shader.TileMode.CLAMP)
        rimPaint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, Color.argb(165, 255, 255, 255), Color.argb(105, 226, 199, 133), Shader.TileMode.CLAMP)

        rimPaint.strokeWidth = (radius * 0.044f).coerceAtLeast(1.8f)
        meridianPaint.strokeWidth = (radius * 0.026f).coerceAtLeast(1.2f)
        morphRingPaint.strokeWidth = (radius * 0.048f).coerceAtLeast(2.0f)
        pillBorderPaint.strokeWidth = (radius * 0.022f).coerceAtLeast(1.0f)
        textPaint.textSize = radius * 0.92f; textShadowPaint.textSize = radius * 0.92f
        historyRingPaint.strokeWidth = (radius * 0.025f).coerceAtLeast(1.0f); pillTextPaint.textSize = radius * 0.21f

        globeRenderer.updateMetrics(cx, cy, radius)
        clockRenderer.updateMetrics(cx, cy, radius)
        diceRenderer.updateMetrics(cx, cy, radius)
        ledRenderer.updateMetrics(cx, cy, radius)
        hypnoRenderer.updateMetrics(cx, cy, radius)
        blackHoleRenderer.updateMetrics(cx, cy, radius)
        moonRenderer.updateMetrics(cx, cy, radius)
        batteryRenderer.updateMetrics(cx, cy, radius)
        compassRenderer.updateMetrics(cx, cy, radius)
        zenRenderer.updateMetrics(cx, cy, radius)
        levelRenderer.updateMetrics(cx, cy, radius)
        orreryRenderer.updateMetrics(cx, cy, radius)
        hourglassRenderer.updateMetrics(cx, cy, radius)
        emfRenderer.updateMetrics(cx, cy, radius)
        marbleRenderer.updateMetrics(cx, cy, radius)
        metronomeRenderer.updateMetrics(cx, cy, radius)
        solarDialRenderer.updateMetrics(cx, cy, radius)
        luxRenderer.updateMetrics(cx, cy, radius)
        barometerRenderer.updateMetrics(cx, cy, radius)
    }

    fun onSingleTap(rawX: Float = 0f, rawY: Float = 0f, localX: Float = cx, localY: Float = cy) {
        onUserActivity()
        when (currentMode) {
            OrbMode.GLOBE -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); globeRenderer.focusLocalTimezone(); restartTicker() }
            OrbMode.CLOCK -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); clockRenderer.toggleFocusTimer(); restartTicker() }
            OrbMode.BP -> spin(rawX, rawY)
            OrbMode.DICE -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); diceRenderer.handleTap(rawX, rawY, localX, localY); restartTicker() }
            OrbMode.LED -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); ledRenderer.handleTap(rawX, rawY, localX, localY); restartTicker() }
            OrbMode.HYPNO -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); hypnoRenderer.cycleStyle(); invalidate() }
            OrbMode.COSMOS -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); blackHoleRenderer.cycleSpectrumWithFlare(); invalidate() }
            OrbMode.MOON -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); moonRenderer.triggerPhaseShowcase(); restartTicker() }
            OrbMode.BATTERY -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); batteryRenderer.triggerSplash(); invalidate() }
            OrbMode.COMPASS -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); compassRenderer.toggleDigitalReadout(); invalidate() }
            OrbMode.ZEN -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); zenRenderer.toggleHapticCue(); invalidate() }
            OrbMode.LEVEL -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); levelRenderer.toggleNumeric(); invalidate() }
            OrbMode.ORRERY -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); orreryRenderer.toggleZoom(); invalidate() }
            OrbMode.HOURGLASS -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); hourglassRenderer.cyclePresetOrReset(); invalidate() }
            OrbMode.EMF -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); emfRenderer.toggleNumeric(); invalidate() }
            OrbMode.MARBLE -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); marbleRenderer.flick(); invalidate() }
            OrbMode.METRONOME -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); metronomeRenderer.cycleBpm(); invalidate() }
            OrbMode.SOLARDIAL -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); solarDialRenderer.toggleReadout(); invalidate() }
            OrbMode.LUX -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); luxRenderer.togglePeak(); invalidate() }
            OrbMode.BAROMETER -> { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); barometerRenderer.resetBaseline(if (sensorController.hasPressureReading) sensorController.pressureHpa else 0f); invalidate() }
        }
    }

    fun setMode(mode: OrbMode) {
        onUserActivity()
        isPausedForMenu = false
        spinAnimator?.cancel()
        isSpinning = false
        mainHandler.removeCallbacks(tickerRunnable)

        currentMode = mode
        transientBadgeText = null
        modeLabelStartMs = SystemClock.elapsedRealtime()
        sensorController.configureForMode(mode)
        onEnterMode(mode)
        restartTicker()

        morphRingPaint.color = mode.accentColor
        morphAnimator?.cancel()
        morphAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator(2.0f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                morphScale = 0.82f + 0.18f * t
                morphGlowAlpha = ((1f - t) * 220f).toInt().coerceIn(0, 220)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    morphScale = 1f; morphGlowAlpha = 0; invalidate()
                }
            })
            start()
        }
    }

    private fun onEnterMode(mode: OrbMode) {
        when (mode) {
            OrbMode.GLOBE -> globeRenderer.renderFrame()
            OrbMode.HYPNO -> hypnoRenderer.onEnter()
            OrbMode.COSMOS -> blackHoleRenderer.onEnter()
            OrbMode.MOON -> moonRenderer.renderFrame()
            OrbMode.BATTERY -> batteryRenderer.refreshBatteryNow()
            OrbMode.ZEN -> zenRenderer.onEnter()
            OrbMode.HOURGLASS -> hourglassRenderer.onEnter()
            OrbMode.EMF -> emfRenderer.onEnter()
            OrbMode.MARBLE -> marbleRenderer.onEnter()
            OrbMode.METRONOME -> metronomeRenderer.onEnter()
            OrbMode.LUX -> luxRenderer.onEnter()
            else -> {}
        }
    }

    private fun restartTicker() {
        mainHandler.removeCallbacks(tickerRunnable)
        if (!isPausedForMenu) mainHandler.post(tickerRunnable)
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
        hypnoRenderer.cleanup()
        blackHoleRenderer.cleanup()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val tx = sensorController.tiltX
        val ty = sensorController.tiltY

        canvas.save()
        if (morphScale != 1f) canvas.scale(morphScale, morphScale, cx, cy)
        Orb3DChrome.drawGroundedShadow(canvas, cx, cy, radius)

        when (currentMode) {
            OrbMode.GLOBE -> globeRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.CLOCK -> clockRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.BP -> drawBpOrb(canvas, tx, ty)
            OrbMode.DICE -> diceRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.LED -> ledRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.HYPNO -> hypnoRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.COSMOS -> blackHoleRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.MOON -> moonRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.BATTERY -> batteryRenderer.draw(canvas, clipPath, tx, ty, sensorController.liquidTiltRad)
            OrbMode.COMPASS -> compassRenderer.draw(canvas, clipPath, sensorController.azimuthDeg, tx, ty)
            OrbMode.ZEN -> zenRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.LEVEL -> levelRenderer.draw(canvas, clipPath, sensorController.rawGx, sensorController.rawGy, sensorController.rawGz, tx, ty)
            OrbMode.ORRERY -> orreryRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.HOURGLASS -> hourglassRenderer.draw(canvas, clipPath, sensorController.rawGy, tx, ty)
            OrbMode.EMF -> emfRenderer.draw(canvas, clipPath, sensorController.hasMagnetSensor, sensorController.magneticUt, tx, ty)
            OrbMode.MARBLE -> marbleRenderer.draw(canvas, clipPath, sensorController.rawGx, sensorController.rawGy, tx, ty)
            OrbMode.METRONOME -> metronomeRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.SOLARDIAL -> solarDialRenderer.draw(canvas, clipPath, tx, ty)
            OrbMode.LUX -> luxRenderer.draw(canvas, clipPath, sensorController.hasLightSensor, sensorController.ambientLux, tx, ty)
            OrbMode.BAROMETER -> barometerRenderer.draw(canvas, clipPath, sensorController.hasPressureSensor, sensorController.hasPressureReading, sensorController.pressureHpa, tx, ty)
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
        if (age >= 1250L) { modeLabelStartMs = 0L; transientBadgeText = null; return }
        val alphaFrac = (if (age < 850L) 1f else 1f - (age - 850f) / 400f).coerceIn(0f, 1f)

        val label = transientBadgeText ?: currentMode.shortLabel
        val textW = pillTextPaint.measureText(label)
        val pw = (textW + radius * 0.34f).coerceAtMost(radius * 1.65f)
        val ph = radius * 0.36f
        val py = cy + radius * 0.56f
        pillRect.set(cx - pw * 0.5f, py - ph * 0.5f, cx + pw * 0.5f, py + ph * 0.5f)

        pillBgPaint.alpha = (215 * alphaFrac).toInt()
        pillBorderPaint.alpha = (195 * alphaFrac).toInt()
        pillTextPaint.alpha = (255 * alphaFrac).toInt()

        Orb3DChrome.drawRaisedPill(canvas, pillRect, Color.argb((195 * alphaFrac).toInt(), 232, 206, 146))
        val ty = pillRect.centerY() - (pillTextPaint.descent() + pillTextPaint.ascent()) * 0.5f
        canvas.drawText(label, cx, ty, pillTextPaint)
    }

    private fun drawBpOrb(canvas: Canvas, tiltX: Float, tiltY: Float) {
        val rad = Math.toRadians(angleDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        basePaint.color = if (!hasSpun) colorIdle else blendColor(colorBlue, colorRed, (cosA + 1f) / 2f)
        canvas.drawCircle(cx, cy, radius, basePaint)

        canvas.save(); canvas.clipPath(clipPath)
        for (i in 0 until 3) {
            val halfWidth = abs(cos(rad + i * Math.PI / 3.0).toFloat()) * radius
            ovalRect.set(cx - halfWidth, cy - radius, cx + halfWidth, cy + radius)
            canvas.drawOval(ovalRect, meridianPaint)
        }

        val label: String; val scaleX: Float; val offsetX: Float
        if (!hasSpun) { label = "•"; scaleX = 1f; offsetX = 0f }
        else if (cosA >= 0f) { label = "B"; scaleX = cosA; offsetX = radius * 0.52f * sinA }
        else { label = "P"; scaleX = -cosA; offsetX = -radius * 0.52f * sinA }

        if (scaleX > 0.06f) {
            canvas.save()
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f - radius * 0.04f
            canvas.translate(cx + offsetX, textY)
            canvas.scale(scaleX, 1f)
            val alpha = (min(1f, scaleX * 1.4f) * 255).toInt()
            textPaint.alpha = alpha; textShadowPaint.alpha = (alpha * 0.5f).toInt()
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
                val aRad = Math.toRadians(startDeg + i * stepDeg)
                val dx = cx + cos(aRad).toFloat() * arcR
                val dy = cy + sin(aRad).toFloat() * arcR
                historyDotPaint.color = if (bpHistory[i]) Color.parseColor("#F43F5E") else Color.parseColor("#3B82F6")
                historyDotPaint.alpha = if (i == n - 1) 255 else 195
                canvas.drawCircle(dx, dy, if (i == n - 1) dotR * 1.15f else dotR, historyDotPaint)
                if (i == n - 1) canvas.drawCircle(dx, dy, dotR * 1.25f, historyRingPaint)
            }
        }

        canvas.drawCircle(cx, cy, radius, shadingPaint)
        Orb3DChrome.drawSapphireDome(canvas, cx, cy, radius, tiltX, tiltY, 1.05f)
        canvas.restore()
        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, MetallicFinish.OBSIDIAN_GLASS, tiltX, tiltY, 0.056f)
    }

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val inv = 1f - ratio
        return Color.rgb(
            (Color.red(c1) * inv + Color.red(c2) * ratio).toInt(),
            (Color.green(c1) * inv + Color.green(c2) * ratio).toInt(),
            (Color.blue(c1) * inv + Color.blue(c2) * ratio).toInt()
        )
    }
}
