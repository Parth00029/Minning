package com.example.mining

enum class MiningStatus(val label: String) {
    DISCONNECTED("DISCONNECTED"),
    RECONNECTING("RECONNECTING"),
    AUTHENTICATING("AUTHENTICATING"),
    CONNECTED("CONNECTED"),
    MINING_ACTIVE("MINING ACTIVE"),
    PAUSED_THERMAL("PAUSED (THERMAL)"),
    PAUSED_IDLE("PAUSED (NOT IDLE)"),
    PAUSED_MANUAL("PAUSED")
}

data class MiningJob(
    val jobId: String,
    val prevHash: String,
    val coinb1: String,
    val coinb2: String,
    val merkleBranch: List<String>,
    val version: String,
    val nBits: String,
    val nTime: String,
    val cleanJobs: Boolean,
    val difficulty: Double,
    val extranonce1: String,
    val extranonce2Size: Int,
    val sessionEpoch: Long = 0L,
    val receivedAtMs: Long = System.currentTimeMillis()
)

data class FoundShare(
    val jobId: String,
    val extranonce2: String,
    val nTime: String,
    val nonceHex: String,
    val displayHashHex: String,
    val difficulty: Double,
    val actualShareDiff: Double,
    val sessionEpoch: Long = 0L,
    val foundAtMs: Long = System.currentTimeMillis()
)

data class HashratePoint(
    val timestampMs: Long,
    val hashrateHs: Double
)

data class SelfTestResult(
    val passed: Boolean,
    val expectedHash: String,
    val computedHash: String,
    val referenceMatch: Boolean,
    val targetCheckPassed: Boolean,
    val durationMs: Double,
    val timestampMs: Long
)

data class ProtocolLogEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: String, // "TX", "RX", "SYS", "ERR"
    val message: String
)

data class ShareSubmitResult(
    val share: FoundShare,
    val status: String, // "ACCEPTED", "REJECTED", "STALE"
    val reason: String? = null,
    val latencyMs: Long = 0L
)
