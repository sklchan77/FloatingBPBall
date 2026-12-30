package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * World-Class 3D Optical Illusion Hypnotizer (Pure Procedural Math, Zero Assets).
 *
 * Cycles 3 mesmerizing museum-grade optical illusions on Single Tap:
 *  0. TORUS  — Real-time 128x128 3D spherical refraction checkerboard vortex (liquid mercury-gold & obsidian)
 *  1. VORTEX — Infinite 3D nested wormhole tunnel with live gyroscope parallax vanishing point + Möbius ribbons
 *  2. SPIRAL — High-contrast kinetic double-helix Archimedes spiral + counter-rotating Moiré phase lattice
 */
class HypnotizerRenderer {

    companion object {
        private const val LUT_SIZE = 128
    }

    private var styleIndex = 0 // 0 = TORUS, 1 = VORTEX, 2 = SPIRAL
    private var startMs = 0L

    // Precomputed polar & spherical LUT for ultra-fast 30fps pixel-shader illusion (Style 0)
    private var lutReady = false
    private var pixelCount = 0
    private lateinit var pxIdx: IntArray
    private lateinit var pxTheta: FloatArray
    private lateinit var pxInvR: FloatArray
    private lateinit var pxNz: FloatArray
    private lateinit var pxEdgeA: IntArray

    private val framePixels = IntArray(LUT_SIZE * LUT_SIZE)
    private val illusionBitmap = Bitmap.createBitmap(LUT_SIZE, LUT_SIZE, Bitmap.Config.ARGB_8888)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val spiralPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val coreGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val destRect = RectF()
    private val spiralPath = Path()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        ensureLut()
    }

    fun cycleStyle() {
        styleIndex = (styleIndex + 1) % 3
        if (styleIndex == 0) ensureLut()
    }

    private fun ensureLut() {
        if (lutReady) return
        lutReady = true
        val half = LUT_SIZE * 0.5f
        val maxN = LUT_SIZE * LUT_SIZE
        val tIdx = IntArray(maxN)
        val tTheta = FloatArray(maxN)
        val tInvR = FloatArray(maxN)
        val tNz = FloatArray(maxN)
        val tA = IntArray(maxN)

        var count = 0
        for (y in 0 until LUT_SIZE) {
            val ny = 1f - (y + 0.5f) / half
            for (x in 0 until LUT_SIZE) {
                val nx = (x + 0.5f) / half - 1f
                val r2 = nx * nx + ny * ny
                if (r2 <= 1f) {
                    val r = sqrt(r2)
                    val nz = sqrt((1f - r2).coerceAtLeast(0f))
                    // Spherical dome projection stretches radial depth smoothly into a 3D hypnotic torus!
                    val domeR = asin(r.coerceIn(0f, 1f)) / (Math.PI.toFloat() * 0.5f)
                    val invR = 1.65f / (domeR + 0.14f)
                    val edge = ((1f - r) * half).coerceIn(0f, 1f)

                    tIdx[count] = y * LUT_SIZE + x
                    tTheta[count] = atan2(ny, nx)
                    tInvR[count] = invR
                    tNz[count] = nz
                    tA[count] = (edge * 255f).toInt().coerceIn(0, 255)
                    count++
                }
            }
        }
        pixelCount = count
        pxIdx = tIdx.copyOf(count)
        pxTheta = tTheta.copyOf(count)
        pxInvR = tInvR.copyOf(count)
        pxNz = tNz.copyOf(count)
        pxEdgeA = tA.copyOf(count)
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius
        destRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        bgPaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.parseColor("#18102B"), Color.parseColor("#080612"), Color.parseColor("#020206")),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )

        vignettePaint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(165, 0, 0, 0)),
            floatArrayOf(0f, 0.68f, 1f),
            Shader.TileMode.CLAMP
        )

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.54f,
            intArrayOf(Color.argb(66, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.056f
        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.parseColor("#FFF6DE"),
                Color.parseColor("#C084FC"),
                Color.parseColor("#3B0764"),
                Color.parseColor("#EED6A0")
            ),
            floatArrayOf(0f, 0.35f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )

        coreGlowPaint.shader = RadialGradient(
            0f, 0f, radius * 0.32f,
            intArrayOf(Color.argb(225, 253, 230, 138), Color.argb(110, 192, 132, 252), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )

        ribbonPaint.strokeWidth = radius * 0.032f
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        val tSec = ((SystemClock.elapsedRealtime() - startMs) % 600000L) / 1000f

        canvas.save()
        canvas.clipPath(clipPath)

        when (styleIndex) {
            0 -> drawSphericalTorus(canvas, tSec)
            1 -> drawParallaxVortex(canvas, tSec, tiltX, tiltY)
            else -> drawKineticSpiral(canvas, tSec)
        }

        // Spherical glass depth + gyroscope specular highlight
        canvas.drawCircle(cx, cy, radius, vignettePaint)
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.54f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    /** Style 0: Real-time 3D Refracting Torus Checkerboard Sphere (Liquid Pearl-Gold & Amethyst Obsidian) */
    private fun drawSphericalTorus(canvas: Canvas, tSec: Float) {
        ensureLut()
        val twist = tSec * 1.45f
        val flow = tSec * 2.65f
        val hueWave = tSec * 0.75f

        for (i in 0 until pixelCount) {
            val th = pxTheta[i]
            val invR = pxInvR[i]
            val nz = pxNz[i]

            // Twisting 3D hyperbolic torus coordinates
            val u = th * 5.0f + invR * 1.25f - twist
            val v = invR * 2.35f - flow

            // Smooth anti-aliased optical checkerboard wave (sin(u) * sin(v))
            val pattern = sin(u) * sin(v)
            val sharp = (pattern * 3.8f).coerceIn(-1f, 1f) * 0.5f + 0.5f

            // Subtle iridescent pearl-gold / amethyst shimmer along the 3D sphere depth
            val shade = 0.24f + 0.88f * nz.pow(0.62f)
            val rim = (1f - nz).pow(2.4f) * 0.55f
            val tint = 0.5f + 0.5f * sin(invR * 0.8f - hueWave)

            // Dark velvet amethyst-obsidian vs luminous champagne-pearl
            val darkR = 0.06f + 0.08f * tint
            val darkG = 0.04f + 0.04f * (1f - tint)
            val darkB = 0.14f + 0.12f * tint

            val litR = 0.98f
            val litG = 0.86f + 0.10f * (1f - tint)
            val litB = 0.68f + 0.28f * tint

            val invS = 1f - sharp
            val r = (darkR * invS + litR * sharp) * shade + rim * 0.75f
            val g = (darkG * invS + litG * sharp) * shade + rim * 0.55f
            val b = (darkB * invS + litB * sharp) * shade + rim * 0.98f

            val ir = (r * 255f).toInt().coerceIn(0, 255)
            val ig = (g * 255f).toInt().coerceIn(0, 255)
            val ib = (b * 255f).toInt().coerceIn(0, 255)
            framePixels[pxIdx[i]] = (pxEdgeA[i] shl 24) or (ir shl 16) or (ig shl 8) or ib
        }
        illusionBitmap.setPixels(framePixels, 0, LUT_SIZE, 0, 0, LUT_SIZE, LUT_SIZE)
        canvas.drawBitmap(illusionBitmap, null, destRect, bitmapPaint)
    }

    /** Style 1: Infinite 3D Gyroscope-Parallax Wormhole Tunnel with Rotating Möbius Ribbons */
    private fun drawParallaxVortex(canvas: Canvas, tSec: Float, tiltX: Float, tiltY: Float) {
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Vanishing point shifts in 3D as you tilt the phone!
        val vpX = cx + tiltX * radius * 0.34f
        val vpY = cy + tiltY * radius * 0.34f

        val ringCount = 16
        val speed = 0.55f
        val phase = (tSec * speed) % 1f

        // Draw nested perspective rings from outermost (near) to innermost (deep infinity)
        for (i in 0 until ringCount) {
            val z = ((i + phase) / ringCount).coerceIn(0.01f, 1f) // 0 = near edge, 1 = deep center
            val persp = (1f - z).pow(1.65f)
            val rx = cx + (vpX - cx) * z
            val ry = cy + (vpY - cy) * z
            val rr = radius * 1.12f * persp
            if (rr < 1.5f) continue

            val isAlt = ((i + (tSec * speed).toInt()) and 1) == 0
            val depthFade = (1f - z * 0.65f).coerceIn(0.15f, 1f)

            ringFillPaint.color = if (isAlt) {
                Color.rgb(
                    (242 * depthFade).toInt(),
                    (218 * depthFade).toInt(),
                    (172 * depthFade).toInt()
                )
            } else {
                Color.rgb(
                    (18 * depthFade).toInt(),
                    (12 * depthFade).toInt(),
                    (36 * depthFade).toInt()
                )
            }
            canvas.drawCircle(rx, ry, rr, ringFillPaint)

            ringStrokePaint.strokeWidth = (radius * 0.016f * persp).coerceAtLeast(0.8f)
            ringStrokePaint.color = Color.argb((115 * depthFade).toInt(), 192, 132, 252)
            canvas.drawCircle(rx, ry, rr, ringStrokePaint)
        }

        // 6 glowing counter-rotating logarithmic tunnel guide ribbons curving into the vanishing point
        val rotBase = tSec * 1.25f
        for (arm in 0 until 6) {
            val baseAng = rotBase + arm * (Math.PI.toFloat() / 3f)
            spiralPath.reset()
            for (s in 0..18) {
                val z = s / 18f
                val persp = (1f - z).pow(1.65f)
                val rx = cx + (vpX - cx) * z
                val ry = cy + (vpY - cy) * z
                val ang = baseAng + z * 2.8f
                val px = rx + cos(ang) * radius * 1.05f * persp
                val py = ry + sin(ang) * radius * 1.05f * persp
                if (s == 0) spiralPath.moveTo(px, py) else spiralPath.lineTo(px, py)
            }
            ribbonPaint.color = if (arm % 2 == 0) Color.argb(155, 253, 230, 138) else Color.argb(135, 192, 132, 252)
            canvas.drawPath(spiralPath, ribbonPaint)
        }

        // Luminous vanishing singularity core
        canvas.save()
        canvas.translate(vpX, vpY)
        canvas.drawCircle(0f, 0f, radius * 0.28f, coreGlowPaint)
        canvas.restore()
    }

    /** Style 2: High-Contrast Kinetic Champagne-Obsidian Double-Helix Spiral + Moiré Pulse */
    private fun drawKineticSpiral(canvas: Canvas, tSec: Float) {
        canvas.drawCircle(cx, cy, radius, bgPaint)

        val arms = 6
        val twist = 4.6f
        val rot = -tSec * 2.6f
        val steps = 26

        for (arm in 0 until arms) {
            val aStart = rot + arm * (2f * Math.PI.toFloat() / arms)
            val aWidth = Math.PI.toFloat() / arms

            spiralPath.reset()
            spiralPath.moveTo(cx, cy)
            for (s in 1..steps) {
                val f = s.toFloat() / steps
                val rr = radius * 1.04f * f
                val ang = aStart + f * twist
                spiralPath.lineTo(cx + cos(ang) * rr, cy + sin(ang) * rr)
            }
            for (s in steps downTo 1) {
                val f = s.toFloat() / steps
                val rr = radius * 1.04f * f
                val ang = aStart + aWidth + f * twist
                spiralPath.lineTo(cx + cos(ang) * rr, cy + sin(ang) * rr)
            }
            spiralPath.close()

            spiralPaint.color = if (arm % 2 == 0) Color.parseColor("#F5E1B5") else Color.parseColor("#E9D5FF")
            canvas.drawPath(spiralPath, spiralPaint)
        }

        // Subtle counter-rotating Moiré interference concentric rings
        val pulse = (tSec * 1.4f) % 1f
        ringStrokePaint.strokeWidth = radius * 0.024f
        for (k in 0 until 6) {
            val f = ((k + pulse) / 6f)
            ringStrokePaint.color = Color.argb(((1f - abs(f - 0.5f) * 1.8f) * 115f).toInt().coerceIn(0, 115), 14, 10, 28)
            canvas.drawCircle(cx, cy, radius * f * 1.02f, ringStrokePaint)
        }

        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, radius * 0.24f, coreGlowPaint)
        canvas.restore()
    }

    fun cleanup() {
        if (!illusionBitmap.isRecycled) illusionBitmap.recycle()
    }
}
