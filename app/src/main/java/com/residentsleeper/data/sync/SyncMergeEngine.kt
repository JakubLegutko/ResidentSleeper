package com.residentsleeper.data.sync

import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.Gender
import com.residentsleeper.data.model.NursingType
import java.security.SecureRandom
import java.util.Calendar

sealed class ProfileMergeAction {
    data class InsertLocal(val profile: BabyProfile) : ProfileMergeAction()
    data class UpdateLocal(val profile: BabyProfile) : ProfileMergeAction()
    data object KeepLocalAndPush : ProfileMergeAction()
    data object NoOp : ProfileMergeAction()
}

sealed class EventMergeAction {
    data class InsertLocal(val event: BabyEvent) : EventMergeAction()
    data class UpdateLocal(val event: BabyEvent) : EventMergeAction()
    data object KeepLocalAndPush : EventMergeAction()
    data object NoOp : EventMergeAction()
}

/**
 * Pure, deterministic Last-Write-Wins (LWW) merge rules for cloud sync.
 * Preserves device-local preferences when applying remote updates.
 */
object SyncMergeEngine {

    fun mergeProfile(local: BabyProfile?, remote: RemoteProfileDto): ProfileMergeAction {
        val parsedGender = runCatching { Gender.valueOf(remote.gender) }.getOrDefault(Gender.UNSPECIFIED)

        if (local == null) {
            if (remote.isDeleted) return ProfileMergeAction.NoOp
            val inserted = BabyProfile(
                id = 0L,
                name = remote.name,
                birthTimestamp = remote.birthTimestamp,
                isActive = false,
                customWakeWindowMinutes = remote.customWakeWindowMinutes,
                feedingIntervalMinutes = remote.feedingIntervalMinutes,
                customFeedingIntervalMinutes = remote.customFeedingIntervalMinutes,
                dayStartHour = remote.dayStartHour,
                maxRecommendedNightFeeds = remote.maxRecommendedNightFeeds,
                gender = parsedGender,
                syncId = remote.syncId,
                updatedAt = remote.updatedAt,
                isDeleted = false
            )
            return ProfileMergeAction.InsertLocal(inserted)
        }

        if (remote.updatedAt > local.updatedAt) {
            val merged = local.copy(
                name = remote.name,
                birthTimestamp = remote.birthTimestamp,
                customWakeWindowMinutes = remote.customWakeWindowMinutes,
                feedingIntervalMinutes = remote.feedingIntervalMinutes,
                customFeedingIntervalMinutes = remote.customFeedingIntervalMinutes,
                dayStartHour = remote.dayStartHour,
                maxRecommendedNightFeeds = remote.maxRecommendedNightFeeds,
                gender = parsedGender,
                updatedAt = remote.updatedAt,
                isDeleted = remote.isDeleted,
                isActive = if (remote.isDeleted) false else local.isActive
            )
            return ProfileMergeAction.UpdateLocal(merged)
        }

        if (local.updatedAt > remote.updatedAt) {
            return ProfileMergeAction.KeepLocalAndPush
        }

        return ProfileMergeAction.NoOp
    }

    fun mergeEvent(
        local: BabyEvent?,
        remote: RemoteEventDto,
        resolvedLocalProfileId: Long
    ): EventMergeAction {
        val parsedType = runCatching { EventType.valueOf(remote.type) }.getOrNull()
            ?: return EventMergeAction.NoOp
        val parsedNursing = remote.nursingType?.let { runCatching { NursingType.valueOf(it) }.getOrNull() }
        val parsedDiaper = remote.diaperType?.let { runCatching { DiaperType.valueOf(it) }.getOrNull() }

        if (local == null) {
            if (remote.isDeleted) return EventMergeAction.NoOp
            val inserted = BabyEvent(
                id = 0L,
                babyProfileId = resolvedLocalProfileId,
                type = parsedType,
                startTime = remote.startTime,
                endTime = remote.endTime,
                nursingType = parsedNursing,
                diaperType = parsedDiaper,
                amountMl = remote.amountMl,
                note = remote.note,
                calendarEventId = null,
                syncId = remote.syncId,
                updatedAt = remote.updatedAt,
                isDeleted = false
            )
            return EventMergeAction.InsertLocal(inserted)
        }

        if (remote.updatedAt > local.updatedAt) {
            val merged = local.copy(
                babyProfileId = resolvedLocalProfileId,
                type = parsedType,
                startTime = remote.startTime,
                endTime = remote.endTime,
                nursingType = parsedNursing,
                diaperType = parsedDiaper,
                amountMl = remote.amountMl,
                note = remote.note,
                updatedAt = remote.updatedAt,
                isDeleted = remote.isDeleted
            )
            return EventMergeAction.UpdateLocal(merged)
        }

        if (local.updatedAt > remote.updatedAt) {
            return EventMergeAction.KeepLocalAndPush
        }

        return EventMergeAction.NoOp
    }

    /**
     * Identifies when an unsynced local profile represents the same child as a remote profile
     * (case-insensitive trimmed name + same calendar birth date) so Merge adopts the remote
     * syncId instead of creating a duplicate child profile.
     */
    fun isSameChildProfile(local: BabyProfile, remote: RemoteProfileDto): Boolean {
        if (local.isDeleted || remote.isDeleted) return false
        if (!local.name.trim().equals(remote.name.trim(), ignoreCase = true)) return false
        val localCal = Calendar.getInstance().apply { timeInMillis = local.birthTimestamp }
        val remoteCal = Calendar.getInstance().apply { timeInMillis = remote.birthTimestamp }
        return localCal.get(Calendar.YEAR) == remoteCal.get(Calendar.YEAR) &&
            localCal.get(Calendar.DAY_OF_YEAR) == remoteCal.get(Calendar.DAY_OF_YEAR)
    }
}

object InviteCodeGenerator {
    // Unambiguous uppercase alphanumeric characters (excludes 0, O, 1, I, L)
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    fun generate(length: Int = 6): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(ALPHABET[random.nextInt(ALPHABET.length)])
        }
        return sb.toString()
    }

    fun normalize(raw: String): String {
        return raw.trim().uppercase().replace("-", "").replace(" ", "")
    }

    fun formatForDisplay(normalized: String): String {
        val clean = normalize(normalized)
        return if (clean.length == 6) "${clean.substring(0, 3)}-${clean.substring(3)}" else clean
    }
}

object EmailAllowlistHelper {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun normalize(raw: String): String = raw.trim().lowercase()

    fun isValid(raw: String): Boolean {
        val clean = normalize(raw)
        return clean.length <= 254 && EMAIL_REGEX.matches(clean)
    }
}
