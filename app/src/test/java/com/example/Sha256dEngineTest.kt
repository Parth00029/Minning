package com.example

import com.example.mining.BitcoinBlockHeader
import com.example.mining.DifficultyTarget
import com.example.mining.HexUtils
import com.example.mining.Sha256dHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Sha256dEngineTest {

    @Test
    fun `genesis block self test matches bitcoin mainnet vector`() {
        val result = Sha256dHasher.runGenesisBlockSelfTest()
        assertTrue("Expected genesis self-test to pass", result.passed)
        assertEquals(
            "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f",
            result.computedHash
        )
        assertTrue(result.referenceMatch)
        assertTrue(result.targetCheckPassed)
    }

    @Test
    fun `midstate hasher produces bit-identical output to MessageDigest for arbitrary nonce`() {
        val header = ByteArray(80) { i -> (i * 7 + 3).toByte() }
        val nonce = 0x12345678
        HexUtils.writeUInt32LE(header, 76, nonce)

        val expected = Sha256dHasher.doubleSha256(header)
        val hasher = Sha256dHasher.HeaderHasher()
        hasher.prepareHeader(header)
        val actual = ByteArray(32)
        hasher.hashWithNonce(nonce, actual)

        assertEquals(HexUtils.bytesToHex(expected), HexUtils.bytesToHex(actual))
    }

    @Test
    fun `difficulty 1 target matches compact bits 1d00ffff`() {
        val fromDiff = DifficultyTarget.difficultyToTargetBytesBE(1.0)
        val fromBits = DifficultyTarget.compactBitsToTargetBytesBE("1d00ffff")
        assertEquals(HexUtils.bytesToHex(fromBits), HexUtils.bytesToHex(fromDiff))
    }

    @Test
    fun `target comparator accepts valid hash and rejects high hash`() {
        val target = DifficultyTarget.difficultyToTargetBytesBE(1.0)
        val lowHashLE = ByteArray(32) { 0 } // 0 <= target
        val highHashLE = ByteArray(32) { 0xFF.toByte() } // MAX > target

        assertTrue(DifficultyTarget.meetsTargetLE(lowHashLE, target))
        assertFalse(DifficultyTarget.meetsTargetLE(highHashLE, target))
    }

    @Test
    fun `prevhash word swap reverses each 4-byte chunk`() {
        val input = HexUtils.hexToBytes("0102030405060708")
        val swapped = HexUtils.swapEndianWords4(input)
        assertEquals("0403020108070605", HexUtils.bytesToHex(swapped))
    }

    @Test
    fun `block header builder produces exactly 80 bytes`() {
        val merkle = BitcoinBlockHeader.computeMerkleRootLE(
            coinb1Hex = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff",
            extranonce1Hex = "deadbeef",
            extranonce2Hex = "00000001",
            coinb2Hex = "ffffffff0100f2052a01000000",
            merkleBranchHex = emptyList()
        )
        assertEquals(32, merkle.size)
        val header = BitcoinBlockHeader.buildHeader80(
            versionHex = "20000000",
            prevHashHex = "00".repeat(32),
            merkleRootLE = merkle,
            nTimeHex = "65000000",
            nBitsHex = "1d00ffff",
            nonce = 42
        )
        assertEquals(80, header.size)
    }

    @Test
    fun `validateJob rejects corrupted fields and accepts valid Stratum job`() {
        val valid = com.example.mining.MiningJob(
            jobId = "bf",
            prevHash = "aa".repeat(32),
            coinb1 = "01000000",
            coinb2 = "ffffffff",
            merkleBranch = listOf("bb".repeat(32)),
            version = "20000000",
            nBits = "1d00ffff",
            nTime = "65000000",
            cleanJobs = true,
            difficulty = 1024.0,
            extranonce1 = "08000002",
            extranonce2Size = 4,
            sessionEpoch = 1L
        )
        assertEquals(null, BitcoinBlockHeader.validateJob(valid))
        assertTrue(BitcoinBlockHeader.validateJob(valid.copy(prevHash = "bad")) != null)
        assertTrue(BitcoinBlockHeader.validateJob(valid.copy(extranonce1 = "xyz")) != null)
        assertTrue(BitcoinBlockHeader.validateJob(valid.copy(extranonce2Size = 0)) != null)
        assertTrue(BitcoinBlockHeader.validateJob(valid.copy(difficulty = 0.0)) != null)
        assertTrue(BitcoinBlockHeader.validateJob(valid.copy(merkleBranch = listOf("short"))) != null)
    }
}
