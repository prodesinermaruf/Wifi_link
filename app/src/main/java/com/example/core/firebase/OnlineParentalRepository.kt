package com.example.core.firebase

import android.content.Context
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.ParentalDeviceRole
import com.example.core.security.AuthSecurityManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class OnlineParentalRepository(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth?,
    private val authSecurityManager: AuthSecurityManager = AuthSecurityManager(),
) {
    constructor(context: Context) : this(
        db = FirebaseClientProvider.getFirestore(context),
        auth = FirebaseClientProvider.getAuth(context),
        authSecurityManager = AuthSecurityManager(),
    )

    private fun requireAuthenticatedUser(): FirebaseUser {
        return auth?.currentUser
            ?: throw IllegalStateException("Please sign in with your Google account first.")
    }

    private fun requireDb(): FirebaseFirestore {
        return db ?: throw IllegalStateException("Cloud Firestore database is unavailable.")
    }

    suspend fun upsertUserProfile(
        requestedTier: OnlineAccountTier,
        mobileNumberInput: String,
        displayNameOverride: String? = null,
        advancedPasswordInput: String? = null,
    ): Result<UserAccountProfile> {
        val current = auth?.currentUser
        var docPath = "users/${current?.uid ?: "unauthenticated"}"
        return try {
            val firestore = requireDb()
            val firebaseUser = requireAuthenticatedUser()
            val uid = firebaseUser.uid
            val email = FirebaseClientProvider.normalizeEmail(firebaseUser.email)
                ?: return Result.failure(IllegalArgumentException("Google account email is missing."))

            val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileNumberInput)
            if (requestedTier == OnlineAccountTier.ADVANCED && !FirebaseClientProvider.isValidMobileNumber(normalizedPhone)) {
                return Result.failure(
                    IllegalArgumentException("Enter a valid mobile number (7–16 digits) to unlock Advanced Account."),
                )
            }
            if (normalizedPhone.isNotEmpty() && !FirebaseClientProvider.isValidMobileNumber(normalizedPhone)) {
                return Result.failure(IllegalArgumentException("Invalid mobile number format."))
            }

            val docRef = firestore.collection("users").document(uid)
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            val existingProfile = existingSnap.toObject(
                UserAccountProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )

            var nextSalt = existingProfile?.advancedPasswordSalt.orEmpty()
            var nextHash = existingProfile?.advancedPasswordHash.orEmpty()
            if (requestedTier == OnlineAccountTier.ADVANCED) {
                val rawPass = advancedPasswordInput?.trim().orEmpty()
                if (rawPass.isEmpty()) {
                    return Result.failure(
                        IllegalArgumentException("Enter the Online Parent Pass to continue."),
                    )
                }
                if (!authSecurityManager.verifyOnlineParentPass(rawPass)) {
                    return Result.failure(
                        IllegalArgumentException("Incorrect Online Parent Pass."),
                    )
                }
                if (nextSalt.isBlank() || nextHash.isBlank()) {
                    val chars = rawPass.toCharArray()
                    val hashed = try {
                        authSecurityManager.hashPassword(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                    nextSalt = hashed.saltBase64
                    nextHash = hashed.hashBase64
                }
            }

            val resolvedMobile = when {
                normalizedPhone.isNotEmpty() -> normalizedPhone
                !existingProfile?.mobileNumber.isNullOrBlank() -> existingProfile.mobileNumber
                else -> ""
            }
            val resolvedTier = if (requestedTier == OnlineAccountTier.ADVANCED) {
                OnlineAccountTier.ADVANCED
            } else {
                OnlineAccountTier.NORMAL
            }

            val finalMobile = if (resolvedTier == OnlineAccountTier.ADVANCED) {
                resolvedMobile
            } else {
                normalizedPhone
            }

            val displayName = (displayNameOverride?.trim()?.takeIf { it.isNotBlank() }
                ?: firebaseUser.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@"))
                .take(100)

            val preserveSuperAdmin = resolvedTier == OnlineAccountTier.ADVANCED &&
                (existingProfile?.superAdminEnabled == true) &&
                FirebaseClientProvider.isBootstrappedSuperAdminEmail(email)

            if (existingSnap.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "displayName" to displayName,
                    "mobileNumber" to finalMobile,
                    "accountTier" to resolvedTier.name,
                    "superAdminEnabled" to preserveSuperAdmin,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (nextSalt.isNotBlank() && nextHash.isNotBlank()) {
                    updates["advancedPasswordSalt"] = nextSalt
                    updates["advancedPasswordHash"] = nextHash
                }
                docRef.update(updates).await()
            } else {
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "mobileNumber" to finalMobile,
                    "accountTier" to resolvedTier.name,
                    "superAdminEnabled" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (nextSalt.isNotBlank() && nextHash.isNotBlank()) {
                    payload["advancedPasswordSalt"] = nextSalt
                    payload["advancedPasswordHash"] = nextHash
                }
                docRef.set(payload).await()
            }

            val updatedSnap = docRef.get().await()
            val profile = updatedSnap.toObject(
                UserAccountProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            ) ?: UserAccountProfile(
                userId = uid,
                email = email,
                displayName = displayName,
                mobileNumber = finalMobile,
                accountTier = resolvedTier.name,
                advancedPasswordSalt = nextSalt,
                advancedPasswordHash = nextHash,
                superAdminEnabled = preserveSuperAdmin,
            )
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun linkMobileToUpgradeAdvanced(
        mobileNumberInput: String,
        advancedPasswordInput: String,
    ): Result<UserAccountProfile> {
        return upsertUserProfile(
            requestedTier = OnlineAccountTier.ADVANCED,
            mobileNumberInput = mobileNumberInput,
            advancedPasswordInput = advancedPasswordInput,
        )
    }

    suspend fun setSuperAdminEnabled(enabled: Boolean): Result<Unit> {
        val current = auth?.currentUser ?: return Result.success(Unit)
        val firestore = db ?: return Result.success(Unit)
        val email = FirebaseClientProvider.normalizeEmail(current.email)
        if (!FirebaseClientProvider.isBootstrappedSuperAdminEmail(email)) {
            return Result.success(Unit)
        }
        val docRef = firestore.collection("users").document(current.uid)
        return try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "superAdminEnabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun restoreOrCreateProfileIfMissing(): Result<UserAccountProfile> {
        val current = auth?.currentUser
        var docPath = "users/${current?.uid ?: "unauthenticated"}"
        return try {
            val firestore = requireDb()
            val firebaseUser = requireAuthenticatedUser()
            val docRef = firestore.collection("users").document(firebaseUser.uid)
            docPath = docRef.path
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existing = snap.toObject(
                    UserAccountProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
                if (existing != null) {
                    return Result.success(existing)
                }
            }
            upsertUserProfile(
                requestedTier = OnlineAccountTier.NORMAL,
                mobileNumberInput = "",
                displayNameOverride = firebaseUser.displayName,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath, auth)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserAccountProfile?> {
        val firestore = db ?: return flowOf(null)
        if (userId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(null)
        }
        val path = "users/$userId"
        return firestore.collection("users").document(userId)
            .snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) null
                else snapshot.toObject(
                    UserAccountProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.GET, path, auth)
                }
                emit(null)
            }
    }

    private val cachedOwnNodes = java.util.concurrent.ConcurrentHashMap<String, OnlineDeviceNode>()

    suspend fun publishDevicePresence(
        snapshot: OnlinePresenceSnapshot,
        online: Boolean = true,
    ): Result<Unit> {
        val current = auth?.currentUser
        var docPath = "users/${current?.uid ?: "unauthenticated"}/online_devices"
        return try {
            val firestore = requireDb()
            val firebaseUser = requireAuthenticatedUser()
            val uid = firebaseUser.uid
            val email = FirebaseClientProvider.normalizeEmail(firebaseUser.email)
                ?: return Result.failure(IllegalArgumentException("Verified Google email required."))
            val deviceId = FirebaseClientProvider.sanitizeFirestoreId(snapshot.deviceId)
            val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(snapshot.mobileNumber)
            if (snapshot.accountTier == OnlineAccountTier.ADVANCED &&
                !FirebaseClientProvider.isValidMobileNumber(normalizedPhone)
            ) {
                return Result.failure(IllegalArgumentException("Advanced device presence requires a valid mobile number."))
            }

            val docRef = firestore.collection("users").document(uid)
                .collection("online_devices").document(deviceId)
            val globalRef = firestore.collection("global_devices").document(deviceId)
            docPath = docRef.path

            val cacheKey = "$uid:$deviceId"
            val existingNode = cachedOwnNodes[cacheKey] ?: run {
                val existingSnap = runCatching { docRef.get().await() }.getOrNull()
                existingSnap?.toObject(
                    OnlineDeviceNode::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )?.also { cachedOwnNodes[cacheKey] = it }
            }
            val effectiveCredentialVersion = maxOf(
                snapshot.credentialVersion.coerceAtLeast(1),
                existingNode?.credentialVersion?.coerceAtLeast(1) ?: 1,
            )
            val effectiveApproved = existingNode?.pairingApproved ?: snapshot.pairingApproved
            val effectiveRevoked = existingNode?.revoked ?: snapshot.revoked
            val effectiveFcm = snapshot.fcmToken?.takeIf { it.isNotBlank() }
                ?: existingNode?.fcmToken?.takeIf { it.isNotBlank() }

            val payload = mapOf(
                "userId" to uid,
                "email" to email,
                "mobileNumber" to normalizedPhone,
                "accountTier" to snapshot.accountTier.name,
                "deviceId" to deviceId,
                "deviceName" to snapshot.deviceName.trim().ifBlank { "WiFiLink Device" }.take(100),
                "deviceRole" to snapshot.deviceRole.name,
                "pairingApproved" to effectiveApproved,
                "revoked" to effectiveRevoked,
                "credentialVersion" to effectiveCredentialVersion,
                "platform" to snapshot.platform.name,
                "localIp" to snapshot.localIp?.take(64),
                "hostPort" to snapshot.hostPort.coerceIn(0, 65535),
                "fingerprint" to snapshot.fingerprint.take(128),
                "fcmToken" to effectiveFcm?.take(512),
                "networkType" to snapshot.networkType.take(24),
                "connectionMode" to snapshot.connectionMode.name,
                "latencyMs" to snapshot.latencyMs.coerceIn(-1, 60000),
                "connectionQuality" to snapshot.connectionQuality.name,
                "screenTimeTodayMinutes" to snapshot.screenTimeTodayMinutes.coerceIn(0, 1440),
                "osVersion" to snapshot.osVersion.take(64).takeIf { it.isNotBlank() },
                "online" to (online && !effectiveRevoked),
                "isSyncedLanPeer" to snapshot.isSyncedLanPeer,
                "batteryPercent" to snapshot.batteryPercent?.coerceIn(-1, 100),
                "activeAppName" to snapshot.activeAppName?.take(120),
                "downtimeEnabled" to snapshot.downtimeEnabled,
                "dailyLimitMinutes" to snapshot.dailyLimitMinutes.coerceIn(0, 1440),
                "screenLocked" to snapshot.screenLocked,
                "lastSeenAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }

            cachedOwnNodes[cacheKey] = OnlineDeviceNode(
                userId = uid,
                email = email,
                mobileNumber = normalizedPhone,
                accountTier = snapshot.accountTier.name,
                deviceId = deviceId,
                deviceName = snapshot.deviceName.trim().ifBlank { "WiFiLink Device" }.take(100),
                deviceRole = snapshot.deviceRole.name,
                pairingApproved = effectiveApproved,
                revoked = effectiveRevoked,
                credentialVersion = effectiveCredentialVersion,
                platform = snapshot.platform.name,
                localIp = snapshot.localIp?.take(64).orEmpty(),
                hostPort = snapshot.hostPort.coerceIn(0, 65535),
                fingerprint = snapshot.fingerprint.take(128),
                fcmToken = effectiveFcm?.take(512).orEmpty(),
            )
            docRef.set(payload).await()
            runCatching { globalRef.set(payload).await() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun syncLanPeerSnapshot(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        localIp: String,
        hostPort: Int,
        fingerprint: String,
        online: Boolean,
        revoked: Boolean,
        accountTier: OnlineAccountTier,
        mobileNumber: String,
        batteryPercent: Int = -1,
    ): Result<Unit> {
        val current = auth?.currentUser ?: return Result.success(Unit)
        val firestore = db ?: return Result.success(Unit)
        val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileNumber)
        if (accountTier == OnlineAccountTier.ADVANCED &&
            !FirebaseClientProvider.isValidMobileNumber(normalizedPhone)
        ) {
            return Result.success(Unit)
        }
        return publishDevicePresence(
            snapshot = OnlinePresenceSnapshot(
                deviceId = peerId,
                deviceName = deviceName,
                deviceRole = ParentalDeviceRole.CHILD,
                pairingApproved = !revoked,
                revoked = revoked,
                credentialVersion = 1,
                platform = platform,
                localIp = localIp.takeIf { it.isNotBlank() },
                hostPort = hostPort.coerceIn(0, 65535),
                fingerprint = fingerprint,
                networkType = if (online) "LAN_PEER" else "OFFLINE",
                connectionQuality = if (online) HybridConnectionQuality.EXCELLENT else HybridConnectionQuality.OFFLINE,
                batteryPercent = batteryPercent.takeIf { it in 0..100 },
                activeAppName = if (online) "LAN Peer Active" else "Offline / Paired",
                downtimeEnabled = false,
                dailyLimitMinutes = 0,
                screenLocked = false,
                accountTier = accountTier,
                mobileNumber = normalizedPhone,
                isSyncedLanPeer = true,
            ),
            online = online,
        )
    }

    suspend fun approveOrRevokeDevice(
        deviceId: String,
        approved: Boolean,
        revoked: Boolean,
        incrementCredentialVersion: Boolean = false,
        newRole: ParentalDeviceRole? = null,
        targetUserIdOverride: String? = null,
    ): Result<Unit> {
        val current = auth?.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val firestore = db ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val cleanId = FirebaseClientProvider.sanitizeFirestoreId(deviceId)
        val globalRef = firestore.collection("global_devices").document(cleanId)
        val targetIsOwn = targetUserIdOverride.isNullOrBlank() || targetUserIdOverride == current.uid
        val docRef = firestore.collection("users").document(current.uid)
            .collection("online_devices").document(cleanId)
        return try {
            val baseRef = if (targetIsOwn) docRef else globalRef
            val existing = baseRef.get().await().toObject(
                OnlineDeviceNode::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
            val nextVersion = (existing?.credentialVersion ?: 1).let {
                if (incrementCredentialVersion) it + 1 else it
            }.coerceAtLeast(1)
            val updates = mutableMapOf<String, Any>(
                "pairingApproved" to approved,
                "revoked" to revoked,
                "credentialVersion" to nextVersion,
                "lastSeenAt" to FieldValue.serverTimestamp(),
            )
            if (revoked) {
                updates["online"] = false
                updates["hostPort"] = 0
            }
            if (newRole != null) {
                updates["deviceRole"] = newRole.name
            }
            if (targetIsOwn) {
                cachedOwnNodes.remove("${current.uid}:$cleanId")
                runCatching { docRef.update(updates).await() }
            }
            runCatching { globalRef.update(updates).await() }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun updateFcmToken(deviceId: String, fcmToken: String): Result<Unit> {
        val current = auth?.currentUser ?: return Result.success(Unit)
        val firestore = db ?: return Result.success(Unit)
        if (fcmToken.isBlank()) return Result.success(Unit)
        val cleanId = FirebaseClientProvider.sanitizeFirestoreId(deviceId)
        val docRef = firestore.collection("users").document(current.uid)
            .collection("online_devices").document(cleanId)
        return try {
            val snap = docRef.get().await()
            if (snap.exists()) {
                cachedOwnNodes.remove("${current.uid}:$cleanId")
                val updates = mapOf(
                    "fcmToken" to fcmToken.take(512),
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updates).await()
                runCatching {
                    firestore.collection("global_devices").document(cleanId).update(updates).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun markDeviceOffline(deviceId: String): Result<Unit> {
        val current = auth?.currentUser ?: return Result.success(Unit)
        val firestore = db ?: return Result.success(Unit)
        val cleanId = FirebaseClientProvider.sanitizeFirestoreId(deviceId)
        val docRef = firestore.collection("users").document(current.uid)
            .collection("online_devices").document(cleanId)
        return try {
            val updates = mapOf(
                "online" to false,
                "hostPort" to 0,
                "connectionQuality" to HybridConnectionQuality.OFFLINE.name,
                "lastSeenAt" to FieldValue.serverTimestamp(),
            )
            docRef.update(updates).await()
            runCatching {
                firestore.collection("global_devices").document(cleanId).update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    fun observeOnlineDevices(userId: String): Flow<List<OnlineDeviceNode>> {
        val firestore = db ?: return flowOf(emptyList())
        if (userId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(emptyList())
        }
        val path = "users/$userId/online_devices"
        return firestore.collection("users").document(userId)
            .collection("online_devices")
            .snapshots()
            .map { querySnapshot ->
                querySnapshot.toObjects(
                    OnlineDeviceNode::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).sortedWith(compareByDescending<OnlineDeviceNode> { it.online && !it.revoked }.thenBy { it.deviceName.lowercase() })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path, auth)
                }
                emit(emptyList())
            }
    }

    suspend fun sendParentalCommand(
        mobileNumber: String,
        senderDeviceId: String,
        targetDeviceId: String,
        action: ParentalCommandAction,
        payloadNote: String? = null,
        dailyLimitMinutes: Int? = null,
        ttlMs: Long = 5L * 60_000L,
    ): Result<Unit> {
        val current = auth?.currentUser
        var docPath = "users/${current?.uid ?: "unauthenticated"}/parental_commands"
        return try {
            val firestore = requireDb()
            val firebaseUser = requireAuthenticatedUser()
            val uid = firebaseUser.uid
            val email = FirebaseClientProvider.normalizeEmail(firebaseUser.email)
                ?: return Result.failure(IllegalArgumentException("Google account email required."))
            val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileNumber)
            if (!FirebaseClientProvider.isValidMobileNumber(normalizedPhone)) {
                return Result.failure(
                    IllegalArgumentException("Advanced Account mobile number required for Online Parental Control."),
                )
            }

            val cleanTarget = FirebaseClientProvider.sanitizeFirestoreId(targetDeviceId)
            val cleanSender = FirebaseClientProvider.sanitizeFirestoreId(senderDeviceId)
            val docRef = firestore.collection("users").document(uid)
                .collection("parental_commands").document()
            docPath = docRef.path

            val expiresAtMs = System.currentTimeMillis() + ttlMs.coerceAtLeast(30_000L)
            val payload = mapOf(
                "userId" to uid,
                "email" to email,
                "mobileNumber" to normalizedPhone,
                "targetDeviceId" to cleanTarget,
                "senderDeviceId" to cleanSender,
                "senderRole" to ParentalDeviceRole.PARENT.name,
                "action" to action.name,
                "status" to ParentalCommandStatus.PENDING.name,
                "payloadNote" to payloadNote?.take(256),
                "dailyLimitMinutes" to dailyLimitMinutes?.coerceIn(0, 1440),
                "expiresAtMs" to expiresAtMs,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath, auth)
            Result.failure(e)
        }
    }

    fun observePendingCommands(userId: String, targetDeviceId: String): Flow<List<OnlineParentalCommand>> {
        val firestore = db ?: return flowOf(emptyList())
        if (userId.isBlank() || targetDeviceId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(emptyList())
        }
        val cleanTarget = FirebaseClientProvider.sanitizeFirestoreId(targetDeviceId)
        val path = "users/$userId/parental_commands"
        return firestore.collection("users").document(userId)
            .collection("parental_commands")
            .whereEqualTo("targetDeviceId", cleanTarget)
            .whereEqualTo("status", ParentalCommandStatus.PENDING.name)
            .snapshots()
            .map { querySnapshot ->
                val now = System.currentTimeMillis()
                querySnapshot.toObjects(
                    OnlineParentalCommand::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).filter { it.expiresAtMs == 0L || it.expiresAtMs >= now - 10_000L }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path, auth)
                }
                emit(emptyList())
            }
    }

    suspend fun acknowledgeCommand(
        userId: String,
        commandId: String,
        completed: Boolean,
    ): Result<Unit> {
        val docPath = "users/$userId/parental_commands/$commandId"
        return try {
            val firestore = requireDb()
            val uid = requireAuthenticatedUser().uid
            check(uid == userId) { "Authenticated user mismatch." }
            require(commandId.isNotBlank()) { "Command ID must not be blank." }
            val nextStatus = if (completed) ParentalCommandStatus.COMPLETED.name else ParentalCommandStatus.REJECTED.name
            firestore.collection("users").document(uid)
                .collection("parental_commands").document(commandId)
                .update(
                    mapOf(
                        "status" to nextStatus,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath, auth)
            Result.failure(e)
        }
    }

    fun observeGlobalDevices(
        isSuperAdminUnlocked: Boolean,
        requesterEmail: String?,
        requesterUid: String?,
    ): Flow<List<OnlineDeviceNode>> {
        val firestore = db ?: return flowOf(emptyList())
        val uid = requesterUid?.takeIf { it.isNotBlank() } ?: return flowOf(emptyList())
        val current = auth?.currentUser ?: return flowOf(emptyList())
        if (current.uid != uid) return flowOf(emptyList())
        val canListAll = isSuperAdminUnlocked && FirebaseClientProvider.isBootstrappedSuperAdminEmail(requesterEmail)
        val query = if (canListAll) {
            firestore.collection("global_devices")
        } else {
            firestore.collection("global_devices").whereEqualTo("userId", uid)
        }
        return query
            .snapshots()
            .map { querySnapshot ->
                querySnapshot.toObjects(
                    OnlineDeviceNode::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).sortedWith(
                    compareByDescending<OnlineDeviceNode> { it.online && !it.revoked }
                        .thenBy { it.deviceName.lowercase() },
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == uid) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, "global_devices", auth)
                }
                emit(emptyList())
            }
    }

    suspend fun deleteSyncedDevice(
        deviceId: String,
        targetUserIdOverride: String? = null,
    ): Result<Unit> {
        val current = auth?.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val firestore = db ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val cleanId = FirebaseClientProvider.sanitizeFirestoreId(deviceId)
        val globalRef = firestore.collection("global_devices").document(cleanId)
        val targetIsOwn = targetUserIdOverride.isNullOrBlank() || targetUserIdOverride == current.uid
        val ownRef = firestore.collection("users").document(current.uid)
            .collection("online_devices").document(cleanId)
        return try {
            if (targetIsOwn) {
                runCatching { ownRef.delete().await() }
            }
            globalRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, globalRef.path, auth)
            Result.failure(e)
        }
    }

    suspend fun sendGlobalSuperAdminCommand(
        targetUserId: String,
        targetDeviceId: String,
        senderDeviceId: String,
        action: ParentalCommandAction,
        payloadNote: String? = null,
        dailyLimitMinutes: Int? = null,
        ttlMs: Long = 5L * 60_000L,
    ): Result<Unit> {
        val docPath = "global_commands"
        return try {
            val firestore = requireDb()
            val firebaseUser = requireAuthenticatedUser()
            val senderEmail = FirebaseClientProvider.normalizeEmail(firebaseUser.email)
                ?: return Result.failure(IllegalArgumentException("Super Admin Google email missing."))
            if (!FirebaseClientProvider.isBootstrappedSuperAdminEmail(senderEmail)) {
                return Result.failure(IllegalStateException("Super Admin privileges required for global commands."))
            }
            val cleanTargetUser = FirebaseClientProvider.sanitizeFirestoreId(targetUserId)
            val cleanTargetDevice = FirebaseClientProvider.sanitizeFirestoreId(targetDeviceId)
            val cleanSenderDevice = FirebaseClientProvider.sanitizeFirestoreId(senderDeviceId)
            val docRef = firestore.collection("global_commands").document()
            val expiresAtMs = System.currentTimeMillis() + ttlMs.coerceAtLeast(30_000L)
            val payload = mapOf(
                "targetUserId" to cleanTargetUser,
                "targetDeviceId" to cleanTargetDevice,
                "senderUserId" to firebaseUser.uid,
                "senderEmail" to senderEmail,
                "senderDeviceId" to cleanSenderDevice,
                "senderRole" to "SUPER_ADMIN",
                "action" to action.name,
                "status" to ParentalCommandStatus.PENDING.name,
                "payloadNote" to payloadNote?.take(256),
                "dailyLimitMinutes" to dailyLimitMinutes?.coerceIn(0, 1440),
                "expiresAtMs" to expiresAtMs,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath, auth)
            Result.failure(e)
        }
    }

    fun observePendingGlobalCommands(userId: String, targetDeviceId: String): Flow<List<GlobalSuperAdminCommand>> {
        val firestore = db ?: return flowOf(emptyList())
        if (userId.isBlank() || targetDeviceId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(emptyList())
        }
        val cleanTarget = FirebaseClientProvider.sanitizeFirestoreId(targetDeviceId)
        return firestore.collection("global_commands")
            .whereEqualTo("targetUserId", userId)
            .whereEqualTo("targetDeviceId", cleanTarget)
            .whereEqualTo("status", ParentalCommandStatus.PENDING.name)
            .snapshots()
            .map { querySnapshot ->
                val now = System.currentTimeMillis()
                querySnapshot.toObjects(
                    GlobalSuperAdminCommand::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).filter { it.expiresAtMs == 0L || it.expiresAtMs >= now - 10_000L }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, "global_commands", auth)
                }
                emit(emptyList())
            }
    }

    suspend fun acknowledgeGlobalCommand(
        commandId: String,
        completed: Boolean,
    ): Result<Unit> {
        val docPath = "global_commands/$commandId"
        return try {
            val firestore = requireDb()
            requireAuthenticatedUser()
            require(commandId.isNotBlank()) { "Command ID must not be blank." }
            val nextStatus = if (completed) ParentalCommandStatus.COMPLETED.name else ParentalCommandStatus.REJECTED.name
            firestore.collection("global_commands").document(commandId)
                .update(
                    mapOf(
                        "status" to nextStatus,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun createWebRtcSession(
        parentDeviceId: String,
        childDeviceId: String,
        sessionTokenHash: String,
        sdpOffer: String,
        ttlMs: Long = 15L * 60_000L,
        targetUserId: String = "",
    ): Result<String> {
        val current = auth?.currentUser
        var docPath = "users/${targetUserId.ifBlank { current?.uid ?: "unauthenticated" }}/webrtc_sessions"
        return try {
            val firestore = requireDb()
            val uid = requireAuthenticatedUser().uid
            val resolvedUid = targetUserId.ifBlank { uid }
            val cleanParent = FirebaseClientProvider.sanitizeFirestoreId(parentDeviceId)
            val cleanChild = FirebaseClientProvider.sanitizeFirestoreId(childDeviceId)
            val docRef = firestore.collection("users").document(resolvedUid)
                .collection("webrtc_sessions").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to resolvedUid,
                "parentDeviceId" to cleanParent,
                "childDeviceId" to cleanChild,
                "sessionTokenHash" to sessionTokenHash.take(128),
                "status" to WebRtcSessionStatus.OFFERED.name,
                "sdpOffer" to sdpOffer.take(32768),
                "parentIceCandidates" to emptyList<String>(),
                "childIceCandidates" to emptyList<String>(),
                "transportQuality" to HybridConnectionQuality.GOOD.name,
                "expiresAtMs" to (System.currentTimeMillis() + ttlMs.coerceAtLeast(60_000L)),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath, auth)
            Result.failure(e)
        }
    }

    private fun canAccessUserWebRtcSessions(targetUserId: String): Boolean {
        val current = auth?.currentUser ?: return false
        if (current.uid == targetUserId) return true
        return FirebaseClientProvider.isBootstrappedSuperAdminEmail(current.email)
    }

    fun observeWebRtcSession(userId: String, sessionId: String): Flow<WebRtcSessionDoc?> {
        val firestore = db ?: return flowOf(null)
        if (userId.isBlank() || sessionId.isBlank() || !canAccessUserWebRtcSessions(userId)) {
            return flowOf(null)
        }
        val path = "users/$userId/webrtc_sessions/$sessionId"
        return firestore.collection("users").document(userId)
            .collection("webrtc_sessions").document(sessionId)
            .snapshots()
            .map { snap ->
                if (!snap.exists()) null
                else snap.toObject(WebRtcSessionDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth?.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.GET, path, auth)
                }
                emit(null)
            }
    }

    fun observeIncomingWebRtcOffers(userId: String, childDeviceId: String): Flow<List<WebRtcSessionDoc>> {
        val firestore = db ?: return flowOf(emptyList())
        if (userId.isBlank() || childDeviceId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(emptyList())
        }
        val cleanChild = FirebaseClientProvider.sanitizeFirestoreId(childDeviceId)
        val path = "users/$userId/webrtc_sessions"
        return firestore.collection("users").document(userId)
            .collection("webrtc_sessions")
            .whereEqualTo("childDeviceId", cleanChild)
            .whereEqualTo("status", WebRtcSessionStatus.OFFERED.name)
            .snapshots()
            .map { querySnapshot ->
                val now = System.currentTimeMillis()
                querySnapshot.toObjects(
                    WebRtcSessionDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ).filter { it.expiresAtMs == 0L || it.expiresAtMs >= now - 15_000L }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path, auth)
                }
                emit(emptyList())
            }
    }

    suspend fun submitWebRtcAnswer(
        userId: String,
        sessionId: String,
        sdpAnswer: String,
    ): Result<Unit> {
        val docPath = "users/$userId/webrtc_sessions/$sessionId"
        return try {
            val firestore = requireDb()
            requireAuthenticatedUser()
            check(canAccessUserWebRtcSessions(userId))
            firestore.collection("users").document(userId)
                .collection("webrtc_sessions").document(sessionId)
                .update(
                    mapOf(
                        "status" to WebRtcSessionStatus.ANSWERED.name,
                        "sdpAnswer" to sdpAnswer.take(32768),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun appendIceCandidate(
        userId: String,
        sessionId: String,
        isParent: Boolean,
        candidateJson: String,
    ): Result<Unit> {
        val docPath = "users/$userId/webrtc_sessions/$sessionId"
        return try {
            val firestore = requireDb()
            requireAuthenticatedUser()
            check(canAccessUserWebRtcSessions(userId))
            val field = if (isParent) "parentIceCandidates" else "childIceCandidates"
            firestore.collection("users").document(userId)
                .collection("webrtc_sessions").document(sessionId)
                .update(
                    mapOf(
                        field to FieldValue.arrayUnion(candidateJson),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is FirebaseFirestoreException) throw e
            Result.failure(e)
        }
    }

    suspend fun updateWebRtcSessionStatus(
        userId: String,
        sessionId: String,
        status: WebRtcSessionStatus,
        transportQuality: String? = null,
    ): Result<Unit> {
        val docPath = "users/$userId/webrtc_sessions/$sessionId"
        return try {
            val firestore = requireDb()
            requireAuthenticatedUser()
            check(canAccessUserWebRtcSessions(userId))
            val updates = mutableMapOf<String, Any>(
                "status" to status.name,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (!transportQuality.isNullOrBlank()) {
                updates["transportQuality"] = transportQuality.take(32)
            }
            firestore.collection("users").document(userId)
                .collection("webrtc_sessions").document(sessionId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(
        eventType: String,
        actorDeviceId: String,
        targetDeviceId: String? = null,
        transportMode: String = "SYSTEM",
        details: String,
    ): Result<Unit> {
        val current = auth?.currentUser ?: return Result.success(Unit)
        val firestore = db ?: return Result.success(Unit)
        val uid = current.uid
        val docRef = firestore.collection("users").document(uid).collection("audit_logs").document()
        return try {
            val payload = mapOf(
                "userId" to uid,
                "eventType" to eventType.take(64).ifBlank { "EVENT" },
                "actorDeviceId" to FirebaseClientProvider.sanitizeFirestoreId(actorDeviceId),
                "targetDeviceId" to targetDeviceId?.takeIf { it.isNotBlank() }?.let {
                    FirebaseClientProvider.sanitizeFirestoreId(it)
                },
                "transportMode" to transportMode.take(32).ifBlank { "SYSTEM" },
                "details" to details.take(300).ifBlank { "Activity recorded" },
                "createdAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path, auth)
            Result.failure(e)
        }
    }

    fun observeAuditLogs(userId: String, limit: Long = 30L): Flow<List<AuditLogEntry>> {
        val firestore = db ?: return flowOf(emptyList())
        if (userId.isBlank() || auth?.currentUser?.uid != userId) {
            return flowOf(emptyList())
        }
        val path = "users/$userId/audit_logs"
        return firestore.collection("users").document(userId)
            .collection("audit_logs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
            .snapshots()
            .map { querySnapshot ->
                querySnapshot.toObjects(
                    AuditLogEntry::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path, auth)
                }
                emit(emptyList())
            }
    }
}
