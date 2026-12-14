package com.example.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.DiscoveredPeer
import com.example.core.model.WireCodec
import com.example.core.model.WirePacket
import com.example.core.security.CryptoIdentityManager
import com.example.core.security.DeviceCryptoIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket

@Serializable
private data class UdpBeaconPayload(
    val peerId: String,
    val deviceName: String,
    val platform: DevicePlatform = DevicePlatform.ANDROID_PHONE,
    val port: Int = 49152,
    val fingerprint: String = "",
)

class NsdDiscoveryManager(
    context: Context,
    private val localPeerIdProvider: () -> String,
) {
    companion object {
        const val SERVICE_TYPE = "_wifilink._tcp."
        const val DISCOVERY_UDP_PORT = 47899
        const val MULTICAST_GROUP = "239.255.87.76"
        const val DEFAULT_TLS_PORT = 49152
        const val HOST_HTTP_PORT = 3000
        private const val BEACON_PREFIX = "WL1|"
        private const val PROBE_PAYLOAD = "WL1_PROBE"
        private const val PEER_STALE_MS = 22_000L
        private const val TCP_SWEEP_CONNECT_TIMEOUT_MS = 220
        private const val HTTP_BOOTSTRAP_TIMEOUT_MS = 450
        private const val TLS_PROBE_TIMEOUT_MS = 1_200

        private val PRIORITY_GATEWAYS = listOf(
            "192.168.43.1",
            "192.168.49.1",
            "172.20.10.1",
        )

        internal fun parseBeaconMessage(
            rawMessage: String,
            senderHost: String,
            localPeerId: String,
            nowMs: Long = System.currentTimeMillis(),
        ): DiscoveredPeer? {
            if (!rawMessage.startsWith(BEACON_PREFIX)) return null
            val jsonStr = rawMessage.removePrefix(BEACON_PREFIX).trim()
            val payload = runCatching {
                WireCodec.json.decodeFromString(UdpBeaconPayload.serializer(), jsonStr)
            }.getOrNull() ?: return null
            if (payload.peerId.isBlank() || payload.peerId == localPeerId) return null
            if (payload.port !in 1..65535) return null
            return DiscoveredPeer(
                peerId = payload.peerId,
                deviceName = payload.deviceName.ifBlank { "WiFiLink Device" },
                platform = payload.platform,
                host = senderHost,
                port = payload.port,
                fingerprint = payload.fingerprint,
                lastSeenMs = nowMs,
            )
        }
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
    private var udpBeaconSocket: MulticastSocket? = null
    private var udpScannerJob: Job? = null
    private var udpProbeSocket: DatagramSocket? = null
    private var subnetSweepJob: Job? = null

    @Volatile
    private var lastSubnetSweepMs: Long = 0L

    private val peerLastSeenMs = ConcurrentHashMap<String, Long>()

    @Volatile
    private var cachedOwnIpsAtMs: Long = 0L

    @Volatile
    private var cachedOwnIps: Set<String> = emptySet()

    @Volatile
    private var tlsCryptoManager: CryptoIdentityManager? = null

    @Volatile
    private var localDeviceNameProvider: () -> String = { "WiFiLink Android" }

    @Volatile
    private var localIdentityProvider: (suspend () -> DeviceCryptoIdentity)? = null

    fun configureTlsProber(
        cryptoManager: CryptoIdentityManager,
        deviceNameProvider: () -> String,
        identityProvider: suspend () -> DeviceCryptoIdentity,
    ) {
        this.tlsCryptoManager = cryptoManager
        this.localDeviceNameProvider = deviceNameProvider
        this.localIdentityProvider = identityProvider
    }

    fun startDiscovery() {
        val wasDiscovering = _isDiscovering.value
        _isDiscovering.value = true
        acquireMulticastLock()
        ensureUdpBeaconListener()
        ensureUdpScannerRunning()
        scheduleSubnetSweep(force = _peers.value.isEmpty())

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
                // UDP & TLS subnet sweepers continue functioning on Hotspot & Wi-Fi even if NSD fails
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
        scheduleSubnetSweep(force = true)
    }

    fun stopDiscovery() {
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        udpScannerJob?.cancel()
        udpScannerJob = null
        subnetSweepJob?.cancel()
        subnetSweepJob = null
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
                MulticastSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 1_500
                    bind(InetSocketAddress(DISCOVERY_UDP_PORT))
                }
            }.getOrNull() ?: return@launch
            joinDiscoveryMulticastGroup(socket)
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
                        handleUdpBeaconMessage(msg, senderIp)
                    }
                }
            } finally {
                broadcaster.cancel()
                runCatching { socket.close() }
                if (udpBeaconSocket == socket) udpBeaconSocket = null
            }
        }
    }

    private fun joinDiscoveryMulticastGroup(socket: MulticastSocket) {
        val group = runCatching { InetAddress.getByName(MULTICAST_GROUP) }.getOrNull() ?: return
        var joinedAny = false
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || !iface.supportsMulticast()) continue
                val ok = runCatching {
                    socket.joinGroup(InetSocketAddress(group, DISCOVERY_UDP_PORT), iface)
                    true
                }.getOrDefault(false)
                if (ok) joinedAny = true
            }
        }
        if (!joinedAny) {
            @Suppress("DEPRECATION")
            runCatching { socket.joinGroup(group) }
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
                        handleUdpBeaconMessage(msg, senderIp)
                    }
                }
            }

            try {
                while (isActive && _isDiscovering.value) {
                    sendUdpProbeBurst(probeSock)
                    val peersEmpty = _peers.value.isEmpty()
                    if (peersEmpty && System.currentTimeMillis() - lastSubnetSweepMs >= 60_000L) {
                        scheduleSubnetSweep(force = false)
                    } else if (peersEmpty) {
                        probePriorityGatewaysQuickly()
                    }
                    pruneStalePeers()
                    delay(if (peersEmpty) 4_000L else 8_000L)
                }
            } finally {
                receiver.cancel()
                runCatching { probeSock.close() }
                if (udpProbeSocket == probeSock) udpProbeSocket = null
            }
        }
    }

    private suspend fun probePriorityGatewaysQuickly() {
        val ownIps = ownLocalIps()
        for (gw in PRIORITY_GATEWAYS) {
            if (gw in ownIps) continue
            if (!_isDiscovering.value) return
            if (probeSingleHost(gw, checkHttpBootstrap = true)) return
        }
    }

    private fun scheduleSubnetSweep(force: Boolean) {
        val now = System.currentTimeMillis()
        if (subnetSweepJob?.isActive == true) return
        if (!force && now - lastSubnetSweepMs < 60_000L) return
        lastSubnetSweepMs = now
        subnetSweepJob = scope.launch {
            runCatching { sweepSubnetPeers() }
        }
    }

    private suspend fun sweepSubnetPeers() = coroutineScope {
        val lanIfaces = LanNetworkMonitor.findAllLanIpv4Interfaces()
        if (lanIfaces.isEmpty()) return@coroutineScope
        val ownIps = lanIfaces.map { it.ipv4 }.toSet()

        val priorityTargets = linkedSetOf<String>()
        val subnetTargets = linkedSetOf<String>()

        for (gw in PRIORITY_GATEWAYS) {
            if (gw !in ownIps) priorityTargets += gw
        }
        for (info in lanIfaces) {
            val parts = info.ipv4.split('.')
            if (parts.size != 4) continue
            if (parts[0] == "169" && parts[1] == "254") continue
            val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
            val gw = "$prefix.1"
            if (gw !in ownIps) priorityTargets += gw
            for (hostOctet in 1..254) {
                val candidate = "$prefix.$hostOctet"
                if (candidate !in ownIps && candidate !in priorityTargets) {
                    subnetTargets += candidate
                }
            }
        }

        val orderedHosts = priorityTargets.toList() + subnetTargets.toList()
        if (orderedHosts.isEmpty()) return@coroutineScope

        // Probe priority gateways immediately for both TLS 49152 and HTTP 3000
        for (gw in priorityTargets) {
            if (!isActive || !_isDiscovering.value) return@coroutineScope
            if (probeSingleHost(gw, checkHttpBootstrap = true)) {
                return@coroutineScope
            }
        }

        val sem = Semaphore(48)
        val openTlsHosts = subnetTargets.map { host ->
            async {
                if (!isActive || !_isDiscovering.value) return@async null
                sem.withPermit {
                    if (isTcpPortOpen(host, DEFAULT_TLS_PORT, TCP_SWEEP_CONNECT_TIMEOUT_MS)) host else null
                }
            }
        }.awaitAll().filterNotNull()

        for (host in openTlsHosts) {
            if (!isActive || !_isDiscovering.value) break
            probeTlsHelloPeer(host, DEFAULT_TLS_PORT)
        }

        // If TLS port isn't open anywhere yet, scan :3000 HTTP dashboard so PCs on Express UI are still found
        if (openTlsHosts.isEmpty() && _peers.value.isEmpty() && isActive && _isDiscovering.value) {
            val httpHosts = subnetTargets.map { host ->
                async {
                    if (!isActive || !_isDiscovering.value) return@async null
                    sem.withPermit {
                        if (isTcpPortOpen(host, HOST_HTTP_PORT, 160)) host else null
                    }
                }
            }.awaitAll().filterNotNull()
            for (host in httpHosts) {
                if (!isActive || !_isDiscovering.value) break
                probeHttpBootstrapPeer(host)
            }
        }
    }

    private suspend fun probeSingleHost(host: String, checkHttpBootstrap: Boolean): Boolean {
        if (isTcpPortOpen(host, DEFAULT_TLS_PORT, 280)) {
            if (probeTlsHelloPeer(host, DEFAULT_TLS_PORT)) return true
        }
        if (checkHttpBootstrap && isTcpPortOpen(host, HOST_HTTP_PORT, 240)) {
            return probeHttpBootstrapPeer(host)
        }
        return false
    }

    private fun isTcpPortOpen(host: String, port: Int, timeoutMs: Int): Boolean {
        val sock = Socket()
        return try {
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { sock.close() }
        }
    }

    private suspend fun probeTlsHelloPeer(host: String, port: Int): Boolean {
        val crypto = tlsCryptoManager ?: return false
        val idProvider = localIdentityProvider ?: return false
        val identity = runCatching { idProvider() }.getOrNull() ?: return false
        if (identity.peerId == localPeerIdProvider() && host in ownLocalIps()) {
            // Normal case on local loopback/self; still proceed unless remote matches own peerId
        }

        var observedFp = ""
        val sslContext = crypto.createTlsContext(
            identity = identity,
            expectedPeerFingerprint = null,
            onPeerCertificateObserved = { _, fp -> observedFp = fp },
        )
        val socket = runCatching {
            (sslContext.socketFactory.createSocket() as SSLSocket).apply {
                connect(InetSocketAddress(host, port), 500)
                tcpNoDelay = true
                soTimeout = TLS_PROBE_TIMEOUT_MS
                startHandshake()
            }
        }.getOrNull() ?: return false

        return try {
            val input = DataInputStream(BufferedInputStream(socket.inputStream))
            val output = DataOutputStream(BufferedOutputStream(socket.outputStream))
            WireCodec.writeControl(
                output,
                ControlMessage.Hello(
                    peerId = identity.peerId,
                    deviceName = localDeviceNameProvider(),
                    platform = DevicePlatform.ANDROID_PHONE,
                    fingerprint = identity.fingerprint,
                    nonce = crypto.generateNonceBase64(),
                ),
            )
            val pkt = WireCodec.readPacket(input) as? WirePacket.Control ?: return false
            val hello = pkt.message as? ControlMessage.Hello ?: return false
            if (hello.peerId.isBlank() || hello.peerId == localPeerIdProvider()) return false
            upsertDiscoveredPeer(
                DiscoveredPeer(
                    peerId = hello.peerId,
                    deviceName = hello.deviceName.ifBlank { "WiFiLink Device" },
                    platform = hello.platform,
                    host = host,
                    port = port,
                    fingerprint = observedFp.ifBlank { hello.fingerprint },
                    lastSeenMs = System.currentTimeMillis(),
                ),
            )
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun probeHttpBootstrapPeer(host: String): Boolean {
        return runCatching {
            val conn = (URL("http://$host:$HOST_HTTP_PORT/api/bootstrap").openConnection() as HttpURLConnection).apply {
                connectTimeout = HTTP_BOOTSTRAP_TIMEOUT_MS
                readTimeout = HTTP_BOOTSTRAP_TIMEOUT_MS
                requestMethod = "GET"
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return false
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val root = WireCodec.json.parseToJsonElement(body).jsonObject
            val idObj = root["identity"]?.jsonObject ?: return false
            val peerId = idObj["peerId"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return false
            if (peerId == localPeerIdProvider()) return false
            val deviceName = idObj["deviceName"]?.jsonPrimitive?.content?.ifBlank { "WiFiLink PC" } ?: "WiFiLink PC"
            val fingerprint = idObj["fingerprint"]?.jsonPrimitive?.content.orEmpty()
            val hostState = root["hostState"]?.jsonObject
            val discoverable = hostState?.get("discoverable")?.jsonPrimitive?.booleanOrNull == true
            val tlsPort = hostState?.get("port")?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 }
            val resolvedPort = if (discoverable && tlsPort != null) tlsPort else HOST_HTTP_PORT
            upsertDiscoveredPeer(
                DiscoveredPeer(
                    peerId = peerId,
                    deviceName = deviceName,
                    platform = DevicePlatform.DESKTOP,
                    host = host,
                    port = resolvedPort,
                    fingerprint = fingerprint,
                    lastSeenMs = System.currentTimeMillis(),
                ),
            )
            true
        }.getOrDefault(false)
    }

    private fun stopUdpBeaconIfIdle() {
        if (_isAdvertising.value || _isDiscovering.value) return
        udpBeaconJob?.cancel()
        udpBeaconJob = null
        runCatching { udpBeaconSocket?.close() }
        udpBeaconSocket = null
    }

    private fun collectDiscoveryBroadcastTargets(includeGateways: Boolean): List<String> {
        val targets = linkedSetOf(MULTICAST_GROUP, "255.255.255.255")
        if (includeGateways) {
            targets.addAll(PRIORITY_GATEWAYS)
        }
        LanNetworkMonitor.findAllLanIpv4Interfaces().forEach { info ->
            info.broadcastIpv4?.let { targets += it }
            if (includeGateways) {
                val parts = info.ipv4.split('.')
                if (parts.size == 4) {
                    val gateway = "${parts[0]}.${parts[1]}.${parts[2]}.1"
                    if (gateway != info.ipv4) {
                        targets += gateway
                    }
                }
            }
        }
        return targets.toList()
    }

    private fun sendUdpProbeBurst(existingSocket: DatagramSocket? = udpProbeSocket) {
        val sock = existingSocket ?: return
        val probeBytes = PROBE_PAYLOAD.toByteArray(Charsets.UTF_8)
        collectDiscoveryBroadcastTargets(includeGateways = true).forEach { host ->
            runCatching {
                val addr = InetAddress.getByName(host)
                sock.send(DatagramPacket(probeBytes, probeBytes.size, addr, DISCOVERY_UDP_PORT))
            }
        }
    }

    private fun broadcastUdpBeacon(socket: DatagramSocket, beacon: UdpBeaconPayload) {
        collectDiscoveryBroadcastTargets(includeGateways = false).forEach { host ->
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

    private fun ownLocalIps(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - cachedOwnIpsAtMs < 5_000L && cachedOwnIps.isNotEmpty()) {
            return cachedOwnIps
        }
        val ips = LanNetworkMonitor.findAllLanIpv4Interfaces().mapTo(mutableSetOf()) { it.ipv4 }
        cachedOwnIps = ips
        cachedOwnIpsAtMs = now
        return ips
    }

    private fun handleUdpBeaconMessage(rawMessage: String, senderHost: String) {
        if (senderHost in ownLocalIps()) return
        val peer = parseBeaconMessage(rawMessage, senderHost, localPeerIdProvider()) ?: return
        upsertDiscoveredPeer(peer)
    }

    private fun pruneStalePeers() {
        val now = System.currentTimeMillis()
        val hasStale = _peers.value.any { peer ->
            val seen = peerLastSeenMs[peer.peerId] ?: peer.lastSeenMs
            (now - seen) > PEER_STALE_MS
        }
        if (!hasStale) return
        _peers.update { list ->
            list.filter { peer ->
                val seen = peerLastSeenMs[peer.peerId] ?: peer.lastSeenMs
                val keep = (now - seen) <= PEER_STALE_MS
                if (!keep) peerLastSeenMs.remove(peer.peerId)
                keep
            }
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
        peerLastSeenMs[discovered.peerId] = discovered.lastSeenMs
        _peers.update { existing ->
            val existingSame = existing.firstOrNull {
                it.peerId == discovered.peerId ||
                    (it.host == discovered.host && it.port == discovered.port) ||
                    (it.fingerprint.isNotBlank() && discovered.fingerprint.isNotBlank() &&
                        it.fingerprint.equals(discovered.fingerprint, ignoreCase = true))
            }
            val mergedName = if (discovered.deviceName.startsWith("WiFiLink-") &&
                existingSame != null &&
                !existingSame.deviceName.startsWith("WiFiLink-")
            ) {
                existingSame.deviceName
            } else {
                discovered.deviceName
            }
            val mergedPlatform = if (discovered.platform == DevicePlatform.ANDROID_PHONE &&
                existingSame?.platform == DevicePlatform.DESKTOP
            ) {
                DevicePlatform.DESKTOP
            } else {
                discovered.platform
            }
            val mergedFingerprint = discovered.fingerprint.ifBlank { existingSame?.fingerprint.orEmpty() }
            if (existingSame != null &&
                existingSame.peerId == discovered.peerId &&
                existingSame.deviceName == mergedName &&
                existingSame.platform == mergedPlatform &&
                existingSame.host == discovered.host &&
                existingSame.port == discovered.port &&
                existingSame.fingerprint == mergedFingerprint
            ) {
                return@update existing
            }
            val merged = discovered.copy(
                fingerprint = mergedFingerprint,
                platform = mergedPlatform,
                deviceName = mergedName,
            )
            val filtered = existing.filterNot {
                it.peerId == discovered.peerId ||
                    (it.host == discovered.host &&
                        (it.port == discovered.port || it.port == HOST_HTTP_PORT || discovered.port == HOST_HTTP_PORT)) ||
                    (it.fingerprint.isNotBlank() && discovered.fingerprint.isNotBlank() &&
                        it.fingerprint.equals(discovered.fingerprint, ignoreCase = true))
            }
            (filtered + merged).sortedBy { it.deviceName.lowercase() }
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
