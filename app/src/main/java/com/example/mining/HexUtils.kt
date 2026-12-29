package com.example.mining

/**
 * Pure Kotlin hex encoding, decoding, and Bitcoin byte-order helpers.
 * No external dependencies so all engine code is independently testable on the JVM.
 */
object HexUtils {
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex string must have even length (got ${clean.length})" }
        val result = ByteArray(clean.length / 2)
        var i = 0
        while (i < clean.length) {
            val hi = hexDigitValue(clean[i])
            val lo = hexDigitValue(clean[i + 1])
            result[i / 2] = ((hi shl 4) or lo).toByte()
            i += 2
        }
        return result
    }

    fun bytesToHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }

    fun reverseBytes(input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        for (i in input.indices) {
            out[i] = input[input.size - 1 - i]
        }
        return out
    }

    /**
     * Stratum V1 encodes prevhash as eight 4-byte little-endian words that must each be
     * byte-swapped into internal little-endian header order.
     */
    fun swapEndianWords4(bytes: ByteArray): ByteArray {
        require(bytes.size % 4 == 0) { "Input length must be a multiple of 4 (got ${bytes.size})" }
        val out = ByteArray(bytes.size)
        var i = 0
        while (i < bytes.size) {
            out[i] = bytes[i + 3]
            out[i + 1] = bytes[i + 2]
            out[i + 2] = bytes[i + 1]
            out[i + 3] = bytes[i]
            i += 4
        }
        return out
    }

    fun writeUInt32LE(dest: ByteArray, offset: Int, value: Int) {
        dest[offset] = (value and 0xFF).toByte()
        dest[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        dest[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        dest[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    fun readUInt32BE(src: ByteArray, offset: Int): Int {
        return ((src[offset].toInt() and 0xFF) shl 24) or
            ((src[offset + 1].toInt() and 0xFF) shl 16) or
            ((src[offset + 2].toInt() and 0xFF) shl 8) or
            (src[offset + 3].toInt() and 0xFF)
    }

    fun writeUInt32BE(dest: ByteArray, offset: Int, value: Int) {
        dest[offset] = ((value ushr 24) and 0xFF).toByte()
        dest[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        dest[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        dest[offset + 3] = (value and 0xFF).toByte()
    }

    /** Formats a 32-bit unsigned integer as an 8-char lowercase hex string (big-endian bytes). */
    fun uint32ToHexBE(value: Int): String {
        val b = ByteArray(4)
        writeUInt32BE(b, 0, value)
        return bytesToHex(b)
    }

    /** Encodes an extranonce2 counter as fixed-length little-endian hex bytes (1..16 bytes). */
    fun encodeExtranonce2(counter: Long, sizeBytes: Int): String {
        val safeSize = sizeBytes.coerceIn(1, 16)
        val out = ByteArray(safeSize)
        var v = counter
        val copyLen = safeSize.coerceAtMost(8)
        for (i in 0 until copyLen) {
            out[i] = (v and 0xFF).toByte()
            v = v ushr 8
        }
        return bytesToHex(out)
    }

    /**
     * Validates and normalizes a hexadecimal string.
     * Strips surrounding whitespace and an optional leading `0x`/`0X` prefix.
     * When [padOddLength] is true, an odd-length hex string is left-padded with a single `'0'`
     * so pools that drop a leading nibble can still decode cleanly to whole bytes.
     * Returns lowercase hex or null if invalid.
     */
    fun normalizeHexString(raw: String, padOddLength: Boolean = false): String? {
        var s = raw.trim()
        if (s.startsWith("0x", ignoreCase = true)) {
            s = s.substring(2)
        }
        if (s.isEmpty()) return null
        if (!s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        if (s.length % 2 != 0) {
            if (!padOddLength) return null
            s = "0$s"
        }
        return s.lowercase()
    }

    fun isValidHex(input: String, exactBytes: Int? = null): Boolean {
        val s = input.trim()
        if (s.isEmpty() || s.length % 2 != 0) return false
        if (exactBytes != null && s.length != exactBytes * 2) return false
        return s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }

    private fun hexDigitValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> throw IllegalArgumentException("Invalid hex character: $c")
    }
}
