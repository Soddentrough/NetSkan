package io.github.soddentrough.netskan.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import io.github.soddentrough.netskan.discovery.*
import io.github.soddentrough.netskan.model.*
import io.github.soddentrough.netskan.util.NetSkanLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.concurrent.ConcurrentHashMap

/**
 * Clean contract for all network observation & active/passive discovery operations,
 * enabling 100% deterministic JVM unit testing of [io.github.soddentrough.netskan.ScannerViewModel].
 */
interface ScannerBackend {
    fun observeNetworks(): Flow<List<NetworkInfo>>
    suspend fun queryCurrentNetworks(): List<NetworkInfo>
    fun acquireMulticastLock()
    fun releaseMulticastLock()
    fun scanSubnetFlow(
        networkInfo: NetworkInfo,
        scope: ScanScope,
        seedIps: List<String>,
        onProgress: (Float) -> Unit
    ): Flow<Host>
    fun discoverMdnsFlow(network: Network?): Flow<Host>
    fun discoverSsdpFlow(network: Network?): Flow<Host>
    suspend fun inspectPort(ip: String, port: Int, hostname: String?, network: Network?): ServiceHint?
    suspend fun measureLatency(ip: String, preferredPort: Int, network: Network?): Float?
    suspend fun sendWakeOnLan(mac: String, broadcastIp: String?, network: Network?): Boolean
}

class NetworkScannerRepository(private val context: Context) : ScannerBackend {

    private val appContext = context.applicationContext
    private val subnetScanner = SubnetScanner()
    private val nameResolver = NameResolutionEngine()
    private val mdnsEngine = MdnsDiscoveryEngine(appContext)
    private val ssdpEngine = SsdpDiscoveryEngine()
    private val serviceInspector = PortServiceInspector()
    private val wolManager = WakeOnLanManager()

    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null
    private val lockSync = Any()

    init {
        OuiDatabase.initialize(appContext)
    }

    override fun acquireMulticastLock() {
        synchronized(lockSync) {
            try {
                if (multicastLock == null) {
                    val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    multicastLock = wifiManager?.createMulticastLock("NetSkanMulticastLock")?.apply {
                        setReferenceCounted(true)
                    }
                }
                multicastLock?.acquire()
            } catch (e: Exception) {
                NetSkanLogger.w("Repository", "Failed to acquire MulticastLock", e)
            }
        }
    }

    override fun releaseMulticastLock() {
        synchronized(lockSync) {
            try {
                if (multicastLock?.isHeld == true) {
                    multicastLock?.release()
                }
            } catch (e: Exception) {
                NetSkanLogger.w("Repository", "Failed to release MulticastLock", e)
            }
        }
    }

    /**
     * Reactive network monitor replacing the legacy 260ms CountDownLatch poll.
     * Emits immediately with active network state and updates live on Wi-Fi/Ethernet/VPN transitions.
     */
    override fun observeNetworks(): Flow<List<NetworkInfo>> = callbackFlow {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val stateMap = ConcurrentHashMap<Network, NetworkCapabilities>()

        fun emitSnapshot() {
            // Always ensure activeNetwork is represented
            cm.activeNetwork?.let { active ->
                if (!stateMap.containsKey(active)) {
                    cm.getNetworkCapabilities(active)?.let { stateMap[active] = it }
                }
            }
            trySend(buildNetworkList(cm, stateMap))
        }

        val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onAvailable(network: Network) {
                cm.getNetworkCapabilities(network)?.let { stateMap.putIfAbsent(network, it) }
                emitSnapshot()
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                // Only onCapabilitiesChanged carries unredacted WifiInfo SSID via FLAG_INCLUDE_LOCATION_INFO
                stateMap[network] = networkCapabilities
                emitSnapshot()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                // Do NOT overwrite stateMap[network] with synchronous cm.getNetworkCapabilities(), which strips SSID!
                cm.getNetworkCapabilities(network)?.let { stateMap.putIfAbsent(network, it) }
                emitSnapshot()
            }

            override fun onLost(network: Network) {
                stateMap.remove(network)
                emitSnapshot()
            }
        }

        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
            .build()

        emitSnapshot()
        try {
            cm.registerNetworkCallback(request, callback)
        } catch (e: Exception) {
            NetSkanLogger.w("Repository", "registerNetworkCallback failed", e)
        }

        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun queryCurrentNetworks(): List<NetworkInfo> = withContext(Dispatchers.IO) {
        var fallback: List<NetworkInfo> = emptyList()
        val unredacted = withTimeoutOrNull(180L) {
            observeNetworks()
                .onEach { fallback = it }
                .firstOrNull { snapshot ->
                    snapshot.isNotEmpty() && snapshot.any { it.ssid != null || it.transport != TransportKind.WIFI }
                }
        }
        unredacted ?: fallback
    }

    private fun buildNetworkList(
        cm: ConnectivityManager,
        capabilitiesMap: Map<Network, NetworkCapabilities>
    ): List<NetworkInfo> {
        return capabilitiesMap.entries.mapNotNull { (network, capabilities) ->
            val linkProps = cm.getLinkProperties(network) ?: return@mapNotNull null
            val v4Link = linkProps.linkAddresses.firstOrNull {
                it.address is Inet4Address && !it.address.isLoopbackAddress
            } ?: return@mapNotNull null

            val inet4 = v4Link.address as Inet4Address
            val ipv4 = Ipv4Address.fromInet4(inet4)
            val prefixLength = v4Link.prefixLength
            val cidr = CidrCalculator.calculate(ipv4, prefixLength)

            val ipv6List = linkProps.linkAddresses
                .map { it.address }
                .filterIsInstance<Inet6Address>()
                .filter { !it.isLoopbackAddress }
                .mapNotNull { it.hostAddress?.substringBefore('%') }

            val gatewayIp = linkProps.routes
                .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }
                ?.gateway?.hostAddress

            val dnsServers = linkProps.dnsServers
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }

            val transport = when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> TransportKind.WIFI
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> TransportKind.ETHERNET
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> TransportKind.VPN
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> TransportKind.CELLULAR
                else -> TransportKind.OTHER
            }

            var rawSsid: String? = null
            if (transport == TransportKind.WIFI) {
                val wifiInfo = capabilities.transportInfo as? WifiInfo
                val candidate = wifiInfo?.ssid?.removeSurrounding("\"")?.trim()
                if (!candidate.isNullOrEmpty() && candidate != "<unknown ssid>") {
                    rawSsid = candidate
                }
            }

            val displayName = when (transport) {
                TransportKind.WIFI -> rawSsid ?: "Wi-Fi"
                TransportKind.ETHERNET -> "Ethernet"
                TransportKind.VPN -> "VPN (${linkProps.interfaceName ?: "tun"})"
                TransportKind.CELLULAR -> "Mobile Data"
                TransportKind.OTHER -> linkProps.interfaceName ?: "Network"
            }

            val sortPriority = when (transport) {
                TransportKind.ETHERNET -> 0
                TransportKind.WIFI -> 1
                TransportKind.VPN -> 2
                TransportKind.CELLULAR -> 3
                TransportKind.OTHER -> 4
            }

            sortPriority to NetworkInfo(
                displayName = displayName,
                ssid = rawSsid,
                localIp = ipv4.format(),
                ipv6Addresses = ipv6List,
                gatewayIp = gatewayIp,
                interfaceName = linkProps.interfaceName,
                prefixLength = cidr.prefixLength,
                networkAddress = cidr.networkAddress.format(),
                broadcastAddress = cidr.broadcastAddress.format(),
                startIp = cidr.firstUsable.format(),
                endIp = cidr.lastUsable.format(),
                usableHostCount = cidr.usableHostCount,
                dnsServers = dnsServers,
                transport = transport,
                network = network
            )
        }.sortedWith(compareBy({ it.first }, { it.second.interfaceName ?: "" }))
            .map { it.second }
            .distinctBy { "${it.interfaceName}:${it.localIp}" }
    }

    /**
     * Cold [Flow] streaming immediate liveness hits followed by asynchronous DNS PTR & NetBIOS enrichment.
     * Eliminates the legacy `_discoveredHost` SharedFlow subscription race condition.
     */
    override fun scanSubnetFlow(
        networkInfo: NetworkInfo,
        scope: ScanScope,
        seedIps: List<String>,
        onProgress: (Float) -> Unit
    ): Flow<Host> = channelFlow {
        coroutineScope {
            subnetScanner.sweepFlow(
                networkInfo = networkInfo,
                scope = scope,
                seedIps = seedIps,
                onProgress = onProgress
            ).collect { baseHost ->
                send(baseHost)

                // Asynchronous hostname + NetBIOS Unit-ID MAC enrichment without delaying sweep progress
                launch {
                    val enriched = nameResolver.enrichHostIdentity(
                        ip = baseHost.ip,
                        dnsServers = networkInfo.dnsServers,
                        network = networkInfo.network
                    )
                    if (enriched.hostname != null || enriched.mac != null) {
                        val mergedMac = baseHost.mac ?: enriched.mac
                        val vendor = baseHost.vendor ?: mergedMac?.let { OuiDatabase.resolve(it).displayLabel }
                        val services = if (enriched.workgroup != null) {
                            listOf("NetBIOS Workgroup: ${enriched.workgroup}")
                        } else {
                            emptyList()
                        }
                        send(
                            baseHost.copy(
                                hostname = enriched.hostname,
                                hostnameSource = enriched.source,
                                mac = mergedMac,
                                vendor = vendor,
                                services = services
                            )
                        )
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun discoverMdnsFlow(network: Network?): Flow<Host> = mdnsEngine.discover(network)

    override fun discoverSsdpFlow(network: Network?): Flow<Host> = ssdpEngine.discover(network)

    override suspend fun inspectPort(
        ip: String,
        port: Int,
        hostname: String?,
        network: Network?
    ): ServiceHint? = serviceInspector.getServiceHint(ip, port, hostname, network)

    override suspend fun measureLatency(
        ip: String,
        preferredPort: Int,
        network: Network?
    ): Float? = subnetScanner.measureHostLatency(ip, preferredPort = preferredPort, network = network)

    override suspend fun sendWakeOnLan(
        mac: String,
        broadcastIp: String?,
        network: Network?
    ): Boolean = wolManager.sendWakeOnLan(mac, broadcastIp, network)
}
