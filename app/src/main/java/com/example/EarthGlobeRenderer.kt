package com.example.floatingbpball

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.*

/**
 * Real-Time 3D Earth Globe Renderer (Pure Kotlin, Zero External Libraries).
 *
 * - Real-world continents, ocean bathymetry, biomes, and night city lights (Natural Earth).
 * - Live astronomical solar declination & subsolar longitude from current UTC time.
 * - Real-time curved day/night terminator with sunset/sunrise twilight glow,
 *   ocean sun specular glint, glowing golden city lights on the night hemisphere,
 *   and blue Rayleigh atmospheric limb scattering.
 * - Smooth West-to-East axial rotation at exact 360 degrees per 30 minutes.
 */
class EarthGlobeRenderer(private val context: Context) {

    companion object {
        private const val BUFFER_SIZE = 160
        private const val ROTATION_PERIOD_MS = 30.0 * 60.0 * 1000.0 // Exact 360° per 30 mins
        private const val CAM_LAT_DEG = 15.0
    }

    private var initialized = false
    private var texW = 512
    private var texH = 256

    // Flattened RGB + Lights + Ocean lookup arrays for zero-allocation hot loop
    private lateinit var dayR: IntArray
    private lateinit var dayG: IntArray
    private lateinit var dayB: IntArray
    private lateinit var oceanFlag: FloatArray
    private lateinit var lightsVal: FloatArray

    // Precomputed sphere pixel LUT (only pixels inside the unit circle)
    private var pixelCount = 0
    private lateinit var pxIndex: IntArray
    private lateinit var pxNx: FloatArray
    private lateinit var pxNy: FloatArray
    private lateinit var pxNz: FloatArray
    private lateinit var pxTexRow: IntArray
    private lateinit var pxDeltaLon: FloatArray
    private lateinit var pxFresnel: FloatArray
    private lateinit var pxEdgeAlpha: IntArray

    private val framePixels = IntArray(BUFFER_SIZE * BUFFER_SIZE)
    private val globeBitmap = Bitmap.createBitmap(BUFFER_SIZE, BUFFER_SIZE, Bitmap.Config.ARGB_8888)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val atmoHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
    }
    private val destRect = RectF()
    private val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))

    private var startElapsedMs = 0L
    private var initialCamLonRad = 0.0

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius
        destRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Subtle space-blue atmospheric outer glow behind the floating planet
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
    }

    private fun ensureInitialized() {
        if (initialized) return
        initialized = true

        // 1. Load day texture (guaranteed ARGB_8888)
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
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

        // 3. Precompute unit-sphere LUT for BUFFER_SIZE x BUFFER_SIZE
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
            val sy = 1.0 - (py + 0.5) / half // +Y is North/Up
            for (px in 0 until BUFFER_SIZE) {
                val sx = (px + 0.5) / half - 1.0 // +X is East/Right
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

        // Start facing an eye-catching half-day / half-night terminator view on first launch
        startElapsedMs = SystemClock.elapsedRealtime()
        val sun = computeSunCoords()
        initialCamLonRad = sun.subsolarLonRad - Math.toRadians(52.0)
    }

    private data class SunCoords(
        val sx: Double,
        val sy: Double,
        val sz: Double,
        val subsolarLonRad: Double
    )

    private fun computeSunCoords(): SunCoords {
        utcCalendar.timeInMillis = System.currentTimeMillis()
        val doy = utcCalendar.get(Calendar.DAY_OF_YEAR)
        val hour = utcCalendar.get(Calendar.HOUR_OF_DAY)
        val minute = utcCalendar.get(Calendar.MINUTE)
        val second = utcCalendar.get(Calendar.SECOND)
        val millis = utcCalendar.get(Calendar.MILLISECOND)

        val utcHours = hour + minute / 60.0 + second / 3600.0 + millis / 3600000.0
        val dayFrac = (doy - 1.0) + utcHours / 24.0

        // Seasonal solar declination (-23.44° Dec solstice .. +23.44° Jun solstice)
        val gamma = 2.0 * Math.PI * (dayFrac + 10.0) / 365.2422
        val declRad = Math.toRadians(-23.44 * cos(gamma))

        // Real-time subsolar longitude (Sun directly overhead at local solar noon)
        val subsolarLonDeg = (12.0 - utcHours) * 15.0
        val subsolarLonRad = Math.toRadians(subsolarLonDeg)

        val cosD = cos(declRad)
        return SunCoords(
            sx = cosD * cos(subsolarLonRad),
            sy = cosD * sin(subsolarLonRad),
            sz = sin(declRad),
            subsolarLonRad = subsolarLonRad
        )
    }

    fun renderFrame() {
        ensureInitialized()

        // 1. Live astronomical Sun position in Earth-fixed coordinates
        val sun = computeSunCoords()

        // 2. Smooth 360° per 30-minute West-to-East globe rotation
        val elapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).toDouble()
        val rotRad = ((elapsedMs % ROTATION_PERIOD_MS) / ROTATION_PERIOD_MS) * 2.0 * Math.PI
        val camLon = initialCamLonRad - rotRad

        val camLat = Math.toRadians(CAM_LAT_DEG)
        val cosLat = cos(camLat)
        val sinLat = sin(camLat)
        val cosLon = cos(camLon)
        val sinLon = sin(camLon)

        // Camera orthonormal basis in Earth-fixed frame
        val fx = cosLat * cosLon; val fy = cosLat * sinLon; val fz = sinLat
        val rx = -sinLon;         val ry = cosLon
        val ux = -sinLat * cosLon; val uy = -sinLat * sinLon; val uz = cosLat

        // Project Sun vector into camera space ONCE per frame
        val sunX = (sun.sx * rx + sun.sy * ry).toFloat()
        val sunY = (sun.sx * ux + sun.sy * uy + sun.sz * uz).toFloat()
        val sunZ = (sun.sx * fx + sun.sy * fy + sun.sz * fz).toFloat()

        // Blinn-Phong half vector for ocean Sun specular glint (view vector = 0,0,1)
        var hx = sunX
        var hy = sunY
        var hz = sunZ + 1f
        val hLen = sqrt(hx * hx + hy * hy + hz * hz) + 1e-6f
        hx /= hLen; hy /= hLen; hz /= hLen

        val tw = texW
        val twF = texW.toFloat()
        val invTwoPi = (1.0 / (2.0 * Math.PI)).toFloat()
        val camLonF = camLon.toFloat()

        // 3. Shade every visible sphere pixel
        for (i in 0 until pixelCount) {
            val nx = pxNx[i]
            val ny = pxNy[i]
            val nz = pxNz[i]

            // Sub-pixel longitude sampling for ultra-smooth rotation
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

            // Real-time solar illumination angle
            val ndotl = nx * sunX + ny * sunY + nz * sunZ

            // Smooth day/night blend across terminator
            val dt = ((ndotl + 0.10f) * (1f / 0.28f)).coerceIn(0f, 1f)
            val dayFac = dt * dt * (3f - 2f * dt)

            val diff = if (ndotl > 0f) 0.10f + 0.96f * ndotl.pow(0.72f) else 0.10f

            // Refined warm sunset/sunrise twilight band right along the terminator
            val twDelta = (ndotl - 0.01f) * (1f / 0.08f)
            val twilight = if (twDelta > -3f && twDelta < 3f) exp(-twDelta * twDelta) * 0.25f else 0f

            // Night hemisphere city lights fade-in
            val nt = ((-ndotl + 0.05f) * (1f / 0.22f)).coerceIn(0f, 1f)
            val nightFac = nt * nt * (3f - 2f * nt)

            // Ocean Sun glint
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

            // Atmospheric Rayleigh Fresnel blue limb glow
            val atmo = pxFresnel[i] * (ndotl + 0.36f).coerceIn(0.08f, 1f) * 0.85f

            // Composite final linear color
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

    fun draw(canvas: Canvas) {
        if (!initialized) {
            renderFrame()
        }
        // 1. Subtle outer atmospheric halo
        canvas.drawCircle(cx, cy, radius * 1.13f, atmoHaloPaint)
        // 2. Real-time 3D Earth sphere
        canvas.drawBitmap(globeBitmap, null, destRect, bitmapPaint)
        // 3. Delicate orbital glass rim
        canvas.drawCircle(cx, cy, radius - 0.8f, rimPaint)
    }

    fun cleanup() {
        if (!globeBitmap.isRecycled) {
            globeBitmap.recycle()
        }
    }
}
