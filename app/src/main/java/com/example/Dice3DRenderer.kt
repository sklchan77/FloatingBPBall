package com.example.floatingbpball

import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

/**
 * Adjustable 1-to-3 Luxury 3D Cryptographic Dice Randomizer (+ D20) — Pure 3D Projection Math.
 *
 * - Powered by EliteRandomEngine (4-engine hybrid CSPRNG with rejection-sampled zero modulo bias).
 * - Tap bottom pill to cycle: 1D (single large 3D die) -> 2D (dual 3D dice + SUM)
 *   -> 3D (triad 3D dice + SUM) -> D20 (regular icosahedron).
 * - Tap dice or SHAKE your phone to tumble all active dice simultaneously with independent
 *   3D axes, bouncing inertia, and mechanical haptic clicks!
 */
class Dice3DRenderer(
    private val randomEngine: EliteRandomEngine,
    private val onTick: () -> Unit,
    private val onLand: () -> Unit
) {

    // Mode index: 0 = 1D, 1 = 2D, 2 = 3D, 3 = D20
    private var presetIndex = 0
    private val presetLabels = arrayOf("1D", "2D", "3D", "D20")

    private val dieValues = intArrayOf(6, 5, 4)
    private var isRolling = false
    private var rollStartMs = 0L
    private val rollDurationMs = 1200L
    private var lastTickStep = -1

    // Independent tumble axis & turns per die (up to 3 dice)
    private val spinAx = floatArrayOf(0.577f, -0.42f, 0.35f)
    private val spinAy = floatArrayOf(0.577f, 0.68f, -0.71f)
    private val spinAz = floatArrayOf(0.577f, 0.60f, 0.61f)
    private val spinTurns = floatArrayOf(3.0f, 3.3f, 3.6f)

    // Independent target & current 3x3 rotation matrices for up to 3 dice
    private val targetMats = Array(3) { floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f) }
    private val curMats = Array(3) { floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f) }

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

    // Reusable work arrays (zero allocations per frame)
    private val rotVerts = Array(12) { FloatArray(3) }
    private val faceDepths = FloatArray(20)
    private val faceOrder = IntArray(20)
    private val tmpMat = FloatArray(9)
    private val spinMat = FloatArray(9)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val faceFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val faceEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(215, 240, 212, 148)
    }
    private val pipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#FFFBEB")
    }
    private val d20TextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFBEB")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val sumTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE68A")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(210, 10, 15, 28)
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
    private val polyPath = Path()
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
        for (i in 0 until 3) {
            setOrientationForDie(i, dieValues[i], false)
        }
    }

    fun isRollingNow(): Boolean = isRolling

    private fun activeDieCount(): Int = when (presetIndex) {
        0 -> 1
        1 -> 2
        2 -> 3
        else -> 1
    }

    private fun isD20Mode(): Boolean = (presetIndex == 3)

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
            var ax = (cos(a) * sin(b)).toFloat()
            var ay = (sin(a) * sin(b)).toFloat()
            var az = cos(b).toFloat()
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

        bgPaint.shader = RadialGradient(
            cx, cy - radius * 0.12f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#24192C"),
                Color.parseColor("#110D1B"),
                Color.parseColor("#06050B")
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
            intArrayOf(Color.argb(60, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )

        faceEdgePaint.strokeWidth = radius * 0.024f
        badgeBorderPaint.strokeWidth = radius * 0.018f
        badgeTextPaint.textSize = radius * 0.145f
        sumTextPaint.textSize = radius * 0.175f
        d20TextPaint.textSize = radius * 0.28f

        val bw = radius * 0.62f
        val bh = radius * 0.24f
        val by = cy + radius * 0.70f
        badgeRect.set(cx - bw * 0.5f, by - bh * 0.5f, cx + bw * 0.5f, by + bh * 0.5f)
        // Slightly more generous touch target on the bottom pill so switching 1D/2D/3D/D20 is effortless
        badgeHitRect.set(cx - bw * 0.75f, by - bh * 0.95f, cx + bw * 0.75f, cy + radius * 1.05f)
    }

    fun draw(canvas: Canvas, clipPath: Path, tiltX: Float, tiltY: Float) {
        val now = SystemClock.elapsedRealtime()
        val count = activeDieCount()
        var bounceScale = 1f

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
                bounceScale = 1f + sin(t * Math.PI.toFloat()) * 0.12f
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
            // Subtle idle 3D parallax reacting to phone tilt
            buildAxisAngleMatrix(1f, 0f, 0f, tiltY * 0.26f, spinMat)
            for (i in 0 until count) {
                mulMat3(spinMat, targetMats[i], tmpMat)
                val rotY = FloatArray(9)
                buildAxisAngleMatrix(0f, 1f, 0f, -tiltX * 0.26f, rotY)
                mulMat3(rotY, tmpMat, curMats[i])
            }
        }

        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawCircle(cx, cy, radius, bgPaint)

        when (presetIndex) {
            0 -> {
                // Single large luxury 3D die
                drawCube(canvas, cx, cy - radius * 0.08f, radius * 0.36f * bounceScale, curMats[0], dieValues[0], 0)
            }
            1 -> {
                // Dual side-by-side 3D dice + top total sum
                val sc = radius * 0.235f * bounceScale
                drawCube(canvas, cx - radius * 0.36f, cy - radius * 0.04f, sc, curMats[0], dieValues[0], 0)
                drawCube(canvas, cx + radius * 0.36f, cy - radius * 0.04f, sc, curMats[1], dieValues[1], 1)
                if (!isRolling) {
                    val sum = dieValues[0] + dieValues[1]
                    canvas.drawText("SUM $sum", cx, cy - radius * 0.56f, sumTextPaint)
                }
            }
            2 -> {
                // Luxury triad 3D dice (1 top, 2 lower — Sic Bo jewel layout!) + top sum
                val sc = radius * 0.20f * bounceScale
                drawCube(canvas, cx, cy - radius * 0.34f, sc, curMats[0], dieValues[0], 0)
                drawCube(canvas, cx - radius * 0.34f, cy + radius * 0.16f, sc, curMats[1], dieValues[1], 1)
                drawCube(canvas, cx + radius * 0.34f, cy + radius * 0.16f, sc, curMats[2], dieValues[2], 2)
                if (!isRolling) {
                    val sum = dieValues[0] + dieValues[1] + dieValues[2]
                    canvas.drawText("= $sum", cx, cy - radius * 0.72f, sumTextPaint)
                }
            }
            else -> {
                // True 20-sided regular icosahedron
                drawIcosahedron(canvas, cx, cy - radius * 0.08f, radius * 0.54f * bounceScale, curMats[0], dieValues[0])
            }
        }

        // Bottom clickable 1D / 2D / 3D / D20 pill
        val pr = badgeRect.height() * 0.5f
        canvas.drawRoundRect(badgeRect, pr, pr, badgeBgPaint)
        canvas.drawRoundRect(badgeRect, pr, pr, badgeBorderPaint)
        val bTy = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText(presetLabels[presetIndex], cx, bTy, badgeTextPaint)

        canvas.save()
        canvas.translate(cx - radius * 0.24f + tiltX * radius * 0.16f, cy - radius * 0.26f + tiltY * radius * 0.16f)
        canvas.drawCircle(0f, 0f, radius * 0.56f, glarePaint)
        canvas.restore()
        canvas.restore()

        canvas.drawCircle(cx, cy, radius - bezelPaint.strokeWidth * 0.42f, bezelPaint)
    }

    private fun drawCube(
        canvas: Canvas,
        dieCx: Float,
        dieCy: Float,
        scale: Float,
        mat: FloatArray,
        winVal: Int,
        dieSlot: Int
    ) {
        val camZ = 4.6f
        for (i in 0 until 8) {
            val v = cubeVerts[i]
            rotVerts[i][0] = mat[0] * v[0] + mat[1] * v[1] + mat[2] * v[2]
            rotVerts[i][1] = mat[3] * v[0] + mat[4] * v[1] + mat[5] * v[2]
            rotVerts[i][2] = mat[6] * v[0] + mat[7] * v[1] + mat[8] * v[2]
        }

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

        // Distinct subtle jewel hues for multi-dice clarity: Ruby, Deep Sapphire, Royal Emerald
        val winR = when (dieSlot) { 0 -> 158; 1 -> 18; else -> 14 }
        val winG = when (dieSlot) { 0 -> 19;  1 -> 62; else -> 108 }
        val winB = when (dieSlot) { 0 -> 36;  1 -> 132; else -> 82 }

        for (k in 0 until 6) {
            val f = faceOrder[k]
            val n = cubeFaceNormals[f]
            val nz = mat[6] * n[0] + mat[7] * n[1] + mat[8] * n[2]
            if (nz <= 0.01f) continue

            val nx = mat[0] * n[0] + mat[1] * n[1] + mat[2] * n[2]
            val ny = mat[3] * n[0] + mat[4] * n[1] + mat[5] * n[2]
            val light = 0.36f + 0.64f * (nx * -0.35f + ny * 0.45f + nz * 0.82f).coerceIn(0f, 1f)

            val idx = cubeFaces[f]
            polyPath.reset()
            for (vi in 0 until 4) {
                val rv = rotVerts[idx[vi]]
                val persp = camZ / (camZ - rv[2])
                val sx = dieCx + rv[0] * persp * scale
                val sy = dieCy - rv[1] * persp * scale
                if (vi == 0) polyPath.moveTo(sx, sy) else polyPath.lineTo(sx, sy)
            }
            polyPath.close()

            val isWin = (f + 1 == winVal && !isRolling)
            val bR = if (isWin) winR else 36
            val bG = if (isWin) winG else 43
            val bB = if (isWin) winB else 58
            faceFillPaint.color = Color.rgb(
                (bR * light).toInt().coerceIn(0, 255),
                (bG * light).toInt().coerceIn(0, 255),
                (bB * light).toInt().coerceIn(0, 255)
            )
            canvas.drawPath(polyPath, faceFillPaint)
            canvas.drawPath(polyPath, faceEdgePaint)

            drawCubePips(canvas, dieCx, dieCy, scale, camZ, mat, f + 1, cubeFaceNormals[f], cubeFaceUps[f], nz)
        }
    }

    private fun drawCubePips(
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
        val d = 0.46f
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
        pipPaint.alpha = (nzVis.pow(0.5f) * 255f).toInt().coerceIn(60, 255)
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
            canvas.drawCircle(sx, sy, scale * 0.148f * persp, pipPaint)
        }
    }

    private fun drawIcosahedron(
        canvas: Canvas,
        dieCx: Float,
        dieCy: Float,
        scale: Float,
        mat: FloatArray,
        winVal: Int
    ) {
        val camZ = 4.5f
        for (i in 0 until 12) {
            val v = icoVerts[i]
            rotVerts[i][0] = mat[0] * v[0] + mat[1] * v[1] + mat[2] * v[2]
            rotVerts[i][1] = mat[3] * v[0] + mat[4] * v[1] + mat[5] * v[2]
            rotVerts[i][2] = mat[6] * v[0] + mat[7] * v[1] + mat[8] * v[2]
        }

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

        for (k in 0 until 20) {
            val f = faceOrder[k]
            val n = icoFaceNormals[f]
            val nz = mat[6] * n[0] + mat[7] * n[1] + mat[8] * n[2]
            if (nz <= 0.01f) continue

            val nx = mat[0] * n[0] + mat[1] * n[1] + mat[2] * n[2]
            val ny = mat[3] * n[0] + mat[4] * n[1] + mat[5] * n[2]
            val light = 0.30f + 0.70f * (nx * -0.35f + ny * 0.45f + nz * 0.82f).coerceIn(0f, 1f)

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
            val bR = if (isWin) 158 else 22
            val bG = if (isWin) 20 else 58
            val bB = if (isWin) 42 else 118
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
