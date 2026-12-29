package com.example.mining

/**
 * Constructs valid 80-byte Bitcoin block headers and merkle roots from Stratum V1 job notifications.
 */
object BitcoinBlockHeader {

    /**
     * Computes the coinbase double-SHA-256 hash and walks `merkleBranch` to produce the
     * internal little-endian 32-byte Merkle root.
     */
    fun computeMerkleRootLE(
        coinb1Hex: String,
        extranonce1Hex: String,
        extranonce2Hex: String,
        coinb2Hex: String,
        merkleBranchHex: List<String>
    ): ByteArray {
        val coinbaseBytes = HexUtils.hexToBytes(coinb1Hex + extranonce1Hex + extranonce2Hex + coinb2Hex)
        var current = Sha256dHasher.doubleSha256(coinbaseBytes)
        val combined = ByteArray(64)
        for (branchHex in merkleBranchHex) {
            val branch = HexUtils.hexToBytes(branchHex)
            require(branch.size == 32) { "Merkle branch element must be 32 bytes" }
            System.arraycopy(current, 0, combined, 0, 32)
            System.arraycopy(branch, 0, combined, 32, 32)
            current = Sha256dHasher.doubleSha256(combined)
        }
        return current
    }

    /**
     * Assembles an 80-byte Bitcoin block header in wire order ready for SHA-256d hashing.
     */
    fun buildHeader80(
        versionHex: String,
        prevHashHex: String,
        merkleRootLE: ByteArray,
        nTimeHex: String,
        nBitsHex: String,
        nonce: Int = 0
    ): ByteArray {
        val versionBytes = HexUtils.reverseBytes(HexUtils.hexToBytes(versionHex))
        val prevHashBytes = HexUtils.swapEndianWords4(HexUtils.hexToBytes(prevHashHex))
        val nTimeBytes = HexUtils.reverseBytes(HexUtils.hexToBytes(nTimeHex))
        val nBitsBytes = HexUtils.reverseBytes(HexUtils.hexToBytes(nBitsHex))

        require(versionBytes.size == 4) { "version must be 4 bytes" }
        require(prevHashBytes.size == 32) { "prevhash must be 32 bytes" }
        require(merkleRootLE.size == 32) { "merkleRoot must be 32 bytes" }
        require(nTimeBytes.size == 4) { "ntime must be 4 bytes" }
        require(nBitsBytes.size == 4) { "nbits must be 4 bytes" }

        val header = ByteArray(80)
        System.arraycopy(versionBytes, 0, header, 0, 4)
        System.arraycopy(prevHashBytes, 0, header, 4, 32)
        System.arraycopy(merkleRootLE, 0, header, 36, 32)
        System.arraycopy(nTimeBytes, 0, header, 68, 4)
        System.arraycopy(nBitsBytes, 0, header, 72, 4)
        HexUtils.writeUInt32LE(header, 76, nonce)
        return header
    }

    /**
     * Validates every field required to construct a valid Bitcoin coinbase transaction, Merkle root,
     * and 80-byte block header. Returns null if valid, or a descriptive error reason otherwise.
     */
    fun validateJob(job: MiningJob): String? {
        if (job.jobId.isBlank() || job.jobId.length > 128) return "Invalid job_id"
        if (!HexUtils.isValidHex(job.prevHash, 32)) return "prevhash must be 32-byte hex"
        if (!HexUtils.isValidHex(job.coinb1)) return "coinb1 must be valid even-length hex"
        if (!HexUtils.isValidHex(job.coinb2)) return "coinb2 must be valid even-length hex"
        if (job.merkleBranch.any { !HexUtils.isValidHex(it, 32) }) {
            return "All merkle_branch elements must be 32-byte hex"
        }
        if (!HexUtils.isValidHex(job.version, 4)) return "version must be 4-byte hex"
        if (!HexUtils.isValidHex(job.nBits, 4)) return "nbits must be 4-byte hex"
        if (!HexUtils.isValidHex(job.nTime, 4)) return "ntime must be 4-byte hex"
        if (!HexUtils.isValidHex(job.extranonce1)) return "extranonce1 must be valid even-length hex"
        if (job.extranonce2Size !in 1..16) return "extranonce2_size must be between 1 and 16"
        if (!job.difficulty.isFinite() || job.difficulty <= 0.0) {
            return "difficulty must be positive and finite"
        }
        return null
    }
}
