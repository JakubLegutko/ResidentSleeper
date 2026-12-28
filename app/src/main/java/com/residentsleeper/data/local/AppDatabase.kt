package com.residentsleeper.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.residentsleeper.data.model.AppNotification
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import java.util.UUID

@Database(
    entities = [BabyEvent::class, BabyProfile::class, AppNotification::class],
    version = 9,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun babyEventDao(): BabyEventDao
    abstract fun babyProfileDao(): BabyProfileDao
    abstract fun appNotificationDao(): AppNotificationDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN dayStartHour INTEGER NOT NULL DEFAULT 7")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN maxRecommendedNightFeeds INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN notifyForOptionalNightFeeds INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN gender TEXT NOT NULL DEFAULT 'UNSPECIFIED'")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN use12HourFormat INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_timestamp` ON `notifications` (`timestamp`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baby_profile ADD COLUMN customFeedingIntervalMinutes INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureSyncSchema(db)
            }
        }

        /**
         * Idempotent repair migration for devices whose DB reached version 8 with a stale
         * room_master_table hash (e.g. from partial Android Auto Backup WAL restore).
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ensureSyncSchema(db)
            }
        }

        private fun ensureSyncSchema(db: SupportSQLiteDatabase) {
            val now = System.currentTimeMillis()
            migrateTableForSync(db, "baby_profile", "index_baby_profile_syncId", now)
            dropExtraProfileColumnsIfPresent(db)
            migrateTableForSync(db, "baby_events", "index_baby_events_syncId", now)
        }

        /**
         * Drops any unexpected legacy/experimental columns (e.g. `useHhMmFormat` from another branch)
         * from `baby_profile` using a lossless table rebuild so Room's strict schema check passes.
         */
        private fun dropExtraProfileColumnsIfPresent(db: SupportSQLiteDatabase) {
            val expectedCols = setOf(
                "id",
                "name",
                "birthTimestamp",
                "isActive",
                "customWakeWindowMinutes",
                "feedingIntervalMinutes",
                "customFeedingIntervalMinutes",
                "selectedCalendarId",
                "notifyBeforeMinutes",
                "enableCalendarSync",
                "enablePushNotifications",
                "dayStartHour",
                "maxRecommendedNightFeeds",
                "notifyForOptionalNightFeeds",
                "gender",
                "use12HourFormat",
                "syncId",
                "updatedAt",
                "isDeleted"
            )
            val existingCols = mutableSetOf<String>()
            db.query("PRAGMA table_info(`baby_profile`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) existingCols.add(cursor.getString(nameIdx))
                }
            }
            if (existingCols == expectedCols) return

            db.execSQL(
                """
                CREATE TABLE `baby_profile_rebuild` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `birthTimestamp` INTEGER NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `customWakeWindowMinutes` INTEGER,
                    `feedingIntervalMinutes` INTEGER NOT NULL,
                    `customFeedingIntervalMinutes` INTEGER,
                    `selectedCalendarId` INTEGER,
                    `notifyBeforeMinutes` INTEGER NOT NULL,
                    `enableCalendarSync` INTEGER NOT NULL,
                    `enablePushNotifications` INTEGER NOT NULL,
                    `dayStartHour` INTEGER NOT NULL,
                    `maxRecommendedNightFeeds` INTEGER NOT NULL,
                    `notifyForOptionalNightFeeds` INTEGER NOT NULL,
                    `gender` TEXT NOT NULL,
                    `use12HourFormat` INTEGER NOT NULL,
                    `syncId` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `isDeleted` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `baby_profile_rebuild` (
                    `id`, `name`, `birthTimestamp`, `isActive`, `customWakeWindowMinutes`,
                    `feedingIntervalMinutes`, `customFeedingIntervalMinutes`, `selectedCalendarId`,
                    `notifyBeforeMinutes`, `enableCalendarSync`, `enablePushNotifications`,
                    `dayStartHour`, `maxRecommendedNightFeeds`, `notifyForOptionalNightFeeds`,
                    `gender`, `use12HourFormat`, `syncId`, `updatedAt`, `isDeleted`
                )
                SELECT
                    `id`, `name`, `birthTimestamp`, `isActive`, `customWakeWindowMinutes`,
                    `feedingIntervalMinutes`, `customFeedingIntervalMinutes`, `selectedCalendarId`,
                    `notifyBeforeMinutes`, `enableCalendarSync`, `enablePushNotifications`,
                    `dayStartHour`, `maxRecommendedNightFeeds`, `notifyForOptionalNightFeeds`,
                    `gender`, `use12HourFormat`, `syncId`, `updatedAt`, `isDeleted`
                FROM `baby_profile`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `baby_profile`")
            db.execSQL("ALTER TABLE `baby_profile_rebuild` RENAME TO `baby_profile`")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_baby_profile_syncId` ON `baby_profile` (`syncId`)")
        }

        private fun migrateTableForSync(
            db: SupportSQLiteDatabase,
            tableName: String,
            indexName: String,
            now: Long
        ) {
            val existingCols = mutableSetOf<String>()
            db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) existingCols.add(cursor.getString(nameIdx))
                }
            }
            if ("syncId" !in existingCols) {
                db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `syncId` TEXT NOT NULL DEFAULT ''")
            }
            if ("updatedAt" !in existingCols) {
                db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("isDeleted" !in existingCols) {
                db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
            }

            // Collect IDs and close cursor BEFORE updating rows
            val rowIds = mutableListOf<Long>()
            db.query("SELECT `id` FROM `$tableName` WHERE `syncId` = '' OR `syncId` IS NULL").use { cursor ->
                while (cursor.moveToNext()) {
                    rowIds.add(cursor.getLong(0))
                }
            }
            val stmt = db.compileStatement("UPDATE `$tableName` SET `syncId` = ?, `updatedAt` = ? WHERE `id` = ?")
            for (id in rowIds) {
                stmt.clearBindings()
                stmt.bindString(1, UUID.randomUUID().toString())
                stmt.bindLong(2, now)
                stmt.bindLong(3, id)
                stmt.executeUpdateDelete()
            }
            stmt.close()

            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `$indexName` ON `$tableName` (`syncId`)")
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "residentsleeper.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9
                    )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
