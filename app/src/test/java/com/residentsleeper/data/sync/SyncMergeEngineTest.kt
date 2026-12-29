package com.residentsleeper.data.sync

import com.google.common.truth.Truth.assertThat
import com.residentsleeper.data.model.BabyEvent
import com.residentsleeper.data.model.BabyProfile
import com.residentsleeper.data.model.DiaperType
import com.residentsleeper.data.model.EventType
import com.residentsleeper.data.model.Gender
import com.residentsleeper.data.model.NursingType
import org.junit.Test

class SyncMergeEngineTest {

    @Test
    fun `mergeProfile inserts new remote profile when missing locally`() {
        val remote = RemoteProfileDto(
            syncId = "profile-uuid-1",
            name = "Leo",
            birthTimestamp = 1_700_000_000_000L,
            dayStartHour = 6,
            gender = Gender.BOY.name,
            updatedAt = 2_000L,
            isDeleted = false
        )

        val action = SyncMergeEngine.mergeProfile(local = null, remote = remote)

        assertThat(action).isInstanceOf(ProfileMergeAction.InsertLocal::class.java)
        val inserted = (action as ProfileMergeAction.InsertLocal).profile
        assertThat(inserted.syncId).isEqualTo("profile-uuid-1")
        assertThat(inserted.name).isEqualTo("Leo")
        assertThat(inserted.dayStartHour).isEqualTo(6)
        assertThat(inserted.gender).isEqualTo(Gender.BOY)
        assertThat(inserted.isActive).isFalse()
    }

    @Test
    fun `mergeProfile ignores remote tombstone when missing locally`() {
        val remote = RemoteProfileDto(
            syncId = "deleted-profile",
            updatedAt = 5_000L,
            isDeleted = true
        )

        val action = SyncMergeEngine.mergeProfile(local = null, remote = remote)
        assertThat(action).isEqualTo(ProfileMergeAction.NoOp)
    }

    @Test
    fun `mergeProfile preserves device-local preferences when remote is newer`() {
        val local = BabyProfile(
            id = 42L,
            name = "Old Name",
            birthTimestamp = 1_700_000_000_000L,
            isActive = true,
            selectedCalendarId = 99L,
            notifyBeforeMinutes = 15,
            enableCalendarSync = true,
            enablePushNotifications = false,
            notifyForOptionalNightFeeds = true,
            use12HourFormat = true,
            dayStartHour = 7,
            syncId = "profile-uuid-1",
            updatedAt = 1_000L
        )
        val remote = RemoteProfileDto(
            syncId = "profile-uuid-1",
            name = "Leo Updated",
            birthTimestamp = 1_700_000_000_000L,
            customWakeWindowMinutes = 75,
            dayStartHour = 8,
            maxRecommendedNightFeeds = 2,
            gender = Gender.BOY.name,
            updatedAt = 2_000L,
            isDeleted = false
        )

        val action = SyncMergeEngine.mergeProfile(local = local, remote = remote)

        assertThat(action).isInstanceOf(ProfileMergeAction.UpdateLocal::class.java)
        val merged = (action as ProfileMergeAction.UpdateLocal).profile
        // Shared fields updated
        assertThat(merged.name).isEqualTo("Leo Updated")
        assertThat(merged.customWakeWindowMinutes).isEqualTo(75)
        assertThat(merged.dayStartHour).isEqualTo(8)
        assertThat(merged.maxRecommendedNightFeeds).isEqualTo(2)
        assertThat(merged.gender).isEqualTo(Gender.BOY)
        assertThat(merged.updatedAt).isEqualTo(2_000L)
        // Device-local fields preserved
        assertThat(merged.id).isEqualTo(42L)
        assertThat(merged.isActive).isTrue()
        assertThat(merged.selectedCalendarId).isEqualTo(99L)
        assertThat(merged.notifyBeforeMinutes).isEqualTo(15)
        assertThat(merged.enableCalendarSync).isTrue()
        assertThat(merged.enablePushNotifications).isFalse()
        assertThat(merged.notifyForOptionalNightFeeds).isTrue()
        assertThat(merged.use12HourFormat).isTrue()
    }

    @Test
    fun `mergeProfile keeps local and signals push when local is newer`() {
        val local = BabyProfile(id = 1L, name = "Local Newer", syncId = "p1", updatedAt = 5_000L)
        val remote = RemoteProfileDto(syncId = "p1", name = "Remote Older", updatedAt = 3_000L)

        val action = SyncMergeEngine.mergeProfile(local = local, remote = remote)
        assertThat(action).isEqualTo(ProfileMergeAction.KeepLocalAndPush)
    }

    @Test
    fun `mergeProfile clears isActive when remote soft-deletes active profile`() {
        val local = BabyProfile(id = 1L, name = "Leo", isActive = true, syncId = "p1", updatedAt = 1_000L)
        val remote = RemoteProfileDto(syncId = "p1", name = "Leo", updatedAt = 2_000L, isDeleted = true)

        val action = SyncMergeEngine.mergeProfile(local = local, remote = remote)
        val merged = (action as ProfileMergeAction.UpdateLocal).profile
        assertThat(merged.isDeleted).isTrue()
        assertThat(merged.isActive).isFalse()
    }

    @Test
    fun `mergeEvent preserves local id and calendarEventId when remote is newer`() {
        val local = BabyEvent(
            id = 77L,
            babyProfileId = 3L,
            type = EventType.NURSING,
            startTime = 10_000L,
            endTime = null,
            nursingType = NursingType.LEFT_BREAST,
            calendarEventId = 555L,
            syncId = "event-1",
            updatedAt = 1_000L
        )
        val remote = RemoteEventDto(
            syncId = "event-1",
            babyProfileSyncId = "profile-3",
            type = EventType.NURSING.name,
            startTime = 10_000L,
            endTime = 12_000L,
            nursingType = NursingType.BOTTLE.name,
            amountMl = 120,
            note = "Finished full bottle",
            updatedAt = 2_000L,
            isDeleted = false
        )

        val action = SyncMergeEngine.mergeEvent(local = local, remote = remote, resolvedLocalProfileId = 3L)

        assertThat(action).isInstanceOf(EventMergeAction.UpdateLocal::class.java)
        val merged = (action as EventMergeAction.UpdateLocal).event
        assertThat(merged.id).isEqualTo(77L)
        assertThat(merged.calendarEventId).isEqualTo(555L)
        assertThat(merged.endTime).isEqualTo(12_000L)
        assertThat(merged.nursingType).isEqualTo(NursingType.BOTTLE)
        assertThat(merged.amountMl).isEqualTo(120)
        assertThat(merged.note).isEqualTo("Finished full bottle")
    }

    @Test
    fun `dto roundtrip preserves all shared fields`() {
        val event = BabyEvent(
            id = 10L,
            babyProfileId = 2L,
            type = EventType.DIAPER,
            startTime = 123_456L,
            endTime = 123_456L,
            diaperType = DiaperType.BOTH,
            note = "Morning change",
            syncId = "evt-abc",
            updatedAt = 999_999L,
            isDeleted = false
        )

        val map = RemoteEventDto.fromLocal(event, "prof-xyz").toFirestoreMap()
        val parsed = RemoteEventDto.fromFirestoreMap("evt-abc", map)

        assertThat(parsed).isNotNull()
        assertThat(parsed!!.syncId).isEqualTo("evt-abc")
        assertThat(parsed.babyProfileSyncId).isEqualTo("prof-xyz")
        assertThat(parsed.type).isEqualTo(EventType.DIAPER.name)
        assertThat(parsed.diaperType).isEqualTo(DiaperType.BOTH.name)
        assertThat(parsed.note).isEqualTo("Morning change")
        assertThat(parsed.updatedAt).isEqualTo(999_999L)
    }

    @Test
    fun `inviteCodeGenerator generates valid codes and normalizes formatting`() {
        val code = InviteCodeGenerator.generate()
        assertThat(code).hasLength(6)
        assertThat(code).doesNotContain("0")
        assertThat(code).doesNotContain("O")
        assertThat(code).doesNotContain("I")
        assertThat(code).doesNotContain("L")
        assertThat(code).doesNotContain("1")

        val formatted = InviteCodeGenerator.formatForDisplay(code)
        assertThat(formatted).hasLength(7)
        assertThat(formatted[3]).isEqualTo('-')
        assertThat(InviteCodeGenerator.normalize(" $formatted ")).isEqualTo(code)
    }

    @Test
    fun `isSameChildProfile matches case-insensitive name on same birth date`() {
        val local = BabyProfile(
            name = "  Leo ",
            birthTimestamp = 1_700_000_000_000L,
            syncId = "local-uuid"
        )
        val remoteSame = RemoteProfileDto(
            syncId = "remote-uuid",
            name = "leo",
            birthTimestamp = 1_700_000_060_000L // 1 min later, same calendar day
        )
        val remoteDifferentDay = remoteSame.copy(birthTimestamp = 1_700_000_000_000L + 2 * 86_400_000L)
        val remoteDifferentName = remoteSame.copy(name = "Mia")
        val remoteDeleted = remoteSame.copy(isDeleted = true)

        assertThat(SyncMergeEngine.isSameChildProfile(local, remoteSame)).isTrue()
        assertThat(SyncMergeEngine.isSameChildProfile(local, remoteDifferentDay)).isFalse()
        assertThat(SyncMergeEngine.isSameChildProfile(local, remoteDifferentName)).isFalse()
        assertThat(SyncMergeEngine.isSameChildProfile(local, remoteDeleted)).isFalse()
    }

    @Test
    fun `householdInfo isInviteCodeActive respects expiration timestamp`() {
        val active = HouseholdInfo(householdId = "h1", inviteCode = "ABC234", inviteCodeExpiresAt = 10_000L)
        val expired = HouseholdInfo(householdId = "h1", inviteCode = "ABC234", inviteCodeExpiresAt = 5_000L)
        val missingExpiry = HouseholdInfo(householdId = "h1", inviteCode = "ABC234", inviteCodeExpiresAt = null)

        assertThat(active.isInviteCodeActive(nowMillis = 8_000L)).isTrue()
        assertThat(expired.isInviteCodeActive(nowMillis = 8_000L)).isFalse()
        assertThat(missingExpiry.isInviteCodeActive(nowMillis = 8_000L)).isFalse()
    }

    @Test
    fun `emailAllowlistHelper normalizes and validates emails and household owner check works`() {
        assertThat(EmailAllowlistHelper.normalize("  Parent.One+1@Gmail.COM ")).isEqualTo("parent.one+1@gmail.com")
        assertThat(EmailAllowlistHelper.isValid("parent@gmail.com")).isTrue()
        assertThat(EmailAllowlistHelper.isValid("not-an-email")).isFalse()
        assertThat(EmailAllowlistHelper.isValid("missing@domain")).isFalse()

        val household = HouseholdInfo(householdId = "h1", createdByUid = "owner-uid")
        assertThat(household.isOwner("owner-uid")).isTrue()
        assertThat(household.isOwner("other-uid")).isFalse()
        assertThat(household.isOwner(null)).isFalse()
    }
}
