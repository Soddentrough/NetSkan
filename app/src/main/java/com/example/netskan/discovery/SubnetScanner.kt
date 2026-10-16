package com.example.netskan.discovery

import com.example.netskan.Host
import com.example.netskan.NetworkInfo
import com.example.netskan.NetworkUtils
import com.example.netskan.OuiDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.FileReader
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

data class ProbeResult(
    val isReachable: Boolean,
    val openPorts: List<Int>
)

class SubnetScanner {

    companion object {
        private val FAST_PROBE_PORTS = intArrayOf(80, 443, 22, 445, 53, 8080)
        private val SECONDARY_COMMON_PORTS = intArrayOf(21, 23, 25, 110, 143, 3306, 3389, 5900)
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    suspend fun isPortOpen(
        ip: String,
        port: Int,
        timeoutMs: Int = 120,
        network: android.net.Network? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val socket = network?.socketFactory?.createSocket() ?: Socket()
            socket.use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Probes candidate ports in parallel and distinguishes between:
     * - Open TCP port (connect succeeds -> reachable + port open)
     * - Closed TCP port replying with TCP RST (ConnectException / ECONNREFUSED -> reachable!)
     * - ICMP / TCP Echo fallback via InetAddress.isReachable
     */
    suspend fun probeHostLiveness(
        ip: String,
        timeoutMs: Int = 130,
        network: android.net.Network? = null
    ): ProbeResult = withContext(Dispatchers.IO) {
        val openPorts = mutableListOf<Int>()
        var refusedOrIcmpAlive = false

        coroutineScope {
            val tcpJobs = FAST_PROBE_PORTS.map { port ->
                async {
                    try {
                        val socket = network?.socketFactory?.createSocket() ?: Socket()
                        socket.use { it.connect(InetSocketAddress(ip, port), timeoutMs) }
                        synchronized(openPorts) { openPorts.add(port) }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ConnectException) {
                        // Immediate TCP RST (ECONNREFUSED) proves the host is online on the LAN
                        val msg = e.message ?: ""
                        if (msg.contains("refused", ignoreCase = true) || msg.contains("ECONNREFUSED", ignoreCase = true)) {
                            refusedOrIcmpAlive = true
                            true
                        } else {
                            false
                        }
                    } catch (_: Exception) {
                        false
                    }
                }
            }

            val icmpJob = async {
                try {
                    val addr = InetAddress.getByName(ip)
                    if (addr.isReachable(timeoutMs)) {
                        refusedOrIcmpAlive = true
                        true
                    } else false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }

            val results = tcpJobs.awaitAll() + icmpJob.await()
            val reachable = results.any { it } || refusedOrIcmpAlive || openPorts.isNotEmpty()
            ProbeResult(reachable, openPorts.sorted())
        }
    }

    suspend fun scanCommonPorts(
        ip: String,
        alreadyProbedOpenPorts: List<Int> = emptyList(),
        network: android.net.Network? = null
    ): List<Int> = withContext(Dispatchers.IO) {
        val openPorts = alreadyProbedOpenPorts.toMutableList()
        val portsToScan = if (alreadyProbedOpenPorts.isEmpty()) {
            (FAST_PROBE_PORTS + SECONDARY_COMMON_PORTS).toList()
        } else {
            SECONDARY_COMMON_PORTS.toList()
        }
        val semaphore = Semaphore(8)

        coroutineScope {
            portsToScan.map { port ->
                launch {
                    semaphore.withPermit {
                        if (isPortOpen(ip, port, 140, network)) {
                            synchronized(openPorts) {
                                if (!openPorts.contains(port)) openPorts.add(port)
                            }
                        }
                    }
                }
            }.joinAll()
        }
        openPorts.sorted()
    }

    fun readArpTable(): Map<String, String> {
        val arpMap = mutableMapOf<String, String>()
        try {
            FileReader("/proc/net/arp").use { fileReader ->
                java.io.BufferedReader(fileReader).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val parts = line!!.trim().split(WHITESPACE_REGEX)
                        if (parts.size >= 4) {
                            val ip = parts[0]
                            val mac = parts[3].uppercase()
                            if (mac.length == 17 && mac != "00:00:00:00:00:00") {
                                arpMap[ip] = mac
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return arpMap
    }

    fun getMacFromArp(ip: String): String? = readArpTable()[ip]

    suspend fun sweep(
        networkInfo: NetworkInfo,
        onHostDiscovered: suspend (Host) -> Unit,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val localIp = networkInfo.localIp ?: return@withContext
        val network = networkInfo.network
        val targetIps = try {
            val inet4 = InetAddress.getByName(localIp) as? Inet4Address
            if (inet4 != null) {
                NetworkUtils.calculateSubnetRange(inet4, networkInfo.prefixLength)
            } else emptyList()
        } catch (_: Exception) {
            emptyList()
        }.ifEmpty {
            val subnet = networkInfo.subnet ?: return@withContext
            (1..254).map { "$subnet.$it" }
        }

        val totalHosts = targetIps.size
        if (totalHosts == 0) return@withContext

        val completedCount = AtomicInteger(0)
        val semaphore = Semaphore(32)
        val initialArpTable = readArpTable()

        coroutineScope {
            targetIps.map { testIp ->
                launch {
                    semaphore.withPermit {
                        try {
                            val isLocalHost = testIp == localIp
                            val probeResult = if (isLocalHost) {
                                ProbeResult(isReachable = true, openPorts = emptyList())
                            } else {
                                probeHostLiveness(testIp, timeoutMs = 130, network = network)
                            }

                            if (probeResult.isReachable) {
                                val openPorts = scanCommonPorts(
                                    ip = testIp,
                                    alreadyProbedOpenPorts = probeResult.openPorts,
                                    network = network
                                )
                                val mac = initialArpTable[testIp] ?: getMacFromArp(testIp)
                                val vendor = mac?.let { OuiDatabase.lookupVendor(it) }

                                val host = Host(
                                    ip = testIp,
                                    mac = mac,
                                    vendor = vendor,
                                    isReachable = true,
                                    openPorts = openPorts
                                )
                                onHostDiscovered(host)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        } finally {
                            val current = completedCount.incrementAndGet()
                            onProgress(current.toFloat() / totalHosts)
                        }
                    }
                }
            }.joinAll()
        }
    }
}
