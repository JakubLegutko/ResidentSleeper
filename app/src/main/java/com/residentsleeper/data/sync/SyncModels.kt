package com.residentsleeper.data.sync

import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.Gender
import com.residentsleeper.data.model.NursingType

enum class SyncStatus {
    DISCONNECTED,
    IDLE,
    SYNCING,
    OFFLINE,
    ERROR
}

data class HouseholdMember(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val joinedAt: Long = 0L
)

data class HouseholdInfo(
    val householdId: String = "",
    val inviteCode: String = "",
    val inviteCodeExpiresAt: Long? = null,
    val createdByUid: String = "",
    val members: List<HouseholdMember> = emptyList(),
    val allowedEmails: List<String> = emptyList()
) {
    fun isInviteCodeActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val exp = inviteCodeExpiresAt ?: return false
        return inviteCode.isNotBlank() && exp > nowMillis
    }

    fun isOwner(uid: String?): Boolean {
        return !uid.isNullOrBlank() && uid == createdByUid
    }
}

data class SyncUiState(
    val isSignedIn: Boolean = false,
    val userUid: String? = null,
    val userDisplayName: String? = null,
    val userEmail: String? = null,
    val household: HouseholdInfo? = null,
    val status: SyncStatus = SyncStatus.DISCONNECTED,
    val lastSyncedAt: Long? = null,
    val errorMessage: String? = null,
    val pendingJoinCode: String? = null,
    val isBusy: Boolean = false
)

/**
 * Shared profile fields stored in Firestore.
 * Device-local preferences (isActive, notifications, calendar, 12h format) are intentionally excluded.
 */
data class RemoteProfileDto(
    val syncId: String = "",
    val name: String = "Baby",
    val birthTimestamp: Long = 0L,
    val customWakeWindowMinutes: Int? = null,
    val feedingIntervalMinutes: Int = 150,
    val customFeedingIntervalMinutes: Int? = null,
    val dayStartHour: Int = 7,
    val maxRecommendedNightFeeds: Int = 1,
    val gender: String = Gender.UNSPECIFIED.name,
    val updatedAt: Long = 0L,
    val isDeleted: Boolean = false
) {
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "syncId" to syncId,
        "name" to name,
        "birthTimestamp" to birthTimestamp,
        "customWakeWindowMinutes" to customWakeWindowMinutes,
        "feedingIntervalMinutes" to feedingIntervalMinutes,
        "customFeedingIntervalMinutes" to customFeedingIntervalMinutes,
        "dayStartHour" to dayStartHour,
        "maxRecommendedNightFeeds" to maxRecommendedNightFeeds,
        "gender" to gender,
        "updatedAt" to updatedAt,
        "isDeleted" to isDeleted
    )

    companion object {
        fun fromLocal(profile: BabyProfile): RemoteProfileDto = RemoteProfileDto(
            syncId = profile.syncId,
            name = profile.name,
            birthTimestamp = profile.birthTimestamp,
            customWakeWindowMinutes = profile.customWakeWindowMinutes,
            feedingIntervalMinutes = profile.feedingIntervalMinutes,
            customFeedingIntervalMinutes = profile.customFeedingIntervalMinutes,
            dayStartHour = profile.dayStartHour,
            maxRecommendedNightFeeds = profile.maxRecommendedNightFeeds,
            gender = profile.gender.name,
            updatedAt = profile.updatedAt,
            isDeleted = profile.isDeleted
        )

        fun fromFirestoreMap(docId: String, data: Map<String, Any?>): RemoteProfileDto = RemoteProfileDto(
            syncId = (data["syncId"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
            name = (data["name"] as? String) ?: "Baby",
            birthTimestamp = (data["birthTimestamp"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            customWakeWindowMinutes = (data["customWakeWindowMinutes"] as? Number)?.toInt(),
            feedingIntervalMinutes = (data["feedingIntervalMinutes"] as? Number)?.toInt() ?: 150,
            customFeedingIntervalMinutes = (data["customFeedingIntervalMinutes"] as? Number)?.toInt(),
            dayStartHour = (data["dayStartHour"] as? Number)?.toInt() ?: 7,
            maxRecommendedNightFeeds = (data["maxRecommendedNightFeeds"] as? Number)?.toInt() ?: 1,
            gender = (data["gender"] as? String) ?: Gender.UNSPECIFIED.name,
            updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L,
            isDeleted = (data["isDeleted"] as? Boolean) ?: false
        )
    }
}

/**
 * Shared event fields stored in Firestore.
 * References the parent profile via [babyProfileSyncId] rather than local Room auto-increment ID.
 * Device-local fields (calendarEventId) are intentionally excluded.
 */
data class RemoteEventDto(
    val syncId: String = "",
    val babyProfileSyncId: String = "",
    val type: String = EventType.SLEEP.name,
    val startTime: Long = 0L,
    val endTime: Long? = null,
    val nursingType: String? = null,
    val diaperType: String? = null,
    val amountMl: Int? = null,
    val note: String? = null,
    val updatedAt: Long = 0L,
    val isDeleted: Boolean = false
) {
    fun toFirestoreMap(): Map<String, Any?> = mapOf(
        "syncId" to syncId,
        "babyProfileSyncId" to babyProfileSyncId,
        "type" to type,
        "startTime" to startTime,
        "endTime" to endTime,
        "nursingType" to nursingType,
        "diaperType" to diaperType,
        "amountMl" to amountMl,
        "note" to note,
        "updatedAt" to updatedAt,
        "isDeleted" to isDeleted
    )

    companion object {
        fun fromLocal(event: BabyEvent, profileSyncId: String): RemoteEventDto = RemoteEventDto(
            syncId = event.syncId,
            babyProfileSyncId = profileSyncId,
            type = event.type.name,
            startTime = event.startTime,
            endTime = event.endTime,
            nursingType = event.nursingType?.name,
            diaperType = event.diaperType?.name,
            amountMl = event.amountMl,
            note = event.note,
            updatedAt = event.updatedAt,
            isDeleted = event.isDeleted
        )

        fun fromFirestoreMap(docId: String, data: Map<String, Any?>): RemoteEventDto? {
            val profileSyncId = (data["babyProfileSyncId"] as? String)?.takeIf { it.isNotBlank() } ?: return null
            val typeStr = (data["type"] as? String) ?: return null
            val startTime = (data["startTime"] as? Number)?.toLong() ?: return null
            return RemoteEventDto(
                syncId = (data["syncId"] as? String)?.takeIf { it.isNotBlank() } ?: docId,
                babyProfileSyncId = profileSyncId,
                type = typeStr,
                startTime = startTime,
                endTime = (data["endTime"] as? Number)?.toLong(),
                nursingType = data["nursingType"] as? String,
                diaperType = data["diaperType"] as? String,
                amountMl = (data["amountMl"] as? Number)?.toInt(),
                note = data["note"] as? String,
                updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L,
                isDeleted = (data["isDeleted"] as? Boolean) ?: false
            )
        }
    }
}

interface SyncPushCallback {
    fun onProfileChanged(profileId: Long)
    fun onEventChanged(eventId: Long)
    fun onBulkLocalChange()
}
