package com.residentsleeper.data.local

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DaoSoftDeleteTest {

    private lateinit var db: AppDatabase
    private lateinit var profileDao: BabyProfileDao
    private lateinit var eventDao: BabyEventDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profileDao = db.babyProfileDao()
        eventDao = db.babyEventDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `soft-deleted profile is hidden from UI queries but kept for sync`() = runBlocking {
        val activeId = profileDao.insert(BabyProfile(name = "Leo", isActive = true, syncId = "p-leo"))
        val deletedId = profileDao.insert(BabyProfile(name = "Mia", isActive = false, syncId = "p-mia"))

        profileDao.softDelete(deletedId, updatedAt = 5000L)

        assertThat(profileDao.getAllProfilesSync().map { it.id }).containsExactly(activeId)
        assertThat(profileDao.getAllProfiles().first().map { it.id }).containsExactly(activeId)
        assertThat(profileDao.getProfileCount()).isEqualTo(1)
        assertThat(profileDao.getActiveProfile()?.id).isEqualTo(activeId)

        // Tombstone still visible to sync queries
        val allIncludingDeleted = profileDao.getAllProfilesIncludingDeleted()
        assertThat(allIncludingDeleted).hasSize(2)
        val tombstone = profileDao.getProfileBySyncId("p-mia")
        assertThat(tombstone).isNotNull()
        assertThat(tombstone!!.isDeleted).isTrue()
        assertThat(tombstone.updatedAt).isEqualTo(5000L)
    }

    @Test
    fun `soft-deleted events are hidden from day, range, ongoing, and latest queries but kept for sync`() = runBlocking {
        val profileId = profileDao.insert(BabyProfile(name = "Leo", isActive = true, syncId = "p-leo"))

        val keptSleepId = eventDao.insert(
            BabyEvent(
                babyProfileId = profileId,
                type = EventType.SLEEP,
                startTime = 1_000L,
                endTime = 2_000L,
                syncId = "e-kept"
            )
        )
        val deletedOngoingSleepId = eventDao.insert(
            BabyEvent(
                babyProfileId = profileId,
                type = EventType.SLEEP,
                startTime = 3_000L,
                endTime = null,
                syncId = "e-deleted-ongoing"
            )
        )
        val deletedDiaperId = eventDao.insert(
            BabyEvent(
                babyProfileId = profileId,
                type = EventType.DIAPER,
                startTime = 2_500L,
                endTime = 2_500L,
                diaperType = DiaperType.PEE,
                syncId = "e-deleted-diaper"
            )
        )

        eventDao.softDelete(deletedOngoingSleepId, updatedAt = 9_000L)
        eventDao.softDelete(deletedDiaperId, updatedAt = 9_100L)

        assertThat(eventDao.getAllEvents().map { it.id }).containsExactly(keptSleepId)
        assertThat(eventDao.getActiveEventCount()).isEqualTo(1)
        assertThat(eventDao.getEventsForDay(profileId, 0L, 10_000L).first().map { it.id }).containsExactly(keptSleepId)
        assertThat(eventDao.getEventsInRangeSync(profileId, 0L, 10_000L).map { it.id }).containsExactly(keptSleepId)
        assertThat(eventDao.getOngoingEvent(profileId, EventType.SLEEP)).isNull()
        assertThat(eventDao.getLatestEvent(profileId, EventType.SLEEP)?.id).isEqualTo(keptSleepId)

        // Tombstones still visible to sync
        assertThat(eventDao.getAllEventsIncludingDeleted()).hasSize(3)
        val tombstone = eventDao.getEventBySyncId("e-deleted-ongoing")
        assertThat(tombstone).isNotNull()
        assertThat(tombstone!!.isDeleted).isTrue()
        assertThat(tombstone.updatedAt).isEqualTo(9_000L)
    }
}
