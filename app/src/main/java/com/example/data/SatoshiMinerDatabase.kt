package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PoolConfigEntity::class,
        MiningSessionEntity::class,
        ShareRecordEntity::class,
        HashrateSampleEntity::class,
        EarningsRecordEntity::class,
        PayoutRecordEntity::class,
        AppSettingsEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SatoshiMinerDatabase : RoomDatabase() {
    abstract fun poolConfigDao(): PoolConfigDao
    abstract fun miningSessionDao(): MiningSessionDao
    abstract fun shareRecordDao(): ShareRecordDao
    abstract fun hashrateSampleDao(): HashrateSampleDao
    abstract fun earningsRecordDao(): EarningsRecordDao
    abstract fun payoutRecordDao(): PayoutRecordDao
    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        @Volatile
        private var INSTANCE: SatoshiMinerDatabase? = null

        fun getInstance(context: Context): SatoshiMinerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SatoshiMinerDatabase::class.java,
                    "satoshiminer.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
