package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.SessionMetrics
import com.example.core.model.SystemActionType
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.network.WiFiLinkClient
import com.example.core.security.CryptoIdentityManager
import com.example.ui.screens.RemoteViewerScreen
import com.example.ui.theme.WiFiLinkTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class NoOpTrustStore : TrustedPeerStore {
    override suspend fun getPeer(peerId: String): TrustedPeerEntity? = null
    override suspend fun isTrustedAndValid(peerId: String, fingerprint: String): Boolean = false
    override suspend fun saveTrustedPeer(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        fingerprint: String,
        host: String,
        port: Int,
        duration: TrustDuration,
    ): TrustedPeerEntity = error("unused")

    override suspend fun touchLastConnected(peerId: String, host: String, port: Int) = Unit
    override suspend fun revokePeer(peerId: String) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class RemoteControlsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `remote viewer exposes volume mute realtime audio record and power controls`() {
        val client = WiFiLinkClient(CryptoIdentityManager(), NoOpTrustStore())
        val sentCommands = mutableListOf<ControlMessage>()
        var toggledAudio = false
        var toggledRecord = false

        composeRule.setContent {
            WiFiLinkTheme {
                RemoteViewerScreen(
                    client = client,
                    connectionState = ConnectionState.Connected(
                        SessionMetrics(
                            peerId = "peer-1",
                            peerName = "Pixel Remote",
                            peerPlatform = DevicePlatform.ANDROID_PHONE,
                            peerFingerprint = "fp-1",
                            host = "192.168.1.20",
                            port = 7777,
                        ),
                    ),
                    touchMode = TouchControlMode.DIRECT_TOUCH,
                    initialViewOnly = false,
                    onToggleRealtimeAudio = { toggledAudio = true },
                    onToggleAudioRecord = { toggledRecord = true },
                    onToggleTouchMode = {},
                    onSendInput = { sentCommands += it },
                    onReconnectNow = {},
                    onExitViewer = {},
                    onDisconnect = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote_volume_down_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_volume_mute_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_volume_up_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_realtime_audio_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_audio_record_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_screen_on_button").assertIsDisplayed().performClick()

        // Tap Power to reveal Screen On, Lock Screen & Power Menu choices
        composeRule.onNodeWithTag("remote_power_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("power_action_wake_screen").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Re-open Power choices and tap Lock Screen
        composeRule.onNodeWithTag("remote_power_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("power_action_lock_screen").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Re-open Power choices and tap Power Menu
        composeRule.onNodeWithTag("remote_power_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("power_action_power_dialog").assertIsDisplayed().performClick()

        val systemActions = sentCommands.filterIsInstance<ControlMessage.InputSystemAction>().map { it.action }
        assertTrue(SystemActionType.VOLUME_DOWN in systemActions)
        assertTrue(SystemActionType.VOLUME_MUTE in systemActions)
        assertTrue(SystemActionType.VOLUME_UP in systemActions)
        assertTrue(systemActions.count { it == SystemActionType.WAKE_SCREEN } == 2)
        assertTrue(SystemActionType.LOCK_SCREEN in systemActions)
        assertTrue(SystemActionType.POWER_DIALOG in systemActions)
        assertTrue(toggledAudio)
        assertTrue(toggledRecord)
    }

    @Test
    fun `remote viewer renders accessibility mirror jpeg frame and keeps controls active`() {
        val client = WiFiLinkClient(CryptoIdentityManager(), NoOpTrustStore())
        val sentCommands = mutableListOf<ControlMessage>()
        val bitmap = android.graphics.Bitmap.createBitmap(120, 200, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        val baos = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, baos)
        bitmap.recycle()
        val jpegPacket = com.example.core.model.VideoFramePacket(
            flags = com.example.core.model.VideoFramePacket.FLAG_JPEG_IMAGE,
            ptsUs = 1000L,
            width = 120,
            height = 200,
            rotation = 0,
            data = baos.toByteArray(),
        )

        var frameDeliver: ((com.example.core.model.VideoFramePacket) -> Unit)? = null
        composeRule.setContent {
            WiFiLinkTheme {
                RemoteViewerScreen(
                    client = client,
                    connectionState = ConnectionState.Connected(
                        SessionMetrics(
                            peerId = "peer-mirror",
                            peerName = "Target Phone",
                            peerPlatform = DevicePlatform.ANDROID_PHONE,
                            peerFingerprint = "fp-mirror",
                            host = "192.168.1.33",
                            port = 7777,
                            isScreenReceiving = false,
                        ),
                    ),
                    touchMode = TouchControlMode.DIRECT_TOUCH,
                    initialViewOnly = false,
                    onToggleTouchMode = {},
                    onSendInput = { sentCommands += it },
                    onReconnectNow = {},
                    onExitViewer = {},
                    onDisconnect = {},
                )
            }
        }
        composeRule.waitForIdle()

        // Simulate receiving Accessibility JPEG mirror frame on WiFiLinkClient listener
        val listenerField = WiFiLinkClient::class.java.getDeclaredField("onVideoFrameListener")
        listenerField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        frameDeliver = listenerField.get(client) as? (com.example.core.model.VideoFramePacket) -> Unit
        frameDeliver?.invoke(jpegPacket)

        composeRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeRule.onNodeWithTag("remote_snapshot_frame").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Verify remote controls, Fast UI 30-60 FPS (No Cast) toggle, and Boost 60 FPS button work alongside Accessibility screen mirror
        composeRule.onNodeWithTag("viewer_fast_ui_toggle_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("viewer_fast_ui_toggle_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("viewer_boost_fps_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_volume_up_button").performClick()
        val actions = sentCommands.filterIsInstance<ControlMessage.InputSystemAction>().map { it.action }
        val streamControls = sentCommands.filterIsInstance<ControlMessage.StreamControl>()
        assertTrue(SystemActionType.VOLUME_UP in actions)
        assertTrue(streamControls.any { it.requestHighFpsCapture })
        assertTrue(streamControls.any { it.preferFastUiMirror == true })
        assertTrue(streamControls.any { it.preferFastUiMirror == false })
    }
}
