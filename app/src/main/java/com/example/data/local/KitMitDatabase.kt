package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalProviderEntity::class,
        LocalSessionEntity::class,
        LocalMessageEntity::class,
        SessionPersistenceEntity::class,
        ProviderHealthEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class KitMitDatabase : RoomDatabase() {
    abstract fun kitMitDao(): KitMitDao

    companion object {
        @Volatile
        private var instance: KitMitDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_persistence_state` (
                        `userId` TEXT NOT NULL,
                        `activeSessionId` TEXT,
                        `activeSessionIndex` INTEGER NOT NULL,
                        `selectedProviderId` TEXT,
                        `controllerProviderId` TEXT,
                        `executionMode` TEXT NOT NULL,
                        `activeModelContext` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `provider_health` (
                        `providerId` TEXT NOT NULL,
                        `consecutiveFailures` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `lastStatusCode` INTEGER,
                        `cooldownUntilMillis` INTEGER NOT NULL,
                        `networkInterrupted` INTEGER NOT NULL,
                        `lastSuccessAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`providerId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `messages` ADD COLUMN `localImagePath` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        fun getInstance(context: Context): KitMitDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KitMitDatabase::class.java,
                    "kitmit_ai_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
