package com.residentsleeper.data.sync

import android.content.Context
import android.content.SharedPreferences

class SyncPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var householdId: String?
        get() = prefs.getString(KEY_HOUSEHOLD_ID, null)
        set(value) = prefs.edit().putString(KEY_HOUSEHOLD_ID, value).apply()

    var inviteCode: String?
        get() = prefs.getString(KEY_INVITE_CODE, null)
        set(value) = prefs.edit().putString(KEY_INVITE_CODE, value).apply()

    var lastSyncedAt: Long?
        get() {
            val v = prefs.getLong(KEY_LAST_SYNCED_AT, -1L)
            return if (v <= 0L) null else v
        }
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_LAST_SYNCED_AT).apply()
            } else {
                prefs.edit().putLong(KEY_LAST_SYNCED_AT, value).apply()
            }
        }

    fun clearHousehold() {
        prefs.edit()
            .remove(KEY_HOUSEHOLD_ID)
            .remove(KEY_INVITE_CODE)
            .remove(KEY_LAST_SYNCED_AT)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "resident_sleeper_sync_prefs"
        private const val KEY_HOUSEHOLD_ID = "household_id"
        private const val KEY_INVITE_CODE = "invite_code"
        private const val KEY_LAST_SYNCED_AT = "last_synced_at"
    }
}
