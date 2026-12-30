package com.example.floatingbpball

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.*

/**
 * World-Class 3D Dual-Tier Horological Command Ring (20 Modes) + Live 50%–400% Size Control Dock.
 *
 * - Inner Ring (8 Signature Modes — 45° symmetry): EARTH, CLOCK, B•P, DICE, LED, HYPNO, COSMOS, MOON
 * - Outer Ring (12 Instrument Modes — 30° clock symmetry): POWER, NORTH, ZEN, LEVEL, ORBIT, SAND, EMF, MARBLE, BEAT, SUN, LUX, BARO
 * - 3D Smoked-Glass Control Dock: Live draggable Size Slider (50%..400%) with - / + step buttons,
 *   live % pill (tap to reset 100%), plus instant EARTH & EXIT pills.
 */
class ModeSelectorRingView(
    context: Context,
    private val currentMode: OrbMode,
    initialScale: Float,
    private val anchorCenterX: Float,
    private val anchorCenterY: Float,
    private val onSelectMode: (OrbMode) -> Unit,
    private val onScaleChanged: (Float) -> Unit,
    private val onExitApp: () -> Unit,
    private val onDismiss: () -> Unit
) : View(context) {

    companion object {
        const val MIN_SCALE = 0.50f
        const val MAX_SCALE = 4.00f
    }

    private val innerModes = OrbMode.values().filter { it.isInnerRing }
    private val outerModes = OrbMode.values().filter { !it.isInnerRing }

    private var hoveredMode: OrbMode? = currentMode
    private var lastHapticMode: OrbMode? = currentMode
    private var currentScale = initialScale.coerceIn(MIN_SCALE, MAX_SCALE)
    private var isDraggingSlider = false
    private var lastSliderStepTick = -1

    private var animProgress = 0f
    private var isClosing = false
    private var openAnimator: ValueAnimator? = null

    private var ringCx = 0f
    private var ringCy = 0f
    private var ringScale = 1f

    private val density = resources.displayMetrics.density
    private var innerR = 0f
    private var outerR = 0f
    private var hubR = 0f
    private var nodeRInner = 0f
    private var nodeROuter = 0f
    private var haloR = 0f

    private val nodeX = FloatArray(OrbMode.values().size)
    private val nodeY = FloatArray(OrbMode.values().size)
    private val nodeHitR = FloatArray(OrbMode.values().size)

    // Bottom 3D Glass Control Dock geometry (Row 1: Size Slider, Row 2: EARTH + EXIT)
    private val dockPanelRect = RectF()
    private val minusBtnRect = RectF()
    private val plusBtnRect = RectF()
    private val pctPillRect = RectF()
    private val sliderTrackRect = RectF()
    private val sliderHitRect = RectF()
    private val homeBtnRect = RectF()
    private val exitBtnRect = RectF()

    // Paints
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(72, 232, 206, 146)
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(66, 232, 206, 146)
    }
    private val outerBezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outerRimHiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hubBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hubBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val nodeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeGlossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val nodeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.05f
    }
    private val hubTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF8E7")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.11f
    }
    private val hubSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 232, 206, 146)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        letterSpacing = 0.06f
    }

    private val dockBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dockBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(165, 232, 206, 146)
    }
    private val sliderRailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(150, 30, 41, 59)
    }
    private val sliderFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sliderThumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val sliderThumbRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFF8E7")
    }
    private val dockTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val pctTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE68A")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

    private val tmpRect = RectF()
    private val tmpPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        openAnimator?.cancel()
        openAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = OvershootInterpolator(1.08f)
            addUpdateListener { anim ->
                animProgress = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun closeWith(action: () -> Unit) {
        if (isClosing) return
        isClosing = true
        openAnimator?.cancel()
        openAnimator = ValueAnimator.ofFloat(animProgress.coerceAtMost(1f), 0f).apply {
            duration = 155L
            interpolator = DecelerateInterpolator(2.0f)
            addUpdateListener { anim ->
                animProgress = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    action()
                }
            })
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Fit both 324dp radial disc + 92dp sleek control dock cleanly on any screen orientation
        val availW = w - 20f * density
        val availH = h - 42f * density
        val scaleByW = availW / (332f * density)
        val scaleByH = availH / (432f * density)
        ringScale = min(1f, min(scaleByW, scaleByH)).coerceAtLeast(0.62f)

        hubR = 34f * density * ringScale
        innerR = 68f * density * ringScale
        outerR = 124f * density * ringScale
        haloR = 162f * density * ringScale
        nodeRInner = 15.0f * density * ringScale
        nodeROuter = 14.5f * density * ringScale

        val dockGap = 12f * density * ringScale
        val dockH = 84f * density * ringScale
        val dockW = 286f * density * ringScale

        val padX = max(haloR, dockW * 0.5f) + 10f * density
        val topPad = haloR + 24f * density
        val botPad = haloR + dockGap + dockH + 18f * density

        ringCx = anchorCenterX.coerceIn(padX, (w - padX).coerceAtLeast(padX))
        ringCy = anchorCenterY.coerceIn(topPad, (h - botPad).coerceAtLeast(topPad))

        for (i in innerModes.indices) {
            val mode = innerModes[i]
            val ang = Math.toRadians(-90.0 + i * (360.0 / innerModes.size))
            nodeX[mode.ordinal] = ringCx + cos(ang).toFloat() * innerR
            nodeY[mode.ordinal] = ringCy + sin(ang).toFloat() * innerR
            nodeHitR[mode.ordinal] = 23.5f * density * ringScale
        }
        for (i in outerModes.indices) {
            val mode = outerModes[i]
            val ang = Math.toRadians(-90.0 + i * (360.0 / outerModes.size))
            nodeX[mode.ordinal] = ringCx + cos(ang).toFloat() * outerR
            nodeY[mode.ordinal] = ringCy + sin(ang).toFloat() * outerR
            nodeHitR[mode.ordinal] = 23.5f * density * ringScale
        }

        // Bottom 3D Smoked-Glass Control Dock
        val dockTop = (ringCy + haloR + dockGap).coerceAtMost(h - dockH - 10f * density)
        dockPanelRect.set(ringCx - dockW * 0.5f, dockTop, ringCx + dockW * 0.5f, dockTop + dockH)

        val padIn = 12f * density * ringScale
        val row1Cy = dockTop + 23f * density * ringScale
        val btnSz = 24f * density * ringScale
        val pctW = 46f * density * ringScale
        val pctH = 22f * density * ringScale

        minusBtnRect.set(dockPanelRect.left + padIn, row1Cy - btnSz * 0.5f, dockPanelRect.left + padIn + btnSz, row1Cy + btnSz * 0.5f)
        pctPillRect.set(dockPanelRect.right - padIn - pctW, row1Cy - pctH * 0.5f, dockPanelRect.right - padIn, row1Cy + pctH * 0.5f)
        plusBtnRect.set(pctPillRect.left - 8f * density * ringScale - btnSz, row1Cy - btnSz * 0.5f, pctPillRect.left - 8f * density * ringScale, row1Cy + btnSz * 0.5f)

        val trackL = minusBtnRect.right + 10f * density * ringScale
        val trackR = plusBtnRect.left - 10f * density * ringScale
        val trackH = 5.5f * density * ringScale
        sliderTrackRect.set(trackL, row1Cy - trackH * 0.5f, trackR, row1Cy + trackH * 0.5f)
        sliderHitRect.set(trackL - 8f * density * ringScale, dockTop, trackR + 8f * density * ringScale, row1Cy + 20f * density * ringScale)

        // Row 2: EARTH & EXIT sleek 3D pills
        val row2Top = dockTop + 47f * density * ringScale
        val row2H = 27f * density * ringScale
        val halfW = (dockW - padIn * 2f - 10f * density * ringScale) * 0.5f
        homeBtnRect.set(dockPanelRect.left + padIn, row2Top, dockPanelRect.left + padIn + halfW, row2Top + row2H)
        exitBtnRect.set(homeBtnRect.right + 10f * density * ringScale, row2Top, dockPanelRect.right - padIn, row2Top + row2H)

        // Shaders
        glassHaloPaint.shader = RadialGradient(
            ringCx, ringCy - haloR * 0.14f, haloR * 1.06f,
            intArrayOf(Color.argb(236, 15, 23, 42), Color.argb(228, 8, 12, 24), Color.argb(214, 4, 7, 15)),
            floatArrayOf(0f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )

        outerBezelPaint.strokeWidth = 3.2f * density * ringScale
        outerBezelPaint.shader = LinearGradient(
            ringCx - haloR, ringCy - haloR, ringCx + haloR, ringCy + haloR,
            intArrayOf(Color.parseColor("#FFF8E6"), Color.parseColor("#D4AF5A"), Color.parseColor("#475569"), Color.parseColor("#EAD196")),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        outerRimHiPaint.strokeWidth = 1.0f * density * ringScale
        outerRimHiPaint.color = Color.argb(135, 255, 250, 235)

        hubBgPaint.shader = RadialGradient(
            ringCx, ringCy - hubR * 0.22f, hubR * 1.2f,
            intArrayOf(Color.parseColor("#24324B"), Color.parseColor("#0B1120")),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        dockBgPaint.shader = LinearGradient(
            ringCx, dockPanelRect.top, ringCx, dockPanelRect.bottom,
            Color.argb(236, 16, 23, 40), Color.argb(236, 7, 11, 22), Shader.TileMode.CLAMP
        )

        sliderFillPaint.shader = LinearGradient(
            sliderTrackRect.left, row1Cy, sliderTrackRect.right, row1Cy,
            Color.parseColor("#38BDF8"), Color.parseColor("#F59E0B"), Shader.TileMode.CLAMP
        )

        bezelTickPaint.strokeWidth = 1.1f * density * ringScale
        trackPaint.strokeWidth = 1.0f * density * ringScale
        hubBorderPaint.strokeWidth = 1.6f * density * ringScale
        nodeBorderPaint.strokeWidth = 1.3f * density * ringScale
        dockBorderPaint.strokeWidth = 1.2f * density * ringScale
        sliderThumbRimPaint.strokeWidth = 1.3f * density * ringScale

        nodeLabelPaint.textSize = 7.2f * density * ringScale
        hubTitlePaint.textSize = 11.0f * density * ringScale
        hubSubPaint.textSize = 6.6f * density * ringScale
        dockTextPaint.textSize = 9.5f * density * ringScale
        pctTextPaint.textSize = 9.2f * density * ringScale
    }

    private fun hitTestMode(x: Float, y: Float): OrbMode? {
        var bestMode: OrbMode? = null
        var bestDist = Float.MAX_VALUE
        for (mode in OrbMode.values()) {
            val d = hypot(x - nodeX[mode.ordinal], y - nodeY[mode.ordinal])
            if (d <= nodeHitR[mode.ordinal] && d < bestDist) {
                bestDist = d
                bestMode = mode
            }
        }
        return bestMode
    }

    private fun updateScaleFromSliderX(touchX: Float) {
        val frac = ((touchX - sliderTrackRect.left) / sliderTrackRect.width().coerceAtLeast(1f)).coerceIn(0f, 1f)
        var rawScale = MIN_SCALE + frac * (MAX_SCALE - MIN_SCALE)
        // Subtle magnetic detent right around 100% (0.95..1.05) so returning to exact 100% feels effortless!
        if (abs(rawScale - 1.0f) < 0.055f) rawScale = 1.0f
        // Snap cleanly to 5% increments
        val snapped = ((rawScale * 20f).roundToInt() / 20f).coerceIn(MIN_SCALE, MAX_SCALE)
        if (abs(snapped - currentScale) >= 0.01f) {
            currentScale = snapped
            val tickStep = (currentScale * 4f).roundToInt() // haptic tick every 25%
            if (tickStep != lastSliderStepTick) {
                lastSliderStepTick = tickStep
                performHapticFeedback(
                    if (currentScale == 1.0f) HapticFeedbackConstants.VIRTUAL_KEY else HapticFeedbackConstants.CLOCK_TICK
                )
            }
            onScaleChanged(currentScale)
            invalidate()
        }
    }

    private fun stepScale(delta: Float) {
        val next = ((currentScale + delta) * 20f).roundToInt() / 20f
        val clamped = next.coerceIn(MIN_SCALE, MAX_SCALE)
        if (abs(clamped - currentScale) >= 0.01f) {
            currentScale = clamped
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onScaleChanged(currentScale)
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isClosing) return true
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (sliderHitRect.contains(event.x, event.y)) {
                    isDraggingSlider = true
                    lastSliderStepTick = (currentScale * 4f).roundToInt()
                    updateScaleFromSliderX(event.x)
                    return true
                }
                val hit = hitTestMode(event.x, event.y)
                if (hit != null) {
                    if (hit != lastHapticMode) {
                        lastHapticMode = hit
                        hoveredMode = hit
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        invalidate()
                    }
                } else {
                    hoveredMode = currentMode
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDraggingSlider) {
                    updateScaleFromSliderX(event.x)
                    return true
                }
                val hit = hitTestMode(event.x, event.y)
                if (hit != null && hit != lastHapticMode) {
                    lastHapticMode = hit
                    hoveredMode = hit
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isDraggingSlider) {
                    isDraggingSlider = false
                    return true
                }
                val hit = hitTestMode(event.x, event.y)
                when {
                    hit != null -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        closeWith { onSelectMode(hit) }
                    }
                    minusBtnRect.contains(event.x, event.y) -> stepScale(-0.25f)
                    plusBtnRect.contains(event.x, event.y) -> stepScale(0.25f)
                    pctPillRect.contains(event.x, event.y) -> {
                        // Tap live % pill resets straight to 100%!
                        currentScale = 1.0f
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onScaleChanged(currentScale)
                        invalidate()
                    }
                    homeBtnRect.contains(event.x, event.y) -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        closeWith { onSelectMode(OrbMode.GLOBE) }
                    }
                    exitBtnRect.contains(event.x, event.y) -> {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        closeWith { onExitApp() }
                    }
                    dockPanelRect.contains(event.x, event.y) -> {
                        // Tap empty area inside control dock keeps menu open
                    }
                    else -> closeWith { onDismiss() }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                isDraggingSlider = false
                closeWith { onDismiss() }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alpha01 = animProgress.coerceIn(0f, 1f)
        val scale = 0.72f + 0.28f * animProgress

        // Slightly lighter scrim while dragging the Size Slider so you clearly watch Bob resize live!
        val scrimMax = if (isDraggingSlider) 72f else 124f
        scrimPaint.color = Color.argb((scrimMax * alpha01).toInt(), 3, 6, 14)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        // While actively dragging the slider, make the ring subtly translucent so Bob shines through!
        val ringAlphaInt = if (isDraggingSlider) 120 else 255
        canvas.save()
        canvas.scale(scale, scale, ringCx, ringCy)
        if (ringAlphaInt < 255) {
            canvas.saveLayerAlpha(
                ringCx - haloR - 10f, ringCy - haloR - 10f,
                ringCx + haloR + 10f, ringCy + haloR + 10f,
                ringAlphaInt
            )
        }

        // 1. 3D Smoked-Obsidian Radial Plate + Machined Champagne-Gold Bezel
        canvas.drawCircle(ringCx, ringCy, haloR, glassHaloPaint)
        canvas.drawCircle(ringCx, ringCy, haloR - outerBezelPaint.strokeWidth * 0.45f, outerBezelPaint)
        canvas.drawCircle(ringCx, ringCy, haloR - outerBezelPaint.strokeWidth * 0.95f, outerRimHiPaint)

        // Fine 24-tick chronograph chapter markers around outer bezel edge
        for (t in 0 until 24) {
            val a = Math.toRadians(t * 15.0)
            val rIn = haloR - (if (t % 2 == 0) 8.5f else 5.5f) * density * ringScale
            val rOut = haloR - 3.2f * density * ringScale
            canvas.drawLine(
                ringCx + cos(a).toFloat() * rIn, ringCy + sin(a).toFloat() * rIn,
                ringCx + cos(a).toFloat() * rOut, ringCy + sin(a).toFloat() * rOut,
                bezelTickPaint
            )
        }

        canvas.drawCircle(ringCx, ringCy, innerR, trackPaint)
        canvas.drawCircle(ringCx, ringCy, outerR, trackPaint)

        // 2. 20 Tactile 3D Jewel Mode Nodes (8 Inner + 12 Outer)
        for (mode in OrbMode.values()) {
            val nr = if (mode.isInnerRing) nodeRInner else nodeROuter
            val mx = nodeX[mode.ordinal]
            val my = nodeY[mode.ordinal]
            val isSelected = (mode == currentMode)
            val isHovered = (mode == hoveredMode && hoveredMode != currentMode)
            val accent = mode.accentColor

            if (isSelected || isHovered) {
                nodeGlowPaint.color = accent
                nodeGlowPaint.alpha = if (isSelected) 92 else 74
                canvas.drawCircle(mx, my, nr * 1.24f, nodeGlowPaint)
            }

            nodeBgPaint.color = when {
                isSelected -> Color.argb(242, Color.red(accent) / 3 + 22, Color.green(accent) / 3 + 26, Color.blue(accent) / 3 + 36)
                isHovered -> Color.argb(232, 30, 41, 59)
                else -> Color.argb(210, 13, 19, 34)
            }
            canvas.drawCircle(mx, my, nr, nodeBgPaint)

            // Subtle upper dome glass gloss on each jewel node
            nodeGlossPaint.shader = LinearGradient(
                mx, my - nr, mx, my + nr * 0.2f,
                Color.argb(56, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(mx, my, nr * 0.92f, nodeGlossPaint)

            nodeBorderPaint.color = when {
                isSelected -> Color.parseColor("#F3D27A")
                isHovered -> accent
                else -> Color.argb(105, Color.red(accent), Color.green(accent), Color.blue(accent))
            }
            canvas.drawCircle(mx, my, nr, nodeBorderPaint)

            drawModeIcon(canvas, mode, mx, my, nr * 0.56f, if (isSelected) Color.parseColor("#FFFBEB") else accent)

            nodeLabelPaint.color = when {
                isSelected -> Color.parseColor("#FDE68A")
                isHovered -> Color.WHITE
                else -> Color.argb(202, 226, 232, 240)
            }
            canvas.drawText(mode.shortLabel, mx, my + nr + 9.0f * density * ringScale, nodeLabelPaint)
        }

        // 3. Center Smoked-Sapphire Hub
        val focus = hoveredMode ?: currentMode
        canvas.drawCircle(ringCx, ringCy, hubR, hubBgPaint)
        hubBorderPaint.color = focus.accentColor
        hubBorderPaint.alpha = 220
        canvas.drawCircle(ringCx, ringCy, hubR, hubBorderPaint)

        iconFillPaint.color = focus.accentColor
        canvas.drawCircle(ringCx, ringCy - hubR * 0.44f, 3.2f * density * ringScale, iconFillPaint)

        val tY = ringCy - (hubTitlePaint.descent() + hubTitlePaint.ascent()) * 0.5f + 1.5f * density * ringScale
        canvas.drawText(focus.shortLabel, ringCx, tY, hubTitlePaint)
        canvas.drawText(if (focus == currentMode) "CLOSE" else "SELECT", ringCx, ringCy + hubR * 0.48f, hubSubPaint)

        if (ringAlphaInt < 255) canvas.restore()
        canvas.restore()

        // 4. Sleek 3D Smoked-Glass Control Dock (Live 50%-400% Size Slider + EARTH / EXIT)
        if (alpha01 > 0.1f) {
            drawControlDock(canvas, alpha01)
        }
    }

    private fun drawControlDock(canvas: Canvas, alpha01: Float) {
        val dockCr = 18f * density * ringScale
        dockBgPaint.alpha = (236f * alpha01).toInt()
        dockBorderPaint.alpha = (175f * alpha01).toInt()

        canvas.drawRoundRect(dockPanelRect, dockCr, dockCr, dockBgPaint)
        canvas.drawRoundRect(dockPanelRect, dockCr, dockCr, dockBorderPaint)

        // Row 1: '-' button, Champagne Size Slider (50%..400%), '+' button, and live % reset pill
        Orb3DChrome.drawRaisedPill(canvas, minusBtnRect, Color.argb((175f * alpha01).toInt(), 232, 206, 146))
        dockTextPaint.color = Color.argb((245f * alpha01).toInt(), 255, 248, 230)
        val mTy = minusBtnRect.centerY() - (dockTextPaint.descent() + dockTextPaint.ascent()) * 0.5f
        canvas.drawText("−", minusBtnRect.centerX(), mTy, dockTextPaint)

        Orb3DChrome.drawRaisedPill(canvas, plusBtnRect, Color.argb((175f * alpha01).toInt(), 232, 206, 146))
        canvas.drawText("+", plusBtnRect.centerX(), mTy, dockTextPaint)

        // Slider Track & Active Fill
        val tr = sliderTrackRect.height() * 0.5f
        canvas.drawRoundRect(sliderTrackRect, tr, tr, sliderRailPaint)

        val frac = ((currentScale - MIN_SCALE) / (MAX_SCALE - MIN_SCALE)).coerceIn(0f, 1f)
        val thumbX = sliderTrackRect.left + frac * sliderTrackRect.width()
        val thumbY = sliderTrackRect.centerY()
        tmpRect.set(sliderTrackRect.left, sliderTrackRect.top, thumbX.coerceAtLeast(sliderTrackRect.left + tr), sliderTrackRect.bottom)
        canvas.drawRoundRect(tmpRect, tr, tr, sliderFillPaint)

        // Tiny 100% tick notch on track
        val tick100X = sliderTrackRect.left + ((1.0f - MIN_SCALE) / (MAX_SCALE - MIN_SCALE)) * sliderTrackRect.width()
        canvas.drawLine(tick100X, sliderTrackRect.top - 3f * density * ringScale, tick100X, sliderTrackRect.bottom + 3f * density * ringScale, bezelTickPaint)

        // Raised 3D Metallic Slider Thumb
        val thumbR = (if (isDraggingSlider) 9.5f else 8.0f) * density * ringScale
        sliderThumbPaint.shader = RadialGradient(
            thumbX - thumbR * 0.3f, thumbY - thumbR * 0.3f, thumbR * 1.4f,
            intArrayOf(Color.parseColor("#FFFBEB"), Color.parseColor("#E6C068"), Color.parseColor("#7A5C22")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(thumbX, thumbY, thumbR, sliderThumbPaint)
        canvas.drawCircle(thumbX, thumbY, thumbR, sliderThumbRimPaint)

        // Live Percentage Pill (tap to reset straight to 100%)
        Orb3DChrome.drawRaisedPill(canvas, pctPillRect, Color.argb((185f * alpha01).toInt(), 245, 198, 72))
        val pctLabel = "${(currentScale * 100f).roundToInt()}%"
        val pTy = pctPillRect.centerY() - (pctTextPaint.descent() + pctTextPaint.ascent()) * 0.5f
        canvas.drawText(pctLabel, pctPillRect.centerX(), pTy, pctTextPaint)

        // Row 2: EARTH & EXIT sleek 3D pills
        Orb3DChrome.drawRaisedPill(canvas, homeBtnRect, Color.argb((175f * alpha01).toInt(), 56, 189, 248))
        dockTextPaint.color = Color.argb((248f * alpha01).toInt(), 125, 211, 252)
        val hTy = homeBtnRect.centerY() - (dockTextPaint.descent() + dockTextPaint.ascent()) * 0.5f
        canvas.drawText("EARTH", homeBtnRect.centerX(), hTy, dockTextPaint)

        Orb3DChrome.drawRaisedPill(canvas, exitBtnRect, Color.argb((175f * alpha01).toInt(), 244, 63, 94))
        dockTextPaint.color = Color.argb((248f * alpha01).toInt(), 251, 113, 133)
        canvas.drawText("EXIT", exitBtnRect.centerX(), hTy, dockTextPaint)
    }

    private fun drawModeIcon(canvas: Canvas, mode: OrbMode, mx: Float, my: Float, r: Float, color: Int) {
        iconPaint.color = color
        iconFillPaint.color = color
        iconPaint.strokeWidth = (r * 0.19f).coerceAtLeast(1.3f)

        when (mode) {
            OrbMode.GLOBE -> {
                canvas.drawCircle(mx, my, r * 0.90f, iconPaint)
                tmpRect.set(mx - r * 0.42f, my - r * 0.90f, mx + r * 0.42f, my + r * 0.90f)
                canvas.drawOval(tmpRect, iconPaint)
                canvas.drawLine(mx - r * 0.85f, my, mx + r * 0.85f, my, iconPaint)
            }
            OrbMode.CLOCK -> {
                canvas.drawCircle(mx, my, r * 0.88f, iconPaint)
                canvas.drawLine(mx, my, mx, my - r * 0.52f, iconPaint)
                canvas.drawLine(mx, my, mx + r * 0.40f, my + r * 0.22f, iconPaint)
            }
            OrbMode.BP -> {
                iconFillPaint.color = Color.parseColor("#E11D48")
                canvas.drawCircle(mx - r * 0.34f, my, r * 0.52f, iconFillPaint)
                iconFillPaint.color = Color.parseColor("#2563EB")
                canvas.drawCircle(mx + r * 0.34f, my, r * 0.52f, iconFillPaint)
            }
            OrbMode.DICE -> {
                tmpRect.set(mx - r * 0.74f, my - r * 0.74f, mx + r * 0.74f, my + r * 0.74f)
                canvas.drawRoundRect(tmpRect, r * 0.26f, r * 0.26f, iconPaint)
                canvas.drawCircle(mx - r * 0.30f, my - r * 0.30f, r * 0.13f, iconFillPaint)
                canvas.drawCircle(mx, my, r * 0.13f, iconFillPaint)
                canvas.drawCircle(mx + r * 0.30f, my + r * 0.30f, r * 0.13f, iconFillPaint)
            }
            OrbMode.LED -> {
                val hw = r * 0.50f; val hh = r * 0.78f
                canvas.drawLine(mx - hw, my - hh, mx + hw, my - hh, iconPaint)
                canvas.drawLine(mx - hw, my, mx + hw, my, iconPaint)
                canvas.drawLine(mx - hw, my + hh, mx + hw, my + hh, iconPaint)
                canvas.drawLine(mx - hw, my - hh, mx - hw, my + hh, iconPaint)
                canvas.drawLine(mx + hw, my - hh, mx + hw, my + hh, iconPaint)
            }
            OrbMode.HYPNO -> {
                tmpPath.reset()
                for (s in 0..22) {
                    val f = s / 22f
                    val ang = f * 4.2f * Math.PI.toFloat()
                    val rr = r * 0.92f * f
                    val sx = mx + cos(ang) * rr
                    val sy = my + sin(ang) * rr
                    if (s == 0) tmpPath.moveTo(sx, sy) else tmpPath.lineTo(sx, sy)
                }
                canvas.drawPath(tmpPath, iconPaint)
            }
            OrbMode.COSMOS -> {
                canvas.save()
                canvas.translate(mx, my)
                canvas.rotate(-22f)
                tmpRect.set(-r * 0.96f, -r * 0.30f, r * 0.96f, r * 0.30f)
                canvas.drawOval(tmpRect, iconPaint)
                iconFillPaint.color = Color.parseColor("#06080F")
                canvas.drawCircle(0f, 0f, r * 0.44f, iconFillPaint)
                canvas.drawCircle(0f, 0f, r * 0.46f, iconPaint)
                canvas.restore()
            }
            OrbMode.MOON -> {
                tmpPath.reset()
                tmpPath.addCircle(mx, my, r * 0.80f, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(tmpPath)
                canvas.drawCircle(mx, my, r * 0.80f, iconFillPaint)
                iconFillPaint.color = Color.parseColor("#0D1322")
                canvas.drawCircle(mx + r * 0.42f, my - r * 0.22f, r * 0.68f, iconFillPaint)
                canvas.restore()
            }
            OrbMode.BATTERY -> {
                tmpRect.set(mx - r * 0.54f, my - r * 0.72f, mx + r * 0.54f, my + r * 0.82f)
                canvas.drawRoundRect(tmpRect, r * 0.18f, r * 0.18f, iconPaint)
                canvas.drawRect(mx - r * 0.24f, my - r * 0.94f, mx + r * 0.24f, my - r * 0.72f, iconFillPaint)
                canvas.drawRect(mx - r * 0.32f, my + r * 0.05f, mx + r * 0.32f, my + r * 0.60f, iconFillPaint)
            }
            OrbMode.COMPASS -> {
                canvas.drawCircle(mx, my, r * 0.88f, iconPaint)
                tmpPath.reset()
                tmpPath.moveTo(mx, my - r * 0.62f); tmpPath.lineTo(mx + r * 0.26f, my)
                tmpPath.lineTo(mx, my + r * 0.62f); tmpPath.lineTo(mx - r * 0.26f, my); tmpPath.close()
                canvas.drawPath(tmpPath, iconFillPaint)
            }
            OrbMode.ZEN -> {
                canvas.drawCircle(mx, my, r * 0.86f, iconPaint)
                canvas.drawCircle(mx, my, r * 0.44f, iconPaint)
                canvas.drawCircle(mx, my, r * 0.16f, iconFillPaint)
            }
            OrbMode.LEVEL -> {
                tmpRect.set(mx - r * 0.92f, my - r * 0.36f, mx + r * 0.92f, my + r * 0.36f)
                canvas.drawRoundRect(tmpRect, r * 0.36f, r * 0.36f, iconPaint)
                canvas.drawCircle(mx, my, r * 0.22f, iconFillPaint)
            }
            OrbMode.ORRERY -> {
                canvas.drawCircle(mx, my, r * 0.26f, iconFillPaint)
                canvas.drawCircle(mx, my, r * 0.86f, iconPaint)
                canvas.drawCircle(mx + r * 0.62f, my - r * 0.60f, r * 0.18f, iconFillPaint)
            }
            OrbMode.HOURGLASS -> {
                tmpPath.reset()
                tmpPath.moveTo(mx - r * 0.62f, my - r * 0.78f); tmpPath.lineTo(mx + r * 0.62f, my - r * 0.78f)
                tmpPath.lineTo(mx - r * 0.62f, my + r * 0.78f); tmpPath.lineTo(mx + r * 0.62f, my + r * 0.78f); tmpPath.close()
                canvas.drawPath(tmpPath, iconPaint)
            }
            OrbMode.EMF -> {
                canvas.drawCircle(mx, my, r * 0.20f, iconFillPaint)
                tmpRect.set(mx - r * 0.56f, my - r * 0.56f, mx + r * 0.56f, my + r * 0.56f)
                canvas.drawArc(tmpRect, -45f, 90f, false, iconPaint)
                canvas.drawArc(tmpRect, 135f, 90f, false, iconPaint)
                tmpRect.set(mx - r * 0.90f, my - r * 0.90f, mx + r * 0.90f, my + r * 0.90f)
                canvas.drawArc(tmpRect, -40f, 80f, false, iconPaint)
                canvas.drawArc(tmpRect, 140f, 80f, false, iconPaint)
            }
            OrbMode.MARBLE -> {
                canvas.drawCircle(mx, my, r * 0.86f, iconPaint)
                canvas.drawCircle(mx + r * 0.24f, my + r * 0.24f, r * 0.34f, iconFillPaint)
            }
            OrbMode.METRONOME -> {
                canvas.drawLine(mx, my + r * 0.76f, mx + r * 0.44f, my - r * 0.76f, iconPaint)
                canvas.drawCircle(mx + r * 0.26f, my - r * 0.12f, r * 0.22f, iconFillPaint)
                canvas.drawLine(mx - r * 0.62f, my + r * 0.76f, mx + r * 0.62f, my + r * 0.76f, iconPaint)
            }
            OrbMode.SOLARDIAL -> {
                canvas.drawLine(mx - r * 0.86f, my + r * 0.36f, mx + r * 0.86f, my + r * 0.36f, iconPaint)
                tmpRect.set(mx - r * 0.56f, my - r * 0.20f, mx + r * 0.56f, my + r * 0.92f)
                canvas.drawArc(tmpRect, 180f, 180f, false, iconFillPaint)
            }
            OrbMode.LUX -> {
                canvas.drawCircle(mx, my, r * 0.40f, iconFillPaint)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    canvas.drawLine(mx + cos(a).toFloat() * r * 0.60f, my + sin(a).toFloat() * r * 0.60f, mx + cos(a).toFloat() * r * 0.90f, my + sin(a).toFloat() * r * 0.90f, iconPaint)
                }
            }
            OrbMode.BAROMETER -> {
                tmpRect.set(mx - r * 0.84f, my - r * 0.84f, mx + r * 0.84f, my + r * 0.84f)
                canvas.drawArc(tmpRect, 135f, 270f, false, iconPaint)
                canvas.drawLine(mx, my, mx + r * 0.46f, my - r * 0.42f, iconPaint)
                canvas.drawCircle(mx, my, r * 0.16f, iconFillPaint)
            }
        }
    }
}
