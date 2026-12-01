package com.example.core.firebase

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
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
) {
    constructor(context: Context) : this(
        db = FirebaseClientProvider.getFirestore(context),
        auth = FirebaseClientProvider.getAuth(context),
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

            val resolvedMobile = when {
                normalizedPhone.isNotEmpty() -> normalizedPhone
                !existingProfile?.mobileNumber.isNullOrBlank() -> existingProfile!!.mobileNumber
                else -> ""
            }
            val resolvedTier = if (requestedTier == OnlineAccountTier.ADVANCED) {
                OnlineAccountTier.ADVANCED
            } else if (existingProfile?.tierEnum() == OnlineAccountTier.ADVANCED &&
                FirebaseClientProvider.isValidMobileNumber(resolvedMobile) &&
                normalizedPhone.isEmpty()
            ) {
                // Google-only sign-in defaults to NORMAL unless mobile number is supplied/verified
                OnlineAccountTier.NORMAL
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

            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "displayName" to displayName,
                        "mobileNumber" to finalMobile,
                        "accountTier" to resolvedTier.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "email" to email,
                        "displayName" to displayName,
                        "mobileNumber" to finalMobile,
                        "accountTier" to resolvedTier.name,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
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
            )
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath, auth)
            Result.failure(e)
        }
    }

    suspend fun linkMobileToUpgradeAdvanced(mobileNumberInput: String): Result<UserAccountProfile> {
        return upsertUserProfile(
            requestedTier = OnlineAccountTier.ADVANCED,
            mobileNumberInput = mobileNumberInput,
        )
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
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "email" to email,
                "mobileNumber" to if (snapshot.accountTier == OnlineAccountTier.ADVANCED) normalizedPhone else normalizedPhone,
                "accountTier" to snapshot.accountTier.name,
                "deviceId" to deviceId,
                "deviceName" to snapshot.deviceName.trim().ifBlank { "WiFiLink Device" }.take(100),
                "platform" to snapshot.platform.name,
                "localIp" to snapshot.localIp?.take(64),
                "hostPort" to snapshot.hostPort.coerceIn(0, 65535),
                "fingerprint" to snapshot.fingerprint.take(128),
                "online" to online,
                "batteryPercent" to snapshot.batteryPercent?.coerceIn(-1, 100),
                "activeAppName" to snapshot.activeAppName?.take(120),
                "downtimeEnabled" to snapshot.downtimeEnabled,
                "dailyLimitMinutes" to snapshot.dailyLimitMinutes.coerceIn(0, 1440),
                "screenLocked" to snapshot.screenLocked,
                "lastSeenAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath, auth)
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
            docRef.update(
                mapOf(
                    "online" to false,
                    "hostPort" to 0,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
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
                ).sortedWith(compareByDescending<OnlineDeviceNode> { it.online }.thenBy { it.deviceName.lowercase() })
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

            val payload = mapOf(
                "userId" to uid,
                "email" to email,
                "mobileNumber" to normalizedPhone,
                "targetDeviceId" to cleanTarget,
                "senderDeviceId" to cleanSender,
                "action" to action.name,
                "status" to ParentalCommandStatus.PENDING.name,
                "payloadNote" to payloadNote?.take(256),
                "dailyLimitMinutes" to dailyLimitMinutes?.coerceIn(0, 1440),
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
                querySnapshot.toObjects(
                    OnlineParentalCommand::class.java,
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
}
