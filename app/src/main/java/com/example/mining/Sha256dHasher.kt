package com.example.mining

import java.security.MessageDigest

/**
 * Pure-Kotlin SHA-256d implementation with midstate caching for the first 64 bytes of an
 * 80-byte Bitcoin block header. Avoids per-nonce MessageDigest allocations while producing
 * bit-identical outputs to standard SHA-256d.
 */
object Sha256dHasher {

    private val IV = intArrayOf(
        0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6,
        0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19
    )

    private val K = intArrayOf(
        0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
        -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
        -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
        -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0x0bf1ca7b, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e
    )

    /** Standard double SHA-256 via JDK MessageDigest for coinbase, merkle roots, and checksums. */
    fun doubleSha256(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val first = md.digest(data)
        md.reset()
        return md.digest(first)
    }

    /**
     * Thread-local scratchpad for high-throughput nonce scanning using a precomputed midstate.
     */
    class HeaderHasher {
        private val midstate = IntArray(8)
        private val w1 = IntArray(64)
        private val w2 = IntArray(64)
        private val state1 = IntArray(8)
        private val state2 = IntArray(8)

        // Constant words for block 2 of an 80-byte SHA-256 input (bytes 64..79 + padding + bitlen 640)
        private var tail0 = 0
        private var tail1 = 0
        private var tail2 = 0

        /**
         * Precomputes the SHA-256 midstate from bytes 0..63 of an 80-byte Bitcoin header and stores
         * bytes 64..75 (merkle tail, ntime, nbits). Nonce sits in bytes 76..79.
         */
        fun prepareHeader(header80: ByteArray) {
            require(header80.size == 80) { "Bitcoin block header must be exactly 80 bytes" }
            val block0 = IntArray(64)
            for (i in 0 until 16) {
                block0[i] = HexUtils.readUInt32BE(header80, i * 4)
            }
            System.arraycopy(IV, 0, midstate, 0, 8)
            compress(midstate, block0)

            tail0 = HexUtils.readUInt32BE(header80, 64)
            tail1 = HexUtils.readUInt32BE(header80, 68)
            tail2 = HexUtils.readUInt32BE(header80, 72)

            // Pre-fill constant padding for block 2 (total length = 80 bytes = 640 bits = 0x280)
            w1[4] = -0x80000000 // 0x80000000
            for (i in 5 until 15) w1[i] = 0
            w1[15] = 640

            // Pre-fill constant padding for second SHA-256 round (total length = 32 bytes = 256 bits)
            w2[8] = -0x80000000 // 0x80000000
            for (i in 9 until 15) w2[i] = 0
            w2[15] = 256
        }

        /**
         * Computes double-SHA-256 of the prepared 80-byte header with the supplied nonce written
         * in little-endian header byte order, storing the 32-byte result in `out32`.
         */
        fun hashWithNonce(nonce: Int, out32: ByteArray) {
            // Convert little-endian header bytes for nonce into big-endian SHA-256 word
            val nonceWordBE = ((nonce and 0xFF) shl 24) or
                (((nonce ushr 8) and 0xFF) shl 16) or
                (((nonce ushr 16) and 0xFF) shl 8) or
                ((nonce ushr 24) and 0xFF)

            w1[0] = tail0
            w1[1] = tail1
            w1[2] = tail2
            w1[3] = nonceWordBE

            System.arraycopy(midstate, 0, state1, 0, 8)
            compress(state1, w1)

            // Feed first digest words directly into second SHA-256 block
            w2[0] = state1[0]
            w2[1] = state1[1]
            w2[2] = state1[2]
            w2[3] = state1[3]
            w2[4] = state1[4]
            w2[5] = state1[5]
            w2[6] = state1[6]
            w2[7] = state1[7]

            System.arraycopy(IV, 0, state2, 0, 8)
            compress(state2, w2)

            for (i in 0 until 8) {
                HexUtils.writeUInt32BE(out32, i * 4, state2[i])
            }
        }
    }

    private fun compress(state: IntArray, w: IntArray) {
        for (i in 16 until 64) {
            val w15 = w[i - 15]
            val s0 = (w15 ushr 7 or (w15 shl 25)) xor (w15 ushr 18 or (w15 shl 14)) xor (w15 ushr 3)
            val w2 = w[i - 2]
            val s1 = (w2 ushr 17 or (w2 shl 15)) xor (w2 ushr 19 or (w2 shl 13)) xor (w2 ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }

        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]

        for (i in 0 until 64) {
            val s1 = (e ushr 6 or (e shl 26)) xor (e ushr 11 or (e shl 21)) xor (e ushr 25 or (e shl 7))
            val ch = (e and f) xor (e.inv() and g)
            val temp1 = h + s1 + ch + K[i] + w[i]
            val s0 = (a ushr 2 or (a shl 30)) xor (a ushr 13 or (a shl 19)) xor (a ushr 22 or (a shl 10))
            val maj = (a and b) xor (a and c) xor (b and c)
            val temp2 = s0 + maj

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

    /**
     * Verifies our midstate SHA-256d engine against the official Bitcoin Genesis Block (#0)
     * header and expected display hash.
     */
    fun runGenesisBlockSelfTest(): SelfTestResult {
        val startNs = System.nanoTime()
        // Bitcoin Genesis Block #0 (2009-01-03):
        val versionLE = HexUtils.reverseBytes(HexUtils.hexToBytes("00000001"))
        val prevHashLE = ByteArray(32)
        val merkleRootLE = HexUtils.reverseBytes(
            HexUtils.hexToBytes("4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b")
        )
        val timeLE = HexUtils.reverseBytes(HexUtils.hexToBytes("495fab29")) // 1231006505
        val bitsLE = HexUtils.reverseBytes(HexUtils.hexToBytes("1d00ffff"))
        val nonce = 2083236893 // 0x7c2bac1d
        val nonceLE = ByteArray(4)
        HexUtils.writeUInt32LE(nonceLE, 0, nonce)

        val header80 = ByteArray(80)
        System.arraycopy(versionLE, 0, header80, 0, 4)
        System.arraycopy(prevHashLE, 0, header80, 4, 32)
        System.arraycopy(merkleRootLE, 0, header80, 36, 32)
        System.arraycopy(timeLE, 0, header80, 68, 4)
        System.arraycopy(bitsLE, 0, header80, 72, 4)
        System.arraycopy(nonceLE, 0, header80, 76, 4)

        val hasher = HeaderHasher()
        hasher.prepareHeader(header80)
        val digestLE = ByteArray(32)
        hasher.hashWithNonce(nonce, digestLE)

        val computedDisplayHash = HexUtils.bytesToHex(HexUtils.reverseBytes(digestLE))
        val expectedDisplayHash = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f"
        val referenceHash = HexUtils.bytesToHex(HexUtils.reverseBytes(doubleSha256(header80)))
        val genesisTarget = DifficultyTarget.compactBitsToTargetBytesBE("1d00ffff")
        val targetPassed = DifficultyTarget.meetsTargetLE(digestLE, genesisTarget)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        val passed = computedDisplayHash == expectedDisplayHash &&
            referenceHash == expectedDisplayHash &&
            targetPassed

        return SelfTestResult(
            passed = passed,
            expectedHash = expectedDisplayHash,
            computedHash = computedDisplayHash,
            referenceMatch = referenceHash == expectedDisplayHash,
            targetCheckPassed = targetPassed,
            durationMs = elapsedMs,
            timestampMs = System.currentTimeMillis()
        )
    }
}
