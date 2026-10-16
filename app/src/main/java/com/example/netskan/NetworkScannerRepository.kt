package com.example.netskan

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import com.example.netskan.discovery.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class NetworkInfo(
    val ssid: String?,
    val subnet: String?,
    val localIp: String?,
    val gatewayIp: String? = null,
    val interfaceName: String? = null,
    val prefixLength: Int = 24,
    val networkAddress: String? = null,
    val broadcastAddress: String? = null,
    val startIp: String? = null,
    val endIp: String? = null,
    val hostCount: Int = 254,
    val network: Network? = null
) {
    val cidrDisplay: String
        get() = "${networkAddress ?: "${subnet ?: "0.0.0"}.0"}/$prefixLength"
}

data class NetBiosInfo(
    val hostname: String?,
    val mac: String?
)

object NetworkUtils {
    fun calculateNetworkAddress(ip: Inet4Address, prefixLength: Int): String {
        val ipInt = ipv4ToInt(ip)
        val mask = prefixMask(prefixLength)
        return intToIpv4(ipInt and mask)
    }

    fun calculateBroadcastAddress(ip: Inet4Address, prefixLength: Int): String {
        val ipInt = ipv4ToInt(ip)
        val mask = prefixMask(prefixLength)
        return intToIpv4((ipInt and mask) or mask.inv())
    }

    private fun prefixMask(prefixLength: Int): Int =
        if (prefixLength <= 0) 0 else if (prefixLength >= 32) -1 else (-1 shl (32 - prefixLength))

    fun calculateSubnetRange(ip: Inet4Address, prefixLength: Int, maxHosts: Int = 512): List<String> {
        val ipInt = ipv4ToInt(ip)
        val mask = prefixMask(prefixLength)
        val networkInt = ipInt and mask
        val broadcastInt = networkInt or mask.inv()

        val startIpInt = networkInt + 1
        val endIpInt = broadcastInt - 1

        if ((startIpInt.toLong() and 0xFFFFFFFFL) > (endIpInt.toLong() and 0xFFFFFFFFL)) return emptyList()

        val count = (endIpInt.toLong() and 0xFFFFFFFFL) - (startIpInt.toLong() and 0xFFFFFFFFL) + 1
        val totalHosts = count.coerceAtMost(maxHosts.toLong()).toInt()
        val hosts = ArrayList<String>(totalHosts)
        for (i in 0 until totalHosts) {
            hosts.add(intToIpv4(startIpInt + i))
        }
        return hosts
    }

    fun ipv4ToInt(inet4Address: Inet4Address): Int {
        val bytes = inet4Address.address
        return ((bytes[0].toInt() and 0xFF) shl 24) or
               ((bytes[1].toInt() and 0xFF) shl 16) or
               ((bytes[2].toInt() and 0xFF) shl 8) or
               (bytes[3].toInt() and 0xFF)
    }

    fun ipv4ToInt(ipString: String): Int {
        val parts = ipString.split(".")
        if (parts.size != 4) return 0
        return ((parts[0].toIntOrNull() ?: 0) shl 24) or
               ((parts[1].toIntOrNull() ?: 0) shl 16) or
               ((parts[2].toIntOrNull() ?: 0) shl 8) or
               (parts[3].toIntOrNull() ?: 0)
    }

    fun intToIpv4(ipInt: Int): String {
        return "${(ipInt ushr 24) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 8) and 0xFF}.${ipInt and 0xFF}"
    }

    fun parseMacBytes(mac: String): ByteArray? {
        val clean = mac.replace(":", "").replace("-", "").trim()
        if (clean.length != 12) return null
        val bytes = ByteArray(6)
        return try {
            for (i in 0 until 6) {
                bytes[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            bytes
        } catch (_: Exception) {
            null
        }
    }

    fun formatMacBytes(bytes: ByteArray, offset: Int = 0): String? {
        if (bytes.size < offset + 6) return null
        val allZero = (0 until 6).all { bytes[offset + it] == 0.toByte() }
        val allFf = (0 until 6).all { bytes[offset + it] == 0xFF.toByte() }
        if (allZero || allFf) return null
        return (0 until 6).joinToString(":") {
            "%02X".format(bytes[offset + it].toInt() and 0xFF)
        }
    }

    /**
     * Extracts hardware MAC address from an IPv6 SLAAC EUI-64 address (where bytes 11..12 are FF:FE).
     */
    fun extractMacFromIpv6Eui64(inet6: Inet6Address): String? {
        val addr = inet6.address
        if (addr.size != 16) return null
        if ((addr[11].toInt() and 0xFF) == 0xFF && (addr[12].toInt() and 0xFF) == 0xFE) {
            val macBytes = byteArrayOf(
                (addr[8].toInt() xor 0x02).toByte(),
                addr[9],
                addr[10],
                addr[13],
                addr[14],
                addr[15]
            )
            return formatMacBytes(macBytes)
        }
        return null
    }

    fun parseNetBiosResponse(buffer: ByteArray, length: Int): NetBiosInfo? {
        if (length <= 57) return null
        val numberOfNames = buffer[56].toInt() and 0xFF
        if (numberOfNames <= 0) return null

        val hostname = String(buffer, 57, 15.coerceAtMost(length - 57)).trim().takeIf { it.isNotEmpty() }
        // In RFC 1002 NBSTAT response, each name entry is 18 bytes, immediately followed by the 6-byte Unit ID (MAC address)
        val unitIdOffset = 57 + (numberOfNames * 18)
        val mac = if (length >= unitIdOffset + 6) {
            formatMacBytes(buffer, unitIdOffset)
        } else null

        return if (hostname != null || mac != null) NetBiosInfo(hostname, mac) else null
    }

    fun parseDnsResponse(data: ByteArray, length: Int): String? {
        try {
            fun decodeName(data: ByteArray, startPos: Int): Pair<String, Int> {
                val sb = StringBuilder()
                var p = startPos
                var jumped = false
                var jumpPos = -1
                var safety = 0
                while (safety++ < 50 && p < length) {
                    val len = data[p].toInt() and 0xFF
                    if (len == 0) {
                        if (!jumped) p++
                        break
                    }
                    if ((len and 0xC0) == 0xC0) {
                        if (p + 1 >= length) break
                        val offset = ((len and 0x3F) shl 8) or (data[p + 1].toInt() and 0xFF)
                        if (!jumped) {
                            jumpPos = p + 2
                            jumped = true
                        }
                        p = offset
                    } else {
                        if (p + 1 + len > length) break
                        if (sb.isNotEmpty()) sb.append(".")
                        sb.append(String(data, p + 1, len))
                        p += len + 1
                    }
                }
                return Pair(sb.toString(), if (jumped) jumpPos else p)
            }

            var pos = 12
            if (pos >= length) return null
            val qName = decodeName(data, pos)
            pos = qName.second + 4

            if (pos + 10 <= length) {
                val aName = decodeName(data, pos)
                pos = aName.second
                if (pos + 10 <= length) {
                    val type = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                    if (type == 12) {
                        pos += 10
                        return decodeName(data, pos).first
                            .removeSuffix(".in-addr.arpa").removeSuffix(".local").removeSuffix(".")
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }
}

class NetworkScannerRepository(private val context: Context) {

    private val subnetScanner = SubnetScanner()
    private val mdnsEngine = MdnsDiscoveryEngine(context)
    private val ssdpEngine = SsdpDiscoveryEngine()
    private val serviceInspector = PortServiceInspector()
    private val wolManager = WakeOnLanManager()

    @Volatile
    private var multicastLock: WifiManager.MulticastLock? = null
    private val lockSync = Any()

    fun acquireMulticastLock() {
        synchronized(lockSync) {
            try {
                if (multicastLock == null) {
                    val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    multicastLock = wifiManager?.createMulticastLock("NetSkanMulticastLock")?.apply {
                        setReferenceCounted(true)
                    }
                }
                multicastLock?.acquire()
            } catch (_: Exception) {}
        }
    }

    fun releaseMulticastLock() {
        synchronized(lockSync) {
            try {
                if (multicastLock?.isHeld == true) {
                    multicastLock?.release()
                }
            } catch (_: Exception) {}
        }
    }

    suspend fun getNetworkInfo(): NetworkInfo = withContext(Dispatchers.IO) {
        val networks = getAvailableNetworks()
        networks.firstOrNull() ?: NetworkInfo(null, null, null)
    }

    /**
     * Discovers all active networks on API 35+ without any deprecated ConnectivityManager or WifiManager calls.
     * Uses NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) to retrieve Wi-Fi SSID when location permission is granted.
     */
    suspend fun getAvailableNetworks(): List<NetworkInfo> = withContext(Dispatchers.IO) {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val discoveredNetworks = ConcurrentHashMap<Network, NetworkCapabilities>()
        val latch = CountDownLatch(1)

        val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                discoveredNetworks[network] = networkCapabilities
                latch.countDown()
            }
        }

        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
            .build()

        try {
            connectivityManager.registerNetworkCallback(request, callback)
            // Wait briefly for initial capabilities callbacks of active interfaces
            latch.await(200, TimeUnit.MILLISECONDS)
            delay(60)
        } catch (_: Exception) {
        } finally {
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (_: Exception) {}
        }

        // Ensure activeNetwork is always included even if callback didn't fire
        connectivityManager.activeNetwork?.let { active ->
            if (!discoveredNetworks.containsKey(active)) {
                connectivityManager.getNetworkCapabilities(active)?.let { caps ->
                    discoveredNetworks[active] = caps
                }
            }
        }

        discoveredNetworks.entries.mapNotNull { (network, capabilities) ->
            val linkProperties = connectivityManager.getLinkProperties(network) ?: return@mapNotNull null

            val linkAddress = linkProperties.linkAddresses.asSequence()
                .filter { it.address is Inet4Address && !it.address.isLoopbackAddress }
                .firstOrNull() ?: return@mapNotNull null

            val ipv4Address = linkAddress.address as Inet4Address
            val prefixLength = linkAddress.prefixLength
            val ip = ipv4Address.hostAddress
            val subnet = ip?.substringBeforeLast(".")
            val interfaceName = linkProperties.interfaceName

            val gatewayIp = linkProperties.routes.asSequence()
                .filter { it.isDefaultRoute && it.gateway is Inet4Address }
                .map { it.gateway?.hostAddress }
                .firstOrNull()

            val isWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val isEthernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

            var ssid: String? = null
            if (isWifi) {
                val wifiInfo = capabilities.transportInfo as? WifiInfo
                if (wifiInfo != null && wifiInfo.ssid != "<unknown ssid>" && wifiInfo.ssid.isNotEmpty()) {
                    ssid = wifiInfo.ssid.removeSurrounding("\"")
                } else {
                    ssid = "Wi-Fi"
                }
            } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                ssid = "Mobile Data"
            } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                ssid = "VPN"
            } else if (isEthernet) {
                ssid = "Ethernet"
            }

            val networkAddr = NetworkUtils.calculateNetworkAddress(ipv4Address, prefixLength)
            val broadcastAddr = NetworkUtils.calculateBroadcastAddress(ipv4Address, prefixLength)
            val targetRange = NetworkUtils.calculateSubnetRange(ipv4Address, prefixLength)
            val startIp = targetRange.firstOrNull()
            val endIp = targetRange.lastOrNull()
            val hostCount = targetRange.size

            val priority = when {
                isWifi || isEthernet -> 0
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> 1
                else -> 2
            }

            Triple(
                NetworkInfo(
                    ssid = ssid ?: interfaceName ?: "Unknown",
                    subnet = subnet,
                    localIp = ip,
                    gatewayIp = gatewayIp,
                    interfaceName = interfaceName,
                    prefixLength = prefixLength,
                    networkAddress = networkAddr,
                    broadcastAddress = broadcastAddr,
                    startIp = startIp,
                    endIp = endIp,
                    hostCount = hostCount,
                    network = network
                ),
                priority,
                interfaceName ?: ""
            )
        }.sortedWith(compareBy({ it.second }, { it.third }))
         .map { it.first }
         .distinctBy { it.localIp }
    }

    private val _discoveredHost = MutableSharedFlow<Host>(extraBufferCapacity = 256)
    val discoveredHost: Flow<Host> = _discoveredHost

    suspend fun scanSubnet(networkInfo: NetworkInfo, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        coroutineScope {
            subnetScanner.sweep(
                networkInfo = networkInfo,
                onHostDiscovered = { host ->
                    val initialCategory = host.determineCategory(isGateway = host.ip == networkInfo.gatewayIp)
                    // Emit host immediately so UI updates without waiting for DNS/NetBIOS timeouts
                    _discoveredHost.emit(host.copy(deviceCategory = initialCategory))

                    // Enrich with NetBIOS (hostname + MAC trailer) and Reverse DNS asynchronously
                    launch {
                        val netBiosInfo = discoverNetBIOS(host.ip, networkInfo.network)
                        val dnsName = netBiosInfo?.hostname ?: resolveDnsHostName(host.ip, networkInfo.network)
                        val resolvedMac = host.mac ?: netBiosInfo?.mac
                        val resolvedVendor = host.vendor ?: resolvedMac?.let { OuiDatabase.lookupVendor(it) }

                        if (dnsName != null || resolvedMac != null) {
                            val enriched = host.copy(
                                hostname = if (dnsName == host.ip) null else dnsName,
                                mac = resolvedMac,
                                vendor = resolvedVendor
                            )
                            _discoveredHost.emit(
                                enriched.copy(
                                    deviceCategory = enriched.determineCategory(isGateway = enriched.ip == networkInfo.gatewayIp)
                                )
                            )
                        }
                    }
                },
                onProgress = onProgress
            )
        }
    }

    suspend fun isPortOpen(ip: String, port: Int, timeout: Int, network: Network? = null): Boolean =
        subnetScanner.isPortOpen(ip, port, timeout, network)

    suspend fun scanCommonPorts(ip: String, network: Network? = null): List<Int> =
        subnetScanner.scanCommonPorts(ip, network = network)

    suspend fun getServiceHint(ip: String, port: Int, network: Network? = null): ServiceHint? =
        serviceInspector.getServiceHint(ip, port, network)

    fun getSslCertificateInfo(ip: String, port: Int, timeoutMs: Int = 1200, network: Network? = null): Pair<String?, String?>? =
        serviceInspector.getSslCertificateInfo(ip, port, timeoutMs, network)

    suspend fun measureLatency(ip: String, port: Int = 80, timeoutMs: Int = 1000, network: Network? = null): Long? = withContext(Dispatchers.IO) {
        val portsToTry = listOf(port, 80, 443, 22, 53, 445, 8080).distinct()
        for (p in portsToTry) {
            val start = System.currentTimeMillis()
            try {
                val socket = network?.socketFactory?.createSocket() ?: Socket()
                socket.use { it.connect(InetSocketAddress(ip, p), timeoutMs) }
                return@withContext System.currentTimeMillis() - start
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConnectException) {
                // Connection refused also measures round-trip TCP SYN -> RST latency!
                val msg = e.message ?: ""
                if (msg.contains("refused", ignoreCase = true) || msg.contains("ECONNREFUSED", ignoreCase = true)) {
                    return@withContext System.currentTimeMillis() - start
                }
            } catch (_: Exception) {}
        }
        null
    }

    suspend fun sendWakeOnLan(mac: String, broadcastIp: String? = null, network: Network? = null): Boolean =
        wolManager.sendWakeOnLan(mac, broadcastIp, network)

    suspend fun resolveHostName(ip: String, network: Network? = null): String? = withContext(Dispatchers.IO) {
        val netBios = discoverNetBIOS(ip, network)?.hostname
        if (netBios != null) return@withContext netBios
        resolveDnsHostName(ip, network)
    }

    private suspend fun resolveDnsHostName(ip: String, network: Network? = null): String? = withContext(Dispatchers.IO) {
        val dnsServers = getDnsServers(network)
        coroutineScope {
            val jobs = mutableListOf<Deferred<String?>>()
            dnsServers.forEach { server -> jobs.add(async { queryReverseDNS(ip, server, 53, network) }) }
            jobs.add(async { queryReverseDNS(ip, "224.0.0.251", 5353, network) })
            jobs.add(async { queryReverseDNS(ip, "224.0.0.252", 5355, network) })

            jobs.awaitAll().firstOrNull { it != null }
        }
    }

    private fun getDnsServers(network: Network? = null): List<String> {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val targetNetwork = network ?: connectivityManager.activeNetwork ?: return emptyList()
        val linkProperties = connectivityManager.getLinkProperties(targetNetwork) ?: return emptyList()
        return linkProperties.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
    }

    suspend fun queryReverseDNS(
        ip: String,
        dnsServer: String,
        port: Int,
        network: Network? = null
    ): String? = withContext(Dispatchers.IO) {
        val ipParts = ip.split(".")
        if (ipParts.size != 4) return@withContext null
        val reverseIp = "${ipParts[3]}.${ipParts[2]}.${ipParts[1]}.${ipParts[0]}.in-addr.arpa"

        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeShort((Math.random() * 65535).toInt())
        dos.writeShort(if (port == 5353) 0x0000 else 0x0100)
        dos.writeShort(1); dos.writeShort(0); dos.writeShort(0); dos.writeShort(0)
        reverseIp.split(".").forEach {
            dos.writeByte(it.length)
            dos.write(it.toByteArray())
        }
        dos.writeByte(0); dos.writeShort(12); dos.writeShort(1)

        try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = 700
                val data = bos.toByteArray()
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(dnsServer), port))

                val response = ByteArray(1024)
                val packet = DatagramPacket(response, response.size)
                socket.receive(packet)

                NetworkUtils.parseDnsResponse(response, packet.length)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { null }
    }

    suspend fun discoverNetBIOS(ip: String, network: Network? = null): NetBiosInfo? = withContext(Dispatchers.IO) {
        val query = byteArrayOf(
            0x80.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x01.toByte(),
            0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x20.toByte(), 0x43.toByte(), 0x4b.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x00.toByte(), 0x00.toByte(), 0x21.toByte(), 0x00.toByte(), 0x01.toByte()
        )

        try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = 300
                socket.send(DatagramPacket(query, query.size, InetAddress.getByName(ip), 137))
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                NetworkUtils.parseNetBiosResponse(buffer, packet.length)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { null }
    }

    fun discoverMDNS(network: Network? = null): Flow<Host> = mdnsEngine.discover(network)

    fun discoverSSDP(network: Network? = null): Flow<Host> = ssdpEngine.discover(network)
}
