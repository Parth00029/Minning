package com.example.mining

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Exact Bitcoin difficulty-to-target math and little-endian 256-bit hash comparison.
 * Never counts an ordinary hash attempt as a share; checks hash <= target byte-for-byte.
 */
object DifficultyTarget {
    /**
     * Bitcoin Difficulty 1 target (0x00000000FFFF0000...0000).
     */
    val DIFF_1_TARGET: BigInteger = BigInteger(
        "00000000FFFF0000000000000000000000000000000000000000000000000000",
        16
    )

    private val MAX_UINT256: BigInteger = BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE)

    /**
     * Computes a 32-byte big-endian target for a Stratum pool difficulty value.
     */
    fun difficultyToTargetBytesBE(difficulty: Double): ByteArray {
        val safeDiff = if (difficulty.isFinite() && difficulty > 0.0) difficulty else 1.0
        val diffBig = BigDecimal.valueOf(safeDiff)
        val raw = BigDecimal(DIFF_1_TARGET)
            .divide(diffBig, 0, RoundingMode.FLOOR)
            .toBigInteger()
            .coerceIn(BigInteger.ONE, MAX_UINT256)
        return bigIntegerTo32BytesBE(raw)
    }

    /**
     * Computes a 32-byte big-endian target from a Bitcoin block header compact `nBits` field.
     */
    fun compactBitsToTargetBytesBE(nBitsHex: String): ByteArray {
        val nBits = HexUtils.hexToBytes(nBitsHex)
        require(nBits.size == 4) { "nBits must be 4 bytes" }
        val exponent = nBits[0].toInt() and 0xFF
        val mantissa = ((nBits[1].toInt() and 0xFF) shl 16) or
            ((nBits[2].toInt() and 0xFF) shl 8) or
            (nBits[3].toInt() and 0xFF)
        val value = if (exponent <= 3) {
            BigInteger.valueOf((mantissa ushr (8 * (3 - exponent))).toLong())
        } else {
            BigInteger.valueOf(mantissa.toLong()).shiftLeft(8 * (exponent - 3))
        }
        return bigIntegerTo32BytesBE(value.coerceIn(BigInteger.ZERO, MAX_UINT256))
    }

    /**
     * Compares a raw double-SHA-256 digest (in internal little-endian order as produced by SHA-256d)
     * against a 32-byte big-endian target. Returns true iff hash <= target.
     */
    fun meetsTargetLE(hashLE: ByteArray, targetBE: ByteArray): Boolean {
        require(hashLE.size == 32 && targetBE.size == 32) {
            "Both hash and target must be 32 bytes"
        }
        // Reverse traversal compares hashLE as big-endian unsigned integer without allocating.
        for (i in 0 until 32) {
            val h = hashLE[31 - i].toInt() and 0xFF
            val t = targetBE[i].toInt() and 0xFF
            if (h < t) return true
            if (h > t) return false
        }
        return true
    }

    /**
     * Estimates the share difficulty of a given raw double-SHA-256 digest (little-endian).
     */
    fun hashDifficulty(hashLE: ByteArray): Double {
        val hashBE = HexUtils.reverseBytes(hashLE)
        val hashInt = BigInteger(1, hashBE)
        if (hashInt == BigInteger.ZERO) return Double.MAX_VALUE
        return BigDecimal(DIFF_1_TARGET)
            .divide(BigDecimal(hashInt), 6, RoundingMode.HALF_UP)
            .toDouble()
    }

    private fun bigIntegerTo32BytesBE(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        val out = ByteArray(32)
        if (raw.size >= 32) {
            System.arraycopy(raw, raw.size - 32, out, 0, 32)
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.size, raw.size)
        }
        return out
    }
}
