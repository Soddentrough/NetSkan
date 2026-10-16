package com.example.netskan.discovery

import android.net.Network
import com.example.netskan.Host
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.Collections

data class UpnpDeviceDetails(
    val friendlyName: String?,
    val manufacturer: String?,
    val modelName: String?,
    val deviceType: String?
)

class SsdpDiscoveryEngine {

    companion object {
        private val TAG_OPTIONS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        private val FRIENDLY_NAME_REGEX = Regex("<friendlyName>(.*?)</friendlyName>", TAG_OPTIONS)
        private val MANUFACTURER_REGEX = Regex("<manufacturer>(.*?)</manufacturer>", TAG_OPTIONS)
        private val MODEL_NAME_REGEX = Regex("<modelName>(.*?)</modelName>", TAG_OPTIONS)
        private val DEVICE_TYPE_REGEX = Regex("<deviceType>(.*?)</deviceType>", TAG_OPTIONS)
    }

    fun discover(network: Network? = null): Flow<Host> = channelFlow {
        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: ssdp:all\r\n\r\n"
        val group = InetAddress.getByName("239.255.255.250")
        val processedLocations = Collections.synchronizedSet(mutableSetOf<String>())

        try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = 2500
                val payload = msg.toByteArray()
                socket.send(DatagramPacket(payload, payload.size, group, 1900))

                val buffer = ByteArray(2048)
                val startTime = System.currentTimeMillis()

                coroutineScope {
                    while (isActive && System.currentTimeMillis() - startTime < 3000) {
                        try {
                            val packet = DatagramPacket(buffer, buffer.size)
                            socket.receive(packet)
                            val response = String(packet.data, 0, packet.length)
                            val addr = packet.address.hostAddress ?: continue

                            val server = response.lineSequence()
                                .firstOrNull { it.startsWith("SERVER:", ignoreCase = true) }
                                ?.substringAfter(":")?.trim()
                            val location = response.lineSequence()
                                .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
                                ?.substringAfter(":")?.trim()

                            // Fetch UPnP XML asynchronously so the UDP receive loop is never blocked
                            launch {
                                var details: UpnpDeviceDetails? = null
                                if (location != null && processedLocations.add(location)) {
                                    details = fetchUpnpDetails(location, network)
                                }

                                val resolvedHostname = details?.friendlyName ?: server?.substringBefore("/")
                                val resolvedVendor = details?.manufacturer
                                val resolvedModel = details?.modelName

                                val services = listOfNotNull(
                                    server,
                                    details?.friendlyName?.let { "Device: $it" },
                                    details?.modelName?.let { "Model: $it" }
                                )

                                send(
                                    Host(
                                        ip = addr,
                                        hostname = resolvedHostname,
                                        vendor = resolvedVendor,
                                        deviceModel = resolvedModel,
                                        isReachable = true,
                                        services = services
                                    )
                                )
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: SocketTimeoutException) {
                            break
                        } catch (_: Exception) {}
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }.flowOn(Dispatchers.IO)

    private suspend fun fetchUpnpDetails(locationUrl: String, network: Network? = null): UpnpDeviceDetails? = withContext(Dispatchers.IO) {
        try {
            val url = URI(locationUrl).toURL()
            val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
            conn.connectTimeout = 1200
            conn.readTimeout = 1200
            conn.requestMethod = "GET"

            if (conn.responseCode == 200) {
                val xmlContent = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                parseUpnpXml(xmlContent)
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun parseUpnpXml(xml: String): UpnpDeviceDetails {
        return UpnpDeviceDetails(
            friendlyName = FRIENDLY_NAME_REGEX.find(xml)?.groupValues?.get(1)?.trim(),
            manufacturer = MANUFACTURER_REGEX.find(xml)?.groupValues?.get(1)?.trim(),
            modelName = MODEL_NAME_REGEX.find(xml)?.groupValues?.get(1)?.trim(),
            deviceType = DEVICE_TYPE_REGEX.find(xml)?.groupValues?.get(1)?.trim()
        )
    }
}
