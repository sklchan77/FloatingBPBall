package com.example.floatingbpball

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.os.BatteryManager
import android.os.SystemClock
import kotlin.math.sin

/**
 * Liquid 3D Battery Orb Renderer (Pure Kotlin, Zero Permissions Needed).
 *
 * - Translucent obsidian-glass 3D sphere filled with two layered glowing liquid waves.
 * - Live battery percentage color coding: Emerald (>50%), Warm Amber (21-50%), Ruby (<=20%).
 * - Physically tilts to remain horizontal as you tilt your phone, with reactive slosh waves.
 * - Rising luminous micro-bubbles and lightning emblem while charging.
 * - Single Tap excites a wave splash and refreshes battery immediately.
 */
class BatteryOrbRenderer(private val context: Context) {

    private var batteryPct: Int = 80
    private var isCharging: Boolean = false
    private var lastRefreshMs: Long = 0L

    private var wavePhase = 0f
    private var sloshEnergy = 0f
    private var lastFrameMs = 0L

    private val glassBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val frontWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(145, 255, 255, 255)
    }
    private val shadingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
    }
    private val pctTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val pctShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 0, 0, 0)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FDE047")
    }

    private val backWavePath = Path()
    private val frontWavePath = Path()
    private val crestPath = Path()
    private val boltPath = Path()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun refreshBatteryNow() {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent != null) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (level >= 0) {
                batteryPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            isCharging = (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL)
        }
        lastRefreshMs = SystemClock.elapsedRealtime()
    }

    fun triggerSplash() {
        sloshEnergy = (sloshEnergy + 1.15f).coerceAtMost(1.8f)
        refreshBatteryNow()
    }

    fun addSlosh(impulse: Float) {
        if (impulse > 0f) {
            sloshEnergy = (sloshEnergy + impulse).coerceAtMost(1.8f)
        }
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        glassBgPaint.shader = RadialGradient(
            cx - radius * 0.20f, cy - radius * 0.25f, radius * 1.25f,
            intArrayOf(
                Color.parseColor("#243044"),
                Color.parseColor("#111827"),
                Color.parseColor("#060912")
            ),
            floatArrayOf(0.0f, 0.6f, 1.0f),
            Shader.TileMode.CLAMP
        )

        shadingPaint.shader = RadialGradient(
            cx - radius * 0.30f, cy - radius * 0.30f, radius * 1.40f,
            intArrayOf(
                Color.argb(45, 255, 255, 255),
                Color.TRANSPARENT,
                Color.argb(145, 0, 0, 0)
            ),
            floatArrayOf(0.0f, 0.48f, 1.0f),
            Shader.TileMode.CLAMP
        )

        specularPaint.shader = RadialGradient(
            0f, 0f, radius * 0.44f,
            intArrayOf(Color.argb(185, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(175, 255, 255, 255),
            Color.argb(95, 148, 163, 184),
            Shader.TileMode.CLAMP
        )

        crestPaint.strokeWidth = radius * 0.032f
        pctTextPaint.textSize = radius * 0.50f
        pctShadowPaint.textSize = radius * 0.50f

        val bw = radius * 0.14f
        val bh = radius * 0.26f
        val by = cy - radius * 0.38f
        boltPath.reset()
        boltPath.moveTo(cx + bw * 0.15f, by - bh * 0.5f)
        boltPath.lineTo(cx - bw * 0.55f, by + bh * 0.08f)
        boltPath.lineTo(cx - bw * 0.04f, by + bh * 0.08f)
        boltPath.lineTo(cx - bw * 0.20f, by + bh * 0.55f)
        boltPath.lineTo(cx + bw * 0.55f, by - bh * 0.08f)
        boltPath.lineTo(cx + bw * 0.05f, by - bh * 0.08f)
        boltPath.close()
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float, liquidTiltRad: Float) {
        val now = SystemClock.elapsedRealtime()
        if (lastRefreshMs == 0L || now - lastRefreshMs > 15000L) {
            refreshBatteryNow()
        }
        val dt = if (lastFrameMs == 0L) 0.033f else ((now - lastFrameMs) / 1000f).coerceIn(0.005f, 0.1f)
        lastFrameMs = now

        wavePhase += dt * (2.6f + sloshEnergy * 2.4f)
        sloshEnergy *= (1f - dt * 1.4f).coerceIn(0.75f, 0.99f)
        if (sloshEnergy < 0.01f) sloshEnergy = 0f

        val frontColor: Int
        val backColor: Int
        val crestColor: Int
        when {
            batteryPct > 50 -> {
                frontColor = Color.parseColor("#10B981")
                backColor = Color.parseColor("#047857")
                crestColor = Color.argb(180, 167, 243, 208)
            }
            batteryPct > 20 -> {
                frontColor = Color.parseColor("#F59E0B")
                backColor = Color.parseColor("#B45309")
                crestColor = Color.argb(180, 254, 240, 138)
            }
            else -> {
                frontColor = Color.parseColor("#E11D48")
                backColor = Color.parseColor("#881337")
                crestColor = Color.argb(180, 254, 205, 211)
            }
        }
        frontWavePaint.color = frontColor
        backWavePaint.color = backColor
        crestPaint.color = crestColor

        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawCircle(cx, cy, radius, glassBgPaint)

        val fillFrac = (batteryPct / 100f).coerceIn(0.05f, 0.97f)
        val liquidY = (cy + radius * 0.92f) - fillFrac * (radius * 1.84f)
        val amp = radius * (0.055f + sloshEnergy * 0.075f)
        val span = radius * 1.35f

        canvas.save()
        canvas.rotate(Math.toDegrees(liquidTiltRad.toDouble()).toFloat(), cx, cy)

        buildWavePath(backWavePath, null, cx - span, cx + span, liquidY - radius * 0.03f, amp * 0.85f, -wavePhase * 0.85f + 1.2f, 2.2f)
        canvas.drawPath(backWavePath, backWavePaint)

        buildWavePath(frontWavePath, crestPath, cx - span, cx + span, liquidY, amp, wavePhase, 2.6f)
        canvas.drawPath(frontWavePath, frontWavePaint)
        canvas.drawPath(crestPath, crestPaint)

        if (isCharging) {
            val tSec = (now % 100000L) / 1000f
            for (b in 0 until 6) {
                val seed = b * 1.37f
                val progress = ((tSec * (0.42f + (b % 3) * 0.14f) + seed) % 1f)
                val bx = cx + sin(seed * 3.1f + progress * 4.5f) * radius * 0.48f
                val by = (cy + radius * 0.95f) - progress * (cy + radius * 0.95f - liquidY)
                if (by > liquidY + radius * 0.06f) {
                    val br = radius * (0.025f + (b % 3) * 0.012f)
                    bubblePaint.alpha = ((1f - progress) * 165f).toInt().coerceIn(30, 165)
                    canvas.drawCircle(bx, by, br, bubblePaint)
                }
            }
        }
        canvas.restore()

        if (isCharging) {
            canvas.drawPath(boltPath, boltPaint)
        }
        val label = "$batteryPct%"
        val textY = cy - (pctTextPaint.descent() + pctTextPaint.ascent()) * 0.5f +
            (if (isCharging) radius * 0.14f else 0f)
        canvas.drawText(label, cx + 1.8f, textY + 2.5f, pctShadowPaint)
        canvas.drawText(label, cx, textY, pctTextPaint)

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

    private fun buildWavePath(
        fillPath: Path,
        topLine: Path?,
        left: Float,
        right: Float,
        baseY: Float,
        amp: Float,
        phase: Float,
        freq: Float
    ) {
        fillPath.reset()
        topLine?.reset()
        val steps = 28
        val width = right - left
        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val x = left + frac * width
            val y = baseY + sin(frac * Math.PI.toFloat() * freq + phase) * amp
            if (i == 0) {
                fillPath.moveTo(x, y)
                topLine?.moveTo(x, y)
            } else {
                fillPath.lineTo(x, y)
                topLine?.lineTo(x, y)
            }
        }
        fillPath.lineTo(right, cy + radius * 1.5f)
        fillPath.lineTo(left, cy + radius * 1.5f)
        fillPath.close()
    }
}
