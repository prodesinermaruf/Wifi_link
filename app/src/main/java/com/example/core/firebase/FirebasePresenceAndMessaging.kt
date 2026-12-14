package com.example.core.firebase

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicInteger

object ParentalAlertBus {
    private val _latestFcmToken = MutableStateFlow<String?>(null)
    val latestFcmToken: StateFlow<String?> = _latestFcmToken.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<Map<String, String>>(extraBufferCapacity = 16)
    val incomingEvents: SharedFlow<Map<String, String>> = _incomingEvents.asSharedFlow()

    fun publishToken(token: String?) {
        if (!token.isNullOrBlank()) {
            _latestFcmToken.value = token
        }
    }

    fun emitFcmData(data: Map<String, String>) {
        _incomingEvents.tryEmit(data)
    }
}

class ParentalNotificationHelper(private val context: Context) {
    companion object {
        const val CHANNEL_ID = "wifilink_parental_alerts"
        private val nextNotificationId = AtomicInteger(51000)
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_parental_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_parental_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun showAlert(title: String, body: String) {
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(nextNotificationId.getAndIncrement(), notification)
    }
}

/**
 * Optional Firebase Realtime Database presence sync with onDisconnect() hooks.
 * Operates safely as a no-op if firebase_url / custom RTDB URL is not configured.
 */
class RealtimePresenceSync(private val context: Context) {
    private val _isRtdbActive = MutableStateFlow(false)
    val isRtdbActive: StateFlow<Boolean> = _isRtdbActive.asStateFlow()

    private var activeListener: Pair<com.google.firebase.database.DatabaseReference, ValueEventListener>? = null
    private var activeNodeRef: com.google.firebase.database.DatabaseReference? = null

    fun resolveRtdbUrl(customUrl: String): String? {
        val cleaned = customUrl.trim().trimEnd('/')
        if (cleaned.startsWith("https://") && cleaned.contains("firebase")) {
            return cleaned
        }
        val resId = context.resources.getIdentifier("firebase_url", "string", context.packageName)
        if (resId != 0) {
            val fromRes = runCatching { context.getString(resId) }.getOrNull()?.trim()?.trimEnd('/')
            if (!fromRes.isNullOrBlank() && fromRes.startsWith("https://")) {
                return fromRes
            }
        }
        return null
    }

    fun start(
        userId: String,
        deviceId: String,
        deviceRole: String,
        networkType: String,
        customRtdbUrl: String,
    ) {
        stop()
        val url = resolveRtdbUrl(customRtdbUrl) ?: run {
            _isRtdbActive.value = false
            return
        }
        runCatching {
            val db = FirebaseDatabase.getInstance(url)
            val cleanUid = FirebaseClientProvider.sanitizeFirestoreId(userId)
            val cleanDev = FirebaseClientProvider.sanitizeFirestoreId(deviceId)
            val nodeRef = db.getReference("presence").child(cleanUid).child(cleanDev)
            val connectedRef = db.getReference(".info/connected")

            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val connected = snapshot.getValue(Boolean::class.java) == true
                    _isRtdbActive.value = connected
                    if (connected) {
                        nodeRef.onDisconnect().updateChildren(
                            mapOf(
                                "online" to false,
                                "lastSeenAt" to ServerValue.TIMESTAMP,
                            ),
                        )
                        nodeRef.updateChildren(
                            mapOf(
                                "online" to true,
                                "role" to deviceRole,
                                "networkType" to networkType,
                                "lastSeenAt" to ServerValue.TIMESTAMP,
                            ),
                        )
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    _isRtdbActive.value = false
                }
            }
            connectedRef.addValueEventListener(listener)
            activeListener = connectedRef to listener
            activeNodeRef = nodeRef
        }.onFailure { err ->
            Log.w("RealtimePresenceSync", "RTDB unavailable: ${err.message}")
            _isRtdbActive.value = false
        }
    }

    fun stop() {
        activeListener?.let { (ref, listener) ->
            runCatching { ref.removeEventListener(listener) }
        }
        activeListener = null
        activeNodeRef?.let { ref ->
            runCatching {
                ref.updateChildren(
                    mapOf(
                        "online" to false,
                        "lastSeenAt" to ServerValue.TIMESTAMP,
                    ),
                )
            }
        }
        activeNodeRef = null
        _isRtdbActive.value = false
    }

    suspend fun fetchFcmToken(): String? {
        return runCatching {
            FirebaseMessaging.getInstance().token.await().also { token ->
                ParentalAlertBus.publishToken(token)
            }
        }.getOrNull()
    }
}

class WiFiLinkMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        ParentalAlertBus.publishToken(token)
        (applicationContext as? com.example.WiFiLinkApplication)?.container?.onBackgroundServiceWake()
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        (applicationContext as? com.example.WiFiLinkApplication)?.container?.onBackgroundServiceWake()
        val data = remoteMessage.data
        if (data.isNotEmpty()) {
            ParentalAlertBus.emitFcmData(data)
        }
        val title = remoteMessage.notification?.title
            ?: data["title"]
            ?: "WiFiLink Parental Alert"
        val body = remoteMessage.notification?.body
            ?: data["body"]
            ?: data["action"]?.let { "Remote parental event: $it" }
            ?: return
        ParentalNotificationHelper(applicationContext).showAlert(title, body)
    }
}
