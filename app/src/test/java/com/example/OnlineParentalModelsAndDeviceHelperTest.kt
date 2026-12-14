package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.firebase.OnlineAccountTier
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.ParentalCommandAction
import com.example.core.model.ConnectionMode
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.HybridConnectionQuality
import com.example.core.model.ParentalDeviceRole
import com.example.host.DeviceManagementHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnlineParentalModelsAndDeviceHelperTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeviceManagementHelper.setAllFilesAccessForTesting(false)
    }

    @After
    fun tearDown() {
        DeviceManagementHelper.setAllFilesAccessForTesting(null)
    }

    @Test
    fun `online device node enums and security flags parse safely`() {
        val node = OnlineDeviceNode(
            userId = "uid-123",
            deviceId = "child-pixel",
            deviceName = "Pixel Child",
            deviceRole = "CHILD",
            pairingApproved = true,
            revoked = false,
            credentialVersion = 3,
            platform = "ANDROID_PHONE",
            networkType = "CELLULAR",
            connectionMode = "ONLINE_ONLY",
            latencyMs = 42,
            connectionQuality = "EXCELLENT",
            screenTimeTodayMinutes = 75,
            online = true,
            accountTier = "ADVANCED",
        )
        assertEquals(ParentalDeviceRole.CHILD, node.roleEnum())
        assertEquals(DevicePlatform.ANDROID_PHONE, node.platformEnum())
        assertEquals(ConnectionMode.ONLINE_ONLY, node.connectionModeEnum())
        assertEquals(HybridConnectionQuality.EXCELLENT, node.qualityEnum())
        assertEquals(OnlineAccountTier.ADVANCED, node.tierEnum())
        assertTrue(node.pairingApproved)
        assertFalse(node.revoked)

        val fallbackNode = OnlineDeviceNode(
            deviceRole = "INVALID",
            connectionMode = "UNKNOWN_MODE",
            connectionQuality = "UNKNOWN_QUAL",
            online = false,
        )
        assertEquals(ParentalDeviceRole.PARENT, fallbackNode.roleEnum())
        assertEquals(ConnectionMode.AUTO, fallbackNode.connectionModeEnum())
        assertEquals(HybridConnectionQuality.OFFLINE, fallbackNode.qualityEnum())
        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.APPROVE_PAIRING))
        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.REVOKE_DEVICE))
        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.START_REMOTE_SESSION))
    }

    @Test
    fun `android storage bookmarks include gallery apks downloads and pictures`() {
        val bookmarks = DeviceManagementHelper.androidStorageBookmarks(root = null, isInternalStorage = true)
        val ids = bookmarks.map { it.id }.toSet()
        assertTrue(ids.contains("root"))
        assertTrue(ids.contains("gallery"))
        assertTrue(ids.contains("pictures"))
        assertTrue(ids.contains("videos"))
        assertTrue(ids.contains("downloads"))
        assertTrue(ids.contains("documents"))
        assertTrue(ids.contains("apks"))
        val apkBookmark = bookmarks.first { it.id == "apks" }
        assertEquals("__SEARCH_APK__", apkBookmark.relativePath)
    }

    @Test
    fun `searchFiles locates apk installers inside shared root`() {
        val sharedRoot = File(context.filesDir, "WiFiLinkShared").apply { mkdirs() }
        val apkFile = File(sharedRoot, "test_installer.apk").apply { writeText("fake-apk-payload") }
        val txtFile = File(sharedRoot, "notes.txt").apply { writeText("some notes") }
        try {
            val result = DeviceManagementHelper.searchFiles(
                context = context,
                request = ControlMessage.FileSearchRequest(
                    relativePath = "__SEARCH_APK__",
                    query = "",
                    bookmarkId = "apks",
                ),
            )
            assertTrue(result.entries.any { it.name == "test_installer.apk" })
            assertFalse(result.entries.any { it.name == "notes.txt" })
        } finally {
            apkFile.delete()
            txtFile.delete()
        }
    }

    @Test
    fun `buildAndroidSystemInfoResponse reports monitors and input backend`() {
        val sysInfo = DeviceManagementHelper.buildAndroidSystemInfoResponse(
            context = context,
            deviceName = "TestAndroidDevice",
            networkLabel = "Wi-Fi",
            ipAddresses = listOf("192.168.1.42"),
            remoteInputReady = true,
            isScreenSharing = true,
        )
        assertTrue(sysInfo.cpuCores >= 1)
        assertTrue(sysInfo.osVersion.startsWith("Android"))
        assertEquals("MediaProjection / WebRTC H.264", sysInfo.captureBackend)
        assertEquals("AccessibilityService Gesture & Key Dispatcher", sysInfo.inputBackend)
        assertEquals(1, sysInfo.monitors.size)
        assertEquals(listOf("192.168.1.42"), sysInfo.ipAddresses)
    }
}
