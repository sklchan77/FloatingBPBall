package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock

/**
 * Adjustable 1-to-4 Solid Rounded-Corner 3D LED Number Randomizer (Pure Geometry, Zero Assets).
 *
 * - Powered by EliteRandomEngine (4-engine hybrid CSPRNG, rejection-sampled uniform 0..9).
 * - Physical machined obsidian-gold 3D digital instrument bay with recessed rounded digit wells,
 *   corner micro-screws, smooth rounded-capsule 3D glowing amber-gold Nixie/OLED segments with
 *   subtle 6° horological slant, cylindrical filament highlights, and curved sapphire glass glare.
 * - Tap display or SHAKE phone to roll with sequential cascade lock-in;
 *   tap bottom 3D pill to cycle 1 DIG (0-9) -> 2 DIG (00-99) -> 3 DIG (000-999) -> 4 DIG (0000-9999).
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

    private var digitCount = 1 // Adjustable 1, 2, 3, or 4
    private val targetDigits = intArrayOf(7, 7, 7, 7)
    private val shownDigits = intArrayOf(7, 7, 7, 7)
    private val lockedFlags = booleanArrayOf(true, true, true, true)

    private var isRolling = false
    private var rollStartMs = 0L
    private var lastScrambleMs = 0L
    private var lockFlashAlpha = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bayOuterBevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bayWellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bayInnerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bayBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val cellWellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(145, 2, 4, 9)
    }
    private val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(46, 232, 206, 146)
    }
    private val screwPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val screwSlotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(160, 18, 14, 8)
    }

    private val ghostSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(54, 108, 86, 54)
    }
    private val ghostRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(42, 0, 0, 0)
    }
    private val bloomOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(72, 255, 138, 20)
    }
    private val bloomMidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(135, 255, 174, 34)
    }
    private val coreSegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFD25A")
    }
    private val hotFilamentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFFCE8")
    }
    private val flashRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FDE68A")
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF4D2")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }
    private val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(155, 232, 206, 146)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.18f
    }

    private val bayOuterRect = RectF()
    private val bayRect = RectF()
    private val cellRect = RectF()
    private val segRect = RectF()
    private val badgeRect = RectF()
    private val badgeHitRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun isRollingNow(): Boolean = isRolling

    fun handleTap(rawX: Float, rawY: Float, localX: Float, localY: Float) {
        if (badgeHitRect.contains(localX, localY)) {
            digitCount = if (digitCount >= 4) 1 else digitCount + 1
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
                Color.parseColor("#1D2537"),
                Color.parseColor("#0D121F"),
                Color.parseColor("#04060D")
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        val bayW = radius * 1.50f
        val bayH = radius * 0.80f
        val bayCy = cy - radius * 0.06f
        bayRect.set(cx - bayW * 0.5f, bayCy - bayH * 0.5f, cx + bayW * 0.5f, bayCy + bayH * 0.5f)
        val pad = radius * 0.045f
        bayOuterRect.set(bayRect.left - pad, bayRect.top - pad, bayRect.right + pad, bayRect.bottom + pad)

        // Chamfered 3D metallic frame around the OLED display bay
        bayOuterBevelPaint.shader = LinearGradient(
            bayOuterRect.left, bayOuterRect.top, bayOuterRect.right, bayOuterRect.bottom,
            intArrayOf(Color.parseColor("#54462E"), Color.parseColor("#1E2636"), Color.parseColor("#D8B872")),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )

        bayWellPaint.shader = LinearGradient(
            cx, bayRect.top, cx, bayRect.bottom,
            Color.parseColor("#04070D"), Color.parseColor("#0A101B"), Shader.TileMode.CLAMP
        )

        bayInnerShadowPaint.strokeWidth = (radius * 0.028f).coerceAtLeast(1.1f)
        bayInnerShadowPaint.shader = LinearGradient(
            bayRect.left, bayRect.top, bayRect.right, bayRect.bottom,
            Color.argb(190, 0, 0, 0), Color.argb(80, 255, 240, 200), Shader.TileMode.CLAMP
        )

        bayBorderPaint.strokeWidth = (radius * 0.018f).coerceAtLeast(1.0f)
        bayBorderPaint.color = Color.argb(165, 232, 206, 146)

        cellBorderPaint.strokeWidth = (radius * 0.012f).coerceAtLeast(0.8f)
        ghostRimPaint.strokeWidth = (radius * 0.010f).coerceAtLeast(0.7f)
        flashRimPaint.strokeWidth = (radius * 0.038f).coerceAtLeast(1.5f)
        screwSlotPaint.strokeWidth = (radius * 0.012f).coerceAtLeast(0.8f)
        badgeTextPaint.textSize = radius * 0.142f
        headerTextPaint.textSize = radius * 0.115f

        val bw = radius * 0.78f
        val bh = radius * 0.23f
        val by = cy + radius * 0.70f
        badgeRect.set(cx - bw * 0.5f, by - bh * 0.5f, cx + bw * 0.5f, by + bh * 0.5f)
        badgeHitRect.set(cx - bw * 0.80f, by - bh * 0.95f, cx + bw * 0.80f, cy + radius * 1.05f)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        if (isRolling) {
            val elapsed = now - rollStartMs
            val baseLockMs = if (digitCount == 1) 900L else 680L
            val stepLockMs = if (digitCount == 4) 220L else 260L

            if (now - lastScrambleMs >= 48L) {
                lastScrambleMs = now
                var anyUnlocked = false
                for (i in 0 until digitCount) {
                    if (!lockedFlags[i]) {
                        val lockTime = baseLockMs + i * stepLockMs
                        if (elapsed >= lockTime) {
                            lockedFlags[i] = true
                            shownDigits[i] = targetDigits[i]
                            lockFlashAlpha = 0.88f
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
                if (anyUnlocked && (elapsed % 150L < 52L)) {
                    onTick()
                }
            }
        }
        lockFlashAlpha = (lockFlashAlpha - 0.06f).coerceAtLeast(0f)

        canvas.save()
        canvas.clipPath(clipPath)

        // 1. Brushed obsidian instrument faceplate
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Subtle horological top emblem text
        canvas.drawText("CHRONO LED", cx, cy - radius * 0.62f, headerTextPaint)

        // 2. Machined 3D chamfered rounded-corner LED display module housing
        val outerCr = radius * 0.19f
        val innerCr = radius * 0.15f
        canvas.drawRoundRect(bayOuterRect, outerCr, outerCr, bayOuterBevelPaint)
        canvas.drawRoundRect(bayRect, innerCr, innerCr, bayWellPaint)
        canvas.drawRoundRect(bayRect, innerCr, innerCr, bayInnerShadowPaint)
        canvas.drawRoundRect(bayRect, innerCr, innerCr, bayBorderPaint)

        // Tiny machined brass micro-screws flanking top/bottom center of faceplate
        drawMicroScrew(canvas, cx - radius * 0.36f, cy - radius * 0.66f, radius * 0.032f)
        drawMicroScrew(canvas, cx + radius * 0.36f, cy - radius * 0.66f, radius * 0.032f)

        // 3. Draw 1, 2, 3, or 4 solid rounded-capsule 3D LED digits inside individual glass wells
        val dH: Float; val dW: Float; val gap: Float
        when (digitCount) {
            1 -> { dH = bayRect.height() * 0.78f; dW = dH * 0.56f; gap = 0f }
            2 -> { dH = bayRect.height() * 0.70f; dW = dH * 0.54f; gap = radius * 0.14f }
            3 -> { dH = bayRect.height() * 0.62f; dW = dH * 0.52f; gap = radius * 0.095f }
            else -> { dH = bayRect.height() * 0.54f; dW = dH * 0.50f; gap = radius * 0.068f }
        }
        val totalW = digitCount * dW + (digitCount - 1) * gap
        val startX = cx - totalW * 0.5f
        val topY = bayRect.centerY() - dH * 0.5f
        val cellPadX = (if (digitCount == 4) radius * 0.028f else radius * 0.045f)
        val cellPadY = radius * 0.055f

        for (i in 0 until digitCount) {
            val left = startX + i * (dW + gap)
            // Subtle individual recessed rounded glass well per digit
            cellRect.set(left - cellPadX, topY - cellPadY, left + dW + cellPadX, topY + dH + cellPadY)
            val cR = radius * 0.075f
            canvas.drawRoundRect(cellRect, cR, cR, cellWellPaint)
            canvas.drawRoundRect(cellRect, cR, cR, cellBorderPaint)

            // Subtle luxury 6-degree horological italic skew centered on each digit
            canvas.save()
            val dCx = left + dW * 0.5f
            val dCy = topY + dH * 0.5f
            canvas.translate(dCx, dCy)
            canvas.skew(-0.095f, 0f)
            drawRounded3DLedDigit(canvas, -dW * 0.5f, -dH * 0.5f, dW, dH, shownDigits[i], lockedFlags[i])
            canvas.restore()
        }

        if (lockFlashAlpha > 0.02f) {
            flashRimPaint.alpha = (lockFlashAlpha * 175f).toInt()
            canvas.drawRoundRect(bayRect, innerCr, innerCr, flashRimPaint)
        }

        // 4. Bottom 3D raised selector pill (1 DIG / 2 DIG / 3 DIG / 4 DIG)
        Orb3DChrome.drawRaisedPill(canvas, badgeRect)
        val bTy = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText("$digitCount DIG", cx, bTy, badgeTextPaint)

        // 5. Recessed dial well depth & domed sapphire crystal glass optics
        Orb3DChrome.drawRecessedWellShadow(canvas, cx, cy, radius, 145)
        Orb3DChrome.drawSapphireDome(canvas, cx, cy, radius, tiltX, tiltY, 0.90f)
        canvas.restore()

        // 6. 4-layer machined champagne-gold bezel
        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, MetallicFinish.CHAMPAGNE_GOLD, tiltX, tiltY, 0.068f)
    }

    private fun drawMicroScrew(canvas: Canvas, sx: Float, sy: Float, sr: Float) {
        screwPaint.shader = RadialGradient(
            sx - sr * 0.3f, sy - sr * 0.3f, sr * 1.4f,
            intArrayOf(Color.parseColor("#FFF4D2"), Color.parseColor("#B08D48"), Color.parseColor("#4D3A17")),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(sx, sy, sr, screwPaint)
        canvas.drawLine(sx - sr * 0.65f, sy - sr * 0.35f, sx + sr * 0.65f, sy + sr * 0.35f, screwSlotPaint)
    }

    private fun drawRounded3DLedDigit(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        digit: Int,
        isLocked: Boolean
    ) {
        val mask = segMasks[digit.coerceIn(0, 9)]
        val t = (w * 0.215f).coerceAtLeast(2.2f)
        val ht = t * 0.5f
        val gap = t * 0.64f // clean breathing gap so rounded pill caps never collide
        val midY = y + h * 0.5f

        for (seg in 0 until 7) {
            val isOn = ((mask shr seg) and 1) != 0
            if (seg == 0 || seg == 3 || seg == 6) {
                val sy = when (seg) {
                    0 -> y + ht
                    6 -> midY
                    else -> y + h - ht
                }
                drawRoundedCapsule(canvas, x + gap, sy - ht, x + w - gap, sy + ht, isOn, isLocked, true)
            } else {
                val sx = if (seg == 1 || seg == 2) x + w - ht else x + ht
                val y0 = if (seg == 1 || seg == 5) y + gap else midY + gap * 0.55f
                val y1 = if (seg == 1 || seg == 5) midY - gap * 0.55f else y + h - gap
                drawRoundedCapsule(canvas, sx - ht, y0, sx + ht, y1, isOn, isLocked, false)
            }
        }
    }

    private fun drawRoundedCapsule(
        canvas: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        on: Boolean,
        locked: Boolean,
        horizontal: Boolean
    ) {
        val thickness = if (horizontal) (b - t) else (r - l)
        val cr = thickness * 0.5f

        if (!on) {
            segRect.set(l, t, r, b)
            canvas.drawRoundRect(segRect, cr, cr, ghostSegPaint)
            canvas.drawRoundRect(segRect, cr, cr, ghostRimPaint)
            return
        }

        // Layer 1: Wide soft warm-amber glass halo bloom
        val pad1 = thickness * 0.52f
        segRect.set(l - pad1, t - pad1, r + pad1, b + pad1)
        bloomOuterPaint.alpha = if (locked) 74 else 48
        canvas.drawRoundRect(segRect, cr + pad1, cr + pad1, bloomOuterPaint)

        // Layer 2: Rich saturated amber-orange inner glow
        val pad2 = thickness * 0.22f
        segRect.set(l - pad2, t - pad2, r + pad2, b + pad2)
        bloomMidPaint.alpha = if (locked) 142 else 98
        canvas.drawRoundRect(segRect, cr + pad2, cr + pad2, bloomMidPaint)

        // Layer 3: Solid rounded 3D LED capsule body
        segRect.set(l, t, r, b)
        canvas.drawRoundRect(segRect, cr, cr, coreSegPaint)

        // Layer 4: Cylindrical white-gold specular filament core (shifted slightly up-left for 3D tube volume!)
        val inset = thickness * 0.26f
        val shift = -thickness * 0.08f
        segRect.set(l + inset + shift, t + inset + shift, r - inset + shift, b - inset + shift)
        if (segRect.width() > 0.5f && segRect.height() > 0.5f) {
            val fCr = (minOf(segRect.width(), segRect.height()) * 0.5f).coerceAtLeast(0.5f)
            canvas.drawRoundRect(segRect, fCr, fCr, hotFilamentPaint)
        }
    }
}
