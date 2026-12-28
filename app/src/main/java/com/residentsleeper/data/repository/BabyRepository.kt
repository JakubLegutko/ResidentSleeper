package com.residentsleeper.data.repository

import com.residentsleeper.data.backup.BackupData
import com.residentsleeper.data.backup.DataBackupManager
import com.residentsleeper.data.local.AppNotificationDao
import com.residentsleeper.data.local.BabyEventDao
import com.residentsleeper.data.local.BabyProfileDao
import com.residentsleeper.data.model.AppNotification
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.Gender
import com.residentsleeper.data.model.NursingType
import com.residentsleeper.data.sync.SyncPushCallback
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class BabyRepository(
    private val eventDao: BabyEventDao,
    private val profileDao: BabyProfileDao,
    private val notificationDao: AppNotificationDao? = null,
    private val syncCallback: SyncPushCallback? = null
) {
    val activeProfileFlow: Flow<BabyProfile?> = profileDao.getActiveProfileFlow()
    val allProfilesFlow: Flow<List<BabyProfile>> = profileDao.getAllProfiles()

    suspend fun getActiveProfile(): BabyProfile {
        val existing = profileDao.getActiveProfile()
        if (existing != null) return existing

        val all = profileDao.getAllProfilesSync()
        if (all.isNotEmpty()) {
            profileDao.setActiveProfile(all.first().id)
            return all.first().copy(isActive = true)
        }

        // Initialize default profile if database is completely fresh
        val defaultProfile = BabyProfile(
            name = "Baby",
            birthTimestamp = System.currentTimeMillis(),
            isActive = true
        )
        val id = profileDao.insert(defaultProfile)
        return defaultProfile.copy(id = id)
    }

    suspend fun switchActiveProfile(profileId: Long) {
        profileDao.setActiveProfile(profileId)
    }

    suspend fun getProfileById(profileId: Long): BabyProfile? {
        return profileDao.getProfileById(profileId)
    }

    suspend fun createProfile(name: String, birthTimestamp: Long, gender: Gender = Gender.UNSPECIFIED): Long {
        val now = System.currentTimeMillis()
        val newProfile = BabyProfile(
            name = name,
            birthTimestamp = birthTimestamp,
            isActive = false,
            gender = gender,
            updatedAt = now
        )
        val id = profileDao.insert(newProfile)
        switchActiveProfile(id)
        syncCallback?.onProfileChanged(id)
        return id
    }

    suspend fun updateProfile(profile: BabyProfile) {
        val stamped = profile.copy(updatedAt = System.currentTimeMillis())
        profileDao.update(stamped)
        syncCallback?.onProfileChanged(stamped.id)
    }

    suspend fun deleteProfile(profileId: Long) {
        val profile = profileDao.getProfileById(profileId) ?: return
        val now = System.currentTimeMillis()
        profileDao.softDelete(profile.id, now)
        eventDao.softDeleteEventsForProfile(profileId, now)
        syncCallback?.onBulkLocalChange()

        // If the deleted profile was active, activate the first remaining profile
        val remaining = profileDao.getAllProfilesSync()
        if (remaining.isNotEmpty()) {
            profileDao.setActiveProfile(remaining.first().id)
        } else {
            // Recreate default
            getActiveProfile()
        }
    }

    // --- Profile-filtered Event Queries ---

    fun getEventsForDay(profileId: Long, startOfDay: Long, endOfDay: Long): Flow<List<BabyEvent>> {
        return eventDao.getEventsForDay(profileId, startOfDay, endOfDay)
    }

    fun getEventsInRange(profileId: Long, from: Long, to: Long): Flow<List<BabyEvent>> {
        return eventDao.getEventsInRange(profileId, from, to)
    }

    suspend fun getEventsInRangeSync(profileId: Long, from: Long, to: Long): List<BabyEvent> {
        return eventDao.getEventsInRangeSync(profileId, from, to)
    }

    fun getOngoingEventFlow(profileId: Long, type: EventType): Flow<BabyEvent?> {
        return eventDao.getOngoingEventFlow(profileId, type)
    }

    suspend fun getOngoingEvent(profileId: Long, type: EventType): BabyEvent? {
        return eventDao.getOngoingEvent(profileId, type)
    }

    fun getLatestEventFlow(profileId: Long, type: EventType): Flow<BabyEvent?> {
        return eventDao.getLatestEventFlow(profileId, type)
    }

    suspend fun getLatestEvent(profileId: Long, type: EventType): BabyEvent? {
        return eventDao.getLatestEvent(profileId, type)
    }

    suspend fun insertEvent(event: BabyEvent): Long {
        val stamped = event.copy(updatedAt = System.currentTimeMillis())
        val id = eventDao.insert(stamped)
        syncCallback?.onEventChanged(id)
        return id
    }

    suspend fun updateEvent(event: BabyEvent) {
        val stamped = event.copy(updatedAt = System.currentTimeMillis())
        eventDao.update(stamped)
        syncCallback?.onEventChanged(stamped.id)
    }

    suspend fun deleteEvent(event: BabyEvent) {
        eventDao.softDelete(event.id, System.currentTimeMillis())
        syncCallback?.onEventChanged(event.id)
    }

    // --- High-level logging actions (bound to profile) ---

    suspend fun startSleep(profileId: Long, startTime: Long = System.currentTimeMillis()): Long {
        endOngoingSleep(profileId, startTime)
        val event = BabyEvent(
            babyProfileId = profileId,
            type = EventType.SLEEP,
            startTime = startTime,
            endTime = null,
            updatedAt = System.currentTimeMillis()
        )
        val id = eventDao.insert(event)
        syncCallback?.onEventChanged(id)
        return id
    }

    suspend fun endOngoingSleep(profileId: Long, endTime: Long = System.currentTimeMillis()) {
        val ongoing = eventDao.getOngoingEvent(profileId, EventType.SLEEP)
        if (ongoing != null) {
            val adjustedEnd = if (endTime < ongoing.startTime) ongoing.startTime else endTime
            eventDao.update(ongoing.copy(endTime = adjustedEnd, updatedAt = System.currentTimeMillis()))
            syncCallback?.onEventChanged(ongoing.id)
        }
    }

    suspend fun logCompletedSleep(profileId: Long, startTime: Long, endTime: Long): Long {
        val event = BabyEvent(
            babyProfileId = profileId,
            type = EventType.SLEEP,
            startTime = startTime,
            endTime = maxOf(startTime, endTime),
            updatedAt = System.currentTimeMillis()
        )
        val id = eventDao.insert(event)
        syncCallback?.onEventChanged(id)
        return id
    }

    suspend fun startNursing(
        profileId: Long,
        nursingType: NursingType,
        amountMl: Int? = null,
        startTime: Long = System.currentTimeMillis()
    ): Long {
        endOngoingNursing(profileId, startTime)
        val event = BabyEvent(
            babyProfileId = profileId,
            type = EventType.NURSING,
            startTime = startTime,
            endTime = null,
            nursingType = nursingType,
            amountMl = amountMl,
            updatedAt = System.currentTimeMillis()
        )
        val id = eventDao.insert(event)
        syncCallback?.onEventChanged(id)
        return id
    }

    suspend fun endOngoingNursing(profileId: Long, endTime: Long = System.currentTimeMillis()) {
        val ongoing = eventDao.getOngoingEvent(profileId, EventType.NURSING)
        if (ongoing != null) {
            val adjustedEnd = if (endTime < ongoing.startTime) ongoing.startTime else endTime
            eventDao.update(ongoing.copy(endTime = adjustedEnd, updatedAt = System.currentTimeMillis()))
            syncCallback?.onEventChanged(ongoing.id)
        }
    }

    suspend fun logCompletedNursing(
        profileId: Long,
        startTime: Long,
        endTime: Long,
        nursingType: NursingType,
        amountMl: Int? = null
    ): Long {
        val event = BabyEvent(
            babyProfileId = profileId,
            type = EventType.NURSING,
            startTime = startTime,
            endTime = maxOf(startTime, endTime),
            nursingType = nursingType,
            amountMl = amountMl,
            updatedAt = System.currentTimeMillis()
        )
        val id = eventDao.insert(event)
        syncCallback?.onEventChanged(id)
        return id
    }

    suspend fun logDiaper(
        profileId: Long,
        diaperType: DiaperType,
        timestamp: Long = System.currentTimeMillis()
    ): Long {
        val event = BabyEvent(
            babyProfileId = profileId,
            type = EventType.DIAPER,
            startTime = timestamp,
            endTime = timestamp,
            diaperType = diaperType,
            updatedAt = System.currentTimeMillis()
        )
        val id = eventDao.insert(event)
        syncCallback?.onEventChanged(id)
        return id
    }

    // --- Backup & Data Portability ---

    suspend fun exportJsonBackup(): String {
        val profiles = profileDao.getAllProfilesSync()
        val events = eventDao.getAllEvents()
        return DataBackupManager.exportToJson(profiles, events)
    }

    suspend fun exportCsvSpreadsheet(): String {
        val profiles = profileDao.getAllProfilesSync()
        val events = eventDao.getAllEvents()
        return DataBackupManager.exportToCsv(profiles, events)
    }

    suspend fun importBackup(backupData: BackupData, replaceAll: Boolean) {
        if (replaceAll) {
            eventDao.deleteAll()
            profileDao.deleteAll()
            profileDao.insertAll(backupData.profiles)
            eventDao.insertAll(backupData.events)
        } else {
            // Merge: insert or update profiles and events
            profileDao.insertAll(backupData.profiles)
            eventDao.insertAll(backupData.events)
        }

        // Ensure at least one profile is set as active
        val active = profileDao.getActiveProfile()
        if (active == null) {
            val all = profileDao.getAllProfilesSync()
            if (all.isNotEmpty()) {
                profileDao.setActiveProfile(all.first().id)
            }
        }
        syncCallback?.onBulkLocalChange()
    }

    // --- Notification Centre ---

    fun getNotificationsLast24HoursFlow(cutoffMillis: Long): Flow<List<AppNotification>> {
        return notificationDao?.getNotificationsSince(cutoffMillis) ?: flowOf(emptyList())
    }

    fun getUnreadNotificationsCountFlow(cutoffMillis: Long): Flow<Int> {
        return notificationDao?.getUnreadCountSince(cutoffMillis) ?: flowOf(0)
    }

    suspend fun insertNotification(notification: AppNotification): Long {
        val id = notificationDao?.insert(notification) ?: 0L
        pruneOldNotifications()
        return id
    }

    suspend fun markAllNotificationsAsRead() {
        notificationDao?.markAllAsRead()
    }

    suspend fun markNotificationAsRead(id: Long) {
        notificationDao?.markAsRead(id)
    }

    suspend fun deleteNotification(id: Long) {
        notificationDao?.deleteById(id)
    }

    suspend fun clearAllNotifications() {
        notificationDao?.clearAll()
    }

    suspend fun pruneOldNotifications() {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        notificationDao?.deleteOlderThan(cutoff)
    }
}
