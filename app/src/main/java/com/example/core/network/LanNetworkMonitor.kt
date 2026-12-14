package com.example.core.network

import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.core.model.DevicePlatform
import com.example.core.model.NetworkDiagnosticsInfo
import com.example.core.model.NetworkReadiness
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

class LanNetworkMonitor(private val context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _readiness = MutableStateFlow(NetworkReadiness())
    val readiness: StateFlow<NetworkReadiness> = _readiness.asStateFlow()

    private val _diagnostics = MutableStateFlow(NetworkDiagnosticsInfo())
    val diagnostics: StateFlow<NetworkDiagnosticsInfo> = _diagnostics.asStateFlow()

    private val monitorScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )
    private var debounceRefreshJob: kotlinx.coroutines.Job? = null
    private var lanRegistered = false
    private var defaultRegistered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = scheduleDebouncedRefresh()
        override fun onLost(network: Network) = scheduleDebouncedRefresh()
        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) = scheduleDebouncedRefresh(delayMs = 250L)
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
            scheduleDebouncedRefresh()
    }

    private val defaultCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = scheduleDebouncedRefresh()
        override fun onLost(network: Network) = scheduleDebouncedRefresh()
        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) = scheduleDebouncedRefresh(delayMs = 250L)
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
            scheduleDebouncedRefresh()
    }

    fun start() {
        if (!lanRegistered) {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build()
            runCatching {
                connectivityManager.registerNetworkCallback(request, callback)
                lanRegistered = true
            }
        }
        if (!defaultRegistered) {
            runCatching {
                connectivityManager.registerDefaultNetworkCallback(defaultCallback)
                defaultRegistered = true
            }
        }
        scheduleDebouncedRefresh(delayMs = 0L)
    }

    fun stop() {
        debounceRefreshJob?.cancel()
        debounceRefreshJob = null
        if (lanRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
            lanRegistered = false
        }
        if (defaultRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(defaultCallback) }
            defaultRegistered = false
        }
    }

    private fun scheduleDebouncedRefresh(delayMs: Long = 100L) {
        debounceRefreshJob?.cancel()
        debounceRefreshJob = monitorScope.launch {
            if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
            refreshNow()
        }
    }

    fun refresh() {
        scheduleDebouncedRefresh(delayMs = 0L)
    }

    private fun refreshNow() {
        val activeNetwork = connectivityManager.activeNetwork
        val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val linkProps = activeNetwork?.let { connectivityManager.getLinkProperties(it) }
        val lanInterfaces = findAllLanIpv4Interfaces()
        val isDex = isSamsungDexMode(context.resources.configuration)

        val nextReadiness = computeCurrentReadiness(caps, lanInterfaces, isDex)
        val nextDiagnostics = computeDiagnostics(caps, linkProps, lanInterfaces, isDex)
        if (_readiness.value != nextReadiness) {
            _readiness.value = nextReadiness
        }
        if (_diagnostics.value != nextDiagnostics) {
            _diagnostics.value = nextDiagnostics
        }
    }

    fun detectLocalPlatform(configuration: Configuration = context.resources.configuration): DevicePlatform {
        if (isSamsungDexMode(configuration)) return DevicePlatform.ANDROID_DEX
        val screenLayout = configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK
        return if (screenLayout >= Configuration.SCREENLAYOUT_SIZE_LARGE) {
            DevicePlatform.ANDROID_TABLET
        } else {
            DevicePlatform.ANDROID_PHONE
        }
    }

    private fun computeCurrentReadiness(
        caps: NetworkCapabilities?,
        lanInterfaces: List<LanInterfaceInfo>,
        isDex: Boolean,
    ): NetworkReadiness {
        val isLanTransport = caps != null && (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            )
        val preferred = lanInterfaces.firstOrNull { it.isHotspotOrAp }
            ?: lanInterfaces.firstOrNull { it.name.startsWith("wlan") || it.name.startsWith("eth") }
            ?: lanInterfaces.firstOrNull()
        val ip = preferred?.ipv4
        val label = when {
            preferred?.isHotspotOrAp == true -> "Hotspot LAN (${preferred.ipv4})"
            isLanTransport && ip != null -> if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) "Ethernet LAN ($ip)" else "Wi-Fi LAN ($ip)"
            ip != null -> "Local LAN ($ip)"
            else -> "No Wi-Fi / Hotspot LAN"
        }
        return NetworkReadiness(
            isWifiOrLanConnected = isLanTransport || lanInterfaces.isNotEmpty() || ip != null,
            localIpAddress = ip,
            networkLabel = label,
            isDexMode = isDex,
        )
    }

    private fun computeDiagnostics(
        caps: NetworkCapabilities?,
        linkProps: LinkProperties?,
        lanInterfaces: List<LanInterfaceInfo>,
        isDex: Boolean,
    ): NetworkDiagnosticsInfo {
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val isMetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false

        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val hotspotInterface = lanInterfaces.firstOrNull { it.isHotspotOrAp }
        val preferredLanIp = lanInterfaces.firstOrNull { it.name.startsWith("wlan") || it.name.startsWith("eth") }?.ipv4
            ?: lanInterfaces.firstOrNull()?.ipv4

        val transportLabel = when {
            hotspotInterface != null && isCellular -> "Hotspot + Cellular"
            hotspotInterface != null -> "Wi-Fi Hotspot"
            caps == null -> "Offline"
            isWifi && isVpn -> "Wi-Fi + VPN"
            isEthernet -> "Ethernet"
            isWifi -> "Wi-Fi"
            isCellular && isVpn -> "Cellular + VPN"
            isCellular -> "Cellular"
            isVpn -> "VPN"
            else -> "Connected"
        }

        val linkIp = linkProps?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
        val ip = hotspotInterface?.ipv4 ?: linkIp ?: preferredLanIp
        val dnsList = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()

        val downKbps = caps?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }
        val upKbps = caps?.linkUpstreamBandwidthKbps?.takeIf { it > 0 }

        return NetworkDiagnosticsInfo(
            isInternetAvailable = hasInternet,
            isValidatedInternet = isValidated,
            isWifiOrLanConnected = isWifi || isEthernet || hotspotInterface != null || ip != null,
            transportLabel = transportLabel,
            localIpv4 = ip,
            interfaceName = hotspotInterface?.name ?: linkProps?.interfaceName,
            dnsServers = dnsList,
            linkDownstreamKbps = downKbps,
            linkUpstreamKbps = upKbps,
            isMetered = isMetered,
            isDexMode = isDex,
        )
    }

    private fun isSamsungDexMode(configuration: Configuration): Boolean {
        return runCatching {
            val enabledField = Configuration::class.java.getField("SEM_DESKTOP_MODE_ENABLED")
            val modeField = Configuration::class.java.getField("semDesktopModeEnabled")
            modeField.getInt(configuration) == enabledField.getInt(null)
        }.getOrDefault(false)
    }

    data class LanInterfaceInfo(
        val name: String,
        val ipv4: String,
        val broadcastIpv4: String?,
        val prefixLength: Short,
        val isHotspotOrAp: Boolean,
    )

    companion object {
        private fun isHotspotInterfaceName(name: String): Boolean {
            val n = name.lowercase()
            return n.startsWith("ap") ||
                n.startsWith("swlan") ||
                n.startsWith("softap") ||
                n == "wlan1" ||
                n.startsWith("rndis")
        }

        fun findAllLanIpv4Interfaces(): List<LanInterfaceInfo> {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
                val results = mutableListOf<LanInterfaceInfo>()
                for (iface in interfaces.toList()) {
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    val n = iface.name.lowercase()
                    if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("tun") || n.startsWith("dummy")) {
                        continue
                    }
                    for (ifaceAddr in iface.interfaceAddresses) {
                        val addr = ifaceAddr.address as? Inet4Address ?: continue
                        if (addr.isLoopbackAddress) continue
                        val host = addr.hostAddress ?: continue
                        results += LanInterfaceInfo(
                            name = iface.name,
                            ipv4 = host,
                            broadcastIpv4 = (ifaceAddr.broadcast as? Inet4Address)?.hostAddress,
                            prefixLength = ifaceAddr.networkPrefixLength,
                            isHotspotOrAp = isHotspotInterfaceName(iface.name),
                        )
                    }
                }
                results
            }.getOrDefault(emptyList())
        }

        fun findLocalIpv4Address(): String? {
            val all = findAllLanIpv4Interfaces()
            all.firstOrNull { it.isHotspotOrAp }?.ipv4?.let { return it }
            all.firstOrNull { it.name.startsWith("wlan") || it.name.startsWith("eth") }?.ipv4?.let { return it }
            all.firstOrNull()?.ipv4?.let { return it }

            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                for (iface in interfaces.toList()) {
                    if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                    for (addr in iface.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { return it }
                        }
                    }
                }
                null
            }.getOrNull()
        }
    }
}
