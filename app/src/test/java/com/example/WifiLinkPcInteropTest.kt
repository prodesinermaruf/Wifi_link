package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.KeyEventAction
import com.example.core.model.ManualTargetParseResult
import com.example.core.model.ManualTargetParser
import com.example.core.model.RemoteFileAction
import com.example.core.model.SessionMetrics
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.model.isJpegVideoFrame
import com.example.core.network.NsdDiscoveryManager
import com.example.core.network.WiFiLinkClient
import com.example.core.security.CryptoIdentityManager
import com.example.ui.screens.RemoteViewerScreen
import com.example.ui.theme.WiFiLinkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

private class InteropNoOpTrustStore : TrustedPeerStore {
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
class WifiLinkPcInteropTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `parses WL1 desktop UDP beacon and filters local self`() {
        val raw = """WL1|{"peerId":"pc-host-1","deviceName":"Maruf-PC","platform":"DESKTOP","port":49152,"fingerprint":"AA:BB:CC"}"""
        val peer = NsdDiscoveryManager.parseBeaconMessage(
            rawMessage = raw,
            senderHost = "192.168.1.42",
            localPeerId = "android-client-1",
            nowMs = 12345L,
        )
        assertNotNull(peer)
        assertEquals("pc-host-1", peer!!.peerId)
        assertEquals("Maruf-PC", peer.deviceName)
        assertEquals(DevicePlatform.DESKTOP, peer.platform)
        assertEquals("192.168.1.42", peer.host)
        assertEquals(49152, peer.port)
        assertEquals("AA:BB:CC", peer.fingerprint)

        val selfIgnored = NsdDiscoveryManager.parseBeaconMessage(
            rawMessage = raw,
            senderHost = "192.168.1.42",
            localPeerId = "pc-host-1",
        )
        assertNull(selfIgnored)
    }

    @Test
    fun `parses bare ip, ip port, http url, and wifilink pairing uri`() {
        assertEquals(
            ManualTargetParseResult.HostPort("192.168.1.42", 49152),
            ManualTargetParser.parse("192.168.1.42", ""),
        )
        assertEquals(
            ManualTargetParseResult.HostPort("192.168.1.42", 3000),
            ManualTargetParser.parse("http://192.168.1.42:3000/dashboard", "49152"),
        )
        assertEquals(
            ManualTargetParseResult.HostPort("192.168.43.1", 49152),
            ManualTargetParser.parse("192.168.43.1:49152", "3000"),
        )
        val qr = "wifilink://pair?id=pc-1&name=Desktop&plat=DESKTOP&host=192.168.1.42&port=49152&fp=AA:BB&pin=123456"
        assertEquals(
            ManualTargetParseResult.QrUri(qr),
            ManualTargetParser.parse(qr, "49152"),
        )
    }

    @Test
    fun `detects jpeg video frames by flag or SOI header and roundtrips desktop wire messages`() {
        val soiOnly = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertTrue(isJpegVideoFrame(0, soiOnly))
        assertTrue(isJpegVideoFrame(VideoFramePacket.FLAG_JPEG_IMAGE, byteArrayOf(0x00, 0x01)))
        assertFalse(isJpegVideoFrame(0, byteArrayOf(0x00, 0x00, 0x00, 0x01)))

        val messages = listOf(
            ControlMessage.InputTap(0.5f, 0.5f, button = 2, longPress = true),
            ControlMessage.InputMove(0.25f, 0.75f, buttonsMask = 1),
            ControlMessage.InputScroll(0.5f, 0.5f, 0f, -0.35f),
            ControlMessage.InputKey(android.view.KeyEvent.KEYCODE_TAB, 0, KeyEventAction.CLICK),
            ControlMessage.InputText("hello desktop"),
            ControlMessage.FileActionRequest(RemoteFileAction.CREATE_FOLDER, "", argument = "NewFolder"),
            ControlMessage.FileActionRequest(RemoteFileAction.CREATE_NOTE, "", argument = "QuickNote", destinationPath = "body"),
        )
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        messages.forEach { WireCodec.writeControl(dos, it) }

        val dis = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val decoded = messages.map { (WireCodec.readPacket(dis) as WirePacket.Control).message }
        assertEquals(messages, decoded)
    }

    @Test
    fun `desktop direct touch emits InputTap instead of InputTouch and renders PC screen`() {
        val client = WiFiLinkClient(CryptoIdentityManager(), InteropNoOpTrustStore())
        val sentCommands = mutableListOf<ControlMessage>()

        val bitmap = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.DKGRAY)
        val baos = ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 75, baos)
        bitmap.recycle()
        val jpegWithoutFlag = VideoFramePacket(
            flags = 0, // Verify SOI 0xFF 0xD8 fallback triggers JPEG render!
            ptsUs = 500L,
            width = 160,
            height = 90,
            rotation = 0,
            data = baos.toByteArray(),
        )

        composeRule.setContent {
            WiFiLinkTheme {
                RemoteViewerScreen(
                    client = client,
                    connectionState = ConnectionState.Connected(
                        SessionMetrics(
                            peerId = "pc-desktop-1",
                            peerName = "Windows Desktop",
                            peerPlatform = DevicePlatform.DESKTOP,
                            peerFingerprint = "fp-pc",
                            host = "192.168.1.42",
                            port = 49152,
                            isScreenReceiving = true,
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

        val listenerField = WiFiLinkClient::class.java.getDeclaredField("onVideoFrameListener")
        listenerField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val frameDeliver = listenerField.get(client) as? (VideoFramePacket) -> Unit
        frameDeliver?.invoke(jpegWithoutFlag)

        composeRule.waitUntil(timeoutMillis = 3_000) {
            runCatching {
                composeRule.onNodeWithTag("remote_snapshot_frame").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Tap directly on PC display -> should emit InputMove + InputTap(button = 1), NEVER InputTouch!
        composeRule.onNodeWithTag("remote_snapshot_frame").performTouchInput { click() }
        composeRule.waitForIdle()

        assertTrue(sentCommands.none { it is ControlMessage.InputTouch })
        assertTrue(sentCommands.any { it is ControlMessage.InputMove })
        assertTrue(sentCommands.any { it is ControlMessage.InputTap && it.button == 1 && !it.longPress })

        // Open keyboard drawer and verify Desktop Tab & Right Click chips
        composeRule.onNodeWithTag("toggle_virtual_keyboard_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("desktop_tab_chip").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("desktop_right_click_chip").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(sentCommands.any { it is ControlMessage.InputKey && it.keyCode == android.view.KeyEvent.KEYCODE_TAB })
        assertTrue(sentCommands.any { it is ControlMessage.InputTap && it.button == 2 && it.longPress })
    }
}
