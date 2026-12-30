package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * Adjustable 1-to-4 Solid Rounded-Corner 3D Cryptographic Dice (+ D20) — Pure 3D Math.
 *
 * - Powered by EliteRandomEngine (4-engine hybrid CSPRNG, rejection-sampled zero modulo bias).
 * - Solid rounded-corner beveled 3D cubes with dark metallic inner body silhouette,
 *   quadratic-filleted rounded faces, directional specular shading, champagne-gold chamfered
 *   edges, recessed 3D concave enamel pips with specular catchlights, and grounded tray shadows!
 * - Tap bottom 3D pill to cycle: 1D -> 2D -> 3D -> 4D -> D20.
 * - Tap dice or SHAKE your phone to tumble all active dice simultaneously!
 */
class Dice3DRenderer(
    private val randomEngine: EliteRandomEngine,
    private val onTick: () -> Unit,
    private val onLand: () -> Unit
) {

    // Mode index: 0 = 1D, 1 = 2D, 2 = 3D, 3 = 4D, 4 = D20
    private var presetIndex = 0
    private val presetLabels = arrayOf("1D", "2D", "3D", "4D", "D20")

    private val dieValues = intArrayOf(6, 5, 4, 3)
    private var isRolling = false
    private var rollStartMs = 0L
    private val rollDurationMs = 1220L
    private var lastTickStep = -1

    // Independent 3D tumble axis & turns for up to 4 dice
    private val spinAx = floatArrayOf(0.577f, -0.42f, 0.35f, -0.64f)
    private val spinAy = floatArrayOf(0.577f, 0.68f, -0.71f, 0.48f)
    private val spinAz = floatArrayOf(0.577f, 0.60f, 0.61f, -0.60f)
    private val spinTurns = floatArrayOf(3.0f, 3.25f, 3.5f, 3.75f)

    // Independent target & current 3x3 rotation matrices for up to 4 dice
    private val targetMats = Array(4) { floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f) }
    private val curMats = Array(4) { floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f) }
    private val idleRotY = FloatArray(9)

    // Cube geometry (radius = 1)
    private val cubeVerts = arrayOf(
        floatArrayOf(-1f, -1f,  1f), floatArrayOf( 1f, -1f,  1f),
        floatArrayOf( 1f,  1f,  1f), floatArrayOf(-1f,  1f,  1f),
        floatArrayOf(-1f, -1f, -1f), floatArrayOf( 1f, -1f, -1f),
        floatArrayOf( 1f,  1f, -1f), floatArrayOf(-1f,  1f, -1f)
    )
    private val cubeFaces = arrayOf(
        intArrayOf(0, 1, 2, 3), // 1 (+Z)
        intArrayOf(4, 5, 1, 0), // 2 (-Y)
        intArrayOf(1, 5, 6, 2), // 3 (+X)
        intArrayOf(4, 0, 3, 7), // 4 (-X)
        intArrayOf(3, 2, 6, 7), // 5 (+Y)
        intArrayOf(5, 4, 7, 6)  // 6 (-Z)
    )
    private val cubeFaceNormals = arrayOf(
        floatArrayOf( 0f,  0f,  1f),
        floatArrayOf( 0f, -1f,  0f),
        floatArrayOf( 1f,  0f,  0f),
        floatArrayOf(-1f,  0f,  0f),
        floatArrayOf( 0f,  1f,  0f),
        floatArrayOf( 0f,  0f, -1f)
    )
    private val cubeFaceUps = arrayOf(
        floatArrayOf(0f, 1f, 0f),
        floatArrayOf(0f, 0f, 1f),
        floatArrayOf(0f, 1f, 0f),
        floatArrayOf(0f, 1f, 0f),
        floatArrayOf(0f, 0f, -1f),
        floatArrayOf(0f, 1f, 0f)
    )

    // True regular icosahedron geometry for D20
    private val icoVerts: Array<FloatArray>
    private val icoFaces = arrayOf(
        intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
        intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
        intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
        intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1)
    )
    private val icoFaceNormals: Array<FloatArray>
    private val icoFaceUps: Array<FloatArray>

    // Reusable work buffers (zero runtime allocations)
    private val rotVerts = Array(12) { FloatArray(3) }
    private val projX = FloatArray(4)
    private val projY = FloatArray(4)
    private val faceDepths = FloatArray(20)
    private val faceOrder = IntArray(20)
    private val tmpMat = FloatArray(9)
    private val spinMat = FloatArray(9)

    private val trayBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trayRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(46, 232, 206, 146)
    }
    private val dieShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val coreBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val faceFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val faceSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val faceEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val pipBevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pipEnamelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pipCatchlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val d20TextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFBEB")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val sumTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FEF3C7")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFF4D2")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }

    private val polyPath = Path()
    private val sumPillRect = RectF()
    private val badgeRect = RectF()
    private val badgeHitRect = RectF()

    private var cx = 0f
    private var cy = 0f
    private var radius = 0f

    init {
        val phi = ((1.0 + sqrt(5.0)) * 0.5).toFloat()
        val raw = arrayOf(
            floatArrayOf(-1f,  phi,  0f), floatArrayOf( 1f,  phi,  0f),
            floatArrayOf(-1f, -phi,  0f), floatArrayOf( 1f, -phi,  0f),
            floatArrayOf( 0f, -1f,  phi), floatArrayOf( 0f,  1f,  phi),
            floatArrayOf( 0f, -1f, -phi), floatArrayOf( 0f,  1f, -phi),
            floatArrayOf( phi,  0f, -1f), floatArrayOf( phi,  0f,  1f),
            floatArrayOf(-phi,  0f, -1f), floatArrayOf(-phi,  0f,  1f)
        )
        icoVerts = Array(12) { i ->
            val v = raw[i]
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
            floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
        icoFaceNormals = Array(20) { i ->
            val f = icoFaces[i]
            val a = icoVerts[f[0]]; val b = icoVerts[f[1]]; val c = icoVerts[f[2]]
            normalize3(floatArrayOf(a[0] + b[0] + c[0], a[1] + b[1] + c[1], a[2] + b[2] + c[2]))
        }
        icoFaceUps = Array(20) { i ->
            val f = icoFaces[i]
            val n = icoFaceNormals[i]
            val a = icoVerts[f[0]]; val b = icoVerts[f[1]]; val c = icoVerts[f[2]]
            val mx = (a[0] + b[0] + c[0]) / 3f
            val my = (a[1] + b[1] + c[1]) / 3f
            val mz = (a[2] + b[2] + c[2]) / 3f
            val dx = a[0] - mx; val dy = a[1] - my; val dz = a[2] - mz
            val d = dx * n[0] + dy * n[1] + dz * n[2]
            normalize3(floatArrayOf(dx - d * n[0], dy - d * n[1], dz - d * n[2]))
        }
        for (i in 0 until 4) {
            setOrientationForDie(i, dieValues[i], false)
        }
    }

    fun isRollingNow(): Boolean = isRolling

    private fun activeDieCount(): Int = when (presetIndex) {
        0 -> 1
        1 -> 2
        2 -> 3
        3 -> 4
        else -> 1
    }

    private fun isD20Mode(): Boolean = (presetIndex == 4)

    fun handleTap(rawX: Float, rawY: Float, localX: Float, localY: Float) {
        if (badgeHitRect.contains(localX, localY)) {
            presetIndex = (presetIndex + 1) % presetLabels.size
            if (isD20Mode()) {
                dieValues[0] = 20
            } else {
                for (i in 0 until activeDieCount()) {
                    if (dieValues[i] > 6) dieValues[i] = 6
                }
            }
            isRolling = false
            roll(rawX, rawY)
        } else {
            roll(rawX, rawY)
        }
    }

    fun roll(touchX: Float = 0f, touchY: Float = 0f) {
        if (isRolling) return
        val isD20 = isD20Mode()
        val sides = if (isD20) 20 else 6
        val count = activeDieCount()

        for (i in 0 until count) {
            dieValues[i] = nextFairInt(sides, touchX + i * 17.3f, touchY - i * 11.7f) + 1

            val a = nextFairInt(360, touchX + 13f + i * 7f, touchY) * (Math.PI / 180.0)
            val b = nextFairInt(360, touchX, touchY + 29f + i * 13f) * (Math.PI / 180.0)
            val ax = (cos(a) * sin(b)).toFloat()
            val ay = (sin(a) * sin(b)).toFloat()
            val az = cos(b).toFloat()
            val l = sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-4f)
            spinAx[i] = ax / l; spinAy[i] = ay / l; spinAz[i] = az / l
            spinTurns[i] = 2.6f + nextFairInt(10, touchX + i * 5f, touchY) * 0.14f

            setOrientationForDie(i, dieValues[i], isD20)
        }

        isRolling = true
        lastTickStep = -1
        rollStartMs = SystemClock.elapsedRealtime()
        onTick()
    }

    private fun nextFairInt(bound: Int, tx: Float, ty: Float): Int {
        val neededBits = Integer.SIZE - Integer.numberOfLeadingZeros(bound - 1)
        while (true) {
            var v = 0
            for (k in 0 until neededBits) {
                if (randomEngine.nextBankerOrPlayer(tx + k * 3.1f, ty - k * 1.7f)) {
                    v = v or (1 shl k)
                }
            }
            if (v < bound) return v
        }
    }

    private fun setOrientationForDie(dieIdx: Int, value: Int, isD20: Boolean) {
        val idx = (value - 1).coerceIn(0, if (isD20) 19 else 5)
        val n = if (isD20) icoFaceNormals[idx] else cubeFaceNormals[idx]
        val uHint = if (isD20) icoFaceUps[idx] else cubeFaceUps[idx]
        buildAlignMatrix(n, uHint, targetMats[dieIdx])
        // Apply a subtle 11-degree resting isometric tilt on cubes so 3D solidity & side bevels are ALWAYS visible!
        if (!isD20) {
            buildAxisAngleMatrix(1f, 0f, 0f, 0.20f, spinMat)
            mulMat3(spinMat, targetMats[dieIdx], tmpMat)
            buildAxisAngleMatrix(0f, 1f, 0f, -0.22f, spinMat)
            mulMat3(spinMat, tmpMat, targetMats[dieIdx])
        }
        System.arraycopy(targetMats[dieIdx], 0, curMats[dieIdx], 0, 9)
    }

    private fun buildAlignMatrix(n: FloatArray, uHint: FloatArray, out: FloatArray) {
        val r = normalize3(cross3(uHint, n))
        val u = normalize3(cross3(n, r))
        out[0] = r[0]; out[1] = r[1]; out[2] = r[2]
        out[3] = u[0]; out[4] = u[1]; out[5] = u[2]
        out[6] = n[0]; out[7] = n[1]; out[8] = n[2]
    }

    private fun buildAxisAngleMatrix(ax: Float, ay: Float, az: Float, angleRad: Float, out: FloatArray) {
        val c = cos(angleRad)
        val s = sin(angleRad)
        val t = 1f - c
        out[0] = t * ax * ax + c
        out[1] = t * ax * ay - s * az
        out[2] = t * ax * az + s * ay
        out[3] = t * ax * ay + s * az
        out[4] = t * ay * ay + c
        out[5] = t * ay * az - s * ax
        out[6] = t * ax * az - s * ay
        out[7] = t * ay * az + s * ax
        out[8] = t * az * az + c
    }

    private fun mulMat3(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (r in 0 until 3) {
            val r3 = r * 3
            for (c in 0 until 3) {
                out[r3 + c] = a[r3] * b[c] + a[r3 + 1] * b[3 + c] + a[r3 + 2] * b[6 + c]
            }
        }
    }

    private fun cross3(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]
    )

    private fun normalize3(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-6f)
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

    fun updateMetrics(cx: Float, cy: Float, radius: Float) {
        this.cx = cx
        this.cy = cy
        this.radius = radius

        // Plush dark velvet-obsidian luxury dice tray
        trayBgPaint.shader = RadialGradient(
            cx, cy - radius * 0.14f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#24192E"),
                Color.parseColor("#110D1B"),
                Color.parseColor("#05040A")
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )

        trayRingPaint.strokeWidth = (radius * 0.016f).coerceAtLeast(1.0f)
        badgeTextPaint.textSize = radius * 0.145f
        sumTextPaint.textSize = radius * 0.155f
        d20TextPaint.textSize = radius * 0.28f

        val sw = radius * 0.72f
        val sh = radius * 0.22f
        val sy = cy - radius * 0.70f
        sumPillRect.set(cx - sw * 0.5f, sy - sh * 0.5f, cx + sw * 0.5f, sy + sh * 0.5f)

        val bw = radius * 0.64f
        val bh = radius * 0.23f
        val by = cy + radius * 0.72f
        badgeRect.set(cx - bw * 0.5f, by - bh * 0.5f, cx + bw * 0.5f, by + bh * 0.5f)
        badgeHitRect.set(cx - bw * 0.80f, by - bh * 0.95f, cx + bw * 0.80f, cy + radius * 1.05f)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val count = activeDieCount()
        var bounceLift = 0f

        if (isRolling) {
            val t = ((now - rollStartMs).toFloat() / rollDurationMs).coerceIn(0f, 1f)
            if (t >= 1f) {
                isRolling = false
                for (i in 0 until count) {
                    System.arraycopy(targetMats[i], 0, curMats[i], 0, 9)
                }
                onLand()
            } else {
                val ease = 1f - (1f - t).pow(3.0f)
                bounceLift = sin(t * Math.PI.toFloat())
                for (i in 0 until count) {
                    val angle = (1f - ease) * spinTurns[i] * (2f * Math.PI.toFloat())
                    buildAxisAngleMatrix(spinAx[i], spinAy[i], spinAz[i], angle, spinMat)
                    mulMat3(spinMat, targetMats[i], curMats[i])
                }
                val step = (ease * 7f).toInt()
                if (step != lastTickStep) {
                    lastTickStep = step
                    onTick()
                }
            }
        } else {
            // Live tactile 3D tilt parallax reacting to phone inclination
            buildAxisAngleMatrix(1f, 0f, 0f, tiltY * 0.26f, spinMat)
            buildAxisAngleMatrix(0f, 1f, 0f, -tiltX * 0.26f, idleRotY)
            for (i in 0 until count) {
                mulMat3(spinMat, targetMats[i], tmpMat)
                mulMat3(idleRotY, tmpMat, curMats[i])
            }
        }

        val bounceScale = 1f + bounceLift * 0.13f

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, trayBgPaint)
        canvas.drawCircle(cx, cy, radius * 0.78f, trayRingPaint)

        when (presetIndex) {
            0 -> {
                drawSolidRoundedCube(canvas, cx, cy - radius * 0.08f, radius * 0.355f * bounceScale, curMats[0], dieValues[0], 0, bounceLift)
            }
            1 -> {
                val sc = radius * 0.235f * bounceScale
                drawSolidRoundedCube(canvas, cx - radius * 0.36f, cy - radius * 0.03f, sc, curMats[0], dieValues[0], 0, bounceLift)
                drawSolidRoundedCube(canvas, cx + radius * 0.36f, cy - radius * 0.03f, sc, curMats[1], dieValues[1], 1, bounceLift)
                if (!isRolling) drawSumPill(canvas, dieValues[0] + dieValues[1])
            }
            2 -> {
                val sc = radius * 0.195f * bounceScale
                drawSolidRoundedCube(canvas, cx, cy - radius * 0.31f, sc, curMats[0], dieValues[0], 0, bounceLift)
                drawSolidRoundedCube(canvas, cx - radius * 0.34f, cy + radius * 0.18f, sc, curMats[1], dieValues[1], 1, bounceLift)
                drawSolidRoundedCube(canvas, cx + radius * 0.34f, cy + radius * 0.18f, sc, curMats[2], dieValues[2], 2, bounceLift)
                if (!isRolling) drawSumPill(canvas, dieValues[0] + dieValues[1] + dieValues[2])
            }
            3 -> {
                val sc = radius * 0.172f * bounceScale
                drawSolidRoundedCube(canvas, cx - radius * 0.31f, cy - radius * 0.25f, sc, curMats[0], dieValues[0], 0, bounceLift)
                drawSolidRoundedCube(canvas, cx + radius * 0.31f, cy - radius * 0.25f, sc, curMats[1], dieValues[1], 1, bounceLift)
                drawSolidRoundedCube(canvas, cx - radius * 0.31f, cy + radius * 0.22f, sc, curMats[2], dieValues[2], 2, bounceLift)
                drawSolidRoundedCube(canvas, cx + radius * 0.31f, cy + radius * 0.22f, sc, curMats[3], dieValues[3], 3, bounceLift)
                if (!isRolling) drawSumPill(canvas, dieValues[0] + dieValues[1] + dieValues[2] + dieValues[3])
            }
            else -> {
                drawIcosahedron(canvas, cx, cy - radius * 0.08f, radius * 0.54f * bounceScale, curMats[0], dieValues[0], bounceLift)
            }
        }

        // Bottom 3D raised selector pill (1D / 2D / 3D / 4D / D20)
        Orb3DChrome.drawRaisedPill(canvas, badgeRect)
        val bTy = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText(presetLabels[presetIndex], cx, bTy, badgeTextPaint)

        // Recessed dial depth & domed sapphire crystal sheen
        Orb3DChrome.drawRecessedWellShadow(canvas, cx, cy, radius, 145)
        Orb3DChrome.drawSapphireDome(canvas, cx, cy, radius, tiltX, tiltY, 0.85f)
        canvas.restore()

        // 4-layer machined champagne-gold bezel
        Orb3DChrome.drawMachinedBezel(canvas, cx, cy, radius, MetallicFinish.CHAMPAGNE_GOLD, tiltX, tiltY, 0.068f)
    }

    private fun drawSumPill(canvas: Canvas, sum: Int) {
        Orb3DChrome.drawRaisedPill(
            canvas, sumPillRect,
            borderColor = Color.argb(170, 232, 206, 146),
            fillTop = Color.parseColor("#182236"),
            fillBottom = Color.parseColor("#070B14")
        )
        val sy = sumPillRect.centerY() - (sumTextPaint.descent() + sumTextPaint.ascent()) * 0.5f
        canvas.drawText("SUM $sum", cx, sy, sumTextPaint)
    }

    private fun drawSolidRoundedCube(
        canvas: Canvas,
        dieCx: Float,
        dieCy: Float,
        scale: Float,
        mat: FloatArray,
        winVal: Int,
        dieSlot: Int,
        bounceLift: Float
    ) {
        val camZ = 4.6f
        for (i in 0 until 8) {
            val v = cubeVerts[i]
            rotVerts[i][0] = mat[0] * v[0] + mat[1] * v[1] + mat[2] * v[2]
            rotVerts[i][1] = mat[3] * v[0] + mat[4] * v[1] + mat[5] * v[2]
            rotVerts[i][2] = mat[6] * v[0] + mat[7] * v[1] + mat[8] * v[2]
        }

        // 1. Grounded 3D contact shadow cast on the velvet tray beneath the die
        val shR = scale * (1.58f + bounceLift * 0.28f)
        val shY = dieCy + scale * (0.42f + bounceLift * 0.36f)
        val shAlpha = (165f - bounceLift * 55f).toInt().coerceIn(60, 175)
        dieShadowPaint.shader = RadialGradient(
            dieCx + scale * 0.14f, shY, shR,
            intArrayOf(Color.argb(shAlpha, 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.32f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(dieCx + scale * 0.14f, shY, shR, dieShadowPaint)

        // 2. Solid inner chamfered metallic core (eliminates any hairline corner gaps between rounded faces!)
        val coreR = scale * 1.18f
        coreBodyPaint.shader = RadialGradient(
            dieCx - coreR * 0.25f, dieCy - coreR * 0.25f, coreR * 1.3f,
            intArrayOf(Color.parseColor("#3E3426"), Color.parseColor("#141118"), Color.parseColor("#050408")),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(dieCx, dieCy, coreR, coreBodyPaint)

        for (f in 0 until 6) {
            val idx = cubeFaces[f]
            faceDepths[f] = (rotVerts[idx[0]][2] + rotVerts[idx[1]][2] + rotVerts[idx[2]][2] + rotVerts[idx[3]][2]) * 0.25f
            faceOrder[f] = f
        }
        for (i in 1 until 6) {
            val key = faceOrder[i]
            val kd = faceDepths[key]
            var j = i - 1
            while (j >= 0 && faceDepths[faceOrder[j]] > kd) {
                faceOrder[j + 1] = faceOrder[j]
                j--
            }
            faceOrder[j + 1] = key
        }

        // Luxury Jewel Enamel Palette for each of the 4 dice: Ruby, Sapphire, Emerald, Imperial Amethyst
        val jR = when (dieSlot) { 0 -> 178; 1 -> 24;  2 -> 18;  else -> 122 }
        val jG = when (dieSlot) { 0 -> 24;  1 -> 74;  2 -> 128; else -> 42  }
        val jB = when (dieSlot) { 0 -> 44;  1 -> 158; 2 -> 94;  else -> 168 }

        faceEdgePaint.strokeWidth = (scale * 0.068f).coerceAtLeast(1.1f)

        for (k in 0 until 6) {
            val f = faceOrder[k]
            val n = cubeFaceNormals[f]
            val nz = mat[6] * n[0] + mat[7] * n[1] + mat[8] * n[2]
            if (nz <= 0.01f) continue

            val nx = mat[0] * n[0] + mat[1] * n[1] + mat[2] * n[2]
            val ny = mat[3] * n[0] + mat[4] * n[1] + mat[5] * n[2]
            val light = 0.34f + 0.68f * (nx * -0.34f + ny * 0.44f + nz * 0.83f).coerceIn(0f, 1f)

            val idx = cubeFaces[f]
            var avgX = 0f; var avgY = 0f
            for (vi in 0 until 4) {
                val rv = rotVerts[idx[vi]]
                val persp = camZ / (camZ - rv[2])
                projX[vi] = dieCx + rv[0] * persp * scale
                projY[vi] = dieCy - rv[1] * persp * scale
                avgX += projX[vi]; avgY += projY[vi]
            }
            avgX *= 0.25f; avgY *= 0.25f

            // Build smooth rounded-corner 3D face path (fillet ratio 0.22 for authentic rounded casino corners!)
            buildRoundedQuadPath(polyPath, projX, projY, 0.22f)

            val isWin = (f + 1 == winVal && !isRolling)
            val bR = if (isWin) jR else (jR * 0.38f + 22f).toInt()
            val bG = if (isWin) jG else (jG * 0.38f + 24f).toInt()
            val bB = if (isWin) jB else (jB * 0.38f + 32f).toInt()

            // Rich directional 3D enamel gradient across each solid rounded face
            val hiCol = Color.rgb(
                (bR * light * 1.24f + 18f).toInt().coerceIn(0, 255),
                (bG * light * 1.24f + 16f).toInt().coerceIn(0, 255),
                (bB * light * 1.24f + 16f).toInt().coerceIn(0, 255)
            )
            val loCol = Color.rgb(
                (bR * light * 0.64f).toInt().coerceIn(0, 255),
                (bG * light * 0.64f).toInt().coerceIn(0, 255),
                (bB * light * 0.64f).toInt().coerceIn(0, 255)
            )
            faceFillPaint.shader = LinearGradient(
                avgX - scale * 0.9f, avgY - scale * 0.9f,
                avgX + scale * 0.9f, avgY + scale * 0.9f,
                hiCol, loCol, Shader.TileMode.CLAMP
            )
            canvas.drawPath(polyPath, faceFillPaint)

            // Glossy curved lacquer sheen on upper-left face corner
            faceSheenPaint.shader = RadialGradient(
                avgX - scale * 0.35f, avgY - scale * 0.38f, scale * 0.95f,
                intArrayOf(Color.argb((68f * nz).toInt(), 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(polyPath, faceSheenPaint)

            // Chamfered champagne-gold rounded edge highlight
            faceEdgePaint.shader = LinearGradient(
                avgX - scale, avgY - scale, avgX + scale, avgY + scale,
                Color.argb((235f * light).toInt().coerceIn(90, 245), 255, 244, 210),
                Color.argb((145f * light).toInt().coerceIn(50, 175), 184, 146, 74),
                Shader.TileMode.CLAMP
            )
            canvas.drawPath(polyPath, faceEdgePaint)

            // Recessed 3D concave enamel pips
            drawCarvedCubePips(canvas, dieCx, dieCy, scale, camZ, mat, f + 1, cubeFaceNormals[f], cubeFaceUps[f], nz)
        }
    }

    private fun buildRoundedQuadPath(path: Path, xs: FloatArray, ys: FloatArray, fillet: Float) {
        path.reset()
        for (i in 0 until 4) {
            val prev = (i + 3) and 3
            val next = (i + 1) and 3
            val ax = xs[i] + (xs[prev] - xs[i]) * fillet
            val ay = ys[i] + (ys[prev] - ys[i]) * fillet
            val bx = xs[i] + (xs[next] - xs[i]) * fillet
            val by = ys[i] + (ys[next] - ys[i]) * fillet
            if (i == 0) path.moveTo(ax, ay) else path.lineTo(ax, ay)
            path.quadTo(xs[i], ys[i], bx, by)
        }
        path.close()
    }

    private fun drawCarvedCubePips(
        canvas: Canvas,
        dieCx: Float,
        dieCy: Float,
        scale: Float,
        camZ: Float,
        mat: FloatArray,
        value: Int,
        n: FloatArray,
        uHint: FloatArray,
        nzVis: Float
    ) {
        val rAxis = normalize3(cross3(uHint, n))
        val uAxis = normalize3(cross3(n, rAxis))
        val d = 0.45f
        val pips: Array<FloatArray> = when (value) {
            1 -> arrayOf(floatArrayOf(0f, 0f))
            2 -> arrayOf(floatArrayOf(-d, d), floatArrayOf(d, -d))
            3 -> arrayOf(floatArrayOf(-d, d), floatArrayOf(0f, 0f), floatArrayOf(d, -d))
            4 -> arrayOf(floatArrayOf(-d, d), floatArrayOf(d, d), floatArrayOf(-d, -d), floatArrayOf(d, -d))
            5 -> arrayOf(floatArrayOf(-d, d), floatArrayOf(d, d), floatArrayOf(0f, 0f), floatArrayOf(-d, -d), floatArrayOf(d, -d))
            else -> arrayOf(
                floatArrayOf(-d, d), floatArrayOf(d, d),
                floatArrayOf(-d, 0f), floatArrayOf(d, 0f),
                floatArrayOf(-d, -d), floatArrayOf(d, -d)
            )
        }

        val alpha = (nzVis.pow(0.55f) * 255f).toInt().coerceIn(70, 255)
        val isAce = (value == 1)
        val basePipR = if (isAce) scale * 0.21f else scale * 0.145f

        for (p in pips) {
            val px3 = n[0] + rAxis[0] * p[0] + uAxis[0] * p[1]
            val py3 = n[1] + rAxis[1] * p[0] + uAxis[1] * p[1]
            val pz3 = n[2] + rAxis[2] * p[0] + uAxis[2] * p[1]
            val rx = mat[0] * px3 + mat[1] * py3 + mat[2] * pz3
            val ry = mat[3] * px3 + mat[4] * py3 + mat[5] * pz3
            val rz = mat[6] * px3 + mat[7] * py3 + mat[8] * pz3
            val persp = camZ / (camZ - rz)
            val sx = dieCx + rx * persp * scale
            val sy = dieCy - ry * persp * scale
            val pr = basePipR * persp

            // 1. Dark recessed dimple bevel rim
            pipBevelPaint.color = Color.argb((alpha * 0.72f).toInt(), 12, 8, 6)
            canvas.drawCircle(sx - pr * 0.08f, sy - pr * 0.08f, pr * 1.12f, pipBevelPaint)

            // 2. Concave shaded ivory-pearl (or burnished gold for Ace '1') enamel cup
            pipEnamelPaint.shader = RadialGradient(
                sx + pr * 0.25f, sy + pr * 0.28f, pr * 1.25f,
                if (isAce) {
                    intArrayOf(
                        Color.argb(alpha, 255, 248, 200),
                        Color.argb(alpha, 245, 198, 72),
                        Color.argb(alpha, 168, 114, 22)
                    )
                } else {
                    intArrayOf(
                        Color.argb(alpha, 255, 254, 248),
                        Color.argb(alpha, 236, 228, 210),
                        Color.argb(alpha, 165, 152, 132)
                    )
                },
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(sx, sy, pr, pipEnamelPaint)

            // 3. Tiny crisp catchlight specular dot on concave lower-right inner lip
            pipCatchlightPaint.color = Color.argb((alpha * 0.85f).toInt(), 255, 255, 255)
            canvas.drawCircle(sx + pr * 0.26f, sy + pr * 0.26f, pr * 0.24f, pipCatchlightPaint)
        }
    }

    private fun drawIcosahedron(
        canvas: Canvas,
        dieCx: Float,
        dieCy: Float,
        scale: Float,
        mat: FloatArray,
        winVal: Int,
        bounceLift: Float
    ) {
        val camZ = 4.5f
        for (i in 0 until 12) {
            val v = icoVerts[i]
            rotVerts[i][0] = mat[0] * v[0] + mat[1] * v[1] + mat[2] * v[2]
            rotVerts[i][1] = mat[3] * v[0] + mat[4] * v[1] + mat[5] * v[2]
            rotVerts[i][2] = mat[6] * v[0] + mat[7] * v[1] + mat[8] * v[2]
        }

        // Grounded shadow beneath D20
        val shR = scale * (1.12f + bounceLift * 0.20f)
        dieShadowPaint.shader = RadialGradient(
            dieCx + scale * 0.08f, dieCy + scale * (0.28f + bounceLift * 0.25f), shR,
            intArrayOf(Color.argb((155f - bounceLift * 45f).toInt(), 0, 0, 0), Color.TRANSPARENT),
            floatArrayOf(0.35f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(dieCx + scale * 0.08f, dieCy + scale * (0.28f + bounceLift * 0.25f), shR, dieShadowPaint)

        for (f in 0 until 20) {
            val idx = icoFaces[f]
            faceDepths[f] = (rotVerts[idx[0]][2] + rotVerts[idx[1]][2] + rotVerts[idx[2]][2]) / 3f
            faceOrder[f] = f
        }
        for (i in 1 until 20) {
            val key = faceOrder[i]
            val kd = faceDepths[key]
            var j = i - 1
            while (j >= 0 && faceDepths[faceOrder[j]] > kd) {
                faceOrder[j + 1] = faceOrder[j]
                j--
            }
            faceOrder[j + 1] = key
        }

        faceEdgePaint.strokeWidth = (scale * 0.036f).coerceAtLeast(1.0f)
        faceEdgePaint.shader = null
        faceEdgePaint.color = Color.argb(220, 240, 212, 148)

        for (k in 0 until 20) {
            val f = faceOrder[k]
            val n = icoFaceNormals[f]
            val nz = mat[6] * n[0] + mat[7] * n[1] + mat[8] * n[2]
            if (nz <= 0.01f) continue

            val nx = mat[0] * n[0] + mat[1] * n[1] + mat[2] * n[2]
            val ny = mat[3] * n[0] + mat[4] * n[1] + mat[5] * n[2]
            val light = 0.30f + 0.72f * (nx * -0.35f + ny * 0.45f + nz * 0.82f).coerceIn(0f, 1f)

            val idx = icoFaces[f]
            polyPath.reset()
            var avgX = 0f; var avgY = 0f
            for (vi in 0 until 3) {
                val rv = rotVerts[idx[vi]]
                val persp = camZ / (camZ - rv[2])
                val sx = dieCx + rv[0] * persp * scale
                val sy = dieCy - rv[1] * persp * scale
                avgX += sx; avgY += sy
                if (vi == 0) polyPath.moveTo(sx, sy) else polyPath.lineTo(sx, sy)
            }
            polyPath.close()
            avgX /= 3f; avgY /= 3f

            val isWin = (f + 1 == winVal && !isRolling)
            val bR = if (isWin) 172 else 22
            val bG = if (isWin) 22 else 62
            val bB = if (isWin) 46 else 128
            faceFillPaint.shader = null
            faceFillPaint.color = Color.rgb(
                (bR * light).toInt().coerceIn(0, 255),
                (bG * light).toInt().coerceIn(0, 255),
                (bB * light).toInt().coerceIn(0, 255)
            )
            canvas.drawPath(polyPath, faceFillPaint)
            canvas.drawPath(polyPath, faceEdgePaint)

            if (isWin || (isRolling && nz > 0.78f)) {
                d20TextPaint.alpha = (nz * 255f).toInt().coerceIn(100, 255)
                val ty = avgY - (d20TextPaint.descent() + d20TextPaint.ascent()) * 0.5f
                canvas.drawText((f + 1).toString(), avgX, ty, d20TextPaint)
            }
        }
    }
}
