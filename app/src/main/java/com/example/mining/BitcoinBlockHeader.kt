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
}
