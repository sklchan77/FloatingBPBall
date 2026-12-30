package com.example.floatingbpball

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * Real-Time 3D Earth Globe Renderer with Solid 3D Sun & Solid 3D Moon (Zero External Libraries).
 *
 * - Real-world continents, ocean bathymetry, biomes, and night city lights (Natural Earth).
 * - Live astronomical solar & lunar ephemeris (subsolar & sublunar lat/lon + real lunar phase).
 * - Real-time curved day/night terminator, twilight glow, ocean Sun glint, golden night city
 *   lights, and blue Rayleigh atmospheric limb scattering.
 * - Solid 3D Sun (limb-darkened plasma star + corona) and solid 3D Moon (cratered sphere lit
 *   dynamically by the live Sun vector) projected above their real locations over Earth with
 *   perspective scaling, ground nadir markers, subtle altitude tethers, and front/back occlusion.
 * - Locked 100% in sync with Earth's smooth West-to-East 360° per 10-minute rotation.
 * - Single Tap smoothly glides to center on your local timezone's longitude for 5 seconds.
 */
class EarthGlobeRenderer(private val context: Context) {

    companion object {
        private const val BUFFER_SIZE = 192
        private const val SUN_SPRITE_SIZE = 72
        private const val MOON_SPRITE_SIZE = 56
        private const val ROTATION_PERIOD_MS = 10.0 * 60.0 * 1000.0 // Exact 360° per 10 mins
        private const val CAM_LAT_DEG = 15.0
        private const val FOCUS_GLIDE_MS = 1000L
        private const val FOCUS_HOLD_MS = 5000L

        // Orbital projection altitudes (relative to Earth radius; stay cleanly inside 96dp view)
        private const val SUN_ORBIT_MULT = 1.19f
        private const val MOON_ORBIT_MULT = 1.16f
    }

    private var initialized = false
    private var texW = 512
    private var texH = 256

    // Earth texture arrays
    private lateinit var dayR: IntArray
    private lateinit var dayG: IntArray
    private lateinit var dayB: IntArray
    private lateinit var oceanFlag: FloatArray
    private lateinit var lightsVal: FloatArray

    // Earth precomputed sphere LUT
    private var pixelCount = 0
    private lateinit var pxIndex: IntArray
    private lateinit var pxNx: FloatArray
    private lateinit var pxNy: FloatArray
    private lateinit var pxNz: FloatArray
    private lateinit var pxTexRow: IntArray
    private lateinit var pxDeltaLon: FloatArray
    private lateinit var pxFresnel: FloatArray
    private lateinit var pxEdgeAlpha: IntArray

    // Mini 3D Moon texture & LUT (reuses R.raw.moon_albedo at 1/4 scale — tiny RAM!)
    private var miniMoonPixelCount = 0
    private lateinit var mmIndex: IntArray
    private lateinit var mmNx: FloatArray
    private lateinit var mmNy: FloatArray
    private lateinit var mmNz: FloatArray
    private lateinit var mmAlbR: FloatArray
    private lateinit var mmAlbG: FloatArray
    private lateinit var mmAlbB: FloatArray
    private lateinit var mmFresnel: FloatArray
    private lateinit var mmSphereA: FloatArray
    private lateinit var mmHaloA: FloatArray

    private val framePixels = IntArray(BUFFER_SIZE * BUFFER_SIZE)
    private val globeBitmap = Bitmap.createBitmap(BUFFER_SIZE, BUFFER_SIZE, Bitmap.Config.ARGB_8888)

    private val miniMoonPixels = IntArray(MOON_SPRITE_SIZE * MOON_SPRITE_SIZE)
    private val miniMoonBitmap = Bitmap.createBitmap(MOON_SPRITE_SIZE, MOON_SPRITE_SIZE, Bitmap.Config.ARGB_8888)

    private val miniSunBitmap = Bitmap.createBitmap(SUN_SPRITE_SIZE, SUN_SPRITE_SIZE, Bitmap.Config.ARGB_8888)

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val atmoHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
    }
    private val focusRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f
        color = Color.parseColor("#67E8F9")
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val tetherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val nadirRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val nadirDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val moonGroundShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val destRect = RectF()
    private val spriteRect = RectF()

    private var startElapsedMs = 0L
    private var initialCamLonRad = 0.0
    private var currentCamLonRad = 0.0

    // Latest camera-space positions of Sun and Moon (locked directly to Earth's exact camLon!)
    private var sunCamX = 0f
    private var sunCamY = 0f
    private var sunCamZ = 0f
    private var moonCamX = 0f
    private var moonCamY = 0f
    private var moonCamZ = 0f

    private var focusState = 0
    private var focusStartMs = 0L
    private var focusFromLonRad = 0.0
    private var focusTargetLonRad = 0.0

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun isHighFpsNeeded(): Boolean = (focusState == 1)

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius
        destRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        atmoHaloPaint.shader = RadialGradient(
            cx, cy, radius * 1.15f,
            intArrayOf(
                Color.argb(120, 72, 168, 255),
                Color.argb(50, 56, 148, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.84f, 0.93f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(115, 168, 224, 255),
            Color.argb(55, 120, 175, 255),
            Shader.TileMode.CLAMP
        )

        sheenPaint.shader = RadialGradient(
            0f, 0f, radius * 0.42f,
            intArrayOf(Color.argb(52, 220, 244, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.strokeWidth = (radius * 0.028f).coerceAtLeast(1.5f)
        focusRingPaint.strokeWidth = (radius * 0.036f).coerceAtLeast(1.8f)
        tetherPaint.strokeWidth = (radius * 0.030f).coerceAtLeast(1.3f)
        nadirRingPaint.strokeWidth = (radius * 0.028f).coerceAtLeast(1.2f)
    }

    fun focusLocalTimezone() {
        ensureInitialized()
        focusFromLonRad = currentCamLonRad
        focusTargetLonRad = AstronomyUtils.localTimezoneLongitudeRad()
        focusStartMs = SystemClock.elapsedRealtime()
        focusState = 1
        renderFrame()
    }

    private fun ensureInitialized() {
        if (initialized) return
        initialized = true

        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        // 1. Load Earth day texture
        val rawDay = context.resources.openRawResource(R.raw.earth_day).use {
            BitmapFactory.decodeStream(it, null, opts)
        }!!
        val dayBmp = if (rawDay.config != Bitmap.Config.ARGB_8888) {
            rawDay.copy(Bitmap.Config.ARGB_8888, false).also { rawDay.recycle() }
        } else {
            rawDay
        }

        texW = dayBmp.width
        texH = dayBmp.height
        val total = texW * texH
        val dayPixels = IntArray(total)
        dayBmp.getPixels(dayPixels, 0, texW, 0, 0, texW, texH)
        dayBmp.recycle()

        dayR = IntArray(total)
        dayG = IntArray(total)
        dayB = IntArray(total)
        oceanFlag = FloatArray(total)
        for (i in 0 until total) {
            val c = dayPixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            dayR[i] = r
            dayG[i] = g
            dayB[i] = b
            val maxRG = if (r > g) r else g
            val diff = (b - maxRG - 15) / 50f
            oceanFlag[i] = diff.coerceIn(0f, 1f)
        }

        // 2. Load night city lights texture
        val rawLights = context.resources.openRawResource(R.raw.earth_lights).use {
            BitmapFactory.decodeStream(it, null, opts)
        }!!
        val lightsBmp = if (rawLights.config != Bitmap.Config.ARGB_8888) {
            rawLights.copy(Bitmap.Config.ARGB_8888, false).also { rawLights.recycle() }
        } else {
            rawLights
        }
        val lw = lightsBmp.width
        val lh = lightsBmp.height
        val lPixels = IntArray(lw * lh)
        lightsBmp.getPixels(lPixels, 0, lw, 0, 0, lw, lh)
        lightsBmp.recycle()

        lightsVal = FloatArray(total)
        for (y in 0 until texH) {
            val ly = (y * lh / texH).coerceIn(0, lh - 1)
            for (x in 0 until texW) {
                val lx = (x * lw / texW).coerceIn(0, lw - 1)
                lightsVal[y * texW + x] = (lPixels[ly * lw + lx] and 0xFF) / 255f
            }
        }

        // 3. Precompute Earth sphere LUT
        val camLatRad = Math.toRadians(CAM_LAT_DEG)
        val sinC = sin(camLatRad)
        val cosC = cos(camLatRad)
        val half = BUFFER_SIZE * 0.5f

        val tmpIdx = IntArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNx = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNy = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNz = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpRow = IntArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpDLon = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpFresnel = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpAlpha = IntArray(BUFFER_SIZE * BUFFER_SIZE)

        var count = 0
        for (py in 0 until BUFFER_SIZE) {
            val sy = 1.0 - (py + 0.5) / half
            for (px in 0 until BUFFER_SIZE) {
                val sx = (px + 0.5) / half - 1.0
                val r2 = sx * sx + sy * sy
                if (r2 <= 1.0) {
                    val sz = sqrt(max(0.0, 1.0 - r2))
                    val p0x = -sy * sinC + sz * cosC
                    val p0y = sx
                    val p0z = sy * cosC + sz * sinC

                    val lat = asin(p0z.coerceIn(-1.0, 1.0))
                    val dLon = atan2(p0y, p0x)
                    val row = ((0.5 - lat / Math.PI) * texH).toInt().coerceIn(0, texH - 1)

                    val edge = ((1.0 - sqrt(r2)) * half).coerceIn(0.0, 1.0)
                    val fres = (1.0 - sz).pow(2.8).toFloat()

                    tmpIdx[count] = py * BUFFER_SIZE + px
                    tmpNx[count] = sx.toFloat()
                    tmpNy[count] = sy.toFloat()
                    tmpNz[count] = sz.toFloat()
                    tmpRow[count] = row * texW
                    tmpDLon[count] = dLon.toFloat()
                    tmpFresnel[count] = fres
                    tmpAlpha[count] = (edge * 255.0).toInt().coerceIn(0, 255)
                    count++
                }
            }
        }

        pixelCount = count
        pxIndex = tmpIdx.copyOf(count)
        pxNx = tmpNx.copyOf(count)
        pxNy = tmpNy.copyOf(count)
        pxNz = tmpNz.copyOf(count)
        pxTexRow = tmpRow.copyOf(count)
        pxDeltaLon = tmpDLon.copyOf(count)
        pxFresnel = tmpFresnel.copyOf(count)
        pxEdgeAlpha = tmpAlpha.copyOf(count)

        // 4. Precompute solid 3D Sun sprite (limb-darkened plasma sphere + smooth golden corona)
        buildMiniSunSprite()

        // 5. Precompute mini 3D Moon sphere LUT (using real R.raw.moon_albedo at 1/4 resolution)
        buildMiniMoonLut()

        // 6. Start camera showing an iconic view (both Sun & Moon when within 125 deg, else terminator)
        startElapsedMs = SystemClock.elapsedRealtime()
        val eph = AstronomyUtils.computeEphemeris()
        var diff = eph.moon.subLonRad - eph.sun.subLonRad
        while (diff > Math.PI) diff -= 2.0 * Math.PI
        while (diff < -Math.PI) diff += 2.0 * Math.PI

        initialCamLonRad = if (abs(diff) <= Math.toRadians(125.0)) {
            eph.sun.subLonRad + diff * 0.5
        } else {
            eph.sun.subLonRad - Math.toRadians(50.0)
        }
        currentCamLonRad = initialCamLonRad
    }

    private fun buildMiniSunSprite() {
        val sz = SUN_SPRITE_SIZE
        val pixels = IntArray(sz * sz)
        val rCore = 0.52f
        val half = sz * 0.5f

        for (y in 0 until sz) {
            val gy = 1f - (y + 0.5f) / half
            for (x in 0 until sz) {
                val gx = (x + 0.5f) / half - 1f
                val d = sqrt(gx * gx + gy * gy)
                val sphereA = ((rCore - d) * half).coerceIn(0f, 1f)
                val rn = (d / rCore).coerceIn(0f, 1f)
                val mu = sqrt((1f - rn * rn).coerceAtLeast(0f)).pow(0.62f)

                var cr = 1.00f * (1f - mu) + 1.00f * mu
                var cg = 0.46f * (1f - mu) + 0.98f * mu
                var cb = 0.06f * (1f - mu) + 0.82f * mu

                val hx = gx + 0.12f
                val hy = gy - 0.12f
                val hot = exp(-(hx * hx + hy * hy) / 0.08f) * 0.25f
                cr += hot * 1.00f
                cg += hot * 1.00f
                cb += hot * 0.95f

                val cDist = ((d - rCore * 0.92f).coerceAtLeast(0f) / 0.21f)
                val corona = if (d < 1.02f) exp(-cDist.pow(1.45f)) * 0.88f else 0f
                val corFade = ((d - rCore) / 0.45f).coerceIn(0f, 1f) * 0.45f
                val corR = 1.00f * (1f - corFade)
                val corG = 0.72f * (1f - corFade)
                val corB = 0.16f * (1f - corFade)

                val invSA = 1f - sphereA
                val outR = corR * corona * invSA + cr * sphereA
                val outG = corG * corona * invSA + cg * sphereA
                val outB = corB * corona * invSA + cb * sphereA
                val outA = max(sphereA, corona * 0.78f).coerceIn(0f, 1f)

                val ia = (outA * 255f).toInt().coerceIn(0, 255)
                val ir = (outR * 255f).toInt().coerceIn(0, 255)
                val ig = (outG * 255f).toInt().coerceIn(0, 255)
                val ib = (outB * 255f).toInt().coerceIn(0, 255)
                pixels[y * sz + x] = (ia shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }
        miniSunBitmap.setPixels(pixels, 0, sz, 0, 0, sz, sz)
    }

    private fun buildMiniMoonLut() {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = 4 // 128x64 tiny lunar texture
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.resources.openRawResource(R.raw.moon_albedo).use {
            BitmapFactory.decodeStream(it, null, opts)
        }!!
        val bmp = if (raw.config != Bitmap.Config.ARGB_8888) {
            raw.copy(Bitmap.Config.ARGB_8888, false).also { raw.recycle() }
        } else {
            raw
        }
        val mw = bmp.width
        val mh = bmp.height
        val mp = IntArray(mw * mh)
        bmp.getPixels(mp, 0, mw, 0, 0, mw, mh)
        bmp.recycle()

        val sz = MOON_SPRITE_SIZE
        val half = sz * 0.5f
        val rCore = 0.60f
        val maxN = sz * sz

        val tIdx = IntArray(maxN)
        val tNx = FloatArray(maxN)
        val tNy = FloatArray(maxN)
        val tNz = FloatArray(maxN)
        val tR = FloatArray(maxN)
        val tG = FloatArray(maxN)
        val tB = FloatArray(maxN)
        val tFres = FloatArray(maxN)
        val tSpA = FloatArray(maxN)
        val tHlA = FloatArray(maxN)

        var count = 0
        for (y in 0 until sz) {
            val gy = 1f - (y + 0.5f) / half
            for (x in 0 until sz) {
                val gx = (x + 0.5f) / half - 1f
                val d = sqrt(gx * gx + gy * gy)
                if (d <= 1.0f) {
                    val mx = (gx / rCore)
                    val my = (gy / rCore)
                    val r2 = mx * mx + my * my
                    val mz = sqrt((1f - r2).coerceAtLeast(0f))
                    val sphereA = ((rCore - d) * half).coerceIn(0f, 1f)
                    val hDist = ((d - rCore * 0.90f).coerceAtLeast(0f) / 0.18f)
                    val haloA = exp(-hDist.pow(1.7f)) * 0.44f

                    val lat = asin(my.coerceIn(-1f, 1f).toDouble())
                    val lon = atan2(mx.toDouble(), mz.toDouble())
                    val u = (((lon / (2.0 * Math.PI) + 0.5) % 1.0) * mw).toInt().coerceIn(0, mw - 1)
                    val v = ((0.5 - lat / Math.PI) * mh).toInt().coerceIn(0, mh - 1)
                    val c = mp[v * mw + u]

                    tIdx[count] = y * sz + x
                    tNx[count] = mx
                    tNy[count] = my
                    tNz[count] = mz
                    tR[count] = ((c shr 16) and 0xFF) * (1f / 255f)
                    tG[count] = ((c shr 8) and 0xFF) * (1f / 255f)
                    tB[count] = (c and 0xFF) * (1f / 255f)
                    tFres[count] = (1f - mz).pow(2.5f)
                    tSpA[count] = sphereA
                    tHlA[count] = haloA
                    count++
                }
            }
        }

        miniMoonPixelCount = count
        mmIndex = tIdx.copyOf(count)
        mmNx = tNx.copyOf(count)
        mmNy = tNy.copyOf(count)
        mmNz = tNz.copyOf(count)
        mmAlbR = tR.copyOf(count)
        mmAlbG = tG.copyOf(count)
        mmAlbB = tB.copyOf(count)
        mmFresnel = tFres.copyOf(count)
        mmSphereA = tSpA.copyOf(count)
        mmHaloA = tHlA.copyOf(count)
    }

    private fun updateMiniMoonSprite(sunX: Float, sunY: Float, sunZ: Float) {
        for (i in 0 until miniMoonPixelCount) {
            val sa = mmSphereA[i]
            val ha = mmHaloA[i]
            if (sa <= 0.002f && ha <= 0.002f) {
                miniMoonPixels[mmIndex[i]] = 0
                continue
            }

            val nx = mmNx[i]
            val ny = mmNy[i]
            val nz = mmNz[i]
            val ndotl = nx * sunX + ny * sunY + nz * sunZ
            val lit = if (ndotl > 0f) ndotl.pow(0.72f) else 0f
            val shade = 0.16f + 1.02f * lit
            val dark = 1f - lit
            val fres = mmFresnel[i] * (ndotl + 0.55f).coerceIn(0.22f, 1f) * 0.40f

            val cr = mmAlbR[i] * shade + mmAlbR[i] * dark * 0.05f + fres * 0.85f
            val cg = mmAlbG[i] * shade + mmAlbG[i] * dark * 0.09f + fres * 0.92f
            val cb = mmAlbB[i] * shade + mmAlbB[i] * dark * 0.18f + fres * 1.00f

            val invSA = 1f - sa
            val outR = 0.78f * ha * invSA + cr * sa
            val outG = 0.88f * ha * invSA + cg * sa
            val outB = 1.00f * ha * invSA + cb * sa
            val outA = max(sa, ha * 0.65f).coerceIn(0f, 1f)

            val ia = (outA * 255f).toInt().coerceIn(0, 255)
            val ir = (outR * 255f).toInt().coerceIn(0, 255)
            val ig = (outG * 255f).toInt().coerceIn(0, 255)
            val ib = (outB * 255f).toInt().coerceIn(0, 255)
            miniMoonPixels[mmIndex[i]] = (ia shl 24) or (ir shl 16) or (ig shl 8) or ib
        }
        miniMoonBitmap.setPixels(miniMoonPixels, 0, MOON_SPRITE_SIZE, 0, 0, MOON_SPRITE_SIZE, MOON_SPRITE_SIZE)
    }

    private fun computeCameraLonRad(): Double {
        val now = SystemClock.elapsedRealtime()
        return when (focusState) {
            1 -> {
                val t = ((now - focusStartMs).toDouble() / FOCUS_GLIDE_MS).coerceIn(0.0, 1.0)
                val ease = if (t < 0.5) 4.0 * t * t * t else 1.0 - (-2.0 * t + 2.0).pow(3.0) / 2.0
                var diff = focusTargetLonRad - focusFromLonRad
                while (diff > Math.PI) diff -= 2.0 * Math.PI
                while (diff < -Math.PI) diff += 2.0 * Math.PI
                if (t >= 1.0) {
                    focusState = 2
                    focusStartMs = now
                    focusTargetLonRad
                } else {
                    focusFromLonRad + diff * ease
                }
            }
            2 -> {
                if (now - focusStartMs >= FOCUS_HOLD_MS) {
                    focusState = 0
                    initialCamLonRad = focusTargetLonRad
                    startElapsedMs = now
                }
                focusTargetLonRad
            }
            else -> {
                val elapsedMs = (now - startElapsedMs).toDouble()
                val rotRad = ((elapsedMs % ROTATION_PERIOD_MS) / ROTATION_PERIOD_MS) * 2.0 * Math.PI
                initialCamLonRad - rotRad
            }
        }
    }

    fun renderFrame() {
        ensureInitialized()

        val eph = AstronomyUtils.computeEphemeris()
        val sun = eph.sun
        val moon = eph.moon
        val camLon = computeCameraLonRad()
        currentCamLonRad = camLon

        val camLat = Math.toRadians(CAM_LAT_DEG)
        val cosLat = cos(camLat)
        val sinLat = sin(camLat)
        val cosLon = cos(camLon)
        val sinLon = sin(camLon)

        // Camera orthonormal basis in Earth-fixed frame
        val fx = cosLat * cosLon; val fy = cosLat * sinLon; val fz = sinLat
        val rx = -sinLon;         val ry = cosLon
        val ux = -sinLat * cosLon; val uy = -sinLat * sinLon; val uz = cosLat

        // Project both Sun and Moon into camera space (exact lockstep with Earth rotation!)
        val sunX = (sun.sx * rx + sun.sy * ry).toFloat()
        val sunY = (sun.sx * ux + sun.sy * uy + sun.sz * uz).toFloat()
        val sunZ = (sun.sx * fx + sun.sy * fy + sun.sz * fz).toFloat()
        sunCamX = sunX; sunCamY = sunY; sunCamZ = sunZ

        moonCamX = (moon.sx * rx + moon.sy * ry).toFloat()
        moonCamY = (moon.sx * ux + moon.sy * uy + moon.sz * uz).toFloat()
        moonCamZ = (moon.sx * fx + moon.sy * fy + moon.sz * fz).toFloat()

        // Render live 3D Moon lighting aligned directly with the real Sun vector
        updateMiniMoonSprite(sunX, sunY, sunZ)

        var hx = sunX
        var hy = sunY
        var hz = sunZ + 1f
        val hLen = sqrt(hx * hx + hy * hy + hz * hz) + 1e-6f
        hx /= hLen; hy /= hLen; hz /= hLen

        val tw = texW
        val twF = texW.toFloat()
        val invTwoPi = (1.0 / (2.0 * Math.PI)).toFloat()
        val camLonF = camLon.toFloat()

        for (i in 0 until pixelCount) {
            val nx = pxNx[i]
            val ny = pxNy[i]
            val nz = pxNz[i]

            var uNorm = (pxDeltaLon[i] + camLonF) * invTwoPi + 0.5f
            uNorm -= floor(uNorm)
            val uPos = uNorm * twF
            val u0 = uPos.toInt().let { if (it >= tw) 0 else it }
            val u1 = if (u0 + 1 >= tw) 0 else u0 + 1
            val fu = uPos - u0
            val invFu = 1f - fu

            val rowOffset = pxTexRow[i]
            val idx0 = rowOffset + u0
            val idx1 = rowOffset + u1

            val dr = (dayR[idx0] * invFu + dayR[idx1] * fu) * (1f / 255f)
            val dg = (dayG[idx0] * invFu + dayG[idx1] * fu) * (1f / 255f)
            val db = (dayB[idx0] * invFu + dayB[idx1] * fu) * (1f / 255f)
            val lit = lightsVal[idx0] * invFu + lightsVal[idx1] * fu
            val ocean = oceanFlag[idx0] * invFu + oceanFlag[idx1] * fu

            val ndotl = nx * sunX + ny * sunY + nz * sunZ

            val dt = ((ndotl + 0.10f) * (1f / 0.28f)).coerceIn(0f, 1f)
            val dayFac = dt * dt * (3f - 2f * dt)
            val diff = if (ndotl > 0f) 0.10f + 0.96f * ndotl.pow(0.72f) else 0.10f

            val twDelta = (ndotl - 0.01f) * (1f / 0.08f)
            val twilight = if (twDelta > -3f && twDelta < 3f) exp(-twDelta * twDelta) * 0.25f else 0f

            val nt = ((-ndotl + 0.05f) * (1f / 0.22f)).coerceIn(0f, 1f)
            val nightFac = nt * nt * (3f - 2f * nt)

            var spec = 0f
            if (ocean > 0.05f && ndotl > 0f) {
                val ndoth = (nx * hx + ny * hy + nz * hz).coerceAtLeast(0f)
                if (ndoth > 0.65f) {
                    val s2 = ndoth * ndoth
                    val s4 = s2 * s2
                    val s8 = s4 * s4
                    val s16 = s8 * s8
                    spec = s16 * s8 * ocean * (ndotl * 2.5f).coerceAtMost(1f) * 0.52f
                }
            }

            val atmo = pxFresnel[i] * (ndotl + 0.36f).coerceIn(0.08f, 1f) * 0.85f

            val nightR = dr * 0.09f
            val nightG = dg * 0.12f
            val nightB = db * 0.22f

            val invDay = 1f - dayFac
            var outR = nightR * invDay + (dr * diff) * dayFac
            var outG = nightG * invDay + (dg * diff) * dayFac
            var outB = nightB * invDay + (db * diff) * dayFac

            if (twilight > 0.002f) {
                outR += twilight * 0.95f * (0.35f + 0.65f * dr)
                outG += twilight * 0.44f * (0.35f + 0.65f * dg)
                outB += twilight * 0.20f * (0.35f + 0.65f * db)
            }

            if (spec > 0.002f) {
                outR += spec * 1.00f
                outG += spec * 0.96f
                outB += spec * 0.88f
            }

            val cityGlow = lit * nightFac * 1.18f
            if (cityGlow > 0.002f) {
                outR += cityGlow * 1.00f
                outG += cityGlow * 0.80f
                outB += cityGlow * 0.42f
            }

            outR += atmo * 0.26f
            outG += atmo * 0.64f
            outB += atmo * 1.00f

            val ir = (outR * 255f).toInt().coerceIn(0, 255)
            val ig = (outG * 255f).toInt().coerceIn(0, 255)
            val ib = (outB * 255f).toInt().coerceIn(0, 255)
            framePixels[pxIndex[i]] = (pxEdgeAlpha[i] shl 24) or (ir shl 16) or (ig shl 8) or ib
        }

        globeBitmap.setPixels(framePixels, 0, BUFFER_SIZE, 0, 0, BUFFER_SIZE, BUFFER_SIZE)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        if (!initialized) {
            renderFrame()
        }

        // Depth-sort far-side bodies behind Earth (Earth naturally occludes them!)
        val sunBehind = sunCamZ < 0f
        val moonBehind = moonCamZ < 0f
        if (sunBehind && moonBehind) {
            if (sunCamZ <= moonCamZ) {
                drawSunBody(canvas)
                drawMoonBody(canvas)
            } else {
                drawMoonBody(canvas)
                drawSunBody(canvas)
            }
        } else if (sunBehind) {
            drawSunBody(canvas)
        } else if (moonBehind) {
            drawMoonBody(canvas)
        }

        // 1. Subtle outer atmospheric halo
        canvas.drawCircle(cx, cy, radius * 1.13f, atmoHaloPaint)

        // 2. Real-time 3D Earth sphere
        canvas.drawBitmap(globeBitmap, null, destRect, bitmapPaint)

        // 3. Subtle gyroscope-reactive glass sheen
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.translate(
            cx - radius * 0.24f + tiltX * radius * 0.16f,
            cy - radius * 0.26f + tiltY * radius * 0.16f
        )
        canvas.drawCircle(0f, 0f, radius * 0.42f, sheenPaint)
        canvas.restore()

        // 4. Delicate orbital glass rim
        canvas.drawCircle(cx, cy, radius - 0.8f, rimPaint)

        // 5. Cyan focus pulse when gliding to home timezone
        if (focusState == 1) {
            val t = ((SystemClock.elapsedRealtime() - focusStartMs).toFloat() / FOCUS_GLIDE_MS).coerceIn(0f, 1f)
            focusRingPaint.alpha = ((1f - t) * 190f).toInt().coerceIn(0, 190)
            canvas.drawCircle(cx, cy, radius + 2.5f, focusRingPaint)
        }

        // 6. Front-hemisphere ground nadir markers & altitude tethers (on top of Earth surface)
        if (!moonBehind) drawMoonNadir(canvas, clipPath)
        if (!sunBehind) drawSunNadir(canvas)

        // 7. Depth-sort near-side solid 3D Sun & Moon in front of Earth
        if (!sunBehind && !moonBehind) {
            if (sunCamZ <= moonCamZ) {
                drawSunBody(canvas)
                drawMoonBody(canvas)
            } else {
                drawMoonBody(canvas)
                drawSunBody(canvas)
            }
        } else if (!sunBehind) {
            drawSunBody(canvas)
        } else if (!moonBehind) {
            drawMoonBody(canvas)
        }
    }

    private fun drawSunNadir(canvas: Canvas) {
        if (sunCamZ <= 0.04f) return
        val nx = cx + sunCamX * radius
        val ny = cy - sunCamY * radius
        val bx = cx + sunCamX * (radius * SUN_ORBIT_MULT)
        val by = cy - sunCamY * (radius * SUN_ORBIT_MULT)
        val a = (min(1f, sunCamZ * 1.4f) * 155f).toInt().coerceIn(0, 155)

        tetherPaint.color = Color.argb(a / 2, 255, 224, 128)
        canvas.drawLine(nx, ny, bx, by, tetherPaint)

        nadirRingPaint.color = Color.argb(a, 255, 235, 150)
        canvas.drawCircle(nx, ny, radius * 0.048f, nadirRingPaint)

        nadirDotPaint.color = Color.argb(a, 255, 248, 200)
        canvas.drawCircle(nx, ny, radius * 0.018f, nadirDotPaint)
    }

    private fun drawMoonNadir(canvas: Canvas, clipPath: Path) {
        if (moonCamZ <= 0.04f) return
        val nx = cx + moonCamX * radius
        val ny = cy - moonCamY * radius
        val bx = cx + moonCamX * (radius * MOON_ORBIT_MULT)
        val by = cy - moonCamY * (radius * MOON_ORBIT_MULT)
        val a = (min(1f, moonCamZ * 1.4f) * 145f).toInt().coerceIn(0, 145)

        // Subtle soft shadow pool on Earth's surface beneath the floating 3D Moon
        canvas.save()
        canvas.clipPath(clipPath)
        moonGroundShadowPaint.color = Color.argb((a * 0.35f).toInt(), 0, 4, 12)
        canvas.drawCircle(nx, ny, radius * 0.095f, moonGroundShadowPaint)
        canvas.restore()

        tetherPaint.color = Color.argb(a / 2, 200, 226, 255)
        canvas.drawLine(nx, ny, bx, by, tetherPaint)

        nadirRingPaint.color = Color.argb(a, 218, 236, 255)
        canvas.drawCircle(nx, ny, radius * 0.044f, nadirRingPaint)

        nadirDotPaint.color = Color.argb(a, 240, 248, 255)
        canvas.drawCircle(nx, ny, radius * 0.016f, nadirDotPaint)
    }

    private fun drawSunBody(canvas: Canvas) {
        val depth01 = (sunCamZ + 1f) * 0.5f
        val sc = 0.76f + 0.42f * depth01
        val bx = cx + sunCamX * (radius * SUN_ORBIT_MULT)
        val by = cy - sunCamY * (radius * SUN_ORBIT_MULT)
        val halfSpr = radius * 0.21f * sc
        spriteRect.set(bx - halfSpr, by - halfSpr, bx + halfSpr, by + halfSpr)
        bodyPaint.alpha = if (sunCamZ >= 0f) 255 else 218
        canvas.drawBitmap(miniSunBitmap, null, spriteRect, bodyPaint)
    }

    private fun drawMoonBody(canvas: Canvas) {
        val depth01 = (moonCamZ + 1f) * 0.5f
        val sc = 0.76f + 0.42f * depth01
        val bx = cx + moonCamX * (radius * MOON_ORBIT_MULT)
        val by = cy - moonCamY * (radius * MOON_ORBIT_MULT)
        val halfSpr = radius * 0.17f * sc
        spriteRect.set(bx - halfSpr, by - halfSpr, bx + halfSpr, by + halfSpr)
        bodyPaint.alpha = if (moonCamZ >= 0f) 255 else 210
        canvas.drawBitmap(miniMoonBitmap, null, spriteRect, bodyPaint)
    }

    fun cleanup() {
        if (!globeBitmap.isRecycled) globeBitmap.recycle()
        if (!miniMoonBitmap.isRecycled) miniMoonBitmap.recycle()
        if (!miniSunBitmap.isRecycled) miniSunBitmap.recycle()
    }
}
