package com.example.floatingbpball

import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * World-class Hybrid Cryptographic Random Engine (Zero External Dependencies).
 *
 * Combines 4 independent, peer-reviewed randomness sources via XOR-mixing + full-word parity:
 * 1. Android OS CSPRNG (SecureRandom -> BoringSSL / Linux ChaCha20 getrandom() + hardware TRNG)
 * 2. NIST SP 800-90A Rev. 1 HMAC_DRBG (HMAC-SHA512) reseeded with live touch & nanosecond entropy
 * 3. RFC 8439 ChaCha20 (20-round cryptographic stream cipher core)
 * 4. Xoshiro256++ (Blackman & Vigna high-uniformity statistical PRNG)
 */
class EliteRandomEngine {

    private val osCsprng = SecureRandom()

    // --- NIST SP 800-90A HMAC_DRBG (SHA-512, 64-byte state) ---
    private var drbgKey = ByteArray(64)
    private var drbgV = ByteArray(64) { 0x01 }

    // --- RFC 8439 ChaCha20 State ---
    private var chachaKey = ByteArray(32)
    private var chachaCounter = 1

    // --- Xoshiro256++ State (4 x 64-bit words) ---
    private val xoshiro = LongArray(4)

    init {
        val initialSeed = ByteArray(96)
        osCsprng.nextBytes(initialSeed)
        hmacDrbgUpdate(initialSeed)

        osCsprng.nextBytes(chachaKey)

        // Seed Xoshiro256++ from OS CSPRNG via SplitMix64 avalanche
        var smState = nextOsLong()
        for (i in 0 until 4) {
            smState = splitMix64(smState)
            xoshiro[i] = smState
        }
    }

    /**
     * Generates a single cryptographically fair boolean result:
     * true  = Banker (B / Deep Ruby Red)
     * false = Player (P / Deep Royal Sapphire Blue)
     */
    @Synchronized
    fun nextBankerOrPlayer(touchX: Float = 0f, touchY: Float = 0f): Boolean {
        val freshEntropy = ByteArray(56)
        val osBytes = ByteArray(32)
        osCsprng.nextBytes(osBytes)
        System.arraycopy(osBytes, 0, freshEntropy, 0, 32)

        ByteBuffer.wrap(freshEntropy, 32, 24)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putLong(System.nanoTime())
            .putLong(SystemClock.elapsedRealtimeNanos())
            .putInt(java.lang.Float.floatToRawIntBits(touchX))
            .putInt(java.lang.Float.floatToRawIntBits(touchY))

        val wOs = nextOsLong()

        hmacDrbgUpdate(freshEntropy)
        val drbgOut = hmacSha512(drbgKey, drbgV)
        drbgV = drbgOut
        hmacDrbgUpdate(null)
        val wDrbg = ByteBuffer.wrap(drbgOut, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long

        val nonce = ByteArray(12)
        System.arraycopy(freshEntropy, 32, nonce, 0, 12)
        val chachaBlock = chacha20Block(chachaKey, chachaCounter++, nonce)
        System.arraycopy(chachaBlock, 32, chachaKey, 0, 32)
        val wChaCha = ByteBuffer.wrap(chachaBlock, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long

        val wXoshiro = nextXoshiro256PlusPlus()

        val combined = wOs xor wDrbg xor wChaCha xor wXoshiro
        return (java.lang.Long.bitCount(combined) and 1) == 0
    }

    private fun nextOsLong(): Long {
        val buf = ByteArray(8)
        osCsprng.nextBytes(buf)
        return ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun hmacDrbgUpdate(providedData: ByteArray?) {
        val msg1 = if (providedData != null) {
            ByteArray(drbgV.size + 1 + providedData.size).apply {
                System.arraycopy(drbgV, 0, this, 0, drbgV.size)
                this[drbgV.size] = 0x00
                System.arraycopy(providedData, 0, this, drbgV.size + 1, providedData.size)
            }
        } else {
            ByteArray(drbgV.size + 1).apply {
                System.arraycopy(drbgV, 0, this, 0, drbgV.size)
                this[drbgV.size] = 0x00
            }
        }
        drbgKey = hmacSha512(drbgKey, msg1)
        drbgV = hmacSha512(drbgKey, drbgV)

        if (providedData != null) {
            val msg2 = ByteArray(drbgV.size + 1 + providedData.size).apply {
                System.arraycopy(drbgV, 0, this, 0, drbgV.size)
                this[drbgV.size] = 0x01
                System.arraycopy(providedData, 0, this, drbgV.size + 1, providedData.size)
            }
            drbgKey = hmacSha512(drbgKey, msg2)
            drbgV = hmacSha512(drbgKey, drbgV)
        }
    }

    private fun hmacSha512(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(key, "HmacSHA512"))
        return mac.doFinal(data)
    }

    private fun chacha20Block(key: ByteArray, counter: Int, nonce: ByteArray): ByteArray {
        val state = IntArray(16)
        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574

        val keyBuf = ByteBuffer.wrap(key).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 8) state[4 + i] = keyBuf.int
        state[12] = counter

        val nonceBuf = ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 3) state[13 + i] = nonceBuf.int

        val working = state.copyOf()
        repeat(10) {
            quarterRound(working, 0, 4, 8, 12)
            quarterRound(working, 1, 5, 9, 13)
            quarterRound(working, 2, 6, 10, 14)
            quarterRound(working, 3, 7, 11, 15)
            quarterRound(working, 0, 5, 10, 15)
            quarterRound(working, 1, 6, 11, 12)
            quarterRound(working, 2, 7, 8, 13)
            quarterRound(working, 3, 4, 9, 14)
        }

        val out = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 16) out.putInt(working[i] + state[i])
        return out.array()
    }

    private fun quarterRound(s: IntArray, a: Int, b: Int, c: Int, d: Int) {
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 16)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 12)
        s[a] += s[b]; s[d] = Integer.rotateLeft(s[d] xor s[a], 8)
        s[c] += s[d]; s[b] = Integer.rotateLeft(s[b] xor s[c], 7)
    }

    private fun nextXoshiro256PlusPlus(): Long {
        val result = java.lang.Long.rotateLeft(xoshiro[0] + xoshiro[3], 23) + xoshiro[0]
        val t = xoshiro[1] shl 17
        xoshiro[2] = xoshiro[2] xor xoshiro[0]
        xoshiro[3] = xoshiro[3] xor xoshiro[1]
        xoshiro[1] = xoshiro[1] xor xoshiro[2]
        xoshiro[0] = xoshiro[0] xor xoshiro[3]
        xoshiro[2] = xoshiro[2] xor t
        xoshiro[3] = java.lang.Long.rotateLeft(xoshiro[3], 45)
        return result
    }

    private fun splitMix64(x: Long): Long {
        var z = x + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
