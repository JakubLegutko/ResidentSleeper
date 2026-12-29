package com.residentsleeper.data.repository

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.residentsleeper.data.local.AppDatabase
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.Gender
import com.residentsleeper.data.sync.SyncPushCallback
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BabyRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: BabyRepository
    private lateinit var syncRecorder: RecordingSyncCallback

    private class RecordingSyncCallback : SyncPushCallback {
        val profileChanges = mutableListOf<Long>()
        val eventChanges = mutableListOf<Long>()
        var bulkChanges = 0

        override fun onProfileChanged(profileId: Long) {
            profileChanges.add(profileId)
        }

        override fun onEventChanged(eventId: Long) {
            eventChanges.add(eventId)
        }

        override fun onBulkLocalChange() {
            bulkChanges += 1
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        syncRecorder = RecordingSyncCallback()
        repository = BabyRepository(
            eventDao = db.babyEventDao(),
            profileDao = db.babyProfileDao(),
            notificationDao = db.appNotificationDao(),
            syncCallback = syncRecorder
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `profile creation and updates trigger sync push while switching active profile stays local`() {
        runBlocking {
            val leoId = repository.createProfile("Leo", 1_700_000_000_000L, Gender.BOY)
            val miaId = repository.createProfile("Mia", 1_710_000_000_000L, Gender.GIRL)
            assertThat(syncRecorder.profileChanges).containsExactly(leoId, miaId)

            // Switching active profile is device-local and must NOT trigger cloud push
            repository.switchActiveProfile(leoId)
            assertThat(syncRecorder.profileChanges).containsExactly(leoId, miaId)
            assertThat(repository.getActiveProfile().id).isEqualTo(leoId)

            val updated = repository.getProfileById(leoId)!!.copy(name = "Leo Updated")
            repository.updateProfile(updated)
            assertThat(syncRecorder.profileChanges).containsExactly(leoId, miaId, leoId)
        }
    }

    @Test
    fun `logging ending and soft-deleting events trigger sync push and preserve tombstones`() {
        runBlocking {
            val profileId = repository.createProfile("Leo", 1_700_000_000_000L)

            val sleepId = repository.startSleep(profileId, startTime = 10_000L)
            assertThat(syncRecorder.eventChanges).containsExactly(sleepId)

            repository.endOngoingSleep(profileId, endTime = 20_000L)
            assertThat(syncRecorder.eventChanges).containsExactly(sleepId, sleepId)

            val diaperId = repository.logDiaper(profileId, DiaperType.PEE, timestamp = 25_000L)
            assertThat(syncRecorder.eventChanges).containsExactly(sleepId, sleepId, diaperId)

            val diaper = db.babyEventDao().getEventById(diaperId)!!
            repository.deleteEvent(diaper)
            assertThat(syncRecorder.eventChanges).containsExactly(sleepId, sleepId, diaperId, diaperId)

            // Hidden from active queries, preserved as tombstone
            assertThat(db.babyEventDao().getActiveEventCount()).isEqualTo(1)
            assertThat(db.babyEventDao().getEventById(diaperId)?.isDeleted).isTrue()
        }
    }

    @Test
    fun `deleteProfile soft-deletes profile and its events activates fallback and triggers bulk sync`() {
        runBlocking {
            val leoId = repository.createProfile("Leo", 1_700_000_000_000L)
            val miaId = repository.createProfile("Mia", 1_710_000_000_000L)
            repository.logDiaper(miaId, DiaperType.POO, timestamp = 5_000L)

            repository.deleteProfile(miaId)

            assertThat(syncRecorder.bulkChanges).isEqualTo(1)
            assertThat(repository.getActiveProfile().id).isEqualTo(leoId)
            assertThat(db.babyProfileDao().getProfileById(miaId)?.isDeleted).isTrue()
            assertThat(db.babyEventDao().getActiveEventCount()).isEqualTo(0)
            assertThat(db.babyEventDao().getAllEventsIncludingDeleted()).hasSize(1)
            assertThat(db.babyEventDao().getAllEventsIncludingDeleted()[0].isDeleted).isTrue()
        }
    }
}
