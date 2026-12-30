package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class MarbleToyRenderer(
    private val randomEngine: EliteRandomEngine,
    private val onWallBump: () -> Unit
) {
    private var px = 0f
    private var py = 0.25f
    private var vx = 0f
    private var vy = 0f
    private var lastFrameMs = 0L
    private var lastBumpMs = 0L
    private var flickAngleSeed = 0f

    private val bowlPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lathePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(38, 232, 206, 146)
    }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(230, 255, 255, 255)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(115, 255, 205, 211)
    }

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        lastFrameMs = SystemClock.elapsedRealtime()
        vx = 0.8f
        vy = -0.5f
    }

    fun flick() {
        val b = randomEngine.nextBankerOrPlayer(px, py)
        flickAngleSeed += if (b) 2.1f else 1.3f
        vx += cos(flickAngleSeed) * 2.8f
        vy += sin(flickAngleSeed) * 2.8f
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        bowlPaint.shader = RadialGradient(
            cx, cy + radius * 0.14f, radius * 1.1f,
            intArrayOf(Color.parseColor("#0A0F1A"), Color.parseColor("#182132"), Color.parseColor("#2B374C")),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        bezelPaint.strokeWidth = radius * 0.068f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(Color.parseColor("#FFF4D8"), Color.parseColor("#C28C67"), Color.parseColor("#4B3427"), Color.parseColor("#E3C2A3")),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        lathePaint.strokeWidth = radius * 0.015f
        rimPaint.strokeWidth = radius * 0.018f
    }

    fun draw(canvas: Canvas, clipPath: Path, rawGx: Float, rawGy: Float, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastFrameMs == 0L) 0.025f else ((now - lastFrameMs) / 1000f).coerceIn(0.005f, 0.06f)
        lastFrameMs = now

        val ballNormR = 0.22f
        val maxDist = 0.90f - ballNormR

        vx += ((-rawGx * 0.55f) - px * 2.2f) * dt
        vy += ((rawGy * 0.55f) - py * 2.2f) * dt
        val damp = (1f - dt * 1.15f).coerceIn(0.85f, 0.995f)
        vx *= damp; vy *= damp
        px += vx * dt; py += vy * dt

        val dist = hypot(px, py)
        if (dist > maxDist) {
            val nx = px / dist; val ny = py / dist
            px = nx * maxDist; py = ny * maxDist
            val vn = vx * nx + vy * ny
            if (vn > 0f) {
                vx -= 1.68f * vn * nx
                vy -= 1.68f * vn * ny
                if (vn > 0.75f && now - lastBumpMs > 110L) {
                    lastBumpMs = now
                    onWallBump()
                }
            }
        }

        val mx = cx + px * radius
        val my = cy + py * radius
        val rDraw = radius * ballNormR * (0.95f + 0.08f * sqrt((dist / maxDist).coerceIn(0f, 1f)))

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, bowlPaint)
        canvas.drawCircle(cx, cy, radius * 0.26f, lathePaint)
        canvas.drawCircle(cx, cy, radius * 0.49f, lathePaint)
        canvas.drawCircle(cx, cy, radius * 0.72f, lathePaint)

        val shX = mx + px * rDraw * 0.28f
        val shY = my + rDraw * 0.24f + py * rDraw * 0.22f
        shadowPaint.shader = RadialGradient(
            shX, shY, rDraw * 1.15f,
            intArrayOf(Color.argb(175, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.25f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(shX, shY, rDraw * 1.15f, shadowPaint)

        marblePaint.shader = RadialGradient(
            mx - rDraw * 0.32f, my - rDraw * 0.34f, rDraw * 1.38f,
            intArrayOf(Color.parseColor("#FF7A8E"), Color.parseColor("#C21833"), Color.parseColor("#6B0A1A"), Color.parseColor("#2A0209")),
            floatArrayOf(0f, 0.30f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(mx, my, rDraw, marblePaint)
        canvas.drawCircle(mx, my, rDraw - 0.5f, rimPaint)
        canvas.drawCircle(mx - rDraw * 0.30f, my - rDraw * 0.32f, rDraw * 0.22f, specPaint)
        Orb3DChrome.drawRecessedWellShadow(canvas, cx, cy, radius, 155)
        Orb3DChrome.drawSapphireDome(canvas, cx, cy, radius, tiltX, tiltY, 0.72f)
        canvas.restore()

        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, MetallicFinish.ROSE_GOLD, tiltX, tiltY, 0.072f)
    }
}
