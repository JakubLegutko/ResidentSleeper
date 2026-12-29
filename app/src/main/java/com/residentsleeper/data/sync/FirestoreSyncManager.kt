package com.residentsleeper.data.sync

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.SetOptions
import com.residentsleeper.data.local.AppDatabase
import com.residentsleeper.notifications.AlarmRefreshHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FirestoreSyncManager private constructor(context: Context) : SyncPushCallback {

    private val appContext = context.applicationContext
    private val db = AppDatabase.getDatabase(appContext)
    private val profileDao = db.babyProfileDao()
    private val eventDao = db.babyEventDao()
    private val prefs = SyncPreferences(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance().apply {
            firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
                .build()
        }
    }

    private var householdListener: ListenerRegistration? = null
    private var profilesListener: ListenerRegistration? = null
    private var eventsListener: ListenerRegistration? = null
    private var isForegroundActive = false

    private val _syncState = MutableStateFlow(
        SyncUiState(
            lastSyncedAt = prefs.lastSyncedAt,
            status = if (prefs.householdId != null) SyncStatus.IDLE else SyncStatus.DISCONNECTED
        )
    )
    val syncState: StateFlow<SyncUiState> = _syncState.asStateFlow()

    init {
        refreshAuthState()
    }

    fun refreshAuthState() {
        val user = runCatching { auth.currentUser }.getOrNull()
        updateUserState(user)
        if (user != null) {
            scope.launch {
                restoreHouseholdForUser(user)
            }
        }
    }

    private fun updateUserState(user: FirebaseUser?) {
        if (user == null) {
            _syncState.update {
                it.copy(
                    isSignedIn = false,
                    userUid = null,
                    userDisplayName = null,
                    userEmail = null,
                    household = null,
                    status = SyncStatus.DISCONNECTED,
                    pendingJoinCode = null
                )
            }
        } else {
            _syncState.update {
                it.copy(
                    isSignedIn = true,
                    userUid = user.uid,
                    userDisplayName = user.displayName ?: user.email?.substringBefore("@") ?: "Parent",
                    userEmail = user.email,
                    status = if (prefs.householdId != null) SyncStatus.IDLE else SyncStatus.DISCONNECTED
                )
            }
        }
    }

    suspend fun signInWithGoogle(activityContext: Context): Result<Unit> {
        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        val result = GoogleAuthManager.signInWithGoogle(activityContext)
        return result.fold(
            onSuccess = { user ->
                updateUserState(user)
                restoreHouseholdForUser(user)
                _syncState.update { it.copy(isBusy = false) }
                Result.success(Unit)
            },
            onFailure = { error ->
                _syncState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = error.localizedMessage ?: "Google Sign-In failed"
                    )
                }
                Result.failure(error)
            }
        )
    }

    private suspend fun restoreHouseholdForUser(user: FirebaseUser) {
        try {
            val userDoc = firestore.collection(COL_USERS).document(user.uid).get().await()
            val remoteHouseholdId = userDoc.getString("householdId")
            val householdId = remoteHouseholdId ?: prefs.householdId
            if (!householdId.isNullOrBlank()) {
                val householdDoc = firestore.collection(COL_HOUSEHOLDS).document(householdId).get().await()
                val memberUids = (householdDoc.get("memberUids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                if (householdDoc.exists() && user.uid in memberUids) {
                    val info = parseHouseholdInfo(householdId, householdDoc.data ?: emptyMap())
                    val alreadyConnectedLocally = prefs.householdId == householdId

                    if (!alreadyConnectedLocally) {
                        val localEventCount = eventDao.getActiveEventCount()
                        if (localEventCount > 0 && info.inviteCode.isNotBlank()) {
                            // Local data exists on this device -> prompt Replace vs Merge before syncing
                            _syncState.update {
                                it.copy(
                                    pendingJoinCode = info.inviteCode,
                                    status = SyncStatus.DISCONNECTED,
                                    errorMessage = null
                                )
                            }
                            return
                        } else {
                            // Fresh install / empty default profile -> replace cleanly so no dummy profile is uploaded
                            syncMutex.withLock {
                                eventDao.deleteAll()
                                profileDao.deleteAll()
                            }
                        }
                    }

                    prefs.householdId = householdId
                    prefs.inviteCode = info.inviteCode
                    _syncState.update {
                        it.copy(
                            household = info,
                            status = SyncStatus.IDLE,
                            errorMessage = null
                        )
                    }
                    CloudSyncWorker.schedulePeriodic(appContext)
                    if (isForegroundActive) {
                        attachRealtimeListeners(householdId)
                    }
                    syncNow()
                } else {
                    prefs.clearHousehold()
                    _syncState.update { it.copy(household = null, status = SyncStatus.DISCONNECTED) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to restore household (possibly offline): ${e.message}")
            val cachedHouseholdId = prefs.householdId
            if (!cachedHouseholdId.isNullOrBlank()) {
                _syncState.update {
                    it.copy(
                        household = it.household ?: HouseholdInfo(
                            householdId = cachedHouseholdId,
                            inviteCode = prefs.inviteCode.orEmpty()
                        ),
                        status = SyncStatus.OFFLINE
                    )
                }
            }
        }
    }

    suspend fun createHousehold(): Result<HouseholdInfo> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))

        _syncState.update { it.copy(isBusy = true, errorMessage = null, status = SyncStatus.SYNCING) }
        return try {
            val householdId = UUID.randomUUID().toString()
            val inviteCode = generateUniqueInviteCode()
            val now = System.currentTimeMillis()
            val expiresAt = now + INVITE_CODE_TTL_MS
            val displayName = user.displayName ?: user.email?.substringBefore("@") ?: "Parent"
            val email = user.email.orEmpty()

            val memberMap = mapOf(
                "displayName" to displayName,
                "email" to email,
                "joinedAt" to now
            )
            val householdData = mapOf(
                "inviteCode" to inviteCode,
                "inviteCodeExpiresAt" to expiresAt,
                "createdByUid" to user.uid,
                "createdAt" to now,
                "memberUids" to listOf(user.uid),
                "members" to mapOf(user.uid to memberMap),
                "allowedEmails" to emptyList<String>()
            )

            firestore.collection(COL_HOUSEHOLDS).document(householdId).set(householdData).await()
            firestore.collection(COL_INVITE_CODES).document(inviteCode).set(
                mapOf(
                    "householdId" to householdId,
                    "inviteCode" to inviteCode,
                    "createdByUid" to user.uid,
                    "createdAt" to now,
                    "expiresAt" to expiresAt
                )
            ).await()
            firestore.collection(COL_USERS).document(user.uid).set(
                mapOf(
                    "householdId" to householdId,
                    "displayName" to displayName,
                    "email" to email,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()

            prefs.householdId = householdId
            prefs.inviteCode = inviteCode

            val info = HouseholdInfo(
                householdId = householdId,
                inviteCode = inviteCode,
                inviteCodeExpiresAt = expiresAt,
                createdByUid = user.uid,
                members = listOf(HouseholdMember(user.uid, displayName, email, now))
            )
            _syncState.update {
                it.copy(
                    household = info,
                    status = SyncStatus.IDLE,
                    isBusy = false,
                    errorMessage = null
                )
            }

            pushAllLocalData(householdId)
            CloudSyncWorker.schedulePeriodic(appContext)
            if (isForegroundActive) {
                attachRealtimeListeners(householdId)
            }
            markSyncedNow()
            Result.success(info)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create household", e)
            _syncState.update {
                it.copy(
                    isBusy = false,
                    status = SyncStatus.ERROR,
                    errorMessage = e.localizedMessage ?: "Failed to create household"
                )
            }
            Result.failure(e)
        }
    }

    suspend fun regenerateInviteCode(): Result<String> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
        val currentHousehold = _syncState.value.household
        val householdId = currentHousehold?.householdId ?: prefs.householdId
            ?: return Result.failure(IllegalStateException("Not connected to a household."))

        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        return try {
            val oldCode = currentHousehold?.inviteCode ?: prefs.inviteCode
            val newCode = generateUniqueInviteCode()
            val now = System.currentTimeMillis()
            val expiresAt = now + INVITE_CODE_TTL_MS

            firestore.collection(COL_INVITE_CODES).document(newCode).set(
                mapOf(
                    "householdId" to householdId,
                    "inviteCode" to newCode,
                    "createdByUid" to user.uid,
                    "createdAt" to now,
                    "expiresAt" to expiresAt
                )
            ).await()

            firestore.collection(COL_HOUSEHOLDS).document(householdId).update(
                mapOf(
                    "inviteCode" to newCode,
                    "inviteCodeExpiresAt" to expiresAt
                )
            ).await()

            if (!oldCode.isNullOrBlank() && oldCode != newCode) {
                runCatching {
                    firestore.collection(COL_INVITE_CODES).document(oldCode).delete().await()
                }
            }

            prefs.inviteCode = newCode
            _syncState.update { state ->
                state.copy(
                    isBusy = false,
                    household = state.household?.copy(
                        inviteCode = newCode,
                        inviteCodeExpiresAt = expiresAt
                    ),
                    errorMessage = null
                )
            }
            Result.success(newCode)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to regenerate invite code", e)
            _syncState.update {
                it.copy(
                    isBusy = false,
                    errorMessage = e.localizedMessage ?: "Failed to generate new invite code"
                )
            }
            Result.failure(e)
        }
    }

    suspend fun addAllowedEmail(rawEmail: String): Result<Unit> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
        val household = _syncState.value.household
            ?: return Result.failure(IllegalStateException("Not connected to a household."))
        if (!household.isOwner(user.uid)) {
            return Result.failure(IllegalStateException("Only the household owner can manage allowed emails."))
        }
        val normalized = EmailAllowlistHelper.normalize(rawEmail)
        if (!EmailAllowlistHelper.isValid(normalized)) {
            _syncState.update { it.copy(errorMessage = "Please enter a valid email address.") }
            return Result.failure(IllegalArgumentException("Invalid email address."))
        }

        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        return try {
            firestore.collection(COL_HOUSEHOLDS).document(household.householdId)
                .update("allowedEmails", FieldValue.arrayUnion(normalized))
                .await()

            _syncState.update { state ->
                val current = state.household
                val updatedList = ((current?.allowedEmails ?: emptyList()) + normalized).distinct().sorted()
                state.copy(
                    isBusy = false,
                    household = current?.copy(allowedEmails = updatedList),
                    errorMessage = null
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add allowed email", e)
            _syncState.update {
                it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "Failed to add email")
            }
            Result.failure(e)
        }
    }

    suspend fun removeAllowedEmail(email: String): Result<Unit> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
        val household = _syncState.value.household
            ?: return Result.failure(IllegalStateException("Not connected to a household."))
        if (!household.isOwner(user.uid)) {
            return Result.failure(IllegalStateException("Only the household owner can manage allowed emails."))
        }
        val normalized = EmailAllowlistHelper.normalize(email)

        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        return try {
            firestore.collection(COL_HOUSEHOLDS).document(household.householdId)
                .update("allowedEmails", FieldValue.arrayRemove(normalized))
                .await()

            _syncState.update { state ->
                val current = state.household
                val updatedList = (current?.allowedEmails ?: emptyList()).filterNot { it == normalized }
                state.copy(
                    isBusy = false,
                    household = current?.copy(allowedEmails = updatedList),
                    errorMessage = null
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove allowed email", e)
            _syncState.update {
                it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "Failed to remove email")
            }
            Result.failure(e)
        }
    }

    /**
     * Validates an invite code and implements Smart Join:
     * - If local DB has 0 active events, joins immediately and replaces the empty default profile.
     * - If local DB has active events, stores [pendingJoinCode] so UI can prompt Replace vs Merge.
     */
    suspend fun requestJoinHousehold(rawCode: String): Result<Boolean> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
        val normalizedCode = InviteCodeGenerator.normalize(rawCode)
        if (normalizedCode.length < 4) {
            return Result.failure(IllegalArgumentException("Please enter a valid invite code."))
        }

        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        return try {
            val codeDoc = firestore.collection(COL_INVITE_CODES).document(normalizedCode).get().await()
            val expiresAt = codeDoc.getLong("expiresAt") ?: 0L
            if (!codeDoc.exists() || codeDoc.getString("householdId").isNullOrBlank()) {
                _syncState.update {
                    it.copy(isBusy = false, errorMessage = "Invite code not found or expired. Ask the household owner for a new code.")
                }
                return Result.failure(IllegalArgumentException("Invite code not found."))
            }
            if (expiresAt > 0L && System.currentTimeMillis() > expiresAt) {
                _syncState.update {
                    it.copy(isBusy = false, errorMessage = "Invite code has expired. Ask the household owner to generate a new one.")
                }
                return Result.failure(IllegalStateException("Invite code expired."))
            }

            val localEventCount = eventDao.getActiveEventCount()
            if (localEventCount == 0) {
                // Fresh install / empty default profile -> auto-replace seamlessly
                joinHouseholdConfirmed(normalizedCode, replaceLocal = true).map { true }
            } else {
                // Local data exists -> ask user whether to replace or merge
                _syncState.update {
                    it.copy(
                        isBusy = false,
                        pendingJoinCode = normalizedCode,
                        errorMessage = null
                    )
                }
                Result.success(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to validate invite code", e)
            _syncState.update {
                it.copy(
                    isBusy = false,
                    status = SyncStatus.ERROR,
                    errorMessage = e.localizedMessage ?: "Failed to check invite code"
                )
            }
            Result.failure(e)
        }
    }

    fun dismissPendingJoin() {
        _syncState.update { it.copy(pendingJoinCode = null) }
    }

    suspend fun joinHouseholdConfirmed(rawCode: String, replaceLocal: Boolean): Result<HouseholdInfo> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("Please sign in with Google first."))
        val normalizedCode = InviteCodeGenerator.normalize(rawCode)

        _syncState.update {
            it.copy(isBusy = true, pendingJoinCode = null, errorMessage = null, status = SyncStatus.SYNCING)
        }

        return try {
            val codeDoc = firestore.collection(COL_INVITE_CODES).document(normalizedCode).get().await()
            val householdId = codeDoc.getString("householdId")
                ?: throw IllegalArgumentException("Invite code not found or expired.")
            val expiresAt = codeDoc.getLong("expiresAt") ?: 0L
            if (expiresAt > 0L && System.currentTimeMillis() > expiresAt) {
                throw IllegalStateException("Invite code has expired. Ask the household owner to generate a new one.")
            }

            val now = System.currentTimeMillis()
            val displayName = user.displayName ?: user.email?.substringBefore("@") ?: "Parent"
            val email = user.email.orEmpty()

            val householdRef = firestore.collection(COL_HOUSEHOLDS).document(householdId)
            householdRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(user.uid),
                    "members.${user.uid}" to mapOf(
                        "displayName" to displayName,
                        "email" to email,
                        "joinedAt" to now
                    )
                )
            ).await()

            firestore.collection(COL_USERS).document(user.uid).set(
                mapOf(
                    "householdId" to householdId,
                    "displayName" to displayName,
                    "email" to email,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()

            if (replaceLocal) {
                syncMutex.withLock {
                    eventDao.deleteAll()
                    profileDao.deleteAll()
                }
            }

            prefs.householdId = householdId
            prefs.inviteCode = normalizedCode

            val updatedDoc = householdRef.get().await()
            val info = parseHouseholdInfo(householdId, updatedDoc.data ?: emptyMap())
            _syncState.update {
                it.copy(
                    household = info,
                    status = SyncStatus.IDLE,
                    isBusy = false,
                    errorMessage = null
                )
            }

            // Pull remote data first (and if merging, push local records afterwards)
            syncNow()
            if (!replaceLocal) {
                pushAllLocalData(householdId)
            }

            CloudSyncWorker.schedulePeriodic(appContext)
            if (isForegroundActive) {
                attachRealtimeListeners(householdId)
            }
            Result.success(info)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to join household", e)
            val friendlyMessage = if (e.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true) {
                "Unable to join. Make sure the invite code hasn't expired, the household isn't full (max 5), and your email is on the owner's allowlist."
            } else {
                e.localizedMessage ?: "Failed to join household"
            }
            _syncState.update {
                it.copy(
                    isBusy = false,
                    status = SyncStatus.ERROR,
                    errorMessage = friendlyMessage
                )
            }
            Result.failure(e)
        }
    }

    suspend fun leaveHousehold(): Result<Unit> {
        val user = runCatching { auth.currentUser }.getOrNull()
        val householdId = prefs.householdId
        _syncState.update { it.copy(isBusy = true, errorMessage = null) }
        return try {
            detachRealtimeListeners()
            CloudSyncWorker.cancelPeriodic(appContext)

            if (user != null && !householdId.isNullOrBlank()) {
                runCatching {
                    firestore.collection(COL_HOUSEHOLDS).document(householdId).update(
                        mapOf(
                            "memberUids" to FieldValue.arrayRemove(user.uid),
                            "members.${user.uid}" to FieldValue.delete()
                        )
                    ).await()
                }
                runCatching {
                    firestore.collection(COL_USERS).document(user.uid)
                        .update("householdId", FieldValue.delete())
                        .await()
                }
            }

            prefs.clearHousehold()
            _syncState.update {
                it.copy(
                    household = null,
                    status = SyncStatus.DISCONNECTED,
                    lastSyncedAt = null,
                    isBusy = false,
                    errorMessage = null
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            _syncState.update {
                it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "Failed to leave household")
            }
            Result.failure(e)
        }
    }

    suspend fun signOut(context: Context) {
        detachRealtimeListeners()
        CloudSyncWorker.cancelPeriodic(appContext)
        prefs.clearHousehold()
        GoogleAuthManager.signOut(context)
        updateUserState(null)
    }

    fun startForegroundSync() {
        isForegroundActive = true
        val householdId = prefs.householdId
        val user = runCatching { auth.currentUser }.getOrNull()
        if (user != null && !householdId.isNullOrBlank()) {
            attachRealtimeListeners(householdId)
            scope.launch { syncNow() }
        }
    }

    fun stopForegroundSync() {
        isForegroundActive = false
        detachRealtimeListeners()
    }

    private fun attachRealtimeListeners(householdId: String) {
        detachRealtimeListeners()
        val householdRef = firestore.collection(COL_HOUSEHOLDS).document(householdId)

        householdListener = householdRef.addSnapshotListener { snapshot, error ->
            if (error != null) {
                Log.w(TAG, "Household listener error: ${error.message}")
                return@addSnapshotListener
            }
            if (snapshot != null && snapshot.exists()) {
                val info = parseHouseholdInfo(householdId, snapshot.data ?: emptyMap())
                _syncState.update { it.copy(household = info) }
            }
        }

        profilesListener = householdRef.collection(COL_PROFILES)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Profiles listener error: ${error.message}")
                    _syncState.update { it.copy(status = SyncStatus.OFFLINE) }
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val remoteProfiles = snapshot.documents.map { doc ->
                        RemoteProfileDto.fromFirestoreMap(doc.id, doc.data ?: emptyMap())
                    }
                    scope.launch {
                        applyRemoteProfiles(householdId, remoteProfiles)
                        markSyncedNow()
                    }
                }
            }

        eventsListener = householdRef.collection(COL_EVENTS)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Events listener error: ${error.message}")
                    _syncState.update { it.copy(status = SyncStatus.OFFLINE) }
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val remoteEvents = snapshot.documents.mapNotNull { doc ->
                        RemoteEventDto.fromFirestoreMap(doc.id, doc.data ?: emptyMap())
                    }
                    scope.launch {
                        applyRemoteEvents(householdId, remoteEvents)
                        AlarmRefreshHelper.refreshAlarmsForActiveProfile(appContext)
                        markSyncedNow()
                    }
                }
            }
    }

    private fun detachRealtimeListeners() {
        householdListener?.remove()
        householdListener = null
        profilesListener?.remove()
        profilesListener = null
        eventsListener?.remove()
        eventsListener = null
    }

    suspend fun syncNow(): Boolean {
        val user = runCatching { auth.currentUser }.getOrNull() ?: return false
        val householdId = prefs.householdId ?: return false

        _syncState.update { it.copy(status = SyncStatus.SYNCING, errorMessage = null) }
        return try {
            val householdRef = firestore.collection(COL_HOUSEHOLDS).document(householdId)
            val householdDoc = householdRef.get().await()
            if (householdDoc.exists()) {
                val info = parseHouseholdInfo(householdId, householdDoc.data ?: emptyMap())
                _syncState.update { it.copy(household = info) }
            }

            // 1. Pull & merge profiles
            val profileSnapshots = householdRef.collection(COL_PROFILES).get().await()
            val remoteProfiles = profileSnapshots.documents.map { doc ->
                RemoteProfileDto.fromFirestoreMap(doc.id, doc.data ?: emptyMap())
            }
            applyRemoteProfiles(householdId, remoteProfiles)

            // Push any local profiles missing from remote
            val remoteProfileIds = remoteProfiles.map { it.syncId }.toSet()
            val localProfiles = profileDao.getAllProfilesIncludingDeleted()
            for (local in localProfiles) {
                if (local.syncId !in remoteProfileIds) {
                    pushProfileInternal(householdId, local)
                }
            }

            // 2. Pull & merge events
            val eventSnapshots = householdRef.collection(COL_EVENTS).get().await()
            val remoteEvents = eventSnapshots.documents.mapNotNull { doc ->
                RemoteEventDto.fromFirestoreMap(doc.id, doc.data ?: emptyMap())
            }
            applyRemoteEvents(householdId, remoteEvents)

            // Push any local events missing from remote
            val remoteEventIds = remoteEvents.map { it.syncId }.toSet()
            val profileSyncMap = profileDao.getAllProfilesIncludingDeleted().associate { it.id to it.syncId }
            val localEvents = eventDao.getAllEventsIncludingDeleted()
            for (local in localEvents) {
                if (local.syncId !in remoteEventIds) {
                    val profileSyncId = profileSyncMap[local.babyProfileId] ?: continue
                    pushEventInternal(householdId, local, profileSyncId)
                }
            }

            AlarmRefreshHelper.refreshAlarmsForActiveProfile(appContext)
            markSyncedNow()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Sync failed: ${e.message}")
            _syncState.update {
                it.copy(
                    status = SyncStatus.OFFLINE,
                    errorMessage = e.localizedMessage
                )
            }
            false
        }
    }

    private suspend fun applyRemoteProfiles(householdId: String, remoteProfiles: List<RemoteProfileDto>) {
        syncMutex.withLock {
            val remoteSyncIds = remoteProfiles.map { it.syncId }.toSet()
            for (remote in remoteProfiles) {
                var local = profileDao.getProfileBySyncId(remote.syncId)

                // If no exact syncId match, check if an unsynced local profile represents the same child
                // (same name + birth date) so Merge adopts the remote syncId instead of duplicating.
                if (local == null && !remote.isDeleted) {
                    val candidate = profileDao.getAllProfilesSync().firstOrNull { existing ->
                        existing.syncId !in remoteSyncIds && SyncMergeEngine.isSameChildProfile(existing, remote)
                    }
                    if (candidate != null) {
                        val adopted = candidate.copy(syncId = remote.syncId)
                        profileDao.update(adopted)
                        local = adopted
                    }
                }

                when (val action = SyncMergeEngine.mergeProfile(local, remote)) {
                    is ProfileMergeAction.InsertLocal -> profileDao.insert(action.profile)
                    is ProfileMergeAction.UpdateLocal -> profileDao.update(action.profile)
                    is ProfileMergeAction.KeepLocalAndPush -> {
                        if (local != null) pushProfileInternal(householdId, local)
                    }
                    ProfileMergeAction.NoOp -> Unit
                }
            }
            ensureActiveProfileExists()
        }
    }

    private suspend fun applyRemoteEvents(householdId: String, remoteEvents: List<RemoteEventDto>) {
        syncMutex.withLock {
            val profileBySyncId = profileDao.getAllProfilesIncludingDeleted().associateBy { it.syncId }
            for (remote in remoteEvents) {
                val resolvedProfile = profileBySyncId[remote.babyProfileSyncId] ?: continue
                val local = eventDao.getEventBySyncId(remote.syncId)
                when (val action = SyncMergeEngine.mergeEvent(local, remote, resolvedProfile.id)) {
                    is EventMergeAction.InsertLocal -> eventDao.insert(action.event)
                    is EventMergeAction.UpdateLocal -> eventDao.update(action.event)
                    is EventMergeAction.KeepLocalAndPush -> {
                        if (local != null) pushEventInternal(householdId, local, resolvedProfile.syncId)
                    }
                    EventMergeAction.NoOp -> Unit
                }
            }
        }
    }

    private suspend fun ensureActiveProfileExists() {
        val active = profileDao.getActiveProfile()
        if (active == null) {
            val remaining = profileDao.getAllProfilesSync()
            if (remaining.isNotEmpty()) {
                profileDao.setActiveProfile(remaining.first().id)
            }
        }
    }

    private suspend fun pushAllLocalData(householdId: String) {
        val profiles = profileDao.getAllProfilesIncludingDeleted()
        val profileSyncMap = mutableMapOf<Long, String>()
        for (profile in profiles) {
            profileSyncMap[profile.id] = profile.syncId
            pushProfileInternal(householdId, profile)
        }
        val events = eventDao.getAllEventsIncludingDeleted()
        for (event in events) {
            val profileSyncId = profileSyncMap[event.babyProfileId] ?: continue
            pushEventInternal(householdId, event, profileSyncId)
        }
    }

    private suspend fun pushProfileInternal(householdId: String, profile: com.residentsleeper.data.model.BabyProfile) {
        try {
            val dto = RemoteProfileDto.fromLocal(profile)
            firestore.collection(COL_HOUSEHOLDS)
                .document(householdId)
                .collection(COL_PROFILES)
                .document(dto.syncId)
                .set(dto.toFirestoreMap(), SetOptions.merge())
                .await()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to push profile ${profile.syncId}: ${e.message}")
        }
    }

    private suspend fun pushEventInternal(
        householdId: String,
        event: com.residentsleeper.data.model.BabyEvent,
        profileSyncId: String
    ) {
        try {
            val dto = RemoteEventDto.fromLocal(event, profileSyncId)
            firestore.collection(COL_HOUSEHOLDS)
                .document(householdId)
                .collection(COL_EVENTS)
                .document(dto.syncId)
                .set(dto.toFirestoreMap(), SetOptions.merge())
                .await()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to push event ${event.syncId}: ${e.message}")
        }
    }

    // --- SyncPushCallback from BabyRepository ---

    override fun onProfileChanged(profileId: Long) {
        val householdId = prefs.householdId ?: return
        if (runCatching { auth.currentUser }.getOrNull() == null) return
        scope.launch {
            val profile = profileDao.getProfileById(profileId) ?: return@launch
            pushProfileInternal(householdId, profile)
            markSyncedNow()
        }
    }

    override fun onEventChanged(eventId: Long) {
        val householdId = prefs.householdId ?: return
        if (runCatching { auth.currentUser }.getOrNull() == null) return
        scope.launch {
            val event = eventDao.getEventById(eventId) ?: return@launch
            val profile = profileDao.getProfileById(event.babyProfileId) ?: return@launch
            pushEventInternal(householdId, event, profile.syncId)
            markSyncedNow()
        }
    }

    override fun onBulkLocalChange() {
        val householdId = prefs.householdId ?: return
        if (runCatching { auth.currentUser }.getOrNull() == null) return
        scope.launch {
            pushAllLocalData(householdId)
            markSyncedNow()
        }
    }

    private fun markSyncedNow() {
        val now = System.currentTimeMillis()
        prefs.lastSyncedAt = now
        _syncState.update {
            it.copy(
                status = if (prefs.householdId != null) SyncStatus.IDLE else SyncStatus.DISCONNECTED,
                lastSyncedAt = now,
                errorMessage = null
            )
        }
    }

    private suspend fun generateUniqueInviteCode(): String {
        repeat(5) {
            val candidate = InviteCodeGenerator.generate()
            val exists = firestore.collection(COL_INVITE_CODES).document(candidate).get().await().exists()
            if (!exists) return candidate
        }
        return InviteCodeGenerator.generate(8)
    }

    private fun parseHouseholdInfo(householdId: String, data: Map<String, Any?>): HouseholdInfo {
        val inviteCode = (data["inviteCode"] as? String).orEmpty()
        val inviteCodeExpiresAt = (data["inviteCodeExpiresAt"] as? Number)?.toLong()
        val createdByUid = (data["createdByUid"] as? String).orEmpty()
        val rawMembers = data["members"] as? Map<*, *>
        val members = rawMembers?.mapNotNull { (uidKey, value) ->
            val uid = uidKey as? String ?: return@mapNotNull null
            val infoMap = value as? Map<*, *> ?: return@mapNotNull null
            HouseholdMember(
                uid = uid,
                displayName = (infoMap["displayName"] as? String).orEmpty().ifBlank { "Parent" },
                email = (infoMap["email"] as? String).orEmpty(),
                joinedAt = (infoMap["joinedAt"] as? Number)?.toLong() ?: 0L
            )
        }?.sortedBy { it.joinedAt } ?: emptyList()

        val allowedEmails = (data["allowedEmails"] as? List<*>)
            ?.filterIsInstance<String>()
            ?.map { EmailAllowlistHelper.normalize(it) }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.sorted()
            ?: emptyList()

        return HouseholdInfo(
            householdId = householdId,
            inviteCode = inviteCode,
            inviteCodeExpiresAt = inviteCodeExpiresAt,
            createdByUid = createdByUid,
            members = members,
            allowedEmails = allowedEmails
        )
    }

    fun clearError() {
        _syncState.update { it.copy(errorMessage = null) }
    }

    companion object {
        private const val TAG = "FirestoreSyncManager"
        const val INVITE_CODE_TTL_MS = 15L * 60L * 1000L // 15 minutes
        const val MAX_HOUSEHOLD_MEMBERS = 5
        private const val COL_USERS = "users"
        private const val COL_HOUSEHOLDS = "households"
        private const val COL_INVITE_CODES = "inviteCodes"
        private const val COL_PROFILES = "profiles"
        private const val COL_EVENTS = "events"

        @Volatile
        private var INSTANCE: FirestoreSyncManager? = null

        fun getInstance(context: Context): FirestoreSyncManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: FirestoreSyncManager(context).also { INSTANCE = it }
            }
        }
    }
}
