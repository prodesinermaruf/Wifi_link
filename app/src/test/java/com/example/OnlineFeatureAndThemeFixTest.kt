package com.example

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.AppPreferences
import com.example.core.data.PreferencesRepository
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.firebase.DevicePhoneHelper
import com.example.core.model.AudioFramePacket
import com.example.core.model.AudioSourceMode
import com.example.core.model.ConnectionState
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.RemoteAudioState
import com.example.core.model.SessionMetrics
import com.example.core.model.SystemActionType
import com.example.core.model.ThemePreference
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.core.model.VideoFramePacket
import com.example.core.network.WiFiLinkClient
import com.example.core.network.WiFiLinkServer
import com.example.core.security.CryptoIdentityManager
import com.example.host.TransferSourceFile
import com.example.ui.screens.AccountAuthScreen
import com.example.ui.screens.DeviceSettingsActionScreen
import com.example.ui.screens.RemoteViewerScreen
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.WiFiLinkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private class StubTrustStore : TrustedPeerStore {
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
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class OnlineFeatureAndThemeFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `external session retries transient control send failure and forwards online video audio frames`() = runBlocking {
        val client = WiFiLinkClient(CryptoIdentityManager(), StubTrustStore())
        val receivedVideo = CopyOnWriteArrayList<VideoFramePacket>()
        val receivedAudio = CopyOnWriteArrayList<AudioFramePacket>()
        val audioStatuses = CopyOnWriteArrayList<ControlMessage.AudioStreamStatus>()
        val sentControls = CopyOnWriteArrayList<ControlMessage>()
        val attempts = AtomicInteger(0)

        client.setVideoListener(
            onFrame = { receivedVideo += it },
            onStatus = {},
        )
        client.setAudioListener(
            onFrame = { receivedAudio += it },
            onStatus = { audioStatuses += it },
        )

        // Detaching before any external session exists should NOT emit a spurious stop status
        client.detachExternalSession("no-op")
        assertTrue(audioStatuses.isEmpty())

        client.attachExternalSession(
            metrics = SessionMetrics(
                peerId = "online-peer-1",
                peerName = "Online Host",
                peerPlatform = DevicePlatform.ANDROID_PHONE,
                peerFingerprint = "fp-online",
                host = "webrtc-online",
                port = 0,
            ),
            sender = { msg ->
                val attempt = attempts.incrementAndGet()
                if (attempt <= 2) {
                    false // simulate temporary backpressure before DataChannel drains
                } else {
                    sentControls += msg
                    true
                }
            },
            onDisconnect = {},
        )

        client.sendCommand(ControlMessage.InputTap(xNorm = 0.5f, yNorm = 0.4f))
        client.sendCommand(ControlMessage.InputSystemAction(SystemActionType.HOME))
        client.sendCommand(ControlMessage.AudioStreamControl(enabled = true, source = AudioSourceMode.MICROPHONE))

        val deadline = System.currentTimeMillis() + 2_500L
        while (sentControls.size < 3 && System.currentTimeMillis() < deadline) {
            delay(20L)
        }

        assertEquals(3, sentControls.size)
        assertTrue(sentControls.any { it is ControlMessage.InputTap })
        assertTrue(sentControls.any { it is ControlMessage.InputSystemAction })
        assertTrue(
            sentControls.any {
                it is ControlMessage.AudioStreamControl && it.enabled && it.source == AudioSourceMode.MICROPHONE
            },
        )

        client.injectExternalVideoFrame(
            VideoFramePacket(
                flags = VideoFramePacket.FLAG_JPEG_IMAGE,
                ptsUs = 1234L,
                width = 720,
                height = 1280,
                rotation = 0,
                data = byteArrayOf(1, 2, 3),
            ),
        )
        client.injectExternalAudioFrame(
            AudioFramePacket(
                ptsUs = 5678L,
                sampleRateHz = 48_000,
                channels = 1,
                data = byteArrayOf(4, 5, 6, 7),
            ),
        )

        assertEquals(1, receivedVideo.size)
        assertEquals(1, receivedAudio.size)

        client.detachExternalSession("Session ended")
        assertFalse(client.hasExternalSession())
        assertTrue(audioStatuses.any { !it.active && it.message == "Session ended" })
    }

    @Test
    fun `server external control handles microphone audio request and cancels active download`() = runBlocking {
        val server = WiFiLinkServer(CryptoIdentityManager(), StubTrustStore())
        val receivedAudioControl = CopyOnWriteArrayList<ControlMessage.AudioStreamControl>()
        val receivedInputs = CopyOnWriteArrayList<ControlMessage>()
        val replies = CopyOnWriteArrayList<ControlMessage>()

        val slowStream = object : InputStream() {
            override fun read(): Int {
                Thread.sleep(25)
                return 0x41
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                Thread.sleep(25)
                val count = minOf(len, 1024)
                for (i in 0 until count) b[off + i] = 0x41
                return count
            }
        }

        server.configureCallbacks(
            isScreenSharingActive = { true },
            isRemoteInputReady = { true },
            fileDownloadStreamProvider = { _ ->
                TransferSourceFile(
                    fileName = "large.bin",
                    totalBytes = 10_000_000L,
                    mimeType = "application/octet-stream",
                    inputStream = slowStream,
                )
            },
            onInputCommand = { receivedInputs += it },
            onStreamControl = {},
            onAudioControl = { receivedAudioControl += it },
        )

        server.handleExternalControlMessage(
            sessionKey = "webrtc-session-1",
            msg = ControlMessage.AudioStreamControl(enabled = true, source = AudioSourceMode.MICROPHONE),
            reply = { replies += it },
        )
        server.handleExternalControlMessage(
            sessionKey = "webrtc-session-1",
            msg = ControlMessage.InputTap(xNorm = 0.25f, yNorm = 0.75f),
            reply = { replies += it },
        )
        assertEquals(1, receivedAudioControl.size)
        assertEquals(AudioSourceMode.MICROPHONE, receivedAudioControl.first().source)
        assertTrue(receivedInputs.single() is ControlMessage.InputTap)

        server.handleExternalControlMessage(
            sessionKey = "webrtc-session-1",
            msg = ControlMessage.FileDownloadRequest("Download/large.bin"),
            reply = { replies += it },
        )

        val waitStart = System.currentTimeMillis() + 2_000L
        while (replies.none { it is ControlMessage.FileTransferStart } && System.currentTimeMillis() < waitStart) {
            delay(15L)
        }
        val transferId = replies.filterIsInstance<ControlMessage.FileTransferStart>().firstOrNull()?.transferId
        assertNotNull(transferId)

        server.handleExternalControlMessage(
            sessionKey = "webrtc-session-1",
            msg = ControlMessage.FileTransferCancel(transferId!!),
            reply = { replies += it },
        )

        val waitComplete = System.currentTimeMillis() + 2_500L
        while (replies.none { it is ControlMessage.FileTransferComplete } && System.currentTimeMillis() < waitComplete) {
            delay(20L)
        }
        val completed = replies.filterIsInstance<ControlMessage.FileTransferComplete>().firstOrNull()
        assertNotNull(completed)
        assertFalse(completed!!.success)
        assertEquals("Transfer cancelled", completed.error)
        server.cleanupExternalSession("webrtc-session-1")
    }

    @Test
    fun `device phone helper resolves valid candidate and preferences store last mobile number`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolved = DevicePhoneHelper.resolveAutofillPhoneNumber(
            context = context,
            null,
            "123", // too short, skipped
            "+1 (555) 234-5678",
        )
        assertEquals("+15552345678", resolved)

        val fallbackOnly = DevicePhoneHelper.resolveAutofillPhoneNumber(context, "", "abc")
        assertEquals("", fallbackOnly)

        val prefsRepo = PreferencesRepository(context, CryptoIdentityManager())
        prefsRepo.setLastMobileNumber("+15559876543")
        val updated = prefsRepo.preferencesFlow.first()
        assertEquals("+15559876543", updated.lastMobileNumber)
    }

    @Test
    fun `online auth screen autofills device mobile number and restores it via autofill action`() {
        composeRule.setContent {
            WiFiLinkTheme(ThemePreference.LIGHT) {
                AccountAuthScreen(
                    currentUser = null,
                    authError = null,
                    authNotice = null,
                    authBusy = false,
                    isAndroidKeystoreActive = false,
                    themePreference = ThemePreference.LIGHT,
                    onSetTheme = {},
                    onClearFeedback = {},
                    onLoginNormal = { _, _ -> },
                    onRegisterNormal = { _, _ -> },
                    onValidateActivationCode = { true },
                    onRegisterAdvanced = { _, _, _ -> },
                    onLoginAdvanced = { _, _ -> },
                    onLogout = {},
                    autofillMobileNumber = "+15554443322",
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("online_login_portal_button"))
        composeRule.onNodeWithTag("online_login_portal_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_auth_list")
            .performScrollToNode(hasTestTag("google_mobile_number_input"))
        composeRule.onNodeWithTag("google_mobile_number_input")
            .assertIsDisplayed()
            .assertTextContains("+15554443322")

        composeRule.onNodeWithTag("google_mobile_number_input").performTextReplacement("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("autofill_mobile_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("google_mobile_number_input")
            .assertTextContains("+15554443322")
    }

    @Test
    fun `remote viewer exposes voice microphone button and quick mic fallback chip`() {
        val client = WiFiLinkClient(CryptoIdentityManager(), StubTrustStore())
        var voiceMicToggles = 0

        composeRule.setContent {
            WiFiLinkTheme(ThemePreference.DARK) {
                RemoteViewerScreen(
                    client = client,
                    connectionState = ConnectionState.Connected(
                        SessionMetrics(
                            peerId = "peer-mic",
                            peerName = "Online Target",
                            peerPlatform = DevicePlatform.ANDROID_PHONE,
                            peerFingerprint = "fp-mic",
                            host = "webrtc-online",
                            port = 0,
                        ),
                    ),
                    touchMode = TouchControlMode.DIRECT_TOUCH,
                    remoteAudioState = RemoteAudioState(
                        isListening = false,
                        source = AudioSourceMode.DEVICE_PLAYBACK,
                        statusMessage = "Allow Screen Share consent on Host to stream internal Device Audio.",
                    ),
                    onToggleVoiceMic = { voiceMicToggles++ },
                    onToggleTouchMode = {},
                    onSendInput = {},
                    onReconnectNow = {},
                    onExitViewer = {},
                    onDisconnect = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote_voice_mic_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("remote_audio_status_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("remote_audio_switch_mic_chip").assertIsDisplayed().performClick()
        assertEquals(2, voiceMicToggles)
    }

    @Test
    fun `light and dark themes update palette colors and settings selector cleanly`() {
        var activeTheme by mutableStateOf(ThemePreference.LIGHT)
        var capturedIsDark: Boolean? = null
        var capturedCanvasLuminance = 0f
        var capturedTextLuminance = 0f

        composeRule.setContent {
            WiFiLinkTheme(themePreference = activeTheme) {
                val colors = LocalRemoteColors.current
                capturedIsDark = colors.isDark
                capturedCanvasLuminance = colors.navyDeep.luminance()
                capturedTextLuminance = colors.textPrimary.luminance()

                DeviceSettingsActionScreen(
                    preferences = AppPreferences(
                        deviceName = "Pixel Test",
                        themePreference = activeTheme,
                    ),
                    localFingerprint = "AA:BB:CC:DD",
                    isRemoteConnected = false,
                    connectedPeerName = null,
                    connectionHistory = emptyList(),
                    onSetDeviceName = {},
                    onSetAutoReconnectTrusted = {},
                    onSetDefaultTrust = {},
                    onSetStreamQuality = {},
                    onSetDefaultTouchMode = {},
                    onSendSystemAction = {},
                    onClearConnectionHistory = {},
                    onSetTheme = { activeTheme = it },
                    onBack = {},
                )
            }
        }

        composeRule.waitForIdle()
        assertEquals(false, capturedIsDark)
        assertTrue("Light mode canvas luminance should be bright ($capturedCanvasLuminance)", capturedCanvasLuminance > 0.7f)
        assertTrue("Light mode primary text should be dark ($capturedTextLuminance)", capturedTextLuminance < 0.2f)

        composeRule.onNodeWithTag("settings_theme_DARK").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(ThemePreference.DARK, activeTheme)
        assertEquals(true, capturedIsDark)
        assertTrue("Dark mode canvas luminance should be dark ($capturedCanvasLuminance)", capturedCanvasLuminance < 0.15f)
        assertTrue("Dark mode primary text should be bright ($capturedTextLuminance)", capturedTextLuminance > 0.7f)

        composeRule.onNodeWithTag("settings_theme_LIGHT").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ThemePreference.LIGHT, activeTheme)
        assertEquals(false, capturedIsDark)
    }
}
