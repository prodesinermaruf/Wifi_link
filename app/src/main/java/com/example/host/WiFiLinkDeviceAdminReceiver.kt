package com.example.host

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.example.WiFiLinkApplication

class WiFiLinkDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        (context.applicationContext as? WiFiLinkApplication)?.container?.onBackgroundBootOrUpgrade()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        (context.applicationContext as? WiFiLinkApplication)?.container?.onBackgroundBootOrUpgrade()
    }
}
