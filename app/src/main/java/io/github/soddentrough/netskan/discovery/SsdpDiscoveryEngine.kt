package io.github.soddentrough.netskan.discovery

import android.net.Network
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.HostnameSource
import io.github.soddentrough.netskan.util.NetSkanLogger
import io.github.soddentrough.netskan.util.ProtocolParsers
import io.github.soddentrough.netskan.util.UpnpDeviceDetails
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.InputStream
import java.net.*
import java.util.Collections

class SsdpDiscoveryEngine {

    companion object {
        private const val SSDP_ADDRESS = "239.255.255.250"
        private const val SSDP_PORT = 1900
        private const val MAX_XML_BYTES = 64 * 1024 // Cap UPnP XML reads at 64 KiB
    }

    fun discover(network: Network? = null): Flow<Host> = channelFlow {
        val group = InetAddress.getByName(SSDP_ADDRESS)
        val processedLocations = Collections.synchronizedSet(mutableSetOf<String>())

        try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = 2200

                // Send both ssdp:all and upnp:rootdevice for maximum router/TV/NAS compatibility
                for (st in listOf("ssdp:all", "upnp:rootdevice")) {
                    val mSearch = "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: $SSDP_ADDRESS:$SSDP_PORT\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\n" +
                        "ST: $st\r\n\r\n"
                    val bytes = mSearch.encodeToByteArray()
                    socket.send(DatagramPacket(bytes, bytes.size, group, SSDP_PORT))
                }

                val buffer = ByteArray(4096)
                val deadlineMs = System.currentTimeMillis() + 2600L

                coroutineScope {
                    while (isActive && System.currentTimeMillis() < deadlineMs) {
                        try {
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            val response = String(packet.data, 0, packet.length, Charsets.UTF_8)
                            val senderIp = packet.address.hostAddress ?: continue

                            var serverHeader: String? = null
                            var locationUrl: String? = null
                            for (line in response.lineSequence()) {
                                if (line.startsWith("SERVER:", ignoreCase = true)) {
                                    serverHeader = line.substringAfter(':').trim().takeIf { it.isNotEmpty() }
                                } else if (line.startsWith("LOCATION:", ignoreCase = true)) {
                                    locationUrl = line.substringAfter(':').trim().takeIf { it.isNotEmpty() }
                                }
                            }

                            launch {
                                var details: UpnpDeviceDetails? = null
                                if (locationUrl != null && processedLocations.add(locationUrl)) {
                                    details = fetchUpnpDetailsBounded(locationUrl, network)
                                }

                                val friendlyName = details?.friendlyName
                                val serviceTags = buildList {
                                    serverHeader?.let { add("SSDP: $it") }
                                    details?.deviceType?.substringAfterLast(":device:")?.let { add("UPnP: $it") }
                                    friendlyName?.let { add("UPnP Friendly: $it") }
                                }

                                send(
                                    Host(
                                        ip = senderIp,
                                        hostname = friendlyName,
                                        hostnameSource = if (friendlyName != null) {
                                            HostnameSource.UPNP_FRIENDLY
                                        } else {
                                            HostnameSource.NONE
                                        },
                                        vendor = details?.manufacturer,
                                        deviceModel = details?.modelName,
                                        isReachable = true,
                                        services = serviceTags
                                    )
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: SocketTimeoutException) {
                            break
                        } catch (e: Exception) {
                            NetSkanLogger.d("SsdpEngine", "Packet receive error: ${e.message}")
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetSkanLogger.w("SsdpEngine", "SSDP discovery failed", e)
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun fetchUpnpDetailsBounded(
        locationUrl: String,
        network: Network?
    ): UpnpDeviceDetails? = withContext(Dispatchers.IO) {
        try {
            val uri = URI(locationUrl)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http") return@withContext null

            val host = uri.host?.takeIf { it.isNotBlank() } ?: return@withContext null
            val targetAddr = (network?.getByName(host) ?: InetAddress.getByName(host))
            // Security guard: never follow SSDP LOCATION headers pointing outside private/link-local LAN space (anti-SSRF)
            if (!targetAddr.isSiteLocalAddress && !targetAddr.isLinkLocalAddress) {
                return@withContext null
            }

            val port = if (uri.port in 1..65535) uri.port else 80
            val rawPath = buildString {
                append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                uri.rawQuery?.let { append('?').append(it) }
            }

            val socket = network?.socketFactory?.createSocket() ?: Socket()
            socket.use { sock ->
                sock.soTimeout = 1200
                sock.connect(InetSocketAddress(targetAddr, port), 1200)
                val req = "GET $rawPath HTTP/1.1\r\n" +
                    "Host: $host:$port\r\n" +
                    "User-Agent: NetSkan/2.0 UPnP/1.1\r\n" +
                    "Accept: text/xml, application/xml\r\n" +
                    "Connection: close\r\n\r\n"
                sock.getOutputStream().apply {
                    write(req.encodeToByteArray())
                    flush()
                }
                val rawHttp = readBoundedUtf8(sock.getInputStream(), MAX_XML_BYTES)
                val headerSplit = rawHttp.indexOf("\r\n\r\n")
                val statusLine = rawHttp.lineSequence().firstOrNull() ?: return@withContext null
                if (!statusLine.contains(" 200 ")) return@withContext null
                val xmlBody = if (headerSplit >= 0) rawHttp.substring(headerSplit + 4) else rawHttp
                ProtocolParsers.parseUpnpXml(xmlBody)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetSkanLogger.d("SsdpEngine", "Failed to fetch UPnP XML from $locationUrl: ${e.message}")
            null
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 8192))
        val chunk = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(chunk.size, maxBytes - total)
            val n = stream.read(chunk, 0, toRead)
            if (n <= 0) break
            out.write(chunk, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
