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
 * World-Class Dual-Tier Horological Radial Mode Selector Ring (20 Modes).
 *
 * - Inner Ring (8 Signature Modes — exact 45° symmetry): EARTH, CLOCK, B•P, DICE, LED, HYPNO, COSMOS, MOON
 * - Outer Ring (12 Sensor & Math Modes — exact 12-hour watch symmetry):
 *   POWER, NORTH, ZEN, LEVEL, ORBIT, SAND, EMF, MARBLE, BEAT, SUN, LUX, BARO
 * - Center Smoked-Sapphire Hub: Live highlighted mode title & accent gem
 * - Bottom Glass Capsule: Instant EARTH home jump & EXIT action
 */
class ModeSelectorRingView(
    context: Context,
    private val currentMode: OrbMode,
    private val anchorCenterX: Float,
    private val anchorCenterY: Float,
    private val onSelectMode: (OrbMode) -> Unit,
    private val onExitApp: () -> Unit,
    private val onDismiss: () -> Unit
) : View(context) {

    private val innerModes = OrbMode.values().filter { it.isInnerRing }
    private val outerModes = OrbMode.values().filter { !it.isInnerRing }

    private var hoveredMode: OrbMode? = currentMode
    private var lastHapticMode: OrbMode? = currentMode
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

    private val homeBtnRect = RectF()
    private val exitBtnRect = RectF()

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(62, 232, 206, 146)
    }
    private val outerBezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hubBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hubBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val nodeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
        color = Color.argb(165, 232, 206, 146)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        letterSpacing = 0.06f
    }
    private val capsuleBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 10, 15, 28)
    }
    private val capsuleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(165, 232, 206, 146)
    }
    private val capsuleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.10f
    }
    private val tmpRect = RectF()
    private val tmpPath = Path()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        openAnimator?.cancel()
        openAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = OvershootInterpolator(1.10f)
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
            duration = 160L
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
        val minDim = min(w, h).toFloat()
        val desiredDia = 336f * density
        ringScale = min(1f, (minDim - 20f * density) / desiredDia).coerceAtLeast(0.68f)

        hubR = 34f * density * ringScale
        innerR = 68f * density * ringScale
        outerR = 124f * density * ringScale
        haloR = 162f * density * ringScale
        nodeRInner = 15.0f * density * ringScale
        nodeROuter = 14.5f * density * ringScale

        val pad = haloR + 12f * density
        val topPad = haloR + 28f * density
        val botPad = haloR + 62f * density
        ringCx = anchorCenterX.coerceIn(pad, (w - pad).coerceAtLeast(pad))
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
            nodeHitR[mode.ordinal] = 24f * density * ringScale
        }

        val capW = 86f * density * ringScale
        val capH = 30f * density * ringScale
        val capGap = 14f * density * ringScale
        val capY = ringCy + haloR + 14f * density * ringScale
        if (capY + capH <= h - 10f * density) {
            homeBtnRect.set(ringCx - capW - capGap * 0.5f, capY, ringCx - capGap * 0.5f, capY + capH)
            exitBtnRect.set(ringCx + capGap * 0.5f, capY, ringCx + capW + capGap * 0.5f, capY + capH)
        } else {
            val topCapY = (ringCy - haloR - capH - 12f * density * ringScale).coerceAtLeast(10f * density)
            homeBtnRect.set(ringCx - capW - capGap * 0.5f, topCapY, ringCx - capGap * 0.5f, topCapY + capH)
            exitBtnRect.set(ringCx + capGap * 0.5f, topCapY, ringCx + capW + capGap * 0.5f, topCapY + capH)
        }

        glassHaloPaint.shader = RadialGradient(
            ringCx, ringCy, haloR,
            intArrayOf(Color.argb(234, 10, 16, 30), Color.argb(220, 7, 11, 22), Color.argb(198, 4, 7, 15)),
            floatArrayOf(0f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        outerBezelPaint.strokeWidth = 2.0f * density * ringScale
        outerBezelPaint.shader = LinearGradient(
            ringCx - haloR, ringCy - haloR, ringCx + haloR, ringCy + haloR,
            intArrayOf(Color.argb(215, 255, 246, 222), Color.argb(145, 212, 175, 90), Color.argb(85, 100, 116, 139), Color.argb(175, 234, 209, 150)),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        hubBgPaint.shader = RadialGradient(
            ringCx, ringCy - hubR * 0.2f, hubR * 1.15f,
            intArrayOf(Color.parseColor("#1E293B"), Color.parseColor("#0B1120")),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        trackPaint.strokeWidth = 1.0f * density * ringScale
        hubBorderPaint.strokeWidth = 1.4f * density * ringScale
        nodeBorderPaint.strokeWidth = 1.3f * density * ringScale
        capsuleBorderPaint.strokeWidth = 1.1f * density * ringScale

        nodeLabelPaint.textSize = 7.2f * density * ringScale
        hubTitlePaint.textSize = 11.0f * density * ringScale
        hubSubPaint.textSize = 6.6f * density * ringScale
        capsuleTextPaint.textSize = 9.5f * density * ringScale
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

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isClosing) return true
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val hit = hitTestMode(event.x, event.y)
                if (hit != null && hit != lastHapticMode) {
                    lastHapticMode = hit
                    hoveredMode = hit
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                } else if (hit == null && event.action == MotionEvent.ACTION_DOWN) {
                    hoveredMode = currentMode
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val hit = hitTestMode(event.x, event.y)
                when {
                    hit != null -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        closeWith { onSelectMode(hit) }
                    }
                    homeBtnRect.contains(event.x, event.y) -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        closeWith { onSelectMode(OrbMode.GLOBE) }
                    }
                    exitBtnRect.contains(event.x, event.y) -> {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        closeWith { onExitApp() }
                    }
                    else -> closeWith { onDismiss() }
                }
            }
            MotionEvent.ACTION_CANCEL -> closeWith { onDismiss() }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alpha01 = animProgress.coerceIn(0f, 1f)
        val scale = 0.72f + 0.28f * animProgress

        scrimPaint.color = Color.argb((120f * alpha01).toInt(), 3, 6, 14)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        canvas.save()
        canvas.scale(scale, scale, ringCx, ringCy)

        canvas.drawCircle(ringCx, ringCy, haloR, glassHaloPaint)
        canvas.drawCircle(ringCx, ringCy, haloR - 1f, outerBezelPaint)
        canvas.drawCircle(ringCx, ringCy, innerR, trackPaint)
        canvas.drawCircle(ringCx, ringCy, outerR, trackPaint)

        for (mode in OrbMode.values()) {
            val nr = if (mode.isInnerRing) nodeRInner else nodeROuter
            val mx = nodeX[mode.ordinal]
            val my = nodeY[mode.ordinal]
            val isSelected = (mode == currentMode)
            val isHovered = (mode == hoveredMode && hoveredMode != currentMode)
            val accent = mode.accentColor

            if (isSelected || isHovered) {
                nodeGlowPaint.color = accent
                nodeGlowPaint.alpha = if (isSelected) 90 else 72
                canvas.drawCircle(mx, my, nr * 1.24f, nodeGlowPaint)
            }

            nodeBgPaint.color = when {
                isSelected -> Color.argb(235, Color.red(accent) / 3 + 18, Color.green(accent) / 3 + 22, Color.blue(accent) / 3 + 30)
                isHovered -> Color.argb(225, 30, 41, 59)
                else -> Color.argb(198, 13, 19, 34)
            }
            canvas.drawCircle(mx, my, nr, nodeBgPaint)

            nodeBorderPaint.color = when {
                isSelected -> Color.parseColor("#F3D27A")
                isHovered -> accent
                else -> Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))
            }
            canvas.drawCircle(mx, my, nr, nodeBorderPaint)

            drawModeIcon(canvas, mode, mx, my, nr * 0.56f, if (isSelected) Color.parseColor("#FFFBEB") else accent)

            nodeLabelPaint.color = when {
                isSelected -> Color.parseColor("#FDE68A")
                isHovered -> Color.WHITE
                else -> Color.argb(198, 226, 232, 240)
            }
            canvas.drawText(mode.shortLabel, mx, my + nr + 9.2f * density * ringScale, nodeLabelPaint)
        }

        val focus = hoveredMode ?: currentMode
        canvas.drawCircle(ringCx, ringCy, hubR, hubBgPaint)
        hubBorderPaint.color = focus.accentColor
        hubBorderPaint.alpha = 215
        canvas.drawCircle(ringCx, ringCy, hubR, hubBorderPaint)

        iconFillPaint.color = focus.accentColor
        canvas.drawCircle(ringCx, ringCy - hubR * 0.44f, 3.2f * density * ringScale, iconFillPaint)

        val tY = ringCy - (hubTitlePaint.descent() + hubTitlePaint.ascent()) * 0.5f + 1.5f * density * ringScale
        canvas.drawText(focus.shortLabel, ringCx, tY, hubTitlePaint)
        canvas.drawText(if (focus == currentMode) "CLOSE" else "SELECT", ringCx, ringCy + hubR * 0.48f, hubSubPaint)
        canvas.restore()

        if (alpha01 > 0.1f) {
            val cr = homeBtnRect.height() * 0.5f
            capsuleBgPaint.alpha = (220f * alpha01).toInt()
            capsuleBorderPaint.alpha = (165f * alpha01).toInt()

            canvas.drawRoundRect(homeBtnRect, cr, cr, capsuleBgPaint)
            canvas.drawRoundRect(homeBtnRect, cr, cr, capsuleBorderPaint)
            capsuleTextPaint.color = Color.argb((245f * alpha01).toInt(), 125, 211, 252)
            val hTy = homeBtnRect.centerY() - (capsuleTextPaint.descent() + capsuleTextPaint.ascent()) * 0.5f
            canvas.drawText("EARTH", homeBtnRect.centerX(), hTy, capsuleTextPaint)

            canvas.drawRoundRect(exitBtnRect, cr, cr, capsuleBgPaint)
            canvas.drawRoundRect(exitBtnRect, cr, cr, capsuleBorderPaint)
            capsuleTextPaint.color = Color.argb((245f * alpha01).toInt(), 251, 113, 133)
            val eTy = exitBtnRect.centerY() - (capsuleTextPaint.descent() + capsuleTextPaint.ascent()) * 0.5f
            canvas.drawText("EXIT", exitBtnRect.centerX(), eTy, capsuleTextPaint)
        }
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
                canvas.drawRoundRect(tmpRect, r * 0.22f, r * 0.22f, iconPaint)
                canvas.drawCircle(mx - r * 0.30f, my - r * 0.30f, r * 0.13f, iconFillPaint)
                canvas.drawCircle(mx, my, r * 0.13f, iconFillPaint)
                canvas.drawCircle(mx + r * 0.30f, my + r * 0.30f, r * 0.13f, iconFillPaint)
            }
            OrbMode.LED -> {
                // Iconic glowing 7-segment "8" glyph
                val hw = r * 0.50f; val hh = r * 0.78f
                canvas.drawLine(mx - hw, my - hh, mx + hw, my - hh, iconPaint)
                canvas.drawLine(mx - hw, my, mx + hw, my, iconPaint)
                canvas.drawLine(mx - hw, my + hh, mx + hw, my + hh, iconPaint)
                canvas.drawLine(mx - hw, my - hh, mx - hw, my + hh, iconPaint)
                canvas.drawLine(mx + hw, my - hh, mx + hw, my + hh, iconPaint)
            }
            OrbMode.HYPNO -> {
                // Crisp hypnotic logarithmic spiral glyph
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
                // Iconic tilted Gargantua ringed black hole vector emblem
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
