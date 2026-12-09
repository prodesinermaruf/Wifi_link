package com.example.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.WireCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

@Serializable
private data class UdpBeaconPayload(
    val peerId: String,
    val deviceName: String,
    val platform: DevicePlatform,
    val port: Int,
    val fingerprint: String,
)

class NsdDiscoveryManager(
    context: Context,
    private val localPeerIdProvider: () -> String,
) {
    companion object {
        const val SERVICE_TYPE = "_wifilink._tcp."
        const val DISCOVERY_UDP_PORT = 47899
        private const val BEACON_PREFIX = "WL1|"
        private const val PROBE_PAYLOAD = "WL1_PROBE"
        private const val PEER_STALE_MS = 20_000L
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveMutex = Mutex()
    private val executor = Executors.newSingleThreadExecutor()

    private val _peers = MutableStateFlow<List<DiscoveredPeer>>(emptyList())
    val peers: StateFlow<List<DiscoveredPeer>> = _peers.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registrationListener: NsdManager.RegistrationListener? = null

    @Volatile
    private var advertisedBeacon: UdpBeaconPayload? = null
    private var udpBeaconJob: Job? = null
    private var udpBeaconSocket: DatagramSocket? = null
    private var udpScannerJob: Job? = null
    private var udpProbeSocket: DatagramSocket? = null

    fun startDiscovery() {
        val wasDiscovering = _isDiscovering.value
        _isDiscovering.value = true
        acquireMulticastLock()
        ensureUdpBeaconListener()
        ensureUdpScannerRunning()

        if (wasDiscovering && discoveryListener != null) {
            triggerScanBurst()
            return
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != SERVICE_TYPE && !service.serviceType.contains("_wifilink._tcp")) return
                scope.launch {
                    resolveServiceSafe(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val lostName = service.serviceName
                _peers.update { list ->
                    list.filterNot { it.peerId == lostName || lostName.contains(it.peerId.take(8)) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                if (udpScannerJob?.isActive != true) {
                    _isDiscovering.value = false
                }
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                // UDP scanner continues functioning on Hotspot & Wi-Fi even if NSD fails
                discoveryListener = null
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
            }
        }
        discoveryListener = listener
        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun triggerScanBurst() {
        if (!_isDiscovering.value) {
            startDiscovery()
            return
        }
        scope.launch {
            sendUdpProbeBurst()
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        udpScannerJob?.cancel()
        udpScannerJob = null
        runCatching { udpProbeSocket?.close() }
        udpProbeSocket = null
        _isDiscovering.value = false
        stopUdpBeaconIfIdle()
        releaseMulticastLockIfIdle()
    }

    fun startAdvertising(
        peerId: String,
        deviceName: String,
        platform: DevicePlatform,
        port: Int,
        fingerprint: String,
    ) {
        stopAdvertising()
        acquireMulticastLock()
        advertisedBeacon = UdpBeaconPayload(
            peerId = peerId,
            deviceName = deviceName,
            platform = platform,
            port = port,
            fingerprint = fingerprint,
        )
        _isAdvertising.value = true
        ensureUdpBeaconListener()

        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "WiFiLink-${peerId.take(8)}"
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("id", peerId)
            setAttribute("name", deviceName.take(36))
            setAttribute("plat", platform.name)
            setAttribute("fp", fingerprint)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                _isAdvertising.value = true
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                // UDP beacon remains active across Wi-Fi and Hotspot
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                if (advertisedBeacon == null) _isAdvertising.value = false
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                if (advertisedBeacon == null) _isAdvertising.value = false
            }
        }
        registrationListener = listener
        runCatching {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun stopAdvertising() {
        advertisedBeacon = null
        val listener = registrationListener
        registrationListener = null
        if (listener != null) {
            runCatching { nsdManager.unregisterService(listener) }
        }
        _isAdvertising.value = false
        stopUdpBeaconIfIdle()
        releaseMulticastLockIfIdle()
    }

    private fun ensureUdpBeaconListener() {
        if (udpBeaconJob?.isActive == true) return
        udpBeaconJob = scope.launch {
            val socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1_500
                    bind(InetSocketAddress(DISCOVERY_UDP_PORT))
                }
            }.getOrNull() ?: return@launch
            udpBeaconSocket = socket

            // Periodic broadcaster coroutine when advertising is active
            val broadcaster = launch {
                while (isActive && (_isAdvertising.value || _isDiscovering.value)) {
                    advertisedBeacon?.let { beacon ->
                        broadcastUdpBeacon(socket, beacon)
                    }
                    delay(2_500L)
                }
            }

            val buf = ByteArray(4096)
            try {
                while (isActive && (_isAdvertising.value || _isDiscovering.value)) {
                    val packet = DatagramPacket(buf, buf.size)
                    val received = runCatching {
                        socket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!received) continue
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val senderIp = packet.address?.hostAddress ?: continue
                    if (msg == PROBE_PAYLOAD) {
                        advertisedBeacon?.let { beacon ->
                            sendUdpBeaconTo(socket, beacon, packet.address, packet.port)
                        }
                    } else if (msg.startsWith(BEACON_PREFIX)) {
                        handleUdpBeaconMessage(msg.removePrefix(BEACON_PREFIX), senderIp)
                    }
                }
            } finally {
                broadcaster.cancel()
                runCatching { socket.close() }
                if (udpBeaconSocket == socket) udpBeaconSocket = null
            }
        }
    }

    private fun ensureUdpScannerRunning() {
        if (udpScannerJob?.isActive == true) return
        udpScannerJob = scope.launch {
            val probeSock = runCatching {
                DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 1_000
                }
            }.getOrNull() ?: return@launch
            udpProbeSocket = probeSock

            val receiver = launch {
                val buf = ByteArray(4096)
                while (isActive && _isDiscovering.value) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val ok = runCatching {
                        probeSock.receive(pkt)
                        true
                    }.getOrDefault(false)
                    if (!ok) continue
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    val senderIp = pkt.address?.hostAddress ?: continue
                    if (msg.startsWith(BEACON_PREFIX)) {
                        handleUdpBeaconMessage(msg.removePrefix(BEACON_PREFIX), senderIp)
                    }
                }
            }

            try {
                while (isActive && _isDiscovering.value) {
                    sendUdpProbeBurst(probeSock)
                    pruneStalePeers()
                    delay(3_000L)
                }
            } finally {
                receiver.cancel()
                runCatching { probeSock.close() }
                if (udpProbeSocket == probeSock) udpProbeSocket = null
            }
        }
    }

    private fun stopUdpBeaconIfIdle() {
        if (_isAdvertising.value || _isDiscovering.value) return
        udpBeaconJob?.cancel()
        udpBeaconJob = null
        runCatching { udpBeaconSocket?.close() }
        udpBeaconSocket = null
    }

    private fun sendUdpProbeBurst(existingSocket: DatagramSocket? = udpProbeSocket) {
        val sock = existingSocket ?: return
        val probeBytes = PROBE_PAYLOAD.toByteArray(Charsets.UTF_8)
        val targets = linkedSetOf<String>()
        targets += "255.255.255.255"
        LanNetworkMonitor.findAllLanIpv4Interfaces().forEach { info ->
            info.broadcastIpv4?.let { targets += it }
            // Also probe the hotspot / router .1 gateway directly in case AP blocks broadcast
            val parts = info.ipv4.split('.')
            if (parts.size == 4) {
                val gateway = "${parts[0]}.${parts[1]}.${parts[2]}.1"
                if (gateway != info.ipv4) {
                    targets += gateway
                }
            }
        }
        targets.forEach { host ->
            runCatching {
                val addr = InetAddress.getByName(host)
                sock.send(DatagramPacket(probeBytes, probeBytes.size, addr, DISCOVERY_UDP_PORT))
            }
        }
    }

    private fun broadcastUdpBeacon(socket: DatagramSocket, beacon: UdpBeaconPayload) {
        val targets = linkedSetOf("255.255.255.255")
        LanNetworkMonitor.findAllLanIpv4Interfaces().forEach { info ->
            info.broadcastIpv4?.let { targets += it }
        }
        targets.forEach { host ->
            runCatching {
                sendUdpBeaconTo(socket, beacon, InetAddress.getByName(host), DISCOVERY_UDP_PORT)
            }
        }
    }

    private fun sendUdpBeaconTo(
        socket: DatagramSocket,
        beacon: UdpBeaconPayload,
        address: InetAddress,
        port: Int,
    ) {
        val json = WireCodec.json.encodeToString(UdpBeaconPayload.serializer(), beacon)
        val bytes = (BEACON_PREFIX + json).toByteArray(Charsets.UTF_8)
        runCatching {
            socket.send(DatagramPacket(bytes, bytes.size, address, port))
        }
    }

    private fun handleUdpBeaconMessage(jsonStr: String, senderHost: String) {
        val payload = runCatching {
            WireCodec.json.decodeFromString(UdpBeaconPayload.serializer(), jsonStr)
        }.getOrNull() ?: return
        if (payload.peerId.isBlank() || payload.peerId == localPeerIdProvider()) return
        upsertDiscoveredPeer(
            DiscoveredPeer(
                peerId = payload.peerId,
                deviceName = payload.deviceName.ifBlank { "WiFiLink Device" },
                platform = payload.platform,
                host = senderHost,
                port = payload.port,
                fingerprint = payload.fingerprint,
                lastSeenMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun pruneStalePeers() {
        val now = System.currentTimeMillis()
        _peers.update { list ->
            list.filter { (now - it.lastSeenMs) <= PEER_STALE_MS }
        }
    }

    private suspend fun resolveServiceSafe(service: NsdServiceInfo) {
        resolveMutex.withLock {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    val callback = object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                        override fun onServiceUpdated(info: NsdServiceInfo) {
                            handleResolved(info)
                            runCatching { nsdManager.unregisterServiceInfoCallback(this) }
                        }

                        override fun onServiceLost() {}
                        override fun onServiceInfoCallbackUnregistered() {}
                    }
                    nsdManager.registerServiceInfoCallback(service, executor, callback)
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    nsdManager.resolveService(
                        service,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                handleResolved(serviceInfo)
                            }
                        },
                    )
                }
            }
        }
    }

    private fun handleResolved(info: NsdServiceInfo) {
        val attrs = info.attributes
        val peerId = attrs["id"]?.decodeToString()?.takeIf { it.isNotBlank() } ?: info.serviceName
        if (peerId == localPeerIdProvider()) return

        val deviceName = attrs["name"]?.decodeToString()?.takeIf { it.isNotBlank() } ?: info.serviceName
        val platform = attrs["plat"]?.decodeToString()?.let {
            runCatching { DevicePlatform.valueOf(it) }.getOrNull()
        } ?: DevicePlatform.ANDROID_PHONE
        val fingerprint = attrs["fp"]?.decodeToString().orEmpty()
        val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                ?: info.hostAddresses.firstOrNull()?.hostAddress
        } else {
            @Suppress("DEPRECATION")
            info.host?.hostAddress
        } ?: return

        upsertDiscoveredPeer(
            DiscoveredPeer(
                peerId = peerId,
                deviceName = deviceName,
                platform = platform,
                host = hostAddress,
                port = info.port,
                fingerprint = fingerprint,
                lastSeenMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun upsertDiscoveredPeer(discovered: DiscoveredPeer) {
        _peers.update { existing ->
            val filtered = existing.filterNot { it.peerId == discovered.peerId }
            (filtered + discovered).sortedBy { it.deviceName.lowercase() }
        }
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        runCatching {
            val lock = wifiManager.createMulticastLock("wifilink_mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }
    }

    private fun releaseMulticastLockIfIdle() {
        if (_isDiscovering.value || _isAdvertising.value) return
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
    }
}
