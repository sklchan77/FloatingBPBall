package com.example.floatingbpball

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * Live 3D Moon Renderer (Pure Kotlin, Zero External Libraries).
 *
 * - Cratered lunar maria & highland albedo texture mapped onto a real-time 3D sphere.
 * - Illuminated accurately to the live astronomical lunar phase with subtle earthshine
 *   on the unlit hemisphere and soft silver-blue rim glow.
 * - Single Tap runs a graceful 3.2-second full synodic phase showcase before returning to live phase.
 */
class Moon3DRenderer(private val context: Context) {

    companion object {
        private const val BUFFER_SIZE = 192
        private const val SHOWCASE_DURATION_MS = 3200L
    }

    private var initialized = false
    private var texW = 512
    private var texH = 256

    private lateinit var albR: IntArray
    private lateinit var albG: IntArray
    private lateinit var albB: IntArray

    private var pixelCount = 0
    private lateinit var pxIndex: IntArray
    private lateinit var pxNx: FloatArray
    private lateinit var pxNy: FloatArray
    private lateinit var pxNz: FloatArray
    private lateinit var pxTexIdx: IntArray
    private lateinit var pxFresnel: FloatArray
    private lateinit var pxEdgeAlpha: IntArray

    private val framePixels = IntArray(BUFFER_SIZE * BUFFER_SIZE)
    private val moonBitmap = Bitmap.createBitmap(BUFFER_SIZE, BUFFER_SIZE, Bitmap.Config.ARGB_8888)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val destRect = RectF()

    private var showcasing = false
    private var showcaseStartMs = 0L

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    fun isShowcasing(): Boolean = showcasing

    fun triggerPhaseShowcase() {
        showcasing = true
        showcaseStartMs = SystemClock.elapsedRealtime()
        renderFrame()
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius
        destRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        haloPaint.shader = RadialGradient(
            cx, cy, radius * 1.15f,
            intArrayOf(
                Color.argb(95, 200, 218, 255),
                Color.argb(32, 165, 195, 240),
                Color.TRANSPARENT
            ),
            floatArrayOf(0.84f, 0.93f, 1.0f),
            Shader.TileMode.CLAMP
        )

        rimPaint.strokeWidth = (radius * 0.024f).coerceAtLeast(1.4f)
        rimPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            Color.argb(120, 226, 238, 255),
            Color.argb(55, 148, 163, 184),
            Shader.TileMode.CLAMP
        )

        sheenPaint.shader = RadialGradient(
            0f, 0f, radius * 0.42f,
            intArrayOf(Color.argb(40, 235, 245, 255), Color.TRANSPARENT),
            floatArrayOf(0.0f, 1.0f),
            Shader.TileMode.CLAMP
        )
    }

    private fun ensureInitialized() {
        if (initialized) return
        initialized = true

        val opts = BitmapFactory.Options().apply {
            inScaled = false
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

        texW = bmp.width
        texH = bmp.height
        val total = texW * texH
        val px = IntArray(total)
        bmp.getPixels(px, 0, texW, 0, 0, texW, texH)
        bmp.recycle()

        albR = IntArray(total)
        albG = IntArray(total)
        albB = IntArray(total)
        for (i in 0 until total) {
            val c = px[i]
            albR[i] = (c shr 16) and 0xFF
            albG[i] = (c shr 8) and 0xFF
            albB[i] = c and 0xFF
        }

        val half = BUFFER_SIZE * 0.5f
        val tmpIdx = IntArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNx = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNy = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpNz = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpTex = IntArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpFres = FloatArray(BUFFER_SIZE * BUFFER_SIZE)
        val tmpAlpha = IntArray(BUFFER_SIZE * BUFFER_SIZE)

        var count = 0
        for (py in 0 until BUFFER_SIZE) {
            val sy = 1.0 - (py + 0.5) / half
            for (pxi in 0 until BUFFER_SIZE) {
                val sx = (pxi + 0.5) / half - 1.0
                val r2 = sx * sx + sy * sy
                if (r2 <= 1.0) {
                    val sz = sqrt(max(0.0, 1.0 - r2))
                    val lat = asin(sy.coerceIn(-1.0, 1.0))
                    val lon = atan2(sx, sz)
                    val u = (((lon / (2.0 * Math.PI) + 0.5) % 1.0) * texW).toInt().coerceIn(0, texW - 1)
                    val v = ((0.5 - lat / Math.PI) * texH).toInt().coerceIn(0, texH - 1)

                    val edge = ((1.0 - sqrt(r2)) * half).coerceIn(0.0, 1.0)
                    val fres = (1.0 - sz).pow(3.0).toFloat()

                    tmpIdx[count] = py * BUFFER_SIZE + pxi
                    tmpNx[count] = sx.toFloat()
                    tmpNy[count] = sy.toFloat()
                    tmpNz[count] = sz.toFloat()
                    tmpTex[count] = v * texW + u
                    tmpFres[count] = fres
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
        pxTexIdx = tmpTex.copyOf(count)
        pxFresnel = tmpFres.copyOf(count)
        pxEdgeAlpha = tmpAlpha.copyOf(count)
    }

    fun renderFrame() {
        ensureInitialized()

        var phase = AstronomyUtils.lunarPhase()
        if (showcasing) {
            val t = ((SystemClock.elapsedRealtime() - showcaseStartMs).toDouble() / SHOWCASE_DURATION_MS).coerceIn(0.0, 1.0)
            if (t >= 1.0) {
                showcasing = false
            } else {
                val ease = if (t < 0.5) 2.0 * t * t else 1.0 - (-2.0 * t + 2.0).pow(2.0) / 2.0
                phase = (phase + ease) % 1.0
            }
        }

        val phi = phase * 2.0 * Math.PI
        var sx = sin(phi).toFloat()
        var sy = 0.14f
        var sz = (-cos(phi)).toFloat()
        val sLen = sqrt(sx * sx + sy * sy + sz * sz) + 1e-6f
        sx /= sLen; sy /= sLen; sz /= sLen

        for (i in 0 until pixelCount) {
            val nx = pxNx[i]
            val ny = pxNy[i]
            val nz = pxNz[i]
            val tIdx = pxTexIdx[i]

            val r = albR[tIdx] * (1f / 255f)
            val g = albG[tIdx] * (1f / 255f)
            val b = albB[tIdx] * (1f / 255f)

            val ndotl = nx * sx + ny * sy + nz * sz
            val lit = if (ndotl > 0f) ndotl.pow(0.76f) else 0f
            val earthshine = 0.095f
            val shade = earthshine + (1.08f - earthshine) * lit
            val darkFrac = 1f - lit

            val fres = pxFresnel[i] * (ndotl + 0.28f).coerceIn(0.05f, 1f) * 0.30f

            val outR = r * shade + r * darkFrac * 0.015f + fres * 0.86f
            val outG = g * shade + g * darkFrac * 0.035f + fres * 0.92f
            val outB = b * shade + b * darkFrac * 0.085f + fres * 1.00f

            val ir = (outR * 255f).toInt().coerceIn(0, 255)
            val ig = (outG * 255f).toInt().coerceIn(0, 255)
            val ib = (outB * 255f).toInt().coerceIn(0, 255)
            framePixels[pxIndex[i]] = (pxEdgeAlpha[i] shl 24) or (ir shl 16) or (ig shl 8) or ib
        }

        moonBitmap.setPixels(framePixels, 0, BUFFER_SIZE, 0, 0, BUFFER_SIZE, BUFFER_SIZE)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        if (!initialized) {
            renderFrame()
        }
        canvas.drawCircle(cx, cy, radius * 1.13f, haloPaint)
        canvas.drawBitmap(moonBitmap, null, destRect, bitmapPaint)

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.translate(
            cx - radius * 0.24f + tiltX * radius * 0.16f,
            cy - radius * 0.26f + tiltY * radius * 0.16f
        )
        canvas.drawCircle(0f, 0f, radius * 0.42f, sheenPaint)
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - 0.8f, rimPaint)
    }

    fun cleanup() {
        if (!moonBitmap.isRecycled) {
            moonBitmap.recycle()
        }
    }
}
