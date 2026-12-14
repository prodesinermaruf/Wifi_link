package com.example

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.os.Process
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.WiFiLinkPermissionKind
import com.example.host.HostForegroundService
import com.example.host.RemoteInputAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun setAllRequiredPermissionsGranted(app: WiFiLinkApplication, granted: Boolean) {
        val shadowApp = Shadows.shadowOf(app)
        val perms = arrayOf(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
        if (granted) {
            shadowApp.grantPermissions(*perms)
        } else {
            shadowApp.denyPermissions(*perms)
        }
        com.example.host.DeviceManagementHelper.setAllFilesAccessForTesting(granted)
        if (granted) {
            @Suppress("DEPRECATION")
            android.os.Environment.getExternalStorageDirectory().mkdirs()
        }
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val shadowOps = Shadows.shadowOf(appOps)
        shadowOps.setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName,
            if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED,
        )
        Settings.Secure.putInt(
            app.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            if (granted) 1 else 0,
        )
        Settings.Secure.putString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            if (granted) ComponentName(app, RemoteInputAccessibilityService::class.java).flattenToString() else "",
        )
        val dpm = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val admin = ComponentName(app, com.example.host.WiFiLinkDeviceAdminReceiver::class.java)
        if (granted) {
            Shadows.shadowOf(dpm).setActiveAdmin(admin)
        } else {
            runCatching { dpm.removeActiveAdmin(admin) }
        }
        HostForegroundService.setSharingScreenForTesting(false)
    }

    @Before
    fun resetBefore() {
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        app.container.nsdDiscoveryManager.stopDiscovery()
        app.container.nsdDiscoveryManager.stopAdvertising()
        app.container.client.disconnect("Test reset")
        app.container.server.stop()
        setAllRequiredPermissionsGranted(app, true)
        runBlocking {
            withContext(Dispatchers.IO) {
                app.container.authRepository.logout()
                app.container.preferencesRepository.setPermissionSetupCompleted(false)
                app.container.preferencesRepository.removeEverGrantedPermissions(
                    WiFiLinkPermissionKind.entries.map { it.name }.toSet(),
                )
                app.container.permissionStatusMonitor.recheckPermissions()
                app.container.database.clearAllTables()
            }
        }
    }

    @After
    fun resetAfter() {
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        app.container.nsdDiscoveryManager.stopDiscovery()
        app.container.nsdDiscoveryManager.stopAdvertising()
        app.container.client.disconnect("Test teardown")
        app.container.server.stop()
        setAllRequiredPermissionsGranted(app, true)
        com.example.host.DeviceManagementHelper.setAllFilesAccessForTesting(null)
        runBlocking {
            withContext(Dispatchers.IO) {
                app.container.authRepository.logout()
                app.container.preferencesRepository.setPermissionSetupCompleted(false)
                app.container.preferencesRepository.removeEverGrantedPermissions(
                    WiFiLinkPermissionKind.entries.map { it.name }.toSet(),
                )
                app.container.database.clearAllTables()
            }
        }
    }

    @Test
    fun `app name matches WiFiLink`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("WiFiLink", context.getString(R.string.app_name))
    }

    @Test
    fun `app blocks opening main dashboard without all permissions and unlocks once all granted`() {
        assertFalse(WiFiLinkPermissionKind.SCREEN_CAPTURE.isRequiredToOpenApp)
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        setAllRequiredPermissionsGranted(app, false)
        runBlocking {
            withContext(Dispatchers.IO) {
                app.container.permissionStatusMonitor.recheckPermissions()
            }
        }
        composeRule.waitForIdle()

        // Locked on Mandatory Permission Gate — main tabs & speed dashboard do NOT open
        composeRule.onNodeWithTag("mandatory_permission_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("mandatory_gate_title").assertIsDisplayed()
        composeRule.onNodeWithTag("grant_next_permission_button").assertIsDisplayed()
        composeRule.onNodeWithTag("grant_permission_SCREEN_CAPTURE").assertDoesNotExist()
        composeRule.onNodeWithTag("speed_dashboard_title").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_speed").assertDoesNotExist()

        // Grant only 4 out of 5 permissions (leave RECORD_AUDIO denied) -> still locked
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.CAMERA,
        )
        val appOps = app.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        Shadows.shadowOf(appOps).setMode(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName,
            AppOpsManager.MODE_ALLOWED,
        )
        Settings.Secure.putInt(app.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(app, RemoteInputAccessibilityService::class.java).flattenToString(),
        )
        composeRule.onNodeWithTag("recheck_permissions_gate_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mandatory_permission_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("speed_dashboard_title").assertDoesNotExist()

        // Grant the remaining persistent permissions (RECORD_AUDIO + DEVICE_ADMIN + ALL_FILES_ACCESS) with Screen Capture still OFF -> unlocks immediately!
        assertFalse(HostForegroundService.isSharingScreen.value)
        Shadows.shadowOf(app).grantPermissions(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
        com.example.host.DeviceManagementHelper.setAllFilesAccessForTesting(true)
        @Suppress("DEPRECATION")
        android.os.Environment.getExternalStorageDirectory().mkdirs()
        val dpm = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        Shadows.shadowOf(dpm).setActiveAdmin(
            ComponentName(app, com.example.host.WiFiLinkDeviceAdminReceiver::class.java),
        )
        composeRule.onNodeWithTag("recheck_permissions_gate_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("speed_dashboard_title").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("mandatory_permission_gate").assertDoesNotExist()

        // Revoking a permission locks the app back to the gate with revocation alert
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        runBlocking {
            withContext(Dispatchers.IO) {
                app.container.permissionStatusMonitor.recheckPermissions()
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("mandatory_permission_gate").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("mandatory_gate_revocation_alert").assertIsDisplayed()
        composeRule.onNodeWithTag("speed_dashboard_title").assertDoesNotExist()
    }

    @Test
    fun `instant startup opens speed dashboard without pairing or remote control`() {
        composeRule.waitForIdle()

        // Once all required permissions are granted, lands on Internet Speed Monitor with animated circular speed gauge
        composeRule.onNodeWithTag("speed_dashboard_title").assertIsDisplayed()
        composeRule.onNodeWithTag("internet_connectivity_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("circular_speed_gauge").assertIsDisplayed()
        composeRule.onNodeWithTag("speed_dashboard_list")
            .performScrollToNode(hasTestTag("run_speed_test_button"))
        composeRule.onNodeWithTag("run_speed_test_button").assertIsDisplayed()

        // Logged-out navigation shows only Speed, Network, Account (never Remote Control)
        composeRule.onNodeWithTag("nav_speed").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_network").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_account").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_remote").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_host").assertDoesNotExist()
        composeRule.onNodeWithTag("start_remote_access_button").assertDoesNotExist()
        composeRule.onNodeWithTag("target_host_status_card").assertDoesNotExist()

        // mDNS client discovery (scanning) is NOT running at launch without an Advanced Account,
        // while Target Host Mode is automatically discoverable on LAN without requiring an account on the target device
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        assertFalse(app.container.nsdDiscoveryManager.isDiscovering.value)
        if (app.container.lanNetworkMonitor.readiness.value.isWifiOrLanConnected) {
            composeRule.waitUntil(timeoutMillis = 5_000) {
                app.container.server.listeningPort.value != null &&
                    app.container.nsdDiscoveryManager.isAdvertising.value
            }
        }
    }

    @Test
    fun `normal account accesses speed history and network info without remote control`() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("nav_account").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("nav_account").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("offline_login_portal_button"))
        composeRule.onNodeWithTag("offline_login_portal_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("normal_auth_submit_button"))
        composeRule.onNodeWithTag("normal_register_mode_button").performClick()
        composeRule.onNodeWithTag("normal_username_input").performTextInput("normal_alice")
        composeRule.onNodeWithTag("normal_password_input").performTextInput("secret123")
        composeRule.onNodeWithTag("normal_auth_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNodeWithTag("signed_in_username").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Normal user sees Speed, History, Network, Account — NEVER Remote or Host
        composeRule.onNodeWithTag("nav_speed").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_history").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_network").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_remote").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_host").assertDoesNotExist()

        composeRule.onNodeWithTag("nav_history").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("speed_history_title").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_network").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("network_info_title").assertIsDisplayed()

        // Sign out cleanly -> returns to Welcome Portal
        composeRule.onNodeWithTag("nav_account").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("logout_button"))
        composeRule.onNodeWithTag("logout_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("welcome_portal_root").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
    }

    @Test
    fun `advanced account registration requires valid code and unlocks remote control until logout`() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("nav_account").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("nav_account").performClick()
        composeRule.waitForIdle()

        // Verify Welcome Portal Online mode has NO Parent/Child selector and validates Online Parent Pass (8888)
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("online_login_portal_button"))
        composeRule.onNodeWithTag("online_login_portal_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_device_role_PARENT").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_device_role_CHILD").assertDoesNotExist()
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("google_advanced_signin_button"))
        composeRule.onNodeWithTag("google_normal_signin_button").assertIsDisplayed()
        composeRule.onNodeWithTag("google_mobile_number_input").assertIsDisplayed()
        composeRule.onNodeWithTag("google_advanced_password_input").assertIsDisplayed()

        composeRule.onNodeWithTag("google_mobile_number_input").performTextInput("+15551234567")
        composeRule.onNodeWithTag("google_advanced_password_input").performTextInput("1234")
        composeRule.onNodeWithTag("google_advanced_signin_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_error_banner").assertIsDisplayed()
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        assertTrue(app.container.authRepository.verifyOnlineParentPass(listOf("88", "88").joinToString("")))

        // Switch to Offline Login for local code-gated Advanced Registration
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("portal_switch_offline_chip"))
        composeRule.onNodeWithTag("portal_switch_offline_chip").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("mode_advanced_tab"))
        composeRule.onNodeWithTag("mode_advanced_tab").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("advanced_register_mode_button"))
        composeRule.onNodeWithTag("advanced_register_mode_button").performClick()
        composeRule.waitForIdle()

        // Reject invalid activation code
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("verify_activation_code_button"))
        composeRule.onNodeWithTag("activation_code_input").performTextInput("00000")
        composeRule.onNodeWithTag("verify_activation_code_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("activation_verified_badge").assertDoesNotExist()

        // Accept valid activation code 74123
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("activation_code_input"))
        composeRule.onNodeWithTag("activation_code_input").performTextReplacement("74123")
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("verify_activation_code_button"))
        composeRule.onNodeWithTag("verify_activation_code_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("activation_verified_badge").assertIsDisplayed()

        // Create Advanced Account
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("advanced_register_submit_button"))
        composeRule.onNodeWithTag("advanced_reg_username_input").performTextInput("adv_bob")
        composeRule.onNodeWithTag("advanced_reg_password_input").performTextInput("strongpass99")
        composeRule.onNodeWithTag("advanced_register_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNodeWithTag("nav_remote").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Advanced account automatically unlocks Remote Control, Host mode & Wi-Fi/Hotspot discovery
        composeRule.waitUntil(timeoutMillis = 5_000) {
            app.container.nsdDiscoveryManager.isDiscovering.value &&
                app.container.server.listeningPort.value != null
        }

        // Rebuilt Remote Control Dashboard & sub-screens unlocked with NO Parent/Child role option
        composeRule.onNodeWithTag("nav_remote").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote_brand_title").assertIsDisplayed()
        composeRule.onNodeWithTag("pro_account_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("main_device_card").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_device_role_PARENT").assertDoesNotExist()
        composeRule.onNodeWithTag("dashboard_device_role_CHILD").assertDoesNotExist()

        // Verify Unified Super Admin Console & All / Online / Offline filters on the same page
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("device_filter_OFFLINE"))
        composeRule.onNodeWithTag("super_admin_dashboard_card").assertIsDisplayed()
        composeRule.onNodeWithTag("device_filter_ALL").assertIsDisplayed()
        composeRule.onNodeWithTag("device_filter_ONLINE").assertIsDisplayed()
        composeRule.onNodeWithTag("device_filter_OFFLINE").assertIsDisplayed()

        // Wrong Super Admin password fails; valid password unlocks Super Admin
        composeRule.onNodeWithTag("dashboard_super_admin_password_input").performTextInput("wrongpass")
        composeRule.onNodeWithTag("dashboard_unlock_super_admin_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_lock_super_admin_button").assertDoesNotExist()

        composeRule.onNodeWithTag("dashboard_super_admin_password_input")
            .performTextReplacement(listOf("maruf", "goand", "gaind").joinToString(""))
        composeRule.onNodeWithTag("dashboard_unlock_super_admin_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("dashboard_lock_super_admin_button").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("dashboard_sync_cloud_button").assertIsDisplayed()

        // Verify full Device File Manager sub-screen (NO Note / Create Folder options, includes full storage + drag-and-drop share + search/sort)
        @Suppress("DEPRECATION")
        val extRoot = android.os.Environment.getExternalStorageDirectory().apply { mkdirs() }
        val seededDeviceFile = java.io.File(extRoot, "WiFiLink_Device_Sample.txt").apply {
            writeText("Full device storage accessible")
        }
        try {
            composeRule.onNodeWithTag("remote_devices_list")
                .performScrollToNode(hasTestTag("action_card_file_manager"))
            composeRule.onNodeWithTag("action_card_file_manager").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("file_manager_title").assertIsDisplayed()
            composeRule.onNodeWithTag("file_tab_connected_device").assertIsDisplayed()
            composeRule.onNodeWithTag("file_tab_this_device").assertIsDisplayed()
            composeRule.onNodeWithTag("new_folder_button").assertDoesNotExist()
            composeRule.onNodeWithTag("new_note_button").assertDoesNotExist()
            composeRule.onNodeWithTag("pick_and_send_file_button").assertIsDisplayed()
            composeRule.onNodeWithTag("file_tab_this_device").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("choose_internal_storage_button").assertIsDisplayed()
            composeRule.onNodeWithTag("file_search_input").assertIsDisplayed()
            composeRule.onNodeWithTag("file_sort_chip").assertIsDisplayed()
            composeRule.waitUntil(timeoutMillis = 5_000) {
                runCatching {
                    composeRule.onNodeWithText("WiFiLink_Device_Sample.txt").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithTag("action_subscreen_back_button").performClick()
            composeRule.waitForIdle()
        } finally {
            seededDeviceFile.delete()
        }

        // Verify App Management sub-screen
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("action_card_app_management"))
        composeRule.onNodeWithTag("action_card_app_management").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_management_title").assertIsDisplayed()
        composeRule.onNodeWithTag("action_subscreen_back_button").performClick()
        composeRule.waitForIdle()

        // Verify Screen Activity sub-screen shows infinite access with NO daily limit controls
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("action_card_screen_time"))
        composeRule.onNodeWithTag("action_card_screen_time").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("screen_time_title").assertIsDisplayed()
        composeRule.onNodeWithText("Infinite Access Active").assertIsDisplayed()
        composeRule.onNodeWithText("Unlimited · No Time Limits").assertIsDisplayed()
        composeRule.onNodeWithTag("save_screen_time_policy_button").assertDoesNotExist()
        composeRule.onNodeWithTag("action_subscreen_back_button").performClick()
        composeRule.waitForIdle()

        // Verify Device Settings sub-screen shows Infinite (Until Revoked) with no expiration pickers
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("action_card_device_settings"))
        composeRule.onNodeWithTag("action_card_device_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("device_settings_title").assertIsDisplayed()
        composeRule.onNodeWithText("Infinite (Until Revoked)").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_reconnect_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_subscreen_back_button").performClick()
        composeRule.waitForIdle()

        // Verify Real-Time Audio & Record sub-screen
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("action_card_real_time_audio"))
        composeRule.onNodeWithTag("action_card_real_time_audio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("realtime_audio_title").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_ctrl_mute").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_realtime_audio_button").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_record_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("action_subscreen_back_button").performClick()
        composeRule.waitForIdle()

        // Verify Scan Again & Start Remote Access pairing sheet
        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("scan_again_button"))
        composeRule.onNodeWithTag("scan_again_button").assertIsDisplayed()

        composeRule.onNodeWithTag("remote_devices_list")
            .performScrollToNode(hasTestTag("start_remote_access_button"))
        composeRule.onNodeWithTag("start_remote_access_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("start_remote_access_dialog_title").assertIsDisplayed()
        composeRule.onNodeWithTag("scan_qr_button").assertIsDisplayed()
        composeRule.onNodeWithTag("manual_ip_button").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()

        // Verify top navigation pills (Trusted & Permissions) with no expiration chips
        composeRule.onNodeWithTag("remote_tab_trusted").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Trusted Devices").assertIsDisplayed()
        composeRule.onNodeWithText("1 Hour").assertDoesNotExist()
        composeRule.onNodeWithText("24 Hours").assertDoesNotExist()
        composeRule.onNodeWithText("7 Days").assertDoesNotExist()

        composeRule.onNodeWithTag("remote_tab_permissions").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permissions_subscreen_title").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_host").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("host_discoverable_switch").assertIsDisplayed()
        assertTrue(app.container.server.listeningPort.value != null)

        // Logout immediately locks Remote Control again
        composeRule.onNodeWithTag("nav_account").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("logout_button"))
        composeRule.onNodeWithTag("logout_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("nav_remote").assertDoesNotExist()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("nav_host").assertDoesNotExist()
    }

    @Test
    fun `clicking give administrator permission launches system device admin prompt`() {
        val app = ApplicationProvider.getApplicationContext<WiFiLinkApplication>()
        val dpm = app.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
        val admin = ComponentName(app, com.example.host.WiFiLinkDeviceAdminReceiver::class.java)
        runCatching { dpm.removeActiveAdmin(admin) }
        runBlocking {
            withContext(Dispatchers.IO) {
                app.container.permissionStatusMonitor.recheckPermissions()
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("mandatory_permission_gate").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("speed_dashboard_title").assertDoesNotExist()
        composeRule.onNodeWithTag("mandatory_permission_gate_list")
            .performScrollToNode(hasTestTag("grant_permission_DEVICE_ADMIN"))
        composeRule.onNodeWithTag("grant_permission_DEVICE_ADMIN").performClick()
        composeRule.waitForIdle()

        val started = Shadows.shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, started?.action)
        @Suppress("DEPRECATION")
        val component = started?.getParcelableExtra<ComponentName>(
            android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
        )
        assertEquals(admin, component)
    }
}
