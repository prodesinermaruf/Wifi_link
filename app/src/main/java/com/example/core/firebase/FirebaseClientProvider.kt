package com.example.core.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

object FirebaseClientProvider {
    private val NON_ID_REGEX = Regex("[^a-zA-Z0-9_\\-]")
    private val MOBILE_CLEAN_REGEX = Regex("[\\s\\-().]")
    private val MOBILE_VALID_REGEX = Regex("^\\+?[0-9]{7,16}$")

    fun ensureInitialized(context: Context): Boolean {
        val appContext = context.applicationContext
        if (FirebaseApp.getApps(appContext).isNotEmpty()) return true
        return runCatching { FirebaseApp.initializeApp(appContext) != null }.getOrDefault(false)
    }

    fun getAuth(context: Context): FirebaseAuth? {
        if (!ensureInitialized(context)) return null
        return runCatching { Firebase.auth }.getOrNull()
    }

    fun getFirestore(context: Context): FirebaseFirestore? {
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) return null
        val databaseId = runCatching { appContext.getString(R.string.firestore_database_id) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return runCatching { FirebaseFirestore.getInstance(databaseId) }.getOrNull()
    }

    fun normalizeEmail(raw: String?): String? {
        return raw?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
    }

    fun normalizeMobileNumber(raw: String?): String {
        val cleaned = raw?.trim()?.replace(MOBILE_CLEAN_REGEX, "").orEmpty()
        if (cleaned.isEmpty()) return ""
        val hasPlus = cleaned.startsWith("+")
        val digits = cleaned.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        return if (hasPlus) "+$digits" else digits
    }

    fun isValidMobileNumber(raw: String?): Boolean {
        val normalized = normalizeMobileNumber(raw)
        return MOBILE_VALID_REGEX.matches(normalized)
    }

    const val BOOTSTRAPPED_SUPER_ADMIN_EMAIL = "marufgoandgain@gmail.com"

    fun isBootstrappedSuperAdminEmail(raw: String?): Boolean {
        return normalizeEmail(raw) == BOOTSTRAPPED_SUPER_ADMIN_EMAIL
    }

    fun sanitizeFirestoreId(raw: String): String {
        val sanitized = raw.trim().replace(NON_ID_REGEX, "_")
        return sanitized.take(128).ifBlank { "device_node" }
    }
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    trySend(currentUser)
    awaitClose { removeAuthStateListener(listener) }
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
    auth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull(),
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = auth?.currentUser
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}
