package com.example.host

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Base64
import android.util.LruCache
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AppControlSupport
import com.example.core.model.ControlMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream

class ActiveAppMonitor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val iconCache = LruCache<String, String>(24)

    private val _activeApp = MutableStateFlow<ActiveAppInfo?>(null)
    val activeApp: StateFlow<ActiveAppInfo?> = _activeApp.asStateFlow()

    @Volatile
    private var onActiveAppChanged: ((ActiveAppInfo) -> Unit)? = null

    fun setOnActiveAppChangedListener(listener: ((ActiveAppInfo) -> Unit)?) {
        onActiveAppChanged = listener
    }

    fun refreshFromAccessibilityWindow(
        packageName: String?,
        className: String?,
        isAccessibilityEnabled: Boolean,
        isPasswordOrProtected: Boolean = false,
    ) {
        if (packageName.isNullOrBlank()) return
        if (isIgnoredTransientWindow(packageName, className)) return

        val resolved = buildActiveAppInfo(
            packageName = packageName,
            activityName = className,
            isAccessibilityEnabled = isAccessibilityEnabled,
            isProtectedHint = isPasswordOrProtected,
            detectedVia = "Accessibility Window",
        )
        publishIfChanged(resolved)
    }

    fun pollUsageStatsIfPermitted(
        hasUsageAccess: Boolean,
        isAccessibilityEnabled: Boolean,
    ): ActiveAppInfo? {
        if (!hasUsageAccess) {
            // Re-evaluate existing active app's controlSupport in case Accessibility toggled
            _activeApp.value?.let { current ->
                val updated = classifyControlSupport(current, isAccessibilityEnabled)
                if (updated != current) {
                    _activeApp.value = updated
                    onActiveAppChanged?.invoke(updated)
                }
            }
            return _activeApp.value
        }

        val latest = queryLatestForegroundFromUsageStats() ?: return _activeApp.value
        val resolved = buildActiveAppInfo(
            packageName = latest.first,
            activityName = latest.second,
            isAccessibilityEnabled = isAccessibilityEnabled,
            isProtectedHint = false,
            detectedVia = "UsageStats",
        )
        publishIfChanged(resolved)
        return resolved
    }

    fun onForegroundAppHint(packageName: String, activityName: String?, isAccessibilityEnabled: Boolean) {
        val resolved = buildActiveAppInfo(
            packageName = packageName,
            activityName = activityName,
            isAccessibilityEnabled = isAccessibilityEnabled,
            isProtectedHint = false,
            detectedVia = if (isAccessibilityEnabled) "Accessibility Window" else "Host Process",
        )
        publishIfChanged(resolved)
    }

    fun currentWireStatus(): ControlMessage.ActiveAppStatus? {
        val info = _activeApp.value ?: return null
        return ControlMessage.ActiveAppStatus(
            packageName = info.packageName,
            appName = info.appName,
            activityName = info.activityName,
            appIconBase64 = info.appIconBase64,
            controlSupport = info.controlSupport,
            controlNote = info.controlNote,
            detectedVia = info.detectedVia,
            updatedAtMs = info.updatedAtMs,
        )
    }

    private fun publishIfChanged(info: ActiveAppInfo) {
        val prev = _activeApp.value
        if (prev?.packageName == info.packageName &&
            prev.activityName == info.activityName &&
            prev.controlSupport == info.controlSupport
        ) {
            return
        }
        _activeApp.value = info
        onActiveAppChanged?.invoke(info)
    }

    private fun buildActiveAppInfo(
        packageName: String,
        activityName: String?,
        isAccessibilityEnabled: Boolean,
        isProtectedHint: Boolean,
        detectedVia: String,
    ): ActiveAppInfo {
        val appMeta = runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, 0)
            }
            val label = packageManager.getApplicationLabel(appInfo).toString()
            val iconB64 = iconCache.get(packageName) ?: runCatching {
                val drawable = packageManager.getApplicationIcon(appInfo)
                encodeDrawableToBase64(drawable)?.also { iconCache.put(packageName, it) }
            }.getOrNull()
            label to iconB64
        }.getOrNull()

        val displayName = appMeta?.first ?: readablePackageFallback(packageName)
        val iconBase64 = appMeta?.second
        val visibilityRestricted = appMeta == null

        val base = ActiveAppInfo(
            packageName = packageName,
            appName = displayName,
            activityName = activityName,
            appIconBase64 = iconBase64,
            detectedVia = if (visibilityRestricted) "$detectedVia (Pkg Filtered)" else detectedVia,
            updatedAtMs = System.currentTimeMillis(),
        )
        return classifyControlSupport(
            info = base,
            isAccessibilityEnabled = isAccessibilityEnabled,
            isProtectedHint = isProtectedHint,
            visibilityRestricted = visibilityRestricted,
        )
    }

    private fun queryLatestForegroundFromUsageStats(): Pair<String, String?>? {
        return runCatching {
            val usm = appContext.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 15_000L, now)
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            var latestClass: String? = null
            var latestTime = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForeground && event.timeStamp >= latestTime && !event.packageName.isNullOrBlank()) {
                    latestTime = event.timeStamp
                    latestPkg = event.packageName
                    latestClass = event.className
                }
            }
            latestPkg?.let { it to latestClass }
        }.getOrNull()
    }

    private fun encodeDrawableToBase64(drawable: Drawable): String? {
        val sizePx = 48
        val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        } else {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bmp
        }
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 90, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    companion object {
        private val PROTECTED_SYSTEM_PACKAGES = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.vpndialogs",
            "com.android.systemui.keyguard",
        )

        private val TRANSIENT_IME_HINTS = listOf(
            "inputmethod",
            "gboard",
            "honeyboard",
            "swiftkey",
            "latinime",
        )

        fun isIgnoredTransientWindow(packageName: String, className: String?): Boolean {
            val lowerPkg = packageName.lowercase()
            val lowerClass = className?.lowercase().orEmpty()
            if (TRANSIENT_IME_HINTS.any { it in lowerPkg || it in lowerClass }) return true
            if (lowerClass.contains("toast") || lowerClass.contains("popupwindow")) return true
            return false
        }

        fun classifyControlSupport(
            info: ActiveAppInfo,
            isAccessibilityEnabled: Boolean,
            isProtectedHint: Boolean = false,
            visibilityRestricted: Boolean = false,
        ): ActiveAppInfo {
            val lowerPkg = info.packageName.lowercase()
            val lowerClass = info.activityName?.lowercase().orEmpty()
            val isProtectedSystemScreen = isProtectedHint ||
                lowerPkg in PROTECTED_SYSTEM_PACKAGES ||
                lowerClass.contains("grantpermissions") ||
                lowerClass.contains("keyguard") ||
                lowerClass.contains("biometric")

            val (support, note) = when {
                isProtectedSystemScreen -> {
                    AppControlSupport.DETECTED_PROTECTED to
                        "Android restricts synthetic touch & capture on protected permission/credential dialogs."
                }
                !isAccessibilityEnabled -> {
                    AppControlSupport.DETECTED_UNSUPPORTED to
                        "Detected on Host. Enable WiFiLink Accessibility Service on the target device for cross-app touch & navigation."
                }
                visibilityRestricted -> {
                    AppControlSupport.SUPPORTED_FULL_CONTROL to
                        "Package details filtered by Android visibility policy; gesture & navigation control active via Accessibility."
                }
                else -> {
                    AppControlSupport.SUPPORTED_FULL_CONTROL to
                        "Touch gestures, scrolling, virtual keyboard, and system navigation ready across this app."
                }
            }
            return info.copy(controlSupport = support, controlNote = note)
        }

        fun readablePackageFallback(packageName: String): String {
            val tail = packageName.substringAfterLast('.')
            return tail.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                .ifBlank { packageName }
        }
    }
}
