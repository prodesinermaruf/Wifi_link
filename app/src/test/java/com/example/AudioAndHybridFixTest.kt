package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.controller.RemoteAudioEngine
import com.example.core.data.TrustedPeerEntity
import com.example.core.data.TrustedPeerStore
import com.example.core.firebase.OnlineDeviceNode
import com.example.core.firebase.ParentalCommandAction
import com.example.core.model.AudioFramePacket
import com.example.core.model.AudioSourceMode
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.TrustDuration
import com.example.core.model.TrustStatus
import com.example.core.model.VideoFramePacket
import com.example.core.model.WireCodec
import com.example.core.network.WiFiLinkServer
import com.example.core.security.CryptoIdentityManager
import com.example.core.webrtc.HybridWebRtcEngine
import com.example.ui.screens.deduplicateUnifiedDevices
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

private class EmptyTrustStore : TrustedPeerStore {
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
@Config(sdk = [36], application = Application::class)
class AudioAndHybridFixTest {

    @Test
    fun `binary audio frame roundtrip preserves sample rate channels pts and pcm`() {
        val pcm = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x55, 0x66, 0x77, 0x01)
        val input = AudioFramePacket(
            ptsUs = 987_654_321L,
            sampleRateHz = 48_000,
            channels = 2,
            data = pcm,
        )
        val encoded = HybridWebRtcEngine.encodeBinaryAudioFrame(input)
        val decoded = HybridWebRtcEngine.decodeBinaryAudioFrame(encoded)

        assertNotNull(decoded)
        assertEquals(987_654_321L, decoded!!.ptsUs)
        assertEquals(48_000, decoded.sampleRateHz)
        assertEquals(2, decoded.channels)
        assertArrayEquals(pcm, decoded.data)
    }

    @Test
    fun `binary audio frame decoder rejects truncated or invalid headers`() {
        val tooShort = ByteBuffer.allocate(8)
        assertNull(HybridWebRtcEngine.decodeBinaryAudioFrame(tooShort))

        val badSampleRate = ByteBuffer.allocate(16).apply {
            putLong(100L)
            putInt(500) // below 8000 Hz bound
            putInt(1)
            flip()
        }
        assertNull(HybridWebRtcEngine.decodeBinaryAudioFrame(badSampleRate))
    }

    @Test
    fun `binary video frame roundtrip preserves jpeg flags dimensions and payload`() {
        val payload = byteArrayOf(-1, -40, 1, 2, 3, -1, -39)
        val frame = VideoFramePacket(
            flags = 1 or VideoFramePacket.FLAG_JPEG_IMAGE,
            ptsUs = 42_000L,
            width = 1080,
            height = 2400,
            rotation = 90,
            data = payload,
        )
        val encoded = HybridWebRtcEngine.encodeBinaryVideoFrame(frame)
        val decoded = HybridWebRtcEngine.decodeBinaryVideoFrame(encoded)

        assertNotNull(decoded)
        assertEquals(frame.flags, decoded!!.flags)
        assertEquals(frame.ptsUs, decoded.ptsUs)
        assertEquals(frame.width, decoded.width)
        assertEquals(frame.height, decoded.height)
        assertEquals(frame.rotation, decoded.rotation)
        assertArrayEquals(payload, decoded.data)
    }

    @Test
    fun `remote audio status inactive resets listening and records accurate wav header format`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = RemoteAudioEngine(context)

        // Ensure stale listening is cleanly deactivated on host failure / stop status
        engine.setListeningIntent(true, AudioSourceMode.DEVICE_PLAYBACK)
        assertTrue(engine.state.value.isListening)

        engine.onRemoteAudioStatus(
            ControlMessage.AudioStreamStatus(
                active = false,
                source = AudioSourceMode.DEVICE_PLAYBACK,
                sampleRateHz = 48_000,
                channels = 2,
                message = "Allow Screen Share consent on Host to stream internal Device Audio.",
            ),
        )
        assertFalse(engine.state.value.isListening)
        assertFalse(engine.state.value.hostStreaming)
        assertEquals(
            "Allow Screen Share consent on Host to stream internal Device Audio.",
            engine.state.value.statusMessage,
        )

        // Start stream recording prior to first frame arrival, then feed 48kHz stereo frame
        assertTrue(engine.startStreamRecording())
        engine.onRemoteAudioFrame(
            AudioFramePacket(
                ptsUs = 1_000L,
                sampleRateHz = 48_000,
                channels = 2,
                data = ByteArray(1920) { 0x11 },
            ),
        )
        val saved = engine.stopRecording()
        assertNotNull(saved)
        val wavFile = File(saved!!.filePath)
        assertTrue(wavFile.exists())

        // Verify RIFF WAV header contains 2 channels at offset 22 and 48000 Hz at offset 24
        RandomAccessFile(wavFile, "r").use { raf ->
            val hdr = ByteArray(44)
            raf.readFully(hdr)
            val channels = (hdr[22].toInt() and 0xFF) or ((hdr[23].toInt() and 0xFF) shl 8)
            val sampleRate = (hdr[24].toInt() and 0xFF) or
                ((hdr[25].toInt() and 0xFF) shl 8) or
                ((hdr[26].toInt() and 0xFF) shl 16) or
                ((hdr[27].toInt() and 0xFF) shl 24)
            assertEquals(2, channels)
            assertEquals(48_000, sampleRate)
        }
        wavFile.delete()
        engine.resetRemoteSession()
    }

    @Test
    fun `server forwards audio and status broadcasts to external webrtc sinks with zero lan clients`() {
        val server = WiFiLinkServer(CryptoIdentityManager(), EmptyTrustStore())
        val forwardedAudio = mutableListOf<AudioFramePacket>()
        val forwardedControl = mutableListOf<ControlMessage>()

        server.setExternalBroadcastSinks(
            onAudioFrame = { forwardedAudio += it },
            onControlBroadcast = { forwardedControl += it },
        )

        val audioFrame = AudioFramePacket(
            ptsUs = 5_000L,
            sampleRateHz = 44_100,
            channels = 1,
            data = byteArrayOf(1, 2, 3, 4),
        )
        val audioStatus = ControlMessage.AudioStreamStatus(
            active = true,
            source = AudioSourceMode.DEVICE_PLAYBACK,
            sampleRateHz = 44_100,
            channels = 1,
            message = "Streaming",
        )
        val streamStatus = ControlMessage.StreamStatus(active = true, width = 1080, height = 2400)
        val activeAppStatus = ControlMessage.ActiveAppStatus(
            packageName = "com.example.player",
            appName = "Media Player",
        )

        server.sendAudioFrame(audioFrame)
        server.notifyAudioStatus(audioStatus)
        server.notifyStreamStatus(streamStatus)
        server.sendActiveAppStatus(activeAppStatus)

        assertEquals(1, forwardedAudio.size)
        assertEquals(44_100, forwardedAudio.first().sampleRateHz)
        assertEquals(3, forwardedControl.size)
        assertTrue(forwardedControl[0] is ControlMessage.AudioStreamStatus)
        assertTrue(forwardedControl[1] is ControlMessage.StreamStatus)
        assertTrue(forwardedControl[2] is ControlMessage.ActiveAppStatus)

        val camStatus = ControlMessage.CameraStreamStatus(
            active = true,
            useFrontCamera = true,
            message = "Streaming Front Camera",
        )
        server.notifyCameraStatus(camStatus)
        assertEquals(4, forwardedControl.size)
        val decodedCam = forwardedControl[3] as ControlMessage.CameraStreamStatus
        assertTrue(decodedCam.active)
        assertTrue(decodedCam.useFrontCamera)
    }

    @Test
    fun `camera control wire codec and parental command actions roundtrip cleanly`() {
        val ctrlJson = WireCodec.json.encodeToString(
            ControlMessage.serializer(),
            ControlMessage.CameraStreamControl(enabled = true, useFrontCamera = true),
        )
        val decodedCtrl = WireCodec.json.decodeFromString(
            ControlMessage.serializer(),
            ctrlJson,
        ) as ControlMessage.CameraStreamControl
        assertTrue(decodedCtrl.enabled)
        assertTrue(decodedCtrl.useFrontCamera)

        val statusJson = WireCodec.json.encodeToString(
            ControlMessage.serializer(),
            ControlMessage.CameraStreamStatus(active = true, useFrontCamera = false, message = "Back cam active"),
        )
        val decodedStatus = WireCodec.json.decodeFromString(
            ControlMessage.serializer(),
            statusJson,
        ) as ControlMessage.CameraStreamStatus
        assertTrue(decodedStatus.active)
        assertFalse(decodedStatus.useFrontCamera)
        assertEquals("Back cam active", decodedStatus.message)

        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.START_CAMERA_BACK))
        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.START_CAMERA_FRONT))
        assertTrue(ParentalCommandAction.entries.contains(ParentalCommandAction.STOP_CAMERA))
    }

    @Test
    fun `deduplicateUnifiedDevices merges duplicate LAN cloud trusted and local records while preserving distinct phones`() {
        val localId = "local-peer-1"
        val localFp = "FP:LOCAL:01"

        val localCloudDuplicate = OnlineDeviceNode(
            deviceId = "old-local-install-id",
            userId = "uid_admin",
            email = "marufgoandgain@gmail.com",
            deviceName = "Pixel Admin",
            platform = DevicePlatform.ANDROID_PHONE.name,
            localIp = "192.168.1.10",
            hostPort = 34567,
            fingerprint = localFp,
            online = false,
            lastSeenAt = com.google.firebase.Timestamp(1L, 0),
        )
        val localDiscoveredDuplicate = DiscoveredPeer(
            peerId = localId,
            deviceName = "Pixel Admin",
            platform = DevicePlatform.ANDROID_PHONE,
            host = "192.168.1.10",
            port = 34567,
            fingerprint = localFp,
            trustStatus = TrustStatus.TRUSTED_ACTIVE,
            lastSeenMs = 5_000L,
        )

        val remoteLan = DiscoveredPeer(
            peerId = "remote-child-lan",
            deviceName = "Galaxy A55",
            platform = DevicePlatform.ANDROID_PHONE,
            host = "192.168.1.44",
            port = 41234,
            fingerprint = "FP:CHILD:A55",
            trustStatus = TrustStatus.TRUSTED_ACTIVE,
            lastSeenMs = 9_000L,
        )
        val remoteTrustedAlias = TrustedPeerEntity(
            peerId = "remote-child-old-room-id",
            deviceName = "Galaxy A55",
            platform = DevicePlatform.ANDROID_PHONE.name,
            fingerprint = "FP:CHILD:A55",
            lastHost = "192.168.1.44",
            lastPort = 41234,
            trustDuration = TrustDuration.UNTIL_REVOKED.name,
            trustedAtMs = 1_000L,
            expiresAtMs = null,
            lastConnectedMs = 4_000L,
        )
        val remoteOfflineStaleCloud = OnlineDeviceNode(
            deviceId = "remote-child-stale-cloud",
            userId = "uid_child",
            email = "child@example.com",
            deviceName = "Galaxy A55",
            platform = DevicePlatform.ANDROID_PHONE.name,
            localIp = "10.0.0.5",
            hostPort = 41234,
            online = false,
            pairingApproved = true,
            lastSeenAt = com.google.firebase.Timestamp(2L, 0),
        )
        val remoteLiveCloudSameOwner = OnlineDeviceNode(
            deviceId = "remote-child-lan",
            userId = "uid_child",
            email = "child@example.com",
            deviceName = "Galaxy A55",
            platform = DevicePlatform.ANDROID_PHONE.name,
            localIp = "192.168.1.44",
            hostPort = 41234,
            fingerprint = "FP:CHILD:A55",
            online = true,
            pairingApproved = true,
            lastSeenAt = com.google.firebase.Timestamp(9L, 0),
        )
        val secondDistinctPhone = OnlineDeviceNode(
            deviceId = "distinct-phone-2",
            userId = "uid_child",
            email = "child@example.com",
            deviceName = "Redmi Note",
            platform = DevicePlatform.ANDROID_PHONE.name,
            online = true,
            pairingApproved = true,
            lastSeenAt = com.google.firebase.Timestamp(8L, 0),
        )

        val merged = deduplicateUnifiedDevices(
            localDeviceId = localId,
            localFingerprint = localFp,
            discoveredPeers = listOf(localDiscoveredDuplicate, remoteLan),
            trustedPeers = listOf(remoteTrustedAlias),
            onlineDevices = listOf(localCloudDuplicate, remoteLiveCloudSameOwner, secondDistinctPhone),
            globalDevices = listOf(remoteOfflineStaleCloud),
            isSuperAdminUnlocked = true,
            currentUserUid = "uid_admin",
            evaluateTrustStatus = { TrustStatus.TRUSTED_ACTIVE },
        )

        assertEquals(3, merged.size)
        val localMerged = merged.firstOrNull { it.peerId == localId }
        val childMerged = merged.firstOrNull { it.peerId == "remote-child-lan" }
        val distinctMerged = merged.firstOrNull { it.peerId == "distinct-phone-2" }

        assertNotNull(localMerged)
        assertNotNull(childMerged)
        assertNotNull(distinctMerged)
        assertTrue(childMerged!!.isOnline)
        assertEquals(TrustStatus.TRUSTED_ACTIVE, childMerged.trustStatus)
        assertNotNull(childMerged.trustedEntity)
        assertEquals("remote-child-lan", childMerged.cloudNode?.deviceId)
    }
}
