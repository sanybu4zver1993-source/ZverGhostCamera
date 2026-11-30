package com.example.crypto

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays

/**
 * PostQuantumXWing (Часть М):
 * Pure-Kotlin, zero-dependency implementation of:
 *  - NIST FIPS 202 Keccak-f[1600] (SHA3-256, SHA3-512, SHAKE128, SHAKE256)
 *  - RFC 7748 constant-time X25519 (Montgomery ladder in 16-limb GF(2^255-19))
 *  - NIST FIPS 203 ML-KEM-768 (k=3, n=256, q=3329, implicit rejection)
 *  - IETF draft-connolly-cfrg-xwing-kem (X-Wing = ML-KEM-768 + X25519 hybrid KEM)
 *
 * Compatible byte-for-byte with `tools/zvb2_chromebook.py` on Dell Chromebook 3180 (Crostini).
 */
object PostQuantumXWing {

    const val MLKEM_Q = 3329
    const val MLKEM_N = 256
    const val MLKEM_K = 3
    const val MLKEM_DU = 10
    const val MLKEM_DV = 4
    const val MLKEM_EK_BYTES = 1184
    const val MLKEM_DK_BYTES = 2400
    const val MLKEM_CT_BYTES = 1088

    const val XWING_PK_BYTES = 1216
    const val XWING_CT_BYTES = 1120
    const val XWING_SK_SEED_BYTES = 32
    const val XWING_SHARED_SECRET_BYTES = 32

    const val XWING_PK_PREFIX = "ZVER-XWING-PK1:"
    const val XWING_SK_PREFIX = "ZVER-XWING-SK1:"

    private val XWING_LABEL = byteArrayOf(0x5C, 0x2E, 0x2F, 0x2F, 0x5E, 0x5C) // "\.//^\"
    private val X25519_BASEPOINT = ByteArray(32).apply { this[0] = 9 }
    private val secureRandom = SecureRandom()

    data class XWingKeyPair(
        val publicKey: ByteArray,
        val secretSeed: ByteArray
    ) {
        val fingerprintHex: String
            get() = fingerprintPkHex(publicKey)
    }

    data class XWingEncapsulation(
        val sharedSecret: ByteArray,
        val ciphertext: ByteArray
    )

    // -----------------------------------------------------------------------
    // NIST FIPS 202: Keccak-f[1600], SHA3-256, SHA3-512, SHAKE128, SHAKE256
    // -----------------------------------------------------------------------

    private val KECCAK_RC = longArrayOf(
        0x0000000000000001L, -0x7fffffffffff7f7eL, // 0x8000000000008082L
        -0x7fffffffffff7f76L, -0x7fffffff7fff8000L, // 0x800000000000808aL, 0x8000000080008000L
        0x000000000000808bL, 0x0000000080000001L,
        -0x7fffffff7fff7f7fL, -0x7fffffffffff7ff7L, // 0x8000000080008081L, 0x8000000000008009L
        0x000000000000008aL, 0x0000000000000088L,
        0x0000000080008009L, 0x000000008000000aL,
        0x000000008000808bL, -0x7fffffffffffff75L, // 0x800000000000008bL
        -0x7fffffffffff7f77L, -0x7fffffffffff7ffdL, // 0x8000000000008089L, 0x8000000000008003L
        -0x7fffffffffff7ffeL, -0x7fffffffffffff80L, // 0x8000000000008002L, 0x8000000000000080L
        0x000000000000800aL, -0x7fffffff7ffffff6L, // 0x800000008000000aL
        -0x7fffffff7fff7f7fL, -0x7fffffffffff7f80L, // 0x8000000080008081L, 0x8000000000008080L
        0x0000000080000001L, -0x7fffffff7fff7ff8L  // 0x8000000080008008L
    )

    private val KECCAK_ROTC = intArrayOf(
        1, 3, 6, 10, 15, 21, 28, 36, 45, 55, 2, 14,
        27, 41, 56, 8, 25, 43, 62, 18, 39, 61, 20, 44
    )

    private val KECCAK_PILN = intArrayOf(
        10, 7, 11, 17, 18, 3, 5, 16, 8, 21, 24, 4,
        15, 23, 19, 13, 12, 2, 20, 14, 22, 9, 6, 1
    )

    private fun rotl64(x: Long, n: Int): Long =
        if (n == 0) x else (x shl n) or (x ushr (64 - n))

    private fun keccakF1600(st: LongArray) {
        val bc = LongArray(5)
        for (round in 0 until 24) {
            // Theta
            for (i in 0 until 5) {
                bc[i] = st[i] xor st[i + 5] xor st[i + 10] xor st[i + 15] xor st[i + 20]
            }
            for (i in 0 until 5) {
                val t = bc[(i + 4) % 5] xor rotl64(bc[(i + 1) % 5], 1)
                var j = 0
                while (j < 25) {
                    st[j + i] = st[j + i] xor t
                    j += 5
                }
            }
            // Rho Pi
            var t = st[1]
            for (i in 0 until 24) {
                val j = KECCAK_PILN[i]
                bc[0] = st[j]
                st[j] = rotl64(t, KECCAK_ROTC[i])
                t = bc[0]
            }
            // Chi
            var j = 0
            while (j < 25) {
                for (i in 0 until 5) bc[i] = st[j + i]
                for (i in 0 until 5) {
                    st[j + i] = bc[i] xor (bc[(i + 1) % 5].inv() and bc[(i + 2) % 5])
                }
                j += 5
            }
            // Iota
            st[0] = st[0] xor KECCAK_RC[round]
        }
    }

    internal fun keccakHash(input: ByteArray, rateBytes: Int, delim: Byte, outLen: Int): ByteArray {
        val stBytes = ByteArray(200)
        val st = LongArray(25)

        fun xorBlockAndPermute() {
            for (lane in 0 until rateBytes / 8) {
                val off = lane * 8
                var v = 0L
                for (b in 0 until 8) {
                    v = v or ((stBytes[off + b].toLong() and 0xFFL) shl (b * 8))
                }
                st[lane] = st[lane] xor v
            }
            keccakF1600(st)
            Arrays.fill(stBytes, 0.toByte())
        }

        var pos = 0
        var idx = 0
        while (idx < input.size) {
            val take = minOf(rateBytes - pos, input.size - idx)
            System.arraycopy(input, idx, stBytes, pos, take)
            pos += take
            idx += take
            if (pos == rateBytes) {
                xorBlockAndPermute()
                pos = 0
            }
        }
        stBytes[pos] = (stBytes[pos].toInt() xor (delim.toInt() and 0xFF)).toByte()
        stBytes[rateBytes - 1] = (stBytes[rateBytes - 1].toInt() xor 0x80).toByte()
        xorBlockAndPermute()

        val out = ByteArray(outLen)
        var outPos = 0
        while (outPos < outLen) {
            val blockBytes = minOf(rateBytes, outLen - outPos)
            for (b in 0 until blockBytes) {
                val lane = st[b ushr 3]
                out[outPos + b] = ((lane ushr ((b and 7) * 8)) and 0xFFL).toByte()
            }
            outPos += blockBytes
            if (outPos < outLen) {
                keccakF1600(st)
            }
        }
        return out
    }

    fun sha3_256(input: ByteArray): ByteArray = keccakHash(input, rateBytes = 136, delim = 0x06, outLen = 32)

    fun sha3_512(input: ByteArray): ByteArray = keccakHash(input, rateBytes = 72, delim = 0x06, outLen = 64)

    fun shake128(input: ByteArray, outLen: Int): ByteArray = keccakHash(input, rateBytes = 168, delim = 0x1F, outLen = outLen)

    fun shake256(input: ByteArray, outLen: Int): ByteArray = keccakHash(input, rateBytes = 136, delim = 0x1F, outLen = outLen)

    // -----------------------------------------------------------------------
    // RFC 7748 Constant-Time X25519 (TweetNaCl 16-limb GF(2^255 - 19))
    // -----------------------------------------------------------------------

    private fun car25519(o: LongArray) {
        var c: Long
        for (i in 0 until 16) {
            o[i] += 1L shl 16
            c = o[i] shr 16
            o[(i + 1) * (if (i < 15) 1 else 0)] += c - 1L + 37L * (c - 1L) * (if (i == 15) 1 else 0)
            o[i] -= c shl 16
        }
    }

    private fun sel25519(p: LongArray, q: LongArray, b: Int) {
        val c = (b - 1).inv().toLong()
        for (i in 0 until 16) {
            val t = c and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun pack25519(o: ByteArray, n: LongArray) {
        val m = LongArray(16)
        val t = n.copyOf()
        car25519(t)
        car25519(t)
        car25519(t)
        for (j in 0 until 2) {
            m[0] = t[0] - 0xFFEDL
            for (i in 1 until 15) {
                m[i] = t[i] - 0xFFFFL - ((m[i - 1] shr 16) and 1L)
                m[i - 1] = m[i - 1] and 0xFFFFL
            }
            m[15] = t[15] - 0x7FFFL - ((m[14] shr 16) and 1L)
            val b = ((m[15] shr 16) and 1L).toInt()
            m[14] = m[14] and 0xFFFFL
            sel25519(t, m, 1 - b)
        }
        for (i in 0 until 16) {
            o[2 * i] = (t[i] and 0xFFL).toByte()
            o[2 * i + 1] = ((t[i] ushr 8) and 0xFFL).toByte()
        }
    }

    private fun unpack25519(o: LongArray, n: ByteArray) {
        for (i in 0 until 16) {
            o[i] = (n[2 * i].toLong() and 0xFFL) + ((n[2 * i + 1].toLong() and 0xFFL) shl 8)
        }
        o[15] = o[15] and 0x7FFFL
    }

    private fun fAdd(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] + b[i]
    }

    private fun fSub(o: LongArray, a: LongArray, b: LongArray) {
        for (i in 0 until 16) o[i] = a[i] - b[i]
    }

    private fun fMul(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) {
            for (j in 0 until 16) {
                t[i + j] += a[i] * b[j]
            }
        }
        for (i in 0 until 15) {
            t[i] += 38L * t[i + 16]
        }
        for (i in 0 until 16) o[i] = t[i]
        car25519(o)
        car25519(o)
    }

    private fun fSq(o: LongArray, a: LongArray) = fMul(o, a, a)

    private fun inv25519(o: LongArray, iArr: LongArray) {
        val c = iArr.copyOf()
        for (a in 253 downTo 0) {
            fSq(c, c)
            if (a != 2 && a != 4) fMul(c, c, iArr)
        }
        System.arraycopy(c, 0, o, 0, 16)
    }

    private val GF_121665 = LongArray(16).apply {
        this[0] = 0xDB41L
        this[1] = 1L
    }

    fun x25519(scalar: ByteArray, uCoord: ByteArray): ByteArray {
        require(scalar.size == 32 && uCoord.size == 32) { "X25519 requires 32-byte inputs" }
        val z = scalar.copyOf()
        z[0] = (z[0].toInt() and 248).toByte()
        z[31] = ((z[31].toInt() and 127) or 64).toByte()

        val x = LongArray(16)
        unpack25519(x, uCoord)
        val a = LongArray(16).apply { this[0] = 1L }
        val b = x.copyOf()
        val c = LongArray(16)
        val d = LongArray(16).apply { this[0] = 1L }
        val e = LongArray(16)
        val f = LongArray(16)

        for (i in 254 downTo 0) {
            val r = (z[i ushr 3].toInt() ushr (i and 7)) and 1
            sel25519(a, b, r)
            sel25519(c, d, r)
            fAdd(e, a, c)
            fSub(a, a, c)
            fAdd(c, b, d)
            fSub(b, b, d)
            fSq(d, e)
            fSq(f, a)
            fMul(a, c, a)
            fMul(c, b, e)
            fAdd(e, a, c)
            fSub(a, a, c)
            fSq(b, a)
            fSub(c, d, f)
            fMul(a, c, GF_121665)
            fAdd(a, a, d)
            fMul(c, c, a)
            fMul(a, d, f)
            fMul(d, b, x)
            fSq(b, e)
            sel25519(a, b, r)
            sel25519(c, d, r)
        }
        val invC = LongArray(16)
        inv25519(invC, c)
        fMul(a, a, invC)
        val out = ByteArray(32)
        pack25519(out, a)
        Arrays.fill(z, 0.toByte())
        return out
    }

    // -----------------------------------------------------------------------
    // NIST FIPS 203: ML-KEM-768
    // -----------------------------------------------------------------------

    private fun bitRev7(x: Int): Int {
        var v = x
        var r = 0
        for (i in 0 until 7) {
            r = (r shl 1) or (v and 1)
            v = v ushr 1
        }
        return r
    }

    private fun modPow(base: Int, exp: Int, mod: Int): Int {
        var b = base.toLong() % mod
        var e = exp
        var res = 1L
        while (e > 0) {
            if ((e and 1) != 0) res = (res * b) % mod
            b = (b * b) % mod
            e = e ushr 1
        }
        return res.toInt()
    }

    private val ZETAS = IntArray(128) { i -> modPow(17, bitRev7(i), MLKEM_Q) }
    private val BASE_GAMMAS = IntArray(128) { i -> modPow(17, 2 * bitRev7(i) + 1, MLKEM_Q) }
    private const val INV_128 = 3303

    private fun modQ(v: Int): Int {
        val r = v % MLKEM_Q
        return if (r < 0) r + MLKEM_Q else r
    }

    private fun ntt(poly: IntArray): IntArray {
        val f = poly.copyOf()
        var idx = 1
        var len = 128
        while (len >= 2) {
            var start = 0
            while (start < 256) {
                val zeta = ZETAS[idx++]
                for (j in start until start + len) {
                    val t = (zeta * f[j + len]) % MLKEM_Q
                    f[j + len] = modQ(f[j] - t)
                    f[j] = modQ(f[j] + t)
                }
                start += 2 * len
            }
            len = len ushr 1
        }
        return f
    }

    private fun invNtt(polyHat: IntArray): IntArray {
        val f = polyHat.copyOf()
        var idx = 127
        var len = 2
        while (len <= 128) {
            var start = 0
            while (start < 256) {
                val zeta = ZETAS[idx--]
                for (j in start until start + len) {
                    val t = f[j]
                    f[j] = modQ(t + f[j + len])
                    f[j + len] = (zeta * modQ(f[j + len] - t)) % MLKEM_Q
                }
                start += 2 * len
            }
            len = len shl 1
        }
        for (i in 0 until 256) {
            f[i] = (f[i] * INV_128) % MLKEM_Q
        }
        return f
    }

    private fun mulNtts(f: IntArray, g: IntArray): IntArray {
        val out = IntArray(256)
        for (i in 0 until 128) {
            val a0 = f[2 * i]
            val a1 = f[2 * i + 1]
            val b0 = g[2 * i]
            val b1 = g[2 * i + 1]
            val gam = BASE_GAMMAS[i]
            val a1b1 = (a1 * b1) % MLKEM_Q
            out[2 * i] = (a0 * b0 + a1b1 * gam) % MLKEM_Q
            out[2 * i + 1] = (a0 * b1 + a1 * b0) % MLKEM_Q
        }
        return out
    }

    private fun polyAdd(a: IntArray, b: IntArray): IntArray =
        IntArray(256) { i -> modQ(a[i] + b[i]) }

    private fun polySub(a: IntArray, b: IntArray): IntArray =
        IntArray(256) { i -> modQ(a[i] - b[i]) }

    private fun compress(x: Int, d: Int): Int =
        ((((x.toLong() shl d) + 1664L) / MLKEM_Q.toLong()).toInt()) and ((1 shl d) - 1)

    private fun decompress(y: Int, d: Int): Int =
        ((y.toLong() * MLKEM_Q.toLong() + (1L shl (d - 1))) ushr d).toInt()

    private fun byteEncode(coeffs: IntArray, d: Int): ByteArray {
        val buf = ByteArray(32 * d)
        val mask = (1 shl d) - 1
        var bitPos = 0
        for (i in 0 until 256) {
            val v = coeffs[i] and mask
            for (b in 0 until d) {
                if (((v ushr b) and 1) != 0) {
                    val byteIdx = bitPos ushr 3
                    buf[byteIdx] = (buf[byteIdx].toInt() or (1 shl (bitPos and 7))).toByte()
                }
                bitPos++
            }
        }
        return buf
    }

    private fun byteDecode(data: ByteArray, offset: Int, d: Int, checkQ: Boolean = false): IntArray {
        val coeffs = IntArray(256)
        var bitPos = 0
        for (i in 0 until 256) {
            var v = 0
            for (b in 0 until d) {
                val byteIdx = offset + (bitPos ushr 3)
                val bit = (data[byteIdx].toInt() ushr (bitPos and 7)) and 1
                v = v or (bit shl b)
                bitPos++
            }
            if (checkQ && v >= MLKEM_Q) {
                throw IllegalArgumentException("Invalid ML-KEM-768 coefficient >= 3329")
            }
            coeffs[i] = if (d < 12) v else (v % MLKEM_Q)
        }
        return coeffs
    }

    private fun sampleNtt(rho: ByteArray, jByte: Int, iByte: Int): IntArray {
        val seed = ByteArray(rho.size + 2)
        System.arraycopy(rho, 0, seed, 0, rho.size)
        seed[rho.size] = jByte.toByte()
        seed[rho.size + 1] = iByte.toByte()
        var stream = shake128(seed, 840)
        val a = IntArray(256)
        var idx = 0
        var p = 0
        while (idx < 256) {
            if (p + 3 > stream.size) {
                stream = shake128(seed, stream.size + 256)
            }
            val b0 = stream[p].toInt() and 0xFF
            val b1 = stream[p + 1].toInt() and 0xFF
            val b2 = stream[p + 2].toInt() and 0xFF
            p += 3
            val d1 = b0 + 256 * (b1 and 0x0F)
            val d2 = (b1 ushr 4) + 16 * b2
            if (d1 < MLKEM_Q) a[idx++] = d1
            if (d2 < MLKEM_Q && idx < 256) a[idx++] = d2
        }
        return a
    }

    private fun sampleCbdEta2(sigma: ByteArray, nonce: Int): IntArray {
        val input = ByteArray(sigma.size + 1)
        System.arraycopy(sigma, 0, input, 0, sigma.size)
        input[sigma.size] = nonce.toByte()
        val b = shake256(input, 128)
        val f = IntArray(256)
        for (i in 0 until 256) {
            val bitOff = 4 * i
            val nibble = ((b[bitOff ushr 3].toInt() and 0xFF) ushr (bitOff and 7)) and 0x0F
            val x = (nibble and 1) + ((nibble ushr 1) and 1)
            val y = ((nibble ushr 2) and 1) + ((nibble ushr 3) and 1)
            f[i] = modQ(x - y)
        }
        return f
    }

    private fun kpkeKeyGen(d: ByteArray): Pair<ByteArray, ByteArray> {
        val dWithK = ByteArray(d.size + 1)
        System.arraycopy(d, 0, dWithK, 0, d.size)
        dWithK[d.size] = MLKEM_K.toByte()
        val gOut = sha3_512(dWithK)
        val rho = gOut.copyOfRange(0, 32)
        val sigma = gOut.copyOfRange(32, 64)

        var nonce = 0
        val s = Array(MLKEM_K) { ntt(sampleCbdEta2(sigma, nonce++)) }
        val e = Array(MLKEM_K) { ntt(sampleCbdEta2(sigma, nonce++)) }
        val ek = ByteArray(MLKEM_EK_BYTES)
        val dk = ByteArray(384 * MLKEM_K)

        for (i in 0 until MLKEM_K) {
            var acc = IntArray(256)
            for (j in 0 until MLKEM_K) {
                val aij = sampleNtt(rho, j, i)
                acc = polyAdd(acc, mulNtts(aij, s[j]))
            }
            val ti = polyAdd(acc, e[i])
            System.arraycopy(byteEncode(ti, 12), 0, ek, 384 * i, 384)
            System.arraycopy(byteEncode(s[i], 12), 0, dk, 384 * i, 384)
        }
        System.arraycopy(rho, 0, ek, 384 * MLKEM_K, 32)
        return ek to dk
    }

    private fun kpkeEncrypt(ek: ByteArray, m: ByteArray, r: ByteArray): ByteArray {
        require(ek.size == MLKEM_EK_BYTES) { "Invalid ek size: ${ek.size}" }
        val tHat = Array(MLKEM_K) { i -> byteDecode(ek, 384 * i, 12, checkQ = true) }
        val rho = ek.copyOfRange(384 * MLKEM_K, MLKEM_EK_BYTES)
        var nonce = 0
        val yVec = Array(MLKEM_K) { ntt(sampleCbdEta2(r, nonce++)) }
        val e1 = Array(MLKEM_K) { sampleCbdEta2(r, nonce++) }
        val e2 = sampleCbdEta2(r, nonce)

        val out = ByteArray(MLKEM_CT_BYTES)
        for (i in 0 until MLKEM_K) {
            var acc = IntArray(256)
            for (j in 0 until MLKEM_K) {
                val aji = sampleNtt(rho, i, j) // A^T[i,j] = A[j,i]
                acc = polyAdd(acc, mulNtts(aji, yVec[j]))
            }
            val ui = polyAdd(invNtt(acc), e1[i])
            val compU = IntArray(256) { idx -> compress(ui[idx], MLKEM_DU) }
            System.arraycopy(byteEncode(compU, MLKEM_DU), 0, out, 320 * i, 320)
        }

        val muBits = byteDecode(m, 0, 1)
        val mu = IntArray(256) { idx -> decompress(muBits[idx], 1) }
        var wAcc = IntArray(256)
        for (i in 0 until MLKEM_K) {
            wAcc = polyAdd(wAcc, mulNtts(tHat[i], yVec[i]))
        }
        val v = polyAdd(polyAdd(invNtt(wAcc), e2), mu)
        val compV = IntArray(256) { idx -> compress(v[idx], MLKEM_DV) }
        System.arraycopy(byteEncode(compV, MLKEM_DV), 0, out, 320 * MLKEM_K, 128)
        return out
    }

    private fun kpkeDecrypt(dkPke: ByteArray, ct: ByteArray): ByteArray {
        require(ct.size == MLKEM_CT_BYTES) { "Invalid ct size: ${ct.size}" }
        val uVec = Array(MLKEM_K) { i ->
            val dec = byteDecode(ct, 320 * i, MLKEM_DU)
            IntArray(256) { idx -> decompress(dec[idx], MLKEM_DU) }
        }
        val vDec = byteDecode(ct, 320 * MLKEM_K, MLKEM_DV)
        val vPoly = IntArray(256) { idx -> decompress(vDec[idx], MLKEM_DV) }
        val sHat = Array(MLKEM_K) { i -> byteDecode(dkPke, 384 * i, 12) }

        var acc = IntArray(256)
        for (i in 0 until MLKEM_K) {
            acc = polyAdd(acc, mulNtts(sHat[i], ntt(uVec[i])))
        }
        val w = polySub(vPoly, invNtt(acc))
        val bits = IntArray(256) { idx -> compress(w[idx], 1) }
        return byteEncode(bits, 1)
    }

    internal fun mlkem768KeyGenInternal(d: ByteArray, z: ByteArray): Pair<ByteArray, ByteArray> {
        val (ekPke, dkPke) = kpkeKeyGen(d)
        val hEk = sha3_256(ekPke)
        val dk = ByteArray(MLKEM_DK_BYTES)
        System.arraycopy(dkPke, 0, dk, 0, 384 * MLKEM_K)
        System.arraycopy(ekPke, 0, dk, 384 * MLKEM_K, MLKEM_EK_BYTES)
        System.arraycopy(hEk, 0, dk, 768 * MLKEM_K + 32, 32)
        System.arraycopy(z, 0, dk, 768 * MLKEM_K + 64, 32)
        return ekPke to dk
    }

    internal fun mlkem768EncapsInternal(ek: ByteArray, m: ByteArray): Pair<ByteArray, ByteArray> {
        val hEk = sha3_256(ek)
        val krInput = ByteArray(m.size + hEk.size)
        System.arraycopy(m, 0, krInput, 0, m.size)
        System.arraycopy(hEk, 0, krInput, m.size, hEk.size)
        val kr = sha3_512(krInput)
        val kShared = kr.copyOfRange(0, 32)
        val r = kr.copyOfRange(32, 64)
        val ct = kpkeEncrypt(ek, m, r)
        return kShared to ct
    }

    internal fun mlkem768DecapsInternal(dk: ByteArray, ct: ByteArray): ByteArray {
        require(dk.size == MLKEM_DK_BYTES && ct.size == MLKEM_CT_BYTES) {
            "Invalid ML-KEM-768 dk or ct size"
        }
        val dkPke = dk.copyOfRange(0, 384 * MLKEM_K)
        val ekPke = dk.copyOfRange(384 * MLKEM_K, 768 * MLKEM_K + 32)
        val hEk = dk.copyOfRange(768 * MLKEM_K + 32, 768 * MLKEM_K + 64)
        val z = dk.copyOfRange(768 * MLKEM_K + 64, MLKEM_DK_BYTES)

        val mPrime = kpkeDecrypt(dkPke, ct)
        val krInput = ByteArray(mPrime.size + hEk.size)
        System.arraycopy(mPrime, 0, krInput, 0, mPrime.size)
        System.arraycopy(hEk, 0, krInput, mPrime.size, hEk.size)
        val kr = sha3_512(krInput)
        val kPrime = kr.copyOfRange(0, 32)
        val rPrime = kr.copyOfRange(32, 64)

        val zCt = ByteArray(z.size + ct.size)
        System.arraycopy(z, 0, zCt, 0, z.size)
        System.arraycopy(ct, 0, zCt, z.size, ct.size)
        val kBar = shake256(zCt, 32)
        val cPrime = kpkeEncrypt(ekPke, mPrime, rPrime)

        return if (MessageDigest.isEqual(cPrime, ct)) {
            Arrays.fill(kBar, 0.toByte())
            kPrime
        } else {
            Arrays.fill(kPrime, 0.toByte())
            kBar
        }
    }

    // -----------------------------------------------------------------------
    // IETF X-Wing Hybrid KEM (ML-KEM-768 + X25519)
    // -----------------------------------------------------------------------

    private data class ExpandedXWingSecret(
        val dkM: ByteArray,
        val skX: ByteArray,
        val pkX: ByteArray,
        val pk: ByteArray
    )

    private fun expandSeed(skSeed: ByteArray): ExpandedXWingSecret {
        require(skSeed.size == XWING_SK_SEED_BYTES) { "X-Wing secret seed must be 32 bytes" }
        val expanded = shake256(skSeed, 96)
        try {
            val d = expanded.copyOfRange(0, 32)
            val z = expanded.copyOfRange(32, 64)
            val skX = expanded.copyOfRange(64, 96)
            val (ekM, dkM) = mlkem768KeyGenInternal(d, z)
            val pkX = x25519(skX, X25519_BASEPOINT)
            val pk = ByteArray(XWING_PK_BYTES)
            System.arraycopy(ekM, 0, pk, 0, MLKEM_EK_BYTES)
            System.arraycopy(pkX, 0, pk, MLKEM_EK_BYTES, 32)
            return ExpandedXWingSecret(dkM, skX, pkX, pk)
        } finally {
            Arrays.fill(expanded, 0.toByte())
        }
    }

    fun generateKeyPair(seed: ByteArray? = null): XWingKeyPair {
        val sk = if (seed != null) {
            require(seed.size == XWING_SK_SEED_BYTES) { "Seed must be 32 bytes" }
            seed.copyOf()
        } else {
            ByteArray(XWING_SK_SEED_BYTES).also { secureRandom.nextBytes(it) }
        }
        val expanded = expandSeed(sk)
        Arrays.fill(expanded.dkM, 0.toByte())
        Arrays.fill(expanded.skX, 0.toByte())
        return XWingKeyPair(publicKey = expanded.pk, secretSeed = sk)
    }

    private fun xwingCombiner(ssM: ByteArray, ssX: ByteArray, ctX: ByteArray, pkX: ByteArray): ByteArray {
        val input = ByteArray(ssM.size + ssX.size + ctX.size + pkX.size + XWING_LABEL.size)
        var off = 0
        System.arraycopy(ssM, 0, input, off, ssM.size); off += ssM.size
        System.arraycopy(ssX, 0, input, off, ssX.size); off += ssX.size
        System.arraycopy(ctX, 0, input, off, ctX.size); off += ctX.size
        System.arraycopy(pkX, 0, input, off, pkX.size); off += pkX.size
        System.arraycopy(XWING_LABEL, 0, input, off, XWING_LABEL.size)
        return try {
            sha3_256(input)
        } finally {
            Arrays.fill(input, 0.toByte())
        }
    }

    private fun isAllZero32(arr: ByteArray): Boolean {
        var diff = 0
        for (b in arr) diff = diff or (b.toInt() and 0xFF)
        return diff == 0
    }

    fun encapsulate(publicKey: ByteArray, eseed64: ByteArray? = null): XWingEncapsulation {
        require(publicKey.size == XWING_PK_BYTES) {
            "Неверная длина публичного ключа X-Wing: ${publicKey.size}"
        }
        val ekM = publicKey.copyOfRange(0, MLKEM_EK_BYTES)
        val pkX = publicKey.copyOfRange(MLKEM_EK_BYTES, XWING_PK_BYTES)
        val seed = if (eseed64 != null) {
            require(eseed64.size == 64) { "Encapsulation seed must be 64 bytes" }
            eseed64.copyOf()
        } else {
            ByteArray(64).also { secureRandom.nextBytes(it) }
        }
        val m = seed.copyOfRange(0, 32)
        val ekX = seed.copyOfRange(32, 64)
        var ssM = ByteArray(0)
        var ssX = ByteArray(0)
        return try {
            val ctX = x25519(ekX, X25519_BASEPOINT)
            ssX = x25519(ekX, pkX)
            if (isAllZero32(ssX)) {
                throw IllegalArgumentException("Отклонён вырожденный X25519-ключ")
            }
            val (kemSecret, ctM) = mlkem768EncapsInternal(ekM, m)
            ssM = kemSecret
            val ct = ByteArray(XWING_CT_BYTES)
            System.arraycopy(ctM, 0, ct, 0, MLKEM_CT_BYTES)
            System.arraycopy(ctX, 0, ct, MLKEM_CT_BYTES, 32)
            val shared = xwingCombiner(ssM, ssX, ctX, pkX)
            XWingEncapsulation(sharedSecret = shared, ciphertext = ct)
        } finally {
            Arrays.fill(seed, 0.toByte())
            Arrays.fill(m, 0.toByte())
            Arrays.fill(ekX, 0.toByte())
            Arrays.fill(ssM, 0.toByte())
            Arrays.fill(ssX, 0.toByte())
        }
    }

    fun decapsulate(ciphertext: ByteArray, secretSeed: ByteArray): ByteArray {
        require(ciphertext.size == XWING_CT_BYTES) {
            "Неверная длина шифротекста X-Wing: ${ciphertext.size}"
        }
        val exp = expandSeed(secretSeed)
        var ssM = ByteArray(0)
        var ssX = ByteArray(0)
        return try {
            val ctM = ciphertext.copyOfRange(0, MLKEM_CT_BYTES)
            val ctX = ciphertext.copyOfRange(MLKEM_CT_BYTES, XWING_CT_BYTES)
            ssM = mlkem768DecapsInternal(exp.dkM, ctM)
            ssX = x25519(exp.skX, ctX)
            if (isAllZero32(ssX)) {
                throw IllegalArgumentException("Отклонён вырожденный X25519-шифротекст")
            }
            xwingCombiner(ssM, ssX, ctX, exp.pkX)
        } finally {
            Arrays.fill(exp.dkM, 0.toByte())
            Arrays.fill(exp.skX, 0.toByte())
            Arrays.fill(ssM, 0.toByte())
            Arrays.fill(ssX, 0.toByte())
        }
    }

    fun fingerprintPkBytes(publicKey: ByteArray): ByteArray {
        val domain = "zver-xwing-pk:".toByteArray(Charsets.US_ASCII)
        val input = ByteArray(domain.size + publicKey.size)
        System.arraycopy(domain, 0, input, 0, domain.size)
        System.arraycopy(publicKey, 0, input, domain.size, publicKey.size)
        return sha3_256(input).copyOfRange(0, 8)
    }

    fun fingerprintPkHex(publicKey: ByteArray): String =
        fingerprintPkBytes(publicKey).joinToString("") { "%02x".format(it) }

    fun encodePublicKey(publicKey: ByteArray): String {
        require(publicKey.size == XWING_PK_BYTES)
        return XWING_PK_PREFIX + Base64.encodeToString(
            publicKey,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }

    fun decodePublicKey(encoded: String): ByteArray {
        val trimmed = encoded.trim()
        val body = if (trimmed.startsWith(XWING_PK_PREFIX)) {
            trimmed.substring(XWING_PK_PREFIX.length)
        } else {
            trimmed
        }
        val raw = Base64.decode(body, Base64.URL_SAFE or Base64.NO_WRAP)
        require(raw.size == XWING_PK_BYTES) {
            "Ожидался ключ X-Wing (1216 Б), получено ${raw.size} Б"
        }
        return raw
    }

    fun encodeSecretSeed(seed: ByteArray): String {
        require(seed.size == XWING_SK_SEED_BYTES)
        return XWING_SK_PREFIX + Base64.encodeToString(
            seed,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
    }

    fun decodeSecretSeed(encoded: String): ByteArray {
        val trimmed = encoded.trim()
        val body = if (trimmed.startsWith(XWING_SK_PREFIX)) {
            trimmed.substring(XWING_SK_PREFIX.length)
        } else {
            trimmed
        }
        val raw = Base64.decode(body, Base64.URL_SAFE or Base64.NO_WRAP)
        require(raw.size == XWING_SK_SEED_BYTES) {
            "Ожидался секретный ключ X-Wing (32 Б), получено ${raw.size} Б"
        }
        return raw
    }
}
