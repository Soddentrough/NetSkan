package io.github.soddentrough.netskan.discovery

import android.net.Network
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import io.github.soddentrough.netskan.data.OuiDatabase
import io.github.soddentrough.netskan.model.*
import io.github.soddentrough.netskan.util.NetSkanLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.FileDescriptor
import java.io.FileReader
import java.net.ConnectException
import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * High-throughput, non-blocking subnet scanner using:
 * 1. Single-thread NIO [Selector] multiplexing non-blocking [SocketChannel] SYN/RST probes
 *    (eliminating `Dispatchers.IO` 64-thread starvation and opening <300 FDs per wave instead of ~1,700).
 * 2. Bound unprivileged Linux ICMP datagram sockets (`AF_INET, SOCK_DGRAM, IPPROTO_ICMP`) via [Os.poll]
 *    for true sub-millisecond ICMP Echo reachability bound directly to [Network].
 */
class SubnetScanner {

    companion object {
        private val FAST_LIVENESS_PORTS = intArrayOf(80, 443, 22, 445, 53, 8080)
        private val SECONDARY_PORTS = intArrayOf(
            21, 23, 25, 110, 143, 631, 1883, 3306, 3389, 5432, 5900, 6379, 8000, 8443, 9000, 9100
        )
        private const val HOST_BATCH_SIZE = 48
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    private val arpReadable = AtomicBoolean(true)

    private class ChannelAttachment(
        val hostIdx: Int,
        val port: Int,
        val startNano: Long
    )

    private class HostWaveState(val ipv4: Ipv4Address) {
        var reachable: Boolean = false
        var bestRttMs: Float? = null
        val openPorts = ArrayList<Int>(4)

        @Synchronized
        fun recordAlive(rttMs: Float, openPort: Int? = null) {
            reachable = true
            if (rttMs >= 0f && (bestRttMs == null || rttMs < bestRttMs!!)) {
                bestRttMs = rttMs
            }
            if (openPort != null && !openPorts.contains(openPort)) {
                openPorts.add(openPort)
            }
        }
    }

    fun sweepFlow(
        networkInfo: NetworkInfo,
        scope: ScanScope = ScanScope.FULL_SUBNET,
        seedIps: List<String> = emptyList(),
        onProgress: (Float) -> Unit
    ): Flow<Host> = channelFlow {
        val localIpv4 = Ipv4Address.parse(networkInfo.localIp) ?: return@channelFlow
        val gatewayIpv4 = Ipv4Address.parse(networkInfo.gatewayIp)
        val extraSeeds = seedIps.mapNotNull { Ipv4Address.parse(it) }

        val targets = CidrCalculator.generateTargets(
            localIp = localIpv4,
            prefixLength = networkInfo.prefixLength,
            scope = scope,
            gatewayIp = gatewayIpv4,
            extraSeedIps = extraSeeds
        )
        if (targets.isEmpty()) return@channelFlow

        val isHighLatencyTransport = networkInfo.transport == TransportKind.VPN ||
            networkInfo.transport == TransportKind.CELLULAR
        val livenessTimeoutMs = if (isHighLatencyTransport) 340L else 160L
        val secondaryTimeoutMs = if (isHighLatencyTransport) 300L else 140L

        val initialArp = readArpTableOnce()
        val total = targets.size
        var processed = 0

        for (batch in targets.chunked(HOST_BATCH_SIZE)) {
            ensureActive()
            val states = Array(batch.size) { idx ->
                HostWaveState(batch[idx]).apply {
                    if (batch[idx] == localIpv4) {
                        recordAlive(0.05f)
                    }
                }
            }

            coroutineScope {
                val tcpJob = launch {
                    runNioProbeWave(
                        states = states,
                        ports = FAST_LIVENESS_PORTS,
                        timeoutMs = livenessTimeoutMs,
                        network = networkInfo.network,
                        countRefusedAsAlive = true
                    )
                }
                val icmpJob = launch {
                    runIcmpEchoWave(
                        states = states,
                        timeoutMs = livenessTimeoutMs.toInt(),
                        network = networkInfo.network
                    )
                }
                tcpJob.join()
                icmpJob.join()
            }

            val aliveStates = states.filter { it.reachable }
            if (aliveStates.isNotEmpty()) {
                runNioProbeWave(
                    states = aliveStates.toTypedArray(),
                    ports = SECONDARY_PORTS,
                    timeoutMs = secondaryTimeoutMs,
                    network = networkInfo.network,
                    countRefusedAsAlive = false
                )

                val refreshedArp = if (arpReadable.get()) readArpTableOnce() else emptyMap()
                for (st in aliveStates) {
                    val ipStr = st.ipv4.format()
                    val mac = refreshedArp[ipStr] ?: initialArp[ipStr]
                    val vendorLabel = mac?.let { OuiDatabase.resolve(it).displayLabel }
                    send(
                        Host(
                            ip = ipStr,
                            mac = mac,
                            vendor = vendorLabel,
                            isReachable = true,
                            openPorts = st.openPorts.sorted(),
                            latencyMs = st.bestRttMs
                        )
                    )
                }
            }

            processed += batch.size
            onProgress((processed.toFloat() / total).coerceIn(0f, 1f))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Multiplexes `states.size * ports.size` non-blocking TCP connection attempts on a single NIO [Selector].
     */
    private fun runNioProbeWave(
        states: Array<HostWaveState>,
        ports: IntArray,
        timeoutMs: Long,
        network: Network?,
        countRefusedAsAlive: Boolean
    ) {
        if (states.isEmpty() || ports.isEmpty()) return
        val channels = ArrayList<SocketChannel>(states.size * ports.size)

        try {
            Selector.open().use { selector ->
                val deadlineNano = System.nanoTime() + timeoutMs * 1_000_000L

                for (hostIdx in states.indices) {
                    val inetAddr = states[hostIdx].ipv4.toInet4Address()
                    for (port in ports) {
                        if (states[hostIdx].openPorts.contains(port)) continue
                        try {
                            val ch = SocketChannel.open()
                            channels.add(ch)
                            ch.configureBlocking(false)
                            network?.bindSocket(ch.socket())
                            val startNano = System.nanoTime()
                            val connectedSync = ch.connect(InetSocketAddress(inetAddr, port))
                            if (connectedSync) {
                                val rtt = (System.nanoTime() - startNano) / 1_000_000f
                                states[hostIdx].recordAlive(rtt, port)
                                ch.close()
                            } else {
                                ch.register(
                                    selector,
                                    SelectionKey.OP_CONNECT,
                                    ChannelAttachment(hostIdx, port, startNano)
                                )
                            }
                        } catch (e: ConnectException) {
                            if (countRefusedAsAlive && isConnectionRefused(e)) {
                                states[hostIdx].recordAlive(0.5f)
                            }
                        } catch (_: Exception) {
                            // Ignore individual channel open/bind failures
                        }
                    }
                }

                while (selector.keys().isNotEmpty()) {
                    val remainingMs = (deadlineNano - System.nanoTime()) / 1_000_000L
                    if (remainingMs <= 0L) break

                    val readyCount = selector.select(remainingMs.coerceAtLeast(1L))
                    if (readyCount == 0) continue

                    val iter = selector.selectedKeys().iterator()
                    while (iter.hasNext()) {
                        val key = iter.next()
                        iter.remove()
                        if (!key.isValid || !key.isConnectable) continue

                        val attachment = key.attachment() as ChannelAttachment
                        val ch = key.channel() as SocketChannel
                        try {
                            if (ch.finishConnect()) {
                                val rtt = (System.nanoTime() - attachment.startNano) / 1_000_000f
                                states[attachment.hostIdx].recordAlive(rtt, attachment.port)
                            }
                        } catch (e: ConnectException) {
                            if (countRefusedAsAlive && isConnectionRefused(e)) {
                                val rtt = (System.nanoTime() - attachment.startNano) / 1_000_000f
                                states[attachment.hostIdx].recordAlive(rtt)
                            }
                        } catch (_: Exception) {
                        } finally {
                            key.cancel()
                            runCatching { ch.close() }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            NetSkanLogger.d("SubnetScanner", "NIO wave error: ${e.message}")
        } finally {
            for (ch in channels) {
                runCatching { if (ch.isOpen) ch.close() }
            }
        }
    }

    /**
     * Sends unprivileged ICMP Echo Requests (`SOCK_DGRAM` + `IPPROTO_ICMP`) across a single bound FD.
     * Kernel fills the ICMP ID and checksum automatically; sequence number encodes the batch index.
     */
    private fun runIcmpEchoWave(
        states: Array<HostWaveState>,
        timeoutMs: Int,
        network: Network?
    ) {
        var fd: FileDescriptor? = null
        try {
            fd = Os.socket(
                OsConstants.AF_INET,
                OsConstants.SOCK_DGRAM or OsConstants.SOCK_NONBLOCK,
                OsConstants.IPPROTO_ICMP
            )
            network?.bindSocket(fd)

            val sendTimes = LongArray(states.size)
            val echoReq = ByteArray(12)
            echoReq[0] = 8 // ICMP_ECHO (Type 8)
            echoReq[1] = 0 // Code 0
            // Bytes 8..11: 'N', 'S', 'K', 'N' payload signature
            echoReq[8] = 0x4E; echoReq[9] = 0x53; echoReq[10] = 0x4B; echoReq[11] = 0x4E

            for (idx in states.indices) {
                // Encode idx in ICMP Sequence (bytes 6..7)
                val seq = idx + 1
                echoReq[6] = ((seq ushr 8) and 0xFF).toByte()
                echoReq[7] = (seq and 0xFF).toByte()
                sendTimes[idx] = System.nanoTime()
                runCatching {
                    Os.sendto(fd, echoReq, 0, echoReq.size, 0, states[idx].ipv4.toInet4Address(), 0)
                }
            }

            val deadlineNano = System.nanoTime() + timeoutMs * 1_000_000L
            val pollFd = StructPollfd().apply {
                this.fd = fd
                this.events = OsConstants.POLLIN.toShort()
            }
            val pollArray = arrayOf(pollFd)
            val recvBuf = ByteArray(128)

            while (true) {
                val remainingMs = ((deadlineNano - System.nanoTime()) / 1_000_000L).toInt()
                if (remainingMs <= 0) break

                val ready = Os.poll(pollArray, remainingMs)
                if (ready <= 0) break

                val n = runCatching { Os.recvfrom(fd, recvBuf, 0, recvBuf.size, 0, null) }.getOrDefault(-1)
                if (n >= 8 && recvBuf[0].toInt() == 0) { // ICMP_ECHOREPLY (Type 0)
                    val seq = ((recvBuf[6].toInt() and 0xFF) shl 8) or (recvBuf[7].toInt() and 0xFF)
                    val hostIdx = seq - 1
                    if (hostIdx in states.indices) {
                        val rtt = (System.nanoTime() - sendTimes[hostIdx]) / 1_000_000f
                        states[hostIdx].recordAlive(rtt)
                    }
                }
            }
        } catch (_: Throwable) {
            // Unprivileged IPPROTO_ICMP may be restricted on certain vendor ping_group_range configs; NIO TCP handles liveness.
        } finally {
            if (fd != null) {
                runCatching { Os.close(fd) }
            }
        }
    }

    /**
     * Measures accurate sub-millisecond RTT to a single host using ICMP Echo first, then NIO TCP SYN/RST.
     */
    suspend fun measureHostLatency(
        ip: String,
        preferredPort: Int = 80,
        timeoutMs: Int = 1000,
        network: Network? = null
    ): Float? = withContext(Dispatchers.IO) {
        val ipv4 = Ipv4Address.parse(ip) ?: return@withContext null
        val singleState = arrayOf(HostWaveState(ipv4))

        runIcmpEchoWave(singleState, timeoutMs = 350.coerceAtMost(timeoutMs), network = network)
        singleState[0].bestRttMs?.let { return@withContext it }

        val candidatePorts = intArrayOf(preferredPort, 80, 443, 22, 445, 53, 8080).distinct().toIntArray()
        runNioProbeWave(
            states = singleState,
            ports = candidatePorts,
            timeoutMs = timeoutMs.toLong(),
            network = network,
            countRefusedAsAlive = true
        )
        singleState[0].bestRttMs
    }

    private fun isConnectionRefused(e: ConnectException): Boolean {
        val msg = e.message ?: return false
        return msg.contains("refused", ignoreCase = true) || msg.contains("ECONNREFUSED", ignoreCase = true)
    }

    private fun readArpTableOnce(): Map<String, String> {
        if (!arpReadable.get()) return emptyMap()
        val arpMap = HashMap<String, String>()
        try {
            FileReader("/proc/net/arp").use { fileReader ->
                BufferedReader(fileReader).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val parts = line!!.trim().split(WHITESPACE_REGEX)
                        if (parts.size >= 4) {
                            val ip = parts[0]
                            val parsedMac = MacAddress.parse(parts[3])?.format()
                            if (parsedMac != null) {
                                arpMap[ip] = parsedMac
                            }
                        }
                    }
                }
            }
        } catch (_: SecurityException) {
            arpReadable.set(false)
        } catch (_: java.io.FileNotFoundException) {
            arpReadable.set(false)
        } catch (_: Exception) {
        }
        return arpMap
    }
}
