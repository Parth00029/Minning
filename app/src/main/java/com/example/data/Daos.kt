package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PoolConfigDao {
    @Query("SELECT * FROM pool_configs ORDER BY id DESC")
    fun observeAll(): Flow<List<PoolConfigEntity>>

    @Query("SELECT * FROM pool_configs WHERE id = :id")
    suspend fun getById(id: Long): PoolConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pool: PoolConfigEntity): Long

    @Update
    suspend fun update(pool: PoolConfigEntity)

    @Delete
    suspend fun delete(pool: PoolConfigEntity)

    @Query("UPDATE pool_configs SET lastConnectedAtMs = :timestampMs WHERE id = :poolId")
    suspend fun markConnected(poolId: Long, timestampMs: Long)
}

@Dao
interface MiningSessionDao {
    @Query("SELECT * FROM mining_sessions ORDER BY startedAtMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<MiningSessionEntity>>

    @Insert
    suspend fun insert(session: MiningSessionEntity): Long

    @Query(
        "UPDATE mining_sessions SET endedAtMs = :endedAtMs, totalHashes = :totalHashes, " +
            "acceptedShares = :accepted, rejectedShares = :rejected, staleShares = :stale, " +
            "peakHashrateHs = :peakHs, avgHashrateHs = :avgHs, exitReason = :exitReason " +
            "WHERE id = :sessionId"
    )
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
    )
}

@Dao
interface ShareRecordDao {
    @Query("SELECT * FROM share_records ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<ShareRecordEntity>>

    @Query("SELECT COUNT(*) FROM share_records WHERE status = 'ACCEPTED'")
    fun observeAcceptedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM share_records WHERE status = 'REJECTED'")
    fun observeRejectedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM share_records WHERE status = 'STALE'")
    fun observeStaleCount(): Flow<Int>

    @Query("SELECT MAX(timestampMs) FROM share_records WHERE status = 'ACCEPTED'")
    fun observeLastAcceptedTimestamp(): Flow<Long?>

    @Insert
    suspend fun insert(share: ShareRecordEntity): Long
}

@Dao
interface HashrateSampleDao {
    @Query("SELECT * FROM hashrate_samples ORDER BY timestampMs DESC LIMIT 60")
    fun observeRecent(): Flow<List<HashrateSampleEntity>>

    @Insert
    suspend fun insert(sample: HashrateSampleEntity)

    @Query("DELETE FROM hashrate_samples WHERE timestampMs < :cutoffMs")
    suspend fun pruneOlderThan(cutoffMs: Long)
}

@Dao
interface EarningsRecordDao {
    @Query("SELECT * FROM earnings_records ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<EarningsRecordEntity>>

    @Query("SELECT COALESCE(SUM(amountSats), 0) FROM earnings_records WHERE status = 'PENDING'")
    fun observePendingSats(): Flow<Long>

    @Query("SELECT COALESCE(SUM(amountSats), 0) FROM earnings_records WHERE status = 'WITHDRAWABLE'")
    fun observeWithdrawableSats(): Flow<Long>

    @Insert
    suspend fun insert(record: EarningsRecordEntity): Long

    @Delete
    suspend fun delete(record: EarningsRecordEntity)
}

@Dao
interface PayoutRecordDao {
    @Query("SELECT * FROM payout_records ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<PayoutRecordEntity>>

    @Query("SELECT COALESCE(SUM(amountSats), 0) FROM payout_records WHERE status = 'CONFIRMED'")
    fun observeConfirmedPaidSats(): Flow<Long>

    @Insert
    suspend fun insert(payout: PayoutRecordEntity): Long

    @Query(
        "UPDATE payout_records SET status = :status, verifiedOnChain = :verified, " +
            "verificationNote = :note WHERE id = :id"
    )
    suspend fun updateVerification(id: Long, status: String, verified: Boolean, note: String)

    @Delete
    suspend fun delete(payout: PayoutRecordEntity)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun observe(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun get(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: AppSettingsEntity)
}
