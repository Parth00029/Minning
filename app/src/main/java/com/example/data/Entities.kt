package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pool_configs")
data class PoolConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val host: String,
    val port: Int,
    val useTls: Boolean = false,
    val workerUsername: String,
    val payoutMethod: String = "ONCHAIN", // "ONCHAIN", "LIGHTNING", "HYBRID"
    val minPayoutSats: Long = 0L, // 0 means unknown/not yet specified by user
    val rewardMethod: String = "FPPS / PPLNS",
    val supportsLightning: Boolean = false,
    val lastConnectedAtMs: Long? = null,
    val notes: String = ""
)

@Entity(tableName = "mining_sessions")
data class MiningSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val poolId: Long,
    val poolName: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val totalHashes: Long = 0L,
    val acceptedShares: Int = 0,
    val rejectedShares: Int = 0,
    val staleShares: Int = 0,
    val peakHashrateHs: Double = 0.0,
    val avgHashrateHs: Double = 0.0,
    val exitReason: String = "Running"
)

@Entity(tableName = "share_records")
data class ShareRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val poolName: String,
    val jobId: String,
    val nonceHex: String,
    val displayHashHex: String,
    val poolDifficulty: Double,
    val actualDifficulty: Double,
    val status: String, // "ACCEPTED", "REJECTED", "STALE"
    val reason: String? = null,
    val latencyMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "hashrate_samples")
data class HashrateSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val hashrateHs: Double,
    val temperatureCelsius: Float? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "earnings_records")
data class EarningsRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val poolName: String,
    val amountSats: Long,
    val status: String, // "PENDING", "WITHDRAWABLE"
    val sourceNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "payout_records")
data class PayoutRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val poolName: String,
    val amountSats: Long,
    val rail: String, // "ONCHAIN" or "LIGHTNING"
    val destination: String,
    val txid: String = "",
    val status: String = "PENDING", // "PENDING", "CONFIRMED", "FAILED"
    val verifiedOnChain: Boolean = false,
    val verificationNote: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val activePoolId: Long? = null,
    val onChainAddress: String = "",
    val lightningDestination: String = "",
    val workerIdentifier: String = "",
    val cpuLimitPercent: Int = 50,
    val threadCount: Int = 1,
    val thermalLimitCelsius: Int = 44,
    val idleOnlyMode: Boolean = false,
    val chargingOnlyMode: Boolean = false,
    val autoResumeOnReconnect: Boolean = true,
    val backgroundServiceEnabled: Boolean = true
)
