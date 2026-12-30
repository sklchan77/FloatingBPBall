package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * 3D Relativistic Black Hole Renderer ("COSMOS") — Pure Procedural Astrophysics, Zero Assets.
 *
 * - Real-time 128x128 gravitational-lensing shader: pitch-black Schwarzschild event horizon,
 *   incandescent photon ring, Keplerian sheared equatorial accretion disk passing in front of
 *   the shadow, gravitationally lensed upper/lower plasma arches, relativistic Doppler beaming
 *   on the approaching limb, and faint Einstein-ring starlight.
 * - Live gyroscope tilt dynamically rolls the disk plane & shifts your viewing inclination angle.
 * - Single Tap fires a relativistic photon shockwave flare & cycles 3 cosmic spectra:
 *   GARGANTUA (Molten Gold-Amber) -> QUASAR (Electric Sapphire-Ice) -> NOVA (Cosmic Rose-Violet).
 */
class BlackHoleRenderer {

    companion object {
        private const val LUT_SIZE = 148
        private const val R_BH = 0.34f
    }

    private var paletteIdx = 0 // 0 = Gargantua Gold, 1 = Quasar Sapphire, 2 = Nova Rose-Violet
    private var startMs = 0L
    private var flareStartMs = 0L

    // Precomputed radially-invariant LUT (only pixels inside unit sphere)
    private var lutReady = false
    private var pixelCount = 0
    private lateinit var pxIdx: IntArray
    private lateinit var pxGx: FloatArray
    private lateinit var pxGy: FloatArray
    private lateinit var pxR: FloatArray
    private lateinit var pxShadowMask: FloatArray
    private lateinit var pxPhotonBase: FloatArray
    private lateinit var pxBgGlow: FloatArray
    private lateinit var pxEdgeA: IntArray

    private val framePixels = IntArray(LUT_SIZE * LUT_SIZE)
    private val bhBitmap = Bitmap.createBitmap(LUT_SIZE, LUT_SIZE, Bitmap.Config.ARGB_8888)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val outerAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(190, 232, 242, 255)
    }
    private val flareRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // Background distant starfield coordinates (outside event horizon)
    private val starAngles = floatArrayOf(0.35f, 1.15f, 1.92f, 2.74f, 3.68f, 4.42f, 5.18f, 5.88f, 0.78f, 3.22f)
    private val starRadii = floatArrayOf(0.74f, 0.84f, 0.68f, 0.88f, 0.78f, 0.66f, 0.86f, 0.72f, 0.90f, 0.82f)
    private val starSizes = floatArrayOf(0.015f, 0.012f, 0.016f, 0.011f, 0.014f, 0.013f, 0.015f, 0.011f, 0.012f, 0.014f)

    private val destRect = RectF()
    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun onEnter() {
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        ensureLut()
    }

    fun cycleSpectrumWithFlare() {
        paletteIdx = (paletteIdx + 1) % 3
        flareStartMs = SystemClock.elapsedRealtime()
        updatePaletteShaders()
    }

    private fun ensureLut() {
        if (lutReady) return
        lutReady = true
        val half = LUT_SIZE * 0.5f
        val maxN = LUT_SIZE * LUT_SIZE

        val tIdx = IntArray(maxN)
        val tGx = FloatArray(maxN)
        val tGy = FloatArray(maxN)
        val tR = FloatArray(maxN)
        val tShad = FloatArray(maxN)
        val tPhot = FloatArray(maxN)
        val tBg = FloatArray(maxN)
        val tEdge = IntArray(maxN)

        var count = 0
        for (py in 0 until LUT_SIZE) {
            val gy = 1f - (py + 0.5f) / half
            for (px in 0 until LUT_SIZE) {
                val gx = (px + 0.5f) / half - 1f
                val r2 = gx * gx + gy * gy
                if (r2 <= 1f) {
                    val r = sqrt(r2)
                    val shad = ((r - R_BH * 0.96f) / 0.045f).coerceIn(0f, 1f)
                    val pDelta = (r - R_BH * 1.01f) / 0.025f
                    val phot = if (pDelta > -3.2f && pDelta < 3.2f) exp(-pDelta * pDelta) * 1.28f else 0f
                    val bgDelta = (r - R_BH) / 0.38f
                    val bg = exp(-bgDelta * bgDelta) * 0.13f
                    val edge = ((1f - r) * half).coerceIn(0f, 1f)

                    tIdx[count] = py * LUT_SIZE + px
                    tGx[count] = gx
                    tGy[count] = gy
                    tR[count] = r
                    tShad[count] = shad
                    tPhot[count] = phot
                    tBg[count] = bg
                    tEdge[count] = (edge * 255f).toInt().coerceIn(0, 255)
                    count++
                }
            }
        }

        pixelCount = count
        pxIdx = tIdx.copyOf(count)
        pxGx = tGx.copyOf(count)
        pxGy = tGy.copyOf(count)
        pxR = tR.copyOf(count)
        pxShadowMask = tShad.copyOf(count)
        pxPhotonBase = tPhot.copyOf(count)
        pxBgGlow = tBg.copyOf(count)
        pxEdgeA = tEdge.copyOf(count)
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius
        destRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        glarePaint.shader = RadialGradient(
            0f, 0f, radius * 0.50f,
            intArrayOf(Color.argb(46, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.strokeWidth = radius * 0.052f
        flareRingPaint.strokeWidth = radius * 0.036f
        updatePaletteShaders()
    }

    private fun updatePaletteShaders() {
        if (radius <= 0f) return
        val auraInner: Int
        val auraMid: Int
        val bezelAccent: Int
        when (paletteIdx) {
            0 -> {
                auraInner = Color.argb(115, 251, 168, 42)
                auraMid = Color.argb(42, 180, 68, 16)
                bezelAccent = Color.parseColor("#F59E0B")
            }
            1 -> {
                auraInner = Color.argb(115, 56, 189, 248)
                auraMid = Color.argb(42, 37, 99, 235)
                bezelAccent = Color.parseColor("#38BDF8")
            }
            else -> {
                auraInner = Color.argb(115, 232, 92, 168)
                auraMid = Color.argb(42, 126, 34, 206)
                bezelAccent = Color.parseColor("#E879F9")
            }
        }

        outerAuraPaint.shader = RadialGradient(
            cx, cy, radius * 1.15f,
            intArrayOf(auraInner, auraMid, Color.TRANSPARENT),
            floatArrayOf(0.83f, 0.92f, 1.0f),
            Shader.TileMode.CLAMP
        )

        bezelPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            intArrayOf(
                Color.argb(200, 255, 248, 235),
                bezelAccent,
                Color.argb(120, 30, 41, 59),
                bezelAccent
            ),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        if (startMs == 0L) startMs = SystemClock.elapsedRealtime()
        ensureLut()

        val now = SystemClock.elapsedRealtime()
        val tSec = ((now - startMs) % 600000L) / 1000f

        // Relativistic photon burst boost on single tap
        var flareBoost = 0f
        var flareAgeFrac = -1f
        if (flareStartMs > 0L) {
            val age = (now - flareStartMs).toFloat() / 680f
            if (age < 1f) {
                flareAgeFrac = age
                flareBoost = (1f - age) * (1f - age) * 0.55f
            } else {
                flareStartMs = 0L
            }
        }

        // Cosmic palette RGBs
        val hotR: Float; val hotG: Float; val hotB: Float
        val midR: Float; val midG: Float; val midB: Float
        val coolR: Float; val coolG: Float; val coolB: Float
        when (paletteIdx) {
            0 -> { // Gargantua Gold-Amber
                hotR = 1.00f; hotG = 0.97f; hotB = 0.86f
                midR = 1.00f; midG = 0.62f; midB = 0.14f
                coolR = 0.52f; coolG = 0.12f; coolB = 0.03f
            }
            1 -> { // Quasar Electric Sapphire
                hotR = 0.94f; hotG = 0.99f; hotB = 1.00f
                midR = 0.22f; midG = 0.74f; midB = 0.98f
                coolR = 0.07f; coolG = 0.18f; coolB = 0.58f
            }
            else -> { // Nova Cosmic Rose-Violet
                hotR = 1.00f; hotG = 0.94f; hotB = 0.98f
                midR = 0.92f; midG = 0.30f; midB = 0.62f
                coolR = 0.26f; coolG = 0.07f; coolB = 0.45f
            }
        }

        // Gyroscope live roll & inclination angle
        val roll = -0.22f + tiltX * 0.38f
        val cr = cos(roll)
        val sr = sin(roll)
        val incl = (0.25f + tiltY * 0.13f).coerceIn(0.15f, 0.44f)
        val invIncl = 1f / incl
        val photonBoost = 1f + flareBoost

        // Fast per-pixel gravitational lensing & Doppler accretion disk shader
        for (i in 0 until pixelCount) {
            val gx = pxGx[i]
            val gy = pxGy[i]
            val x = gx * cr - gy * sr
            val y = gx * sr + gy * cr

            val bg = pxBgGlow[i]
            var outR = bg * coolR
            var outG = bg * coolG
            var outB = bg * coolB

            val xClamped = (x * 1.176f).coerceIn(-1f, 1f)
            val shadow = pxShadowMask[i]

            // 1. Gravitationally lensed upper & lower plasma arch (light bent from behind the black hole)
            val rArch = sqrt(x * x + (y * 1.06f) * (y * 1.06f))
            val archDist = rArch - R_BH * 1.02f
            if (archDist > -0.02f && archDist < 0.46f) {
                val aDel = (archDist - 0.11f) * (1f / 0.13f)
                val archBand = exp(-aDel * aDel)
                val angA = atan2(y, x)
                val swirlA = 0.68f + 0.32f * sin(angA * 4f - tSec * 2.8f + rArch * 12f) * cos(angA * 2f + tSec * 1.6f)
                val dopplerA = 1.18f - 0.32f * xClamped
                val archInt = archBand * swirlA * dopplerA * (0.55f + 0.45f * abs(y) / (rArch + 1e-4f)) * 0.88f
                val aHeat = (1f - abs(archDist - 0.04f) * (1f / 0.24f)).coerceIn(0f, 1f)
                val invH = 1f - aHeat
                outR += archInt * (coolR * invH + midR * aHeat)
                outG += archInt * (coolG * invH + midG * aHeat)
                outB += archInt * (coolB * invH + midB * aHeat)
            }

            // 2. Pure Event Horizon Shadow Core (occludes background & far arch)
            outR *= shadow
            outG *= shadow
            outB *= shadow

            // 3. Razor-thin incandescent Photon Ring right at the shadow edge
            val phot = pxPhotonBase[i]
            if (phot > 0.004f) {
                val pDop = (1.08f - 0.22f * (x / (R_BH + 1e-4f)).coerceIn(-1f, 1f)) * phot * photonBoost
                outR += pDop * (hotR * 0.72f + midR * 0.28f)
                outG += pDop * (hotG * 0.72f + midG * 0.28f)
                outB += pDop * (hotB * 0.72f + midB * 0.28f)
            }

            // 4. Primary Equatorial Accretion Disk passing in front of the Black Hole
            val yd = y * invIncl
            val rDisk = sqrt(x * x + yd * yd)
            if (rDisk > R_BH * 1.01f && rDisk < 1.38f) {
                val frontMask = ((-yd + 0.22f) * 2.5f).coerceIn(0f, 1f)
                val diskVis = max(frontMask, shadow)
                if (diskVis > 0.005f) {
                    val innerCut = ((rDisk - R_BH * 1.02f) * 12.5f).coerceIn(0f, 1f)
                    val outD = ((rDisk - R_BH * 1.15f).coerceAtLeast(0f) * (1f / 0.36f))
                    val outerFade = exp(-(outD * sqrt(outD + 0.0001f)))

                    val angD = atan2(yd, x)
                    val omega = 2.4f / (rDisk + 0.28f)
                    val s1 = 0.62f + 0.38f * sin(angD * 3f + rDisk * 18f - tSec * omega * 1.6f)
                    val s2 = 0.75f + 0.25f * cos(angD * 5f - rDisk * 26f - tSec * omega * 2.1f)
                    val dopplerD = 1.28f - 0.40f * xClamped
                    val diskI = innerCut * outerFade * s1 * s2 * dopplerD * diskVis * photonBoost

                    val heat = (exp(-(rDisk - R_BH * 1.05f) * (1f / 0.26f)) * (0.78f + 0.32f * dopplerD)).coerceIn(0f, 1f)
                    val dR: Float; val dG: Float; val dB: Float
                    if (heat > 0.52f) {
                        val u = (heat - 0.52f) * (1f / 0.48f)
                        val invU = 1f - u
                        dR = midR * invU + hotR * u
                        dG = midG * invU + hotG * u
                        dB = midB * invU + hotB * u
                    } else {
                        val u = heat * (1f / 0.52f)
                        val invU = 1f - u
                        dR = coolR * invU + midR * u
                        dG = coolG * invU + midG * u
                        dB = coolB * invU + midB * u
                    }

                    val frontAlpha = (diskI * frontMask * 1.35f).coerceIn(0f, 1f)
                    val keep = 1f - frontAlpha * 0.75f
                    val add = diskI * 1.25f
                    outR = outR * keep + add * dR
                    outG = outG * keep + add * dG
                    outB = outB * keep + add * dB
                }
            }

            // Smooth cinematic filmic tone-mapping knee
            val rTone = (outR / (1f + outR * 0.32f)) * 1.25f
            val gTone = (outG / (1f + outG * 0.32f)) * 1.25f
            val bTone = (outB / (1f + outB * 0.32f)) * 1.25f

            val ir = (rTone * 255f).toInt().coerceIn(0, 255)
            val ig = (gTone * 255f).toInt().coerceIn(0, 255)
            val ib = (bTone * 255f).toInt().coerceIn(0, 255)
            framePixels[pxIdx[i]] = (pxEdgeA[i] shl 24) or (ir shl 16) or (ig shl 8) or ib
        }

        bhBitmap.setPixels(framePixels, 0, LUT_SIZE, 0, 0, LUT_SIZE, LUT_SIZE)

        // 1. Subtle glowing cosmic halo behind sphere
        canvas.drawCircle(cx, cy, radius * 1.14f, outerAuraPaint)

        // 2. Crisp Black Hole sphere + drifting lensed starlight specks
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawBitmap(bhBitmap, null, destRect, bitmapPaint)

        val starDrift = tSec * 0.06f
        for (k in starAngles.indices) {
            val a = starAngles[k] + starDrift
            val srDist = starRadii[k] * radius
            val sx = cx + cos(a) * srDist + tiltX * radius * 0.05f
            val sy = cy + sin(a) * srDist + tiltY * radius * 0.05f
            val twinkle = (0.55f + 0.45f * sin(tSec * 2.3f + k * 1.7f))
            starPaint.alpha = (180f * twinkle).toInt().coerceIn(45, 200)
            canvas.drawCircle(sx, sy, starSizes[k] * radius, starPaint)
        }

        // Expanding photon shockwave pulse on spectrum switch
        if (flareAgeFrac >= 0f) {
            val ringR = radius * (R_BH + flareAgeFrac * 0.72f)
            flareRingPaint.color = Color.argb(
                ((1f - flareAgeFrac) * 215f).toInt().coerceIn(0, 215),
                (hotR * 255f).toInt(), (hotG * 255f).toInt(), (hotB * 255f).toInt()
            )
            canvas.drawCircle(cx, cy, ringR, flareRingPaint)
        }

        // Subtle glass specular highlight reacting to phone tilt
        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.50f, glarePaint)
        canvas.restore()
        canvas.restore()

        // 3. Machined 3D cosmic metallic bezel
        val finish = when (paletteIdx) {
            0 -> MetallicFinish.CHAMPAGNE_GOLD
            1 -> MetallicFinish.TITANIUM
            else -> MetallicFinish.AMETHYST_GOLD
        }
        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, finish, tiltX, tiltY, 0.056f)
    }

    fun cleanup() {
        if (!bhBitmap.isRecycled) bhBitmap.recycle()
    }
}
