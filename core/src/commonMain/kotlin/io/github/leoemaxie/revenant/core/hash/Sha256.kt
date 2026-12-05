package io.github.leoemaxie.revenant.core.hash

/**
 * SHA-256 as specified in FIPS 180-4, written in common Kotlin so every target produces identical
 * hashes without a platform crypto dependency.
 *
 * Revenant uses the digest to recognise identical file contents, not for security.
 */
object Sha256 {
    private const val BLOCK_BYTES = 64
    private const val LENGTH_BYTES = 8
    private const val DIGEST_WORDS = 8
    private const val SCHEDULE_WORDS = 64
    private const val BYTE_MASK = 0xff
    private const val PADDING_MARKER: Byte = 0x80.toByte()
    private const val HEX_DIGITS = "0123456789abcdef"

    @Suppress("ktlint:standard:argument-list-wrapping")
    private val ROUND_CONSTANTS =
        longArrayOf(
            0x428a2f98L, 0x71374491L, 0xb5c0fbcfL, 0xe9b5dba5L, 0x3956c25bL, 0x59f111f1L, 0x923f82a4L, 0xab1c5ed5L,
            0xd807aa98L, 0x12835b01L, 0x243185beL, 0x550c7dc3L, 0x72be5d74L, 0x80deb1feL, 0x9bdc06a7L, 0xc19bf174L,
            0xe49b69c1L, 0xefbe4786L, 0x0fc19dc6L, 0x240ca1ccL, 0x2de92c6fL, 0x4a7484aaL, 0x5cb0a9dcL, 0x76f988daL,
            0x983e5152L, 0xa831c66dL, 0xb00327c8L, 0xbf597fc7L, 0xc6e00bf3L, 0xd5a79147L, 0x06ca6351L, 0x14292967L,
            0x27b70a85L, 0x2e1b2138L, 0x4d2c6dfcL, 0x53380d13L, 0x650a7354L, 0x766a0abbL, 0x81c2c92eL, 0x92722c85L,
            0xa2bfe8a1L, 0xa81a664bL, 0xc24b8b70L, 0xc76c51a3L, 0xd192e819L, 0xd6990624L, 0xf40e3585L, 0x106aa070L,
            0x19a4c116L, 0x1e376c08L, 0x2748774cL, 0x34b0bcb5L, 0x391c0cb3L, 0x4ed8aa4aL, 0x5b9cca4fL, 0x682e6ff3L,
            0x748f82eeL, 0x78a5636fL, 0x84c87814L, 0x8cc70208L, 0x90befffaL, 0xa4506cebL, 0xbef9a3f7L, 0xc67178f2L,
        ).toIntArray()

    @Suppress("ktlint:standard:argument-list-wrapping")
    private val INITIAL_STATE =
        longArrayOf(
            0x6a09e667L, 0xbb67ae85L, 0x3c6ef372L, 0xa54ff53aL, 0x510e527fL, 0x9b05688cL, 0x1f83d9abL, 0x5be0cd19L,
        ).toIntArray()

    private fun LongArray.toIntArray(): IntArray = IntArray(size) { this[it].toInt() }

    /** Returns the 32 byte digest of [input]. */
    fun digest(input: ByteArray): ByteArray {
        val state = INITIAL_STATE.copyOf()
        val schedule = IntArray(SCHEDULE_WORDS)
        val padded = pad(input)
        for (offset in padded.indices step BLOCK_BYTES) {
            compress(padded, offset, state, schedule)
        }
        val out = ByteArray(DIGEST_WORDS * Int.SIZE_BYTES)
        for (i in 0 until DIGEST_WORDS) {
            writeInt(out, i * Int.SIZE_BYTES, state[i])
        }
        return out
    }

    /** Returns the digest of [input] as 64 lower case hexadecimal characters. */
    fun hex(input: ByteArray): String =
        buildString(DIGEST_WORDS * Int.SIZE_BYTES * 2) {
            for (byte in digest(input)) {
                val value = byte.toInt() and BYTE_MASK
                append(HEX_DIGITS[value ushr 4])
                append(HEX_DIGITS[value and 0x0f])
            }
        }

    private fun pad(input: ByteArray): ByteArray {
        val bitLength = input.size.toLong() * Byte.SIZE_BITS
        val unpadded = input.size + 1 + LENGTH_BYTES
        val total = ((unpadded + BLOCK_BYTES - 1) / BLOCK_BYTES) * BLOCK_BYTES
        val padded = input.copyOf(total)
        padded[input.size] = PADDING_MARKER
        for (i in 0 until LENGTH_BYTES) {
            padded[total - 1 - i] = (bitLength ushr (i * Byte.SIZE_BITS)).toByte()
        }
        return padded
    }

    private fun compress(
        block: ByteArray,
        offset: Int,
        state: IntArray,
        w: IntArray,
    ) {
        for (t in 0 until 16) {
            w[t] = readInt(block, offset + t * Int.SIZE_BYTES)
        }
        for (t in 16 until SCHEDULE_WORDS) {
            val s0 = w[t - 15].rotateRight(7) xor w[t - 15].rotateRight(18) xor (w[t - 15] ushr 3)
            val s1 = w[t - 2].rotateRight(17) xor w[t - 2].rotateRight(19) xor (w[t - 2] ushr 10)
            w[t] = w[t - 16] + s0 + w[t - 7] + s1
        }

        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]

        for (t in 0 until SCHEDULE_WORDS) {
            val bigSigma1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val choose = (e and f) xor (e.inv() and g)
            val temp1 = h + bigSigma1 + choose + ROUND_CONSTANTS[t] + w[t]
            val bigSigma0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val majority = (a and b) xor (a and c) xor (b and c)
            val temp2 = bigSigma0 + majority
            h = g
            g = f
            f = e
            e = d + temp1
            d = c
            c = b
            b = a
            a = temp1 + temp2
        }

        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
        state[4] += e
        state[5] += f
        state[6] += g
        state[7] += h
    }

    private fun readInt(
        bytes: ByteArray,
        offset: Int,
    ): Int =
        (bytes[offset].toInt() and BYTE_MASK shl 24) or
            (bytes[offset + 1].toInt() and BYTE_MASK shl 16) or
            (bytes[offset + 2].toInt() and BYTE_MASK shl 8) or
            (bytes[offset + 3].toInt() and BYTE_MASK)

    private fun writeInt(
        bytes: ByteArray,
        offset: Int,
        value: Int,
    ) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }
}
