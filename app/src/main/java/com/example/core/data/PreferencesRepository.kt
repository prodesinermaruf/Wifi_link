package com.example.core.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.example.core.model.ConnectionMode
import com.example.core.model.ParentalDeviceRole
import com.example.core.model.SpeedEndpointConfig
import com.example.core.model.StreamQualityPreset
import com.example.core.model.ThemePreference
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.security.AuthSecurityManager
import com.example.core.security.CryptoIdentityManager
import com.example.core.security.DeviceCryptoIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.util.WeakHashMap

private val dataStoreLock = Any()
private val dataStoresByAppContext = WeakHashMap<Context, DataStore<Preferences>>()

private val Context.wifiLinkDataStore: DataStore<Preferences>
    get() {
        val appCtx = applicationContext ?: this
        synchronized(dataStoreLock) {
            return dataStoresByAppContext.getOrPut(appCtx) {
                PreferenceDataStoreFactory.create(
                    produceFile = { appCtx.preferencesDataStoreFile("wifilink_prefs") },
                )
            }
        }
    }

data class AppPreferences(
    val deviceName: String,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val defaultTrustDuration: TrustDuration = TrustDuration.UNTIL_REVOKED,
    val streamQualityPreset: StreamQualityPreset = StreamQualityPreset.AUTO_ADAPTIVE,
    val defaultTouchMode: TouchControlMode = TouchControlMode.DIRECT_TOUCH,
    val speedTestBaseUrl: String = SpeedEndpointConfig.DEFAULT_SPEED_TEST_BASE_URL,
    val permissionSetupCompleted: Boolean = false,
    val autoReconnectTrusted: Boolean = true,
    val autoConnectSameLan: Boolean = true,
    val autoStartHostOnAdvancedLogin: Boolean = true,
    val screenTimeUnlimited: Boolean = true,
    val screenTimeDailyLimitMinutes: Int = 120,
    val screenTimeDowntimeEnabled: Boolean = false,
    val screenTimeBlockedPackages: Set<String> = emptySet(),
    val localStorageTreeUri: String? = null,
    val cursorSensitivity: Float = 1.0f,
    val targetFps: Int = 30,
    val relayEnabled: Boolean = false,
    val relayUrl: String = "",
    val relayRoomToken: String = "",
    val connectionMode: ConnectionMode = ConnectionMode.AUTO,
    val deviceRole: ParentalDeviceRole = ParentalDeviceRole.PARENT,
    val turnServerUrl: String = "",
    val turnUsername: String = "",
    val turnCredential: String = "",
    val customRtdbUrl: String = "",
    val lastMobileNumber: String = "",
)

class PreferencesRepository(
    private val context: Context,
    private val cryptoManager: CryptoIdentityManager,
    private val authSecurityManager: AuthSecurityManager? = null,
) {
    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val PRIVATE_KEY = stringPreferencesKey("private_key_b64")
        val SEALED_PRIVATE_KEY = stringPreferencesKey("sealed_private_key_ak1")
        val PUBLIC_KEY = stringPreferencesKey("public_key_b64")
        val CERTIFICATE = stringPreferencesKey("certificate_b64")
        val THEME = stringPreferencesKey("theme_preference")
        val TRUST_DURATION = stringPreferencesKey("default_trust_duration")
        val STREAM_QUALITY = stringPreferencesKey("stream_quality_preset")
        val TOUCH_MODE = stringPreferencesKey("default_touch_mode")
        val SPEED_TEST_BASE_URL = stringPreferencesKey("speed_test_base_url")
        val SEALED_SESSION = stringPreferencesKey("sealed_account_session")
        val PERMISSION_SETUP_COMPLETED = booleanPreferencesKey("permission_setup_completed")
        val EVER_GRANTED_PERMISSIONS = stringSetPreferencesKey("ever_granted_permissions")
        val AUTO_RECONNECT_TRUSTED = booleanPreferencesKey("auto_reconnect_trusted")
        val AUTO_CONNECT_SAME_LAN = booleanPreferencesKey("auto_connect_same_lan")
        val AUTO_START_HOST_ON_LOGIN = booleanPreferencesKey("auto_start_host_on_login")
        val SCREEN_TIME_UNLIMITED = booleanPreferencesKey("screen_time_unlimited")
        val SCREEN_TIME_DAILY_LIMIT_MINUTES = intPreferencesKey("screen_time_daily_limit_minutes")
        val SCREEN_TIME_DOWNTIME_ENABLED = booleanPreferencesKey("screen_time_downtime_enabled")
        val SCREEN_TIME_BLOCKED_PACKAGES = stringSetPreferencesKey("screen_time_blocked_packages")
        val LOCAL_STORAGE_TREE_URI = stringPreferencesKey("local_storage_tree_uri")
        val CURSOR_SENSITIVITY = floatPreferencesKey("cursor_sensitivity")
        val TARGET_FPS = intPreferencesKey("target_fps")
        val RELAY_ENABLED = booleanPreferencesKey("relay_enabled")
        val RELAY_URL = stringPreferencesKey("relay_url")
        val RELAY_ROOM_TOKEN = stringPreferencesKey("relay_room_token")
        val CONNECTION_MODE = stringPreferencesKey("hybrid_connection_mode")
        val DEVICE_ROLE = stringPreferencesKey("parental_device_role")
        val TURN_SERVER_URL = stringPreferencesKey("webrtc_turn_url")
        val TURN_USERNAME = stringPreferencesKey("webrtc_turn_username")
        val TURN_CREDENTIAL = stringPreferencesKey("webrtc_turn_credential")
        val CUSTOM_RTDB_URL = stringPreferencesKey("firebase_custom_rtdb_url")
        val LAST_MOBILE_NUMBER = stringPreferencesKey("last_mobile_number")
    }

    private val defaultDeviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    val preferencesFlow: Flow<AppPreferences> = context.wifiLinkDataStore.data.map { prefs ->
        AppPreferences(
            deviceName = prefs[Keys.DEVICE_NAME] ?: defaultDeviceName,
            themePreference = prefs[Keys.THEME]?.let {
                runCatching { ThemePreference.valueOf(it) }.getOrNull()
            } ?: ThemePreference.SYSTEM,
            defaultTrustDuration = prefs[Keys.TRUST_DURATION]?.let {
                runCatching { TrustDuration.valueOf(it) }.getOrNull()
            } ?: TrustDuration.UNTIL_REVOKED,
            streamQualityPreset = prefs[Keys.STREAM_QUALITY]?.let {
                runCatching { StreamQualityPreset.valueOf(it) }.getOrNull()
            } ?: StreamQualityPreset.AUTO_ADAPTIVE,
            defaultTouchMode = prefs[Keys.TOUCH_MODE]?.let {
                runCatching { TouchControlMode.valueOf(it) }.getOrNull()
            } ?: TouchControlMode.DIRECT_TOUCH,
            speedTestBaseUrl = prefs[Keys.SPEED_TEST_BASE_URL]
                ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: SpeedEndpointConfig.DEFAULT_SPEED_TEST_BASE_URL,
            permissionSetupCompleted = prefs[Keys.PERMISSION_SETUP_COMPLETED] ?: false,
            autoReconnectTrusted = prefs[Keys.AUTO_RECONNECT_TRUSTED] ?: true,
            autoConnectSameLan = prefs[Keys.AUTO_CONNECT_SAME_LAN] ?: true,
            autoStartHostOnAdvancedLogin = prefs[Keys.AUTO_START_HOST_ON_LOGIN] ?: true,
            screenTimeUnlimited = prefs[Keys.SCREEN_TIME_UNLIMITED] ?: true,
            screenTimeDailyLimitMinutes = prefs[Keys.SCREEN_TIME_DAILY_LIMIT_MINUTES] ?: 120,
            screenTimeDowntimeEnabled = prefs[Keys.SCREEN_TIME_DOWNTIME_ENABLED] ?: false,
            screenTimeBlockedPackages = prefs[Keys.SCREEN_TIME_BLOCKED_PACKAGES] ?: emptySet(),
            localStorageTreeUri = prefs[Keys.LOCAL_STORAGE_TREE_URI]?.takeIf { it.isNotBlank() },
            cursorSensitivity = (prefs[Keys.CURSOR_SENSITIVITY] ?: 1.0f).coerceIn(0.4f, 3.0f),
            targetFps = (prefs[Keys.TARGET_FPS] ?: 30).coerceIn(10, 60),
            relayEnabled = prefs[Keys.RELAY_ENABLED] ?: false,
            relayUrl = prefs[Keys.RELAY_URL].orEmpty(),
            relayRoomToken = prefs[Keys.RELAY_ROOM_TOKEN].orEmpty(),
            connectionMode = prefs[Keys.CONNECTION_MODE]?.let {
                runCatching { ConnectionMode.valueOf(it) }.getOrNull()
            } ?: ConnectionMode.AUTO,
            deviceRole = ParentalDeviceRole.PARENT,
            turnServerUrl = prefs[Keys.TURN_SERVER_URL].orEmpty(),
            turnUsername = prefs[Keys.TURN_USERNAME].orEmpty(),
            turnCredential = prefs[Keys.TURN_CREDENTIAL].orEmpty(),
            customRtdbUrl = prefs[Keys.CUSTOM_RTDB_URL].orEmpty(),
            lastMobileNumber = prefs[Keys.LAST_MOBILE_NUMBER].orEmpty(),
        )
    }

    suspend fun getOrCreateIdentity(): DeviceCryptoIdentity {
        val prefs = context.wifiLinkDataStore.data.first()
        val existingId = prefs[Keys.DEVICE_ID]
        val sealedPriv = prefs[Keys.SEALED_PRIVATE_KEY]
        val legacyPriv = prefs[Keys.PRIVATE_KEY]
        val priv = sealedPriv?.let { authSecurityManager?.unsealEncryptedBlob(it) } ?: legacyPriv
        val pub = prefs[Keys.PUBLIC_KEY]
        val cert = prefs[Keys.CERTIFICATE]

        if (existingId != null && priv != null && pub != null && cert != null) {
            cryptoManager.restoreIdentity(existingId, priv, pub, cert)?.let { restored ->
                // Migrate legacy unsealed key into Keystore AES-256-GCM encrypted storage
                if (sealedPriv == null && authSecurityManager != null) {
                    val newlySealed = authSecurityManager.sealEncryptedBlob(priv)
                    context.wifiLinkDataStore.edit { mutable ->
                        mutable[Keys.SEALED_PRIVATE_KEY] = newlySealed
                        mutable.remove(Keys.PRIVATE_KEY)
                    }
                }
                return restored
            }
        }

        val newId = existingId ?: UUID.randomUUID().toString()
        val generated = cryptoManager.generateIdentity(newId)
        val privB64 = cryptoManager.encodePrivateKey(generated)
        val sealed = authSecurityManager?.sealEncryptedBlob(privB64)
        context.wifiLinkDataStore.edit { mutable ->
            mutable[Keys.DEVICE_ID] = generated.peerId
            if (sealed != null) {
                mutable[Keys.SEALED_PRIVATE_KEY] = sealed
                mutable.remove(Keys.PRIVATE_KEY)
            } else {
                mutable[Keys.PRIVATE_KEY] = privB64
            }
            mutable[Keys.PUBLIC_KEY] = cryptoManager.encodePublicKey(generated)
            mutable[Keys.CERTIFICATE] = cryptoManager.encodeCertificate(generated)
        }
        return generated
    }

    suspend fun getSealedSession(): String? {
        return context.wifiLinkDataStore.data.first()[Keys.SEALED_SESSION]
    }

    suspend fun setSealedSession(sealed: String?) {
        context.wifiLinkDataStore.edit { mutable ->
            if (sealed == null) {
                mutable.remove(Keys.SEALED_SESSION)
            } else {
                mutable[Keys.SEALED_SESSION] = sealed
            }
        }
    }

    suspend fun isPermissionSetupCompleted(): Boolean =
        context.wifiLinkDataStore.data.first()[Keys.PERMISSION_SETUP_COMPLETED] ?: false

    suspend fun setPermissionSetupCompleted(completed: Boolean) {
        context.wifiLinkDataStore.edit { mutable ->
            mutable[Keys.PERMISSION_SETUP_COMPLETED] = completed
        }
    }

    suspend fun getEverGrantedPermissions(): Set<String> =
        context.wifiLinkDataStore.data.first()[Keys.EVER_GRANTED_PERMISSIONS] ?: emptySet()

    suspend fun addEverGrantedPermissions(names: Set<String>) {
        if (names.isEmpty()) return
        context.wifiLinkDataStore.edit { mutable ->
            val current = mutable[Keys.EVER_GRANTED_PERMISSIONS] ?: emptySet()
            mutable[Keys.EVER_GRANTED_PERMISSIONS] = current + names
        }
    }

    suspend fun removeEverGrantedPermissions(names: Set<String>) {
        if (names.isEmpty()) return
        context.wifiLinkDataStore.edit { mutable ->
            val current = mutable[Keys.EVER_GRANTED_PERMISSIONS] ?: emptySet()
            mutable[Keys.EVER_GRANTED_PERMISSIONS] = current - names
        }
    }

    suspend fun setAutoReconnectTrusted(enabled: Boolean) {
        context.wifiLinkDataStore.edit { mutable ->
            mutable[Keys.AUTO_RECONNECT_TRUSTED] = enabled
            mutable[Keys.AUTO_CONNECT_SAME_LAN] = enabled
        }
    }

    suspend fun setAutoStartHostOnAdvancedLogin(enabled: Boolean) {
        context.wifiLinkDataStore.edit { mutable ->
            mutable[Keys.AUTO_START_HOST_ON_LOGIN] = enabled
        }
    }

    suspend fun setDeviceName(name: String) {
        val sanitized = name.trim().take(40)
        if (sanitized.isEmpty()) return
        context.wifiLinkDataStore.edit { it[Keys.DEVICE_NAME] = sanitized }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.wifiLinkDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setDefaultTrustDuration(duration: TrustDuration) {
        context.wifiLinkDataStore.edit { it[Keys.TRUST_DURATION] = duration.name }
    }

    suspend fun setStreamQualityPreset(preset: StreamQualityPreset) {
        context.wifiLinkDataStore.edit { it[Keys.STREAM_QUALITY] = preset.name }
    }

    suspend fun setDefaultTouchMode(mode: TouchControlMode) {
        context.wifiLinkDataStore.edit { it[Keys.TOUCH_MODE] = mode.name }
    }

    suspend fun setSpeedTestBaseUrl(url: String) {
        val trimmed = url.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return
        context.wifiLinkDataStore.edit { it[Keys.SPEED_TEST_BASE_URL] = trimmed }
    }

    suspend fun setScreenTimePolicy(
        dailyLimitMinutes: Int,
        downtimeEnabled: Boolean,
        blockedPackages: Set<String>,
        unlimited: Boolean = true,
    ) {
        context.wifiLinkDataStore.edit { prefs ->
            prefs[Keys.SCREEN_TIME_UNLIMITED] = unlimited
            prefs[Keys.SCREEN_TIME_DAILY_LIMIT_MINUTES] = dailyLimitMinutes.coerceIn(15, 720)
            prefs[Keys.SCREEN_TIME_DOWNTIME_ENABLED] = downtimeEnabled
            prefs[Keys.SCREEN_TIME_BLOCKED_PACKAGES] = blockedPackages
        }
    }

    suspend fun setLocalStorageTreeUri(uriString: String?) {
        context.wifiLinkDataStore.edit { prefs ->
            if (uriString.isNullOrBlank()) {
                prefs.remove(Keys.LOCAL_STORAGE_TREE_URI)
            } else {
                prefs[Keys.LOCAL_STORAGE_TREE_URI] = uriString
            }
        }
    }

    suspend fun setCursorSensitivity(sensitivity: Float) {
        val clamped = sensitivity.coerceIn(0.4f, 3.0f)
        context.wifiLinkDataStore.edit { it[Keys.CURSOR_SENSITIVITY] = clamped }
    }

    suspend fun setTargetFps(fps: Int) {
        val clamped = fps.coerceIn(10, 60)
        context.wifiLinkDataStore.edit { it[Keys.TARGET_FPS] = clamped }
    }

    suspend fun setRelayConfig(enabled: Boolean, url: String, roomToken: String) {
        context.wifiLinkDataStore.edit { prefs ->
            prefs[Keys.RELAY_ENABLED] = enabled
            prefs[Keys.RELAY_URL] = url.trim()
            prefs[Keys.RELAY_ROOM_TOKEN] = roomToken.trim()
        }
    }

    suspend fun setConnectionMode(mode: ConnectionMode) {
        context.wifiLinkDataStore.edit { it[Keys.CONNECTION_MODE] = mode.name }
    }

    suspend fun setDeviceRole(role: ParentalDeviceRole) {
        context.wifiLinkDataStore.edit { it[Keys.DEVICE_ROLE] = role.name }
    }

    suspend fun setTurnServerConfig(url: String, username: String, credential: String) {
        context.wifiLinkDataStore.edit { prefs ->
            prefs[Keys.TURN_SERVER_URL] = url.trim()
            prefs[Keys.TURN_USERNAME] = username.trim()
            prefs[Keys.TURN_CREDENTIAL] = credential
        }
    }

    suspend fun setCustomRtdbUrl(url: String) {
        context.wifiLinkDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_RTDB_URL] = url.trim().trimEnd('/')
        }
    }

    suspend fun setLastMobileNumber(mobileNumber: String) {
        val normalized = com.example.core.firebase.FirebaseClientProvider.normalizeMobileNumber(mobileNumber)
        if (!com.example.core.firebase.FirebaseClientProvider.isValidMobileNumber(normalized)) return
        context.wifiLinkDataStore.edit { prefs ->
            prefs[Keys.LAST_MOBILE_NUMBER] = normalized
        }
    }
}
