package com.example.data

import com.example.security.SecureCredentialStore
import kotlinx.coroutines.flow.Flow

/**
 * Single repository abstracting SQLite (Room) persistence and encrypted credential storage.
 * Does not seed any fake balances, transactions, or hardcoded pool credentials.
 */
class SatoshiMinerRepository(
    private val db: SatoshiMinerDatabase,
    private val credentialStore: SecureCredentialStore?
) {
    val pools: Flow<List<PoolConfigEntity>> = db.poolConfigDao().observeAll()
    val sessions: Flow<List<MiningSessionEntity>> = db.miningSessionDao().observeRecent()
    val shares: Flow<List<ShareRecordEntity>> = db.shareRecordDao().observeRecent()
    val acceptedSharesCount: Flow<Int> = db.shareRecordDao().observeAcceptedCount()
    val rejectedSharesCount: Flow<Int> = db.shareRecordDao().observeRejectedCount()
    val staleSharesCount: Flow<Int> = db.shareRecordDao().observeStaleCount()
    val lastAcceptedShareMs: Flow<Long?> = db.shareRecordDao().observeLastAcceptedTimestamp()
    val hashrateSamples: Flow<List<HashrateSampleEntity>> = db.hashrateSampleDao().observeRecent()
    val earnings: Flow<List<EarningsRecordEntity>> = db.earningsRecordDao().observeAll()
    val pendingSats: Flow<Long> = db.earningsRecordDao().observePendingSats()
    val withdrawableSats: Flow<Long> = db.earningsRecordDao().observeWithdrawableSats()
    val payouts: Flow<List<PayoutRecordEntity>> = db.payoutRecordDao().observeAll()
    val confirmedPaidSats: Flow<Long> = db.payoutRecordDao().observeConfirmedPaidSats()
    val settings: Flow<AppSettingsEntity?> = db.appSettingsDao().observe()

    suspend fun getSettings(): AppSettingsEntity {
        return db.appSettingsDao().get() ?: AppSettingsEntity()
    }

    suspend fun saveSettings(settings: AppSettingsEntity) {
        db.appSettingsDao().upsert(settings.copy(id = 1))
    }

    suspend fun savePool(pool: PoolConfigEntity, password: String?): Long {
        val id = if (pool.id == 0L) {
            db.poolConfigDao().insert(pool)
        } else {
            db.poolConfigDao().update(pool)
            pool.id
        }
        if (password != null && credentialStore != null) {
            credentialStore.saveSecret(passwordKey(id), password)
        }
        return id
    }

    fun getPoolPassword(poolId: Long): String {
        return credentialStore?.getSecret(passwordKey(poolId)) ?: ""
    }

    suspend fun deletePool(pool: PoolConfigEntity) {
        credentialStore?.removeSecret(passwordKey(pool.id))
        db.poolConfigDao().delete(pool)
    }

    suspend fun markPoolConnected(poolId: Long, timestampMs: Long = System.currentTimeMillis()) {
        db.poolConfigDao().markConnected(poolId, timestampMs)
    }

    suspend fun startSession(poolId: Long, poolName: String): Long {
        return db.miningSessionDao().insert(
            MiningSessionEntity(
                poolId = poolId,
                poolName = poolName,
                startedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateSession(
        sessionId: Long,
        endedAtMs: Long?,
        totalHashes: Long,
        accepted: Int,
        rejected: Int,
        stale: Int,
        peakHs: Double,
        avgHs: Double,
        exitReason: String
    ) {
        db.miningSessionDao().updateSession(
            sessionId = sessionId,
            endedAtMs = endedAtMs,
            totalHashes = totalHashes,
            accepted = accepted,
            rejected = rejected,
            stale = stale,
            peakHs = peakHs,
            avgHs = avgHs,
            exitReason = exitReason
        )
    }

    suspend fun recordShare(share: ShareRecordEntity) {
        db.shareRecordDao().insert(share)
    }

    suspend fun recordHashrateSample(sessionId: Long, hashrateHs: Double, tempC: Float?) {
        db.hashrateSampleDao().insert(
            HashrateSampleEntity(
                sessionId = sessionId,
                hashrateHs = hashrateHs,
                temperatureCelsius = tempC
            )
        )
        // Retain last 24 hours of samples to keep SQLite lightweight
        db.hashrateSampleDao().pruneOlderThan(System.currentTimeMillis() - 86_400_000L)
    }

    suspend fun recordEarning(record: EarningsRecordEntity) {
        db.earningsRecordDao().insert(record)
    }

    suspend fun deleteEarning(record: EarningsRecordEntity) {
        db.earningsRecordDao().delete(record)
    }

    suspend fun recordPayout(payout: PayoutRecordEntity): Long {
        return db.payoutRecordDao().insert(payout)
    }

    suspend fun updatePayoutVerification(id: Long, status: String, verified: Boolean, note: String) {
        db.payoutRecordDao().updateVerification(id, status, verified, note)
    }

    suspend fun deletePayout(payout: PayoutRecordEntity) {
        db.payoutRecordDao().delete(payout)
    }

    private fun passwordKey(poolId: Long): String = "pool_pw_$poolId"
}
