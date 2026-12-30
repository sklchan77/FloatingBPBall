package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock

/**
 * Adjustable 1-to-3 Luxury 0-9 LED Number Randomizer (Pure Geometry, Zero External Assets).
 *
 * - Powered by EliteRandomEngine (4-engine hybrid CSPRNG, rejection-sampled uniform 0..9).
 * - Custom diamond-beveled 7-segment Nixie/OLED glowing digits with dark ghost segments,
 *   outer luminous aura bloom, and crisp warm champagne-amber core.
 * - Left-to-right sequential cascade lock-in with crisp haptic ticks.
 * - Tap display or SHAKE phone to roll; tap bottom pill to switch 1D (0-9) -> 2D (00-99) -> 3D (000-999).
 */
class LedNumberRenderer(
    private val randomEngine: EliteRandomEngine,
    private val onTick: () -> Unit,
    private val onLock: () -> Unit
) {

    // 7-segment bitmasks: bit0=A(top), bit1=B(topR), bit2=C(botR), bit3=D(bot), bit4=E(botL), bit5=F(topL), bit6=G(mid)
    private val segMasks = intArrayOf(
        0b0111111, // 0
        0b0000110, // 1
        0b1011011, // 2
        0b1001111, // 3
        0b1100110, // 4
        0b1101101, // 5
        0b1111101, // 6
        0b0000111, // 7
        0b1111111, // 8
        0b1101111  // 9
    )

    private var digitCount = 1 // 1, 2, or 3
    private val targetDigits = intArrayOf(7, 7, 7)
    private val shownDigits = intArrayOf(7, 7, 7)
    private val lockedFlags = booleanArrayOf(true, true, true)

    private var isRolling = false
    private var rollStartMs = 0L
    private var lastScrambleMs = 0L
    private var lockFlashAlpha = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#05080F")
    }
    private val bayBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(125, 232, 206, 146)
    }
    private val ghostSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(46, 110, 92, 62)
    }
    private val glowSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(115, 255, 168, 28)
    }
    private val coreSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFD166")
    }
    private val hotSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFF8DC")
    }
    private val flashRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FDE68A")
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(215, 10, 15, 28)
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(185, 232, 206, 146)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3DDA0")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val segPath = Path()
    private val bayRect = RectF()
    private val badgeRect = RectF()
    private val badgeHitRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun isRollingNow(): Boolean = isRolling

    fun handleTap(rawX: Float, rawY: Float, localX: Float, localY: Float) {
        if (badgeHitRect.contains(localX, localY)) {
            digitCount = if (digitCount >= 3) 1 else digitCount + 1
            isRolling = false
            roll(rawX, rawY)
        } else {
            roll(rawX, rawY)
        }
    }

    fun roll(touchX: Float = 0f, touchY: Float = 0f) {
        if (isRolling) return
        for (i in 0 until digitCount) {
            targetDigits[i] = nextFairDigit(touchX + i * 19.1f, touchY - i * 13.7f)
            lockedFlags[i] = false
        }
        isRolling = true
        rollStartMs = SystemClock.elapsedRealtime()
        lastScrambleMs = 0L
        lockFlashAlpha = 0f
        onTick()
    }

    private fun nextFairDigit(tx: Float, ty: Float): Int {
        // Rejection-sampled unbiased 0..9 using 4 cryptographic bits from EliteRandomEngine
        while (true) {
            var v = 0
            for (b in 0 until 4) {
                if (randomEngine.nextBankerOrPlayer(tx + b * 4.7f, ty - b * 2.9f)) {
                    v = v or (1 shl b)
                }
            }
            if (v < 10) return v
        }
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        bgPaint.shader = RadialGradient(
            cx, cy - radius * 0.14f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#1D2436"),
                Color.parseColor("#0D121E"),
                Color.parseColor("#04070E")
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.062f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF6DE"),
                Color.parseColor("#D4AF5A"),
                Color.parseColor("#5B4324"),
                Color.parseColor("#EAD196")
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.56f,
            intArrayOf(Color.argb(62, 255, 248, 220), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        bayBorderPaint.strokeWidth = radius * 0.020f
        flashRimPaint.strokeWidth = radius * 0.042f
        badgeBorderPaint.strokeWidth = radius * 0.018f
        badgeTextPaint.textSize = radius * 0.145f

        val bayW = radius * 1.54f
        val bayH = radius * 0.92f
        val bayCy = cy - radius * 0.08f
        bayRect.set(cx - bayW * 0.5f, bayCy - bayH * 0.5f, cx + bayW * 0.5f, bayCy + bayH * 0.5f)

        val bw = radius * 0.76f
        val bh = radius * 0.24f
        val by = cy + radius * 0.70f
        badgeRect.set(cx - bw * 0.5f, by - bh * 0.5f, cx + bw * 0.5f, by + bh * 0.5f)
        badgeHitRect.set(cx - bw * 0.80f, by - bh * 0.95f, cx + bw * 0.80f, cy + radius * 1.05f)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        if (isRolling) {
            val elapsed = now - rollStartMs
            val baseLockMs = if (digitCount == 1) 950L else 780L
            val stepLockMs = 280L

            if (now - lastScrambleMs >= 52L) {
                lastScrambleMs = now
                var anyUnlocked = false
                for (i in 0 until digitCount) {
                    if (!lockedFlags[i]) {
                        val lockTime = baseLockMs + i * stepLockMs
                        if (elapsed >= lockTime) {
                            lockedFlags[i] = true
                            shownDigits[i] = targetDigits[i]
                            lockFlashAlpha = 0.85f
                            if (i == digitCount - 1) {
                                isRolling = false
                                onLock()
                            } else {
                                onTick()
                            }
                        } else {
                            shownDigits[i] = (shownDigits[i] + 1 + ((now / 17L + i * 3L) % 3L).toInt()) % 10
                            anyUnlocked = true
                        }
                    }
                }
                if (anyUnlocked && (elapsed % 160L < 55L)) {
                    onTick()
                }
            }
        }
        lockFlashAlpha = (lockFlashAlpha - 0.06f).coerceAtLeast(0f)

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Brushed obsidian instrument face
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // 2. Recessed smoked-glass OLED LED bay
        val br = radius * 0.14f
        canvas.drawRoundRect(bayRect, br, br, bayPaint)
        canvas.drawRoundRect(bayRect, br, br, bayBorderPaint)

        // 3. Draw 1, 2, or 3 beveled 7-segment LED digits scaled cleanly inside the bay
        val dH: Float
        val dW: Float
        val gap: Float
        when (digitCount) {
            1 -> { dH = bayRect.height() * 0.78f; dW = dH * 0.56f; gap = 0f }
            2 -> { dH = bayRect.height() * 0.68f; dW = dH * 0.55f; gap = radius * 0.14f }
            else -> { dH = bayRect.height() * 0.58f; dW = dH * 0.53f; gap = radius * 0.095f }
        }
        val totalW = digitCount * dW + (digitCount - 1) * gap
        val startX = cx - totalW * 0.5f
        val topY = bayRect.centerY() - dH * 0.5f

        for (i in 0 until digitCount) {
            val left = startX + i * (dW + gap)
            drawSevenSegDigit(canvas, left, topY, dW, dH, shownDigits[i], lockedFlags[i])
        }

        // Subtle confirmation glow rim on digit lock
        if (lockFlashAlpha > 0.02f) {
            flashRimPaint.alpha = (lockFlashAlpha * 165f).toInt()
            canvas.drawRoundRect(bayRect, br, br, flashRimPaint)
        }

        // 4. Bottom clickable 1 DIG / 2 DIG / 3 DIG selector pill
        val pr = badgeRect.height() * 0.5f
        canvas.drawRoundRect(badgeRect, pr, pr, badgeBgPaint)
        canvas.drawRoundRect(badgeRect, pr, pr, badgeBorderPaint)
        val bTy = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText("$digitCount DIG", cx, bTy, badgeTextPaint)

        // 5. Gyroscope-reactive crystal sheen
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun drawSevenSegDigit(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        digit: Int,
        isLocked: Boolean
    ) {
        val mask = segMasks[digit.coerceIn(0, 9)]
        val t = (w * 0.21f).coerceAtLeast(2.4f) // segment thickness
        val g = t * 0.28f // crisp miter gap
        val midY = y + h * 0.5f

        for (seg in 0 until 7) {
            val isOn = ((mask shr seg) and 1) != 0
            if (seg == 0 || seg == 3 || seg == 6) {
                val sy = when (seg) {
                    0 -> y + t * 0.5f
                    6 -> midY
                    else -> y + h - t * 0.5f
                }
                drawHSeg(canvas, x + g, x + w - g, sy, t, isOn, isLocked)
            } else {
                val sx = if (seg == 1 || seg == 2) x + w - t * 0.5f else x + t * 0.5f
                val y0 = if (seg == 1 || seg == 5) y + g else midY + g * 0.6f
                val y1 = if (seg == 1 || seg == 5) midY - g * 0.6f else y + h - g
                drawVSeg(canvas, sx, y0, y1, t, isOn, isLocked)
            }
        }
    }

    private fun drawHSeg(canvas: Canvas, x0: Float, x1: Float, cy: Float, t: Float, on: Boolean, locked: Boolean) {
        val ht = t * 0.5f
        val bevel = ht * 0.92f
        if (!on) {
            buildHPath(x0, x1, cy, ht, bevel)
            canvas.drawPath(segPath, ghostSegPaint)
            return
        }
        // Soft neon outer bloom
        buildHPath(x0 - ht * 0.35f, x1 + ht * 0.35f, cy, ht * 1.45f, bevel * 1.3f)
        glowSegPaint.alpha = if (locked) 118 else 78
        canvas.drawPath(segPath, glowSegPaint)
        // Bright amber body
        buildHPath(x0, x1, cy, ht, bevel)
        canvas.drawPath(segPath, coreSegPaint)
        // Luminous white-gold filament core
        buildHPath(x0 + bevel * 0.35f, x1 - bevel * 0.35f, cy, ht * 0.44f, bevel * 0.4f)
        canvas.drawPath(segPath, hotSegPaint)
    }

    private fun drawVSeg(canvas: Canvas, cx: Float, y0: Float, y1: Float, t: Float, on: Boolean, locked: Boolean) {
        val ht = t * 0.5f
        val bevel = ht * 0.92f
        if (!on) {
            buildVPath(cx, y0, y1, ht, bevel)
            canvas.drawPath(segPath, ghostSegPaint)
            return
        }
        buildVPath(cx, y0 - ht * 0.35f, y1 + ht * 0.35f, ht * 1.45f, bevel * 1.3f)
        glowSegPaint.alpha = if (locked) 118 else 78
        canvas.drawPath(segPath, glowSegPaint)

        buildVPath(cx, y0, y1, ht, bevel)
        canvas.drawPath(segPath, coreSegPaint)

        buildVPath(cx, y0 + bevel * 0.35f, y1 - bevel * 0.35f, ht * 0.44f, bevel * 0.4f)
        canvas.drawPath(segPath, hotSegPaint)
    }

    private fun buildHPath(x0: Float, x1: Float, cy: Float, ht: Float, b: Float) {
        segPath.reset()
        segPath.moveTo(x0, cy)
        segPath.lineTo(x0 + b, cy - ht)
        segPath.lineTo(x1 - b, cy - ht)
        segPath.lineTo(x1, cy)
        segPath.lineTo(x1 - b, cy + ht)
        segPath.lineTo(x0 + b, cy + ht)
        segPath.close()
    }

    private fun buildVPath(cx: Float, y0: Float, y1: Float, ht: Float, b: Float) {
        segPath.reset()
        segPath.moveTo(cx, y0)
        segPath.lineTo(cx + ht, y0 + b)
        segPath.lineTo(cx + ht, y1 - b)
        segPath.lineTo(cx, y1)
        segPath.lineTo(cx - ht, y1 - b)
        segPath.lineTo(cx - ht, y0 + b)
        segPath.close()
    }
}
