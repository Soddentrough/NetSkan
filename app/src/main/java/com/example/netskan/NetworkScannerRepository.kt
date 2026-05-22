package com.example.netskan

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import java.net.*

import android.net.wifi.WifiManager

class NetworkInfo(
    val ssid: String?,
    val subnet: String?,
    val localIp: String?
)

class NetworkScannerRepository(private val context: Context) {

    suspend fun getNetworkInfo(): NetworkInfo = withContext(Dispatchers.IO) {
        val localIp = getLocalIp()
        val subnet = localIp?.substringBeforeLast(".")
        
        var ssid: String? = null
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val connectionInfo = wifiManager.connectionInfo
        if (connectionInfo.ssid != "<unknown ssid>") {
            ssid = connectionInfo.ssid.removeSurrounding("\"")
        }
        
        NetworkInfo(ssid, subnet, localIp)
    }

    private val _discoveredHost = MutableSharedFlow<Host>(extraBufferCapacity = 100)
    val discoveredHost: Flow<Host> = _discoveredHost

    suspend fun getLocalIp(): String? = withContext(Dispatchers.IO) {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return@withContext null
        val linkProperties = connectivityManager.getLinkProperties(activeNetwork) ?: return@withContext null
        
        linkProperties.linkAddresses.asSequence()
            .map { it.address }
            .filter { (it is Inet4Address) && !it.isLoopbackAddress }
            .map { it.hostAddress }
            .firstOrNull()
    }

    suspend fun scanSubnet(subnet: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val completedCount = java.util.concurrent.atomic.AtomicInteger(0)
        (1..254).map { i ->
            launch {
                val testIp = "$subnet.$i"
                try {
                    val address = InetAddress.getByName(testIp)
                    // Try ICMP first, then fall back to common TCP ports if ICMP fails
                    val reachable = address.isReachable(500) || isPortOpen(testIp, 80, 100) || isPortOpen(testIp, 443, 100)
                    
                    if (reachable) {
                        val openPorts = scanCommonPorts(testIp)
                        val mac = getMacFromArp(testIp)
                        val vendor = mac?.let { OuiDatabase.lookupVendor(it) }
                        val ttl = getTtl(testIp)
                        val ttlOs = guessOsFromTtl(ttl)
                        
                        val dnsName = resolveHostName(testIp)
                        
                        val host = Host(
                            ip = testIp,
                            hostname = dnsName,
                            mac = mac,
                            vendor = vendor,
                            os = ttlOs,
                            isReachable = true,
                            openPorts = openPorts,
                        )
                        _discoveredHost.emit(host)
                    }
                } catch (_: Exception) {
                } finally {
                    val current = completedCount.incrementAndGet()
                    onProgress(current.toFloat() / 254f)
                }
            }
        }.joinAll()
    }

    private suspend fun isPortOpen(ip: String, port: Int, timeout: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(ip, port), timeout) }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun scanCommonPorts(ip: String): List<Int> = withContext(Dispatchers.IO) {
        val ports = listOf(21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 3306, 3389, 5900, 8080)
        ports.filter { isPortOpen(ip, it, 150) }
    }

    suspend fun getServiceHint(ip: String, port: Int): ServiceHint? = withContext(Dispatchers.IO) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 800)
                val reader = socket.getInputStream().bufferedReader()
                when (port) {
                    21 -> {
                        val banner = reader.readLine()
                        val version = Regex("(?i)ftp.*? (\\d+\\.\\d+\\.[\\w.-]+)").find(banner ?: "")?.groupValues?.get(1)
                        ServiceHint(banner?.trim() ?: "FTP Server", version)
                    }
                    22 -> {
                        val banner = reader.readLine()
                        val version = Regex("(?i)ssh-[\\d.]+-([\\w.-]+)").find(banner ?: "")?.groupValues?.get(1)
                        var os: String? = null
                        if (banner?.contains("Fedora", ignoreCase = true) == true) os = "Fedora"
                        else if (banner?.contains("Ubuntu", ignoreCase = true) == true) os = "Ubuntu"
                        else if (banner?.contains("Debian", ignoreCase = true) == true) os = "Debian"
                        else if (banner?.contains("Windows", ignoreCase = true) == true) os = "Windows"
                        ServiceHint(banner?.trim() ?: "SSH Server", version, os)
                    }
                    80, 8080 -> {
                        socket.getOutputStream().write("GET / HTTP/1.0\r\n\r\n".toByteArray())
                        val response = try { reader.readText() } catch (_: Exception) { "" }
                        val title = Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(response)
                        val server = Regex("(?i)Server: (.*?)\r\n").find(response)
                        val serverStr = server?.groupValues?.get(1)
                        val version = Regex("(\\d+\\.\\d+\\.[\\w.-]+)").find(serverStr ?: "")?.groupValues?.get(1)
                        var os: String? = null
                        if (serverStr?.contains("Win32", ignoreCase = true) == true || serverStr?.contains("Win64", ignoreCase = true) == true) os = "Windows"
                        
                        val banner = listOfNotNull(title?.groupValues?.get(1)?.trim(), serverStr?.trim()).joinToString(" | ").ifEmpty { "Web Server" }
                        ServiceHint(banner, version, os)
                    }
                    443 -> ServiceHint("Secure Web Server")
                    445 -> ServiceHint("Samba/SMB Share", osHint = "Windows/Linux")
                    3389 -> ServiceHint("Windows Remote Desktop", osHint = "Windows")
                    else -> ServiceHint("Port Open")
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun resolveHostName(ip: String): String? = withContext(Dispatchers.IO) {
        val netBios = discoverNetBIOS(ip)
        if (netBios != null) return@withContext netBios
        
        val dnsServers = getDnsServers()
        val jobs = mutableListOf<Deferred<String?>>()
        dnsServers.forEach { server -> jobs.add(async { queryReverseDNS(ip, server, 53) }) }
        jobs.add(async { queryReverseDNS(ip, "224.0.0.251", 5353) }) // mDNS
        jobs.add(async { queryReverseDNS(ip, "224.0.0.252", 5355) }) // LLMNR
        
        jobs.awaitAll().firstOrNull { it != null }
    }

    private fun getDnsServers(): List<String> {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = connectivityManager.activeNetwork ?: return emptyList()
        val linkProperties = connectivityManager.getLinkProperties(activeNetwork) ?: return emptyList()
        return linkProperties.dnsServers.mapNotNull { it.hostAddress }
    }

    private suspend fun queryReverseDNS(ip: String, dnsServer: String, port: Int): String? = withContext(Dispatchers.IO) {
        val ipParts = ip.split(".")
        if (ipParts.size != 4) return@withContext null
        val reverseIp = "${ipParts[3]}.${ipParts[2]}.${ipParts[1]}.${ipParts[0]}.in-addr.arpa"
        
        val bos = java.io.ByteArrayOutputStream()
        val dos = java.io.DataOutputStream(bos)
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
                socket.soTimeout = 800
                val data = bos.toByteArray()
                socket.send(DatagramPacket(data, data.size, InetAddress.getByName(dnsServer), port))
                
                val response = ByteArray(1024)
                val packet = DatagramPacket(response, response.size)
                socket.receive(packet)
                
                parseDnsResponse(response, packet.length)
            }
        } catch (_: Exception) { null }
    }

    private fun parseDnsResponse(data: ByteArray, length: Int): String? {
        try {
            fun decodeName(data: ByteArray, startPos: Int): Pair<String, Int> {
                val sb = StringBuilder()
                var p = startPos
                var jumped = false
                var jumpPos = -1
                var safety = 0
                while (safety++ < 50) {
                    val len = data[p].toInt() and 0xFF
                    if (len == 0) {
                        if (!jumped) p++
                        break
                    }
                    if ((len and 0xC0) == 0xC0) {
                        val offset = ((len and 0x3F) shl 8) or (data[p + 1].toInt() and 0xFF)
                        if (!jumped) {
                            jumpPos = p + 2
                            jumped = true
                        }
                        p = offset
                    } else {
                        if (sb.isNotEmpty()) sb.append(".")
                        sb.append(String(data, p + 1, len))
                        p += len + 1
                    }
                }
                return Pair(sb.toString(), if (jumped) jumpPos else p)
            }

            var pos = 12
            val qName = decodeName(data, pos)
            pos = qName.second + 4
            
            if (pos < length) {
                val aName = decodeName(data, pos)
                pos = aName.second
                val type = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos+1].toInt() and 0xFF)
                if (type == 12) {
                    pos += 10
                    return decodeName(data, pos).first
                        .removeSuffix(".in-addr.arpa").removeSuffix(".local").removeSuffix(".")
                }
            }
        } catch (_: Exception) {}
        return null
    }

    private suspend fun discoverNetBIOS(ip: String): String? = withContext(Dispatchers.IO) {
        val query = byteArrayOf(
            0x80.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x01.toByte(),
            0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x20.toByte(), 0x43.toByte(), 0x4b.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(), 0x41.toByte(),
            0x41.toByte(), 0x00.toByte(), 0x00.toByte(), 0x21.toByte(), 0x00.toByte(), 0x01.toByte()
        )

        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 300
                socket.send(DatagramPacket(query, query.size, InetAddress.getByName(ip), 137))
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                if (packet.length > 57) {
                    val numberOfNames = buffer[56].toInt() and 0xFF
                    if (numberOfNames > 0) String(buffer.copyOfRange(57, 57 + 15)).trim() else null
                } else null
            }
        } catch (_: Exception) { null }
    }

    private fun getMacFromArp(ip: String): String? {
        try {
            java.io.BufferedReader(java.io.FileReader("/proc/net/arp")).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    if (line!!.contains(ip)) {
                        val parts = line.split("\\s+".toRegex())
                        if (parts.size >= 4 && parts[3] != "00:00:00:00:00:00") return parts[3]
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    private fun getTtl(ip: String): Int {
        return try {
            val process = Runtime.getRuntime().exec("ping -c 1 -W 1 $ip")
            val reader = process.inputStream.bufferedReader()
            var ttl = -1
            reader.forEachLine { line ->
                if (line.contains("ttl=", ignoreCase = true)) {
                    ttl = Regex("ttl=(\\d+)", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.toInt() ?: -1
                }
            }
            process.destroy()
            ttl
        } catch (_: Exception) { -1 }
    }

    private fun guessOsFromTtl(ttl: Int): String? = when {
        ttl <= 0 -> null
        ttl <= 64 -> "Linux/Android"
        ttl <= 128 -> "Windows"
        ttl <= 255 -> "Network Device/Solaris"
        else -> null
    }

    fun discoverMDNS(): Flow<Host> = flow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val serviceTypes = listOf("_workstation._tcp", "_ssh._tcp", "_http._tcp", "_googlecast._tcp", "_ipp._tcp", "_airplay._tcp", "_smb._tcp")
        
        val deferreds = serviceTypes.map { type ->
            val result = CompletableDeferred<List<Host>>()
            val discovered = mutableListOf<Host>()
            
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(si: NsdServiceInfo, err: Int) {}
                        override fun onServiceResolved(si: NsdServiceInfo) {
                            val addr = si.host?.hostAddress ?: return
                            discovered.add(Host(ip = addr, hostname = si.serviceName, isReachable = true, services = listOf("mDNS: ${si.serviceType}")))
                        }
                    })
                }
                override fun onServiceLost(si: NsdServiceInfo) {}
                override fun onDiscoveryStopped(rt: String) {}
                override fun onStartDiscoveryFailed(rt: String, ec: Int) { result.complete(emptyList()) }
                override fun onStopDiscoveryFailed(rt: String, ec: Int) {}
            }
            
            nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            
            val scope = CoroutineScope(Dispatchers.Default)
            scope.launch {
                delay(5000)
                try { nsdManager.stopServiceDiscovery(listener) } catch (_: Exception) {}
                result.complete(discovered)
            }
            result
        }
        
        deferreds.awaitAll().flatten().forEach { emit(it) }
    }

    fun discoverSSDP(): Flow<Host> = flow {
        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 3\r\nST: ssdp:all\r\n\r\n"
        try {
            val group = withContext(Dispatchers.IO) { InetAddress.getByName("239.255.255.250") }
            DatagramSocket().use { socket ->
                socket.soTimeout = 4000
                socket.send(DatagramPacket(msg.toByteArray(), msg.length, group, 1900))
                val buffer = ByteArray(2048)
                val startTime = System.currentTimeMillis()
                while (System.currentTimeMillis() - startTime < 4000) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val response = String(packet.data, 0, packet.length)
                        val server = response.lines().find { it.startsWith("SERVER:", true) }?.substringAfter(":")?.trim()
                        val loc = response.lines().find { it.startsWith("LOCATION:", true) }?.substringAfter(":")?.trim()
                        val addr = packet.address.hostAddress ?: continue
                        
                        emit(Host(ip = addr, hostname = server?.substringBefore("/"), isReachable = true, services = listOfNotNull(server, loc?.let { "UPnP: $it" })))
                    } catch (_: SocketTimeoutException) { break }
                }
            }
        } catch (_: Exception) {}
    }
}
