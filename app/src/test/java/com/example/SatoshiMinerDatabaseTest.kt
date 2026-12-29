package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppSettingsEntity
import com.example.data.EarningsRecordEntity
import com.example.data.PayoutRecordEntity
import com.example.data.PoolConfigEntity
import com.example.data.SatoshiMinerDatabase
import com.example.data.SatoshiMinerRepository
import com.example.data.ShareRecordEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SatoshiMinerDatabaseTest {

    private lateinit var db: SatoshiMinerDatabase
    private lateinit var repo: SatoshiMinerRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SatoshiMinerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = SatoshiMinerRepository(db, credentialStore = null)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `persists pool configs, shares, earnings, payouts, and settings`() = runTest {
        val poolId = repo.savePool(
            PoolConfigEntity(
                name = "Test Stratum Pool",
                host = "stratum.example.com",
                port = 3333,
                useTls = true,
                workerUsername = "worker1",
                supportsLightning = true,
                minPayoutSats = 100L
            ),
            password = null
        )
        val pools = repo.pools.first()
        assertEquals(1, pools.size)
        assertEquals(poolId, pools.first().id)

        val sessionId = repo.startSession(poolId, "Test Stratum Pool")
        repo.recordShare(
            ShareRecordEntity(
                sessionId = sessionId,
                poolName = "Test Stratum Pool",
                jobId = "job1",
                nonceHex = "0000002a",
                displayHashHex = "00".repeat(32),
                poolDifficulty = 1.0,
                actualDifficulty = 2.5,
                status = "ACCEPTED"
            )
        )
        assertEquals(1, repo.acceptedSharesCount.first())
        assertEquals(0, repo.rejectedSharesCount.first())

        repo.recordEarning(
            EarningsRecordEntity(
                poolName = "Test Stratum Pool",
                amountSats = 42L,
                status = "PENDING",
                sourceNote = "Test credit"
            )
        )
        repo.recordEarning(
            EarningsRecordEntity(
                poolName = "Test Stratum Pool",
                amountSats = 58L,
                status = "WITHDRAWABLE",
                sourceNote = "Cleared credit"
            )
        )
        assertEquals(42L, repo.pendingSats.first())
        assertEquals(58L, repo.withdrawableSats.first())

        val payoutId = repo.recordPayout(
            PayoutRecordEntity(
                poolName = "Test Stratum Pool",
                amountSats = 58L,
                rail = "LIGHTNING",
                destination = "miner@example.com",
                status = "PENDING"
            )
        )
        repo.updatePayoutVerification(payoutId, "CONFIRMED", true, "Verified")
        assertEquals(58L, repo.confirmedPaidSats.first())

        repo.saveSettings(AppSettingsEntity(activePoolId = poolId, cpuLimitPercent = 75, threadCount = 2))
        val savedSettings = repo.getSettings()
        assertEquals(75, savedSettings.cpuLimitPercent)
        assertEquals(2, savedSettings.threadCount)
    }
}
