package com.residentsleeper.data.local

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.residentsleeper.data.model.EventType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private val createdDbs = mutableListOf<String>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        for (name in createdDbs) {
            context.deleteDatabase(name)
        }
        createdDbs.clear()
    }

    private fun prepareLegacyDb(dbName: String, version: Int, setupSql: List<String>) {
        createdDbs.add(dbName)
        context.deleteDatabase(dbName)
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.use { db ->
            for (sql in setupSql) {
                db.execSQL(sql)
            }
            db.version = version
        }
    }

    private fun openMigratedRoomDb(dbName: String): AppDatabase {
        return Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10
            )
            .allowMainThreadQueries()
            .build()
    }

    @Test
    fun `migrates cleanly from v1 to v9 preserving profiles and events`() = runBlocking {
        val dbName = "test_migrate_v1_v9.db"
        prepareLegacyDb(
            dbName = dbName,
            version = 1,
            setupSql = listOf(
                """
                CREATE TABLE baby_profile (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL,
                    birthTimestamp INTEGER NOT NULL,
                    isActive INTEGER NOT NULL,
                    customWakeWindowMinutes INTEGER,
                    feedingIntervalMinutes INTEGER NOT NULL,
                    selectedCalendarId INTEGER,
                    notifyBeforeMinutes INTEGER NOT NULL,
                    enableCalendarSync INTEGER NOT NULL,
                    enablePushNotifications INTEGER NOT NULL
                )
                """.trimIndent(),
                """
                CREATE TABLE baby_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    babyProfileId INTEGER NOT NULL,
                    type TEXT NOT NULL,
                    startTime INTEGER NOT NULL,
                    endTime INTEGER,
                    nursingType TEXT,
                    diaperType TEXT,
                    amountMl INTEGER,
                    note TEXT,
                    calendarEventId INTEGER
                )
                """.trimIndent(),
                "CREATE INDEX index_baby_events_babyProfileId_startTime ON baby_events (babyProfileId, startTime)",
                "CREATE INDEX index_baby_events_babyProfileId_type ON baby_events (babyProfileId, type)",
                "INSERT INTO baby_profile (name, birthTimestamp, isActive, feedingIntervalMinutes, notifyBeforeMinutes, enableCalendarSync, enablePushNotifications) VALUES ('Leo', 1700000000000, 1, 150, 10, 0, 1)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime) VALUES (1, 'SLEEP', 1735000000000, 1735003600000)"
            )
        )

        val roomDb = openMigratedRoomDb(dbName)
        try {
            val profiles = roomDb.babyProfileDao().getAllProfilesSync()
            val events = roomDb.babyEventDao().getAllEvents()
            assertThat(profiles).hasSize(1)
            assertThat(profiles[0].name).isEqualTo("Leo")
            assertThat(profiles[0].syncId).isNotEmpty()
            assertThat(profiles[0].updatedAt).isGreaterThan(0L)
            assertThat(profiles[0].isDeleted).isFalse()

            assertThat(events).hasSize(1)
            assertThat(events[0].type).isEqualTo(EventType.SLEEP)
            assertThat(events[0].syncId).isNotEmpty()
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `migrates cleanly from v7 to v9 with multiple profiles and active ongoing sleep`() = runBlocking {
        val dbName = "test_migrate_v7_v9.db"
        prepareLegacyDb(
            dbName = dbName,
            version = 7,
            setupSql = listOf(
                """
                CREATE TABLE baby_profile (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL,
                    birthTimestamp INTEGER NOT NULL,
                    isActive INTEGER NOT NULL,
                    customWakeWindowMinutes INTEGER,
                    feedingIntervalMinutes INTEGER NOT NULL,
                    customFeedingIntervalMinutes INTEGER,
                    selectedCalendarId INTEGER,
                    notifyBeforeMinutes INTEGER NOT NULL,
                    enableCalendarSync INTEGER NOT NULL,
                    enablePushNotifications INTEGER NOT NULL,
                    dayStartHour INTEGER NOT NULL,
                    maxRecommendedNightFeeds INTEGER NOT NULL,
                    notifyForOptionalNightFeeds INTEGER NOT NULL,
                    gender TEXT NOT NULL,
                    use12HourFormat INTEGER NOT NULL
                )
                """.trimIndent(),
                """
                CREATE TABLE baby_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    babyProfileId INTEGER NOT NULL,
                    type TEXT NOT NULL,
                    startTime INTEGER NOT NULL,
                    endTime INTEGER,
                    nursingType TEXT,
                    diaperType TEXT,
                    amountMl INTEGER,
                    note TEXT,
                    calendarEventId INTEGER
                )
                """.trimIndent(),
                "CREATE INDEX index_baby_events_babyProfileId_startTime ON baby_events (babyProfileId, startTime)",
                "CREATE INDEX index_baby_events_babyProfileId_type ON baby_events (babyProfileId, type)",
                """
                CREATE TABLE notifications (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL,
                    message TEXT NOT NULL,
                    type TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    isRead INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
                "CREATE INDEX index_notifications_timestamp ON notifications (timestamp)",
                "INSERT INTO baby_profile (name, birthTimestamp, isActive, feedingIntervalMinutes, notifyBeforeMinutes, enableCalendarSync, enablePushNotifications, dayStartHour, maxRecommendedNightFeeds, notifyForOptionalNightFeeds, gender, use12HourFormat) VALUES ('Leo', 1700000000000, 1, 150, 10, 0, 1, 7, 1, 0, 'BOY', 0)",
                "INSERT INTO baby_profile (name, birthTimestamp, isActive, feedingIntervalMinutes, notifyBeforeMinutes, enableCalendarSync, enablePushNotifications, dayStartHour, maxRecommendedNightFeeds, notifyForOptionalNightFeeds, gender, use12HourFormat) VALUES ('Mia', 1710000000000, 0, 150, 10, 0, 1, 7, 1, 0, 'GIRL', 0)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime) VALUES (1, 'SLEEP', 1735000000000, NULL)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime) VALUES (1, 'DIAPER', 1735004000000, 1735004000000)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime) VALUES (2, 'SLEEP', 1735005000000, 1735008600000)"
            )
        )

        val roomDb = openMigratedRoomDb(dbName)
        try {
            val profiles = roomDb.babyProfileDao().getAllProfilesSync()
            val events = roomDb.babyEventDao().getAllEvents()

            assertThat(profiles).hasSize(2)
            assertThat(profiles.map { it.syncId }.toSet()).hasSize(2)
            assertThat(events).hasSize(3)
            assertThat(events.map { it.syncId }.toSet()).hasSize(3)

            val ongoingSleep = roomDb.babyEventDao().getOngoingEvent(1L, EventType.SLEEP)
            assertThat(ongoingSleep).isNotNull()
            assertThat(ongoingSleep!!.endTime).isNull()
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `migrates cleanly from v8 with useHhMmFormat to v9 preserving value`() = runBlocking {
        val dbName = "test_migrate_v8_extra_col_v9.db"
        prepareLegacyDb(
            dbName = dbName,
            version = 8,
            setupSql = listOf(
                """
                CREATE TABLE baby_profile (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL,
                    birthTimestamp INTEGER NOT NULL,
                    isActive INTEGER NOT NULL,
                    customWakeWindowMinutes INTEGER,
                    feedingIntervalMinutes INTEGER NOT NULL,
                    customFeedingIntervalMinutes INTEGER,
                    selectedCalendarId INTEGER,
                    notifyBeforeMinutes INTEGER NOT NULL,
                    enableCalendarSync INTEGER NOT NULL,
                    enablePushNotifications INTEGER NOT NULL,
                    dayStartHour INTEGER NOT NULL,
                    maxRecommendedNightFeeds INTEGER NOT NULL,
                    notifyForOptionalNightFeeds INTEGER NOT NULL,
                    gender TEXT NOT NULL,
                    use12HourFormat INTEGER NOT NULL,
                    useHhMmFormat INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
                """
                CREATE TABLE baby_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    babyProfileId INTEGER NOT NULL,
                    type TEXT NOT NULL,
                    startTime INTEGER NOT NULL,
                    endTime INTEGER,
                    nursingType TEXT,
                    diaperType TEXT,
                    amountMl INTEGER,
                    note TEXT,
                    calendarEventId INTEGER
                )
                """.trimIndent(),
                "CREATE INDEX index_baby_events_babyProfileId_startTime ON baby_events (babyProfileId, startTime)",
                "CREATE INDEX index_baby_events_babyProfileId_type ON baby_events (babyProfileId, type)",
                """
                CREATE TABLE notifications (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL,
                    message TEXT NOT NULL,
                    type TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    isRead INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
                "CREATE INDEX index_notifications_timestamp ON notifications (timestamp)",
                "INSERT INTO baby_profile (name, birthTimestamp, isActive, feedingIntervalMinutes, notifyBeforeMinutes, enableCalendarSync, enablePushNotifications, dayStartHour, maxRecommendedNightFeeds, notifyForOptionalNightFeeds, gender, use12HourFormat, useHhMmFormat) VALUES ('Leo', 1700000000000, 1, 150, 10, 0, 1, 7, 1, 0, 'BOY', 0, 1)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime) VALUES (1, 'SLEEP', 1735000000000, 1735003600000)"
            )
        )

        val roomDb = openMigratedRoomDb(dbName)
        try {
            val profiles = roomDb.babyProfileDao().getAllProfilesSync()
            val events = roomDb.babyEventDao().getAllEvents()
            assertThat(profiles).hasSize(1)
            assertThat(profiles[0].name).isEqualTo("Leo")
            assertThat(profiles[0].useHhMmFormat).isTrue()
            assertThat(profiles[0].syncId).isNotEmpty()
            assertThat(events).hasSize(1)
            assertThat(events[0].syncId).isNotEmpty()
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun `migrates cleanly from pre-merge beta v9 without useHhMmFormat to v10`() = runBlocking {
        val dbName = "test_migrate_v9_no_hhmm_v10.db"
        prepareLegacyDb(
            dbName = dbName,
            version = 9,
            setupSql = listOf(
                """
                CREATE TABLE baby_profile (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL,
                    birthTimestamp INTEGER NOT NULL,
                    isActive INTEGER NOT NULL,
                    customWakeWindowMinutes INTEGER,
                    feedingIntervalMinutes INTEGER NOT NULL,
                    customFeedingIntervalMinutes INTEGER,
                    selectedCalendarId INTEGER,
                    notifyBeforeMinutes INTEGER NOT NULL,
                    enableCalendarSync INTEGER NOT NULL,
                    enablePushNotifications INTEGER NOT NULL,
                    dayStartHour INTEGER NOT NULL,
                    maxRecommendedNightFeeds INTEGER NOT NULL,
                    notifyForOptionalNightFeeds INTEGER NOT NULL,
                    gender TEXT NOT NULL,
                    use12HourFormat INTEGER NOT NULL,
                    syncId TEXT NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    isDeleted INTEGER NOT NULL
                )
                """.trimIndent(),
                "CREATE UNIQUE INDEX index_baby_profile_syncId ON baby_profile (syncId)",
                """
                CREATE TABLE baby_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    babyProfileId INTEGER NOT NULL,
                    type TEXT NOT NULL,
                    startTime INTEGER NOT NULL,
                    endTime INTEGER,
                    nursingType TEXT,
                    diaperType TEXT,
                    amountMl INTEGER,
                    note TEXT,
                    calendarEventId INTEGER,
                    syncId TEXT NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    isDeleted INTEGER NOT NULL
                )
                """.trimIndent(),
                "CREATE INDEX index_baby_events_babyProfileId_startTime ON baby_events (babyProfileId, startTime)",
                "CREATE INDEX index_baby_events_babyProfileId_type ON baby_events (babyProfileId, type)",
                "CREATE UNIQUE INDEX index_baby_events_syncId ON baby_events (syncId)",
                """
                CREATE TABLE notifications (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL,
                    message TEXT NOT NULL,
                    type TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    isRead INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
                "CREATE INDEX index_notifications_timestamp ON notifications (timestamp)",
                "INSERT INTO baby_profile (name, birthTimestamp, isActive, feedingIntervalMinutes, notifyBeforeMinutes, enableCalendarSync, enablePushNotifications, dayStartHour, maxRecommendedNightFeeds, notifyForOptionalNightFeeds, gender, use12HourFormat, syncId, updatedAt, isDeleted) VALUES ('Leo', 1700000000000, 1, 150, 10, 0, 1, 7, 1, 0, 'BOY', 0, 'uuid-leo-1', 1735000000000, 0)",
                "INSERT INTO baby_events (babyProfileId, type, startTime, endTime, syncId, updatedAt, isDeleted) VALUES (1, 'SLEEP', 1735000000000, 1735003600000, 'uuid-evt-1', 1735000000000, 0)"
            )
        )

        val roomDb = openMigratedRoomDb(dbName)
        try {
            val profiles = roomDb.babyProfileDao().getAllProfilesSync()
            val events = roomDb.babyEventDao().getAllEvents()
            assertThat(profiles).hasSize(1)
            assertThat(profiles[0].name).isEqualTo("Leo")
            assertThat(profiles[0].syncId).isEqualTo("uuid-leo-1")
            assertThat(profiles[0].useHhMmFormat).isFalse()
            assertThat(events).hasSize(1)
            assertThat(events[0].syncId).isEqualTo("uuid-evt-1")
        } finally {
            roomDb.close()
        }
    }
}
