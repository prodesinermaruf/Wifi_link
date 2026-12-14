package com.example.core.firebase

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Resolves an auto-fill mobile number using verified account/saved numbers first,
 * and falls back to SIM/line1 numbers only when phone permissions are already granted.
 * Never prompts for or requires restricted call/phone permissions.
 */
object DevicePhoneHelper {

    fun resolveAutofillPhoneNumber(
        context: Context,
        vararg candidates: String?,
    ): String {
        for (raw in candidates) {
            val normalized = FirebaseClientProvider.normalizeMobileNumber(raw.orEmpty())
            if (FirebaseClientProvider.isValidMobileNumber(normalized)) {
                return normalized
            }
        }
        return readPermittedSimNumber(context).orEmpty()
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun readPermittedSimNumber(context: Context): String? {
        val hasPhoneNumbers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_NUMBERS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPhoneNumbers && !hasPhoneState) {
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                if (subMgr != null) {
                    val activeSubs = subMgr.activeSubscriptionInfoList.orEmpty()
                    for (sub in activeSubs) {
                        val number = subMgr.getPhoneNumber(sub.subscriptionId)
                        val normalized = FirebaseClientProvider.normalizeMobileNumber(number)
                        if (FirebaseClientProvider.isValidMobileNumber(normalized)) {
                            return normalized
                        }
                    }
                }
            }
        }

        return runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            @Suppress("DEPRECATION")
            val line1 = tm?.line1Number.orEmpty()
            val normalized = FirebaseClientProvider.normalizeMobileNumber(line1)
            normalized.takeIf { FirebaseClientProvider.isValidMobileNumber(it) }
        }.getOrNull()
    }
}
