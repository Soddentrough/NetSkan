package io.github.soddentrough.netskan.discovery

import android.net.Network
import io.github.soddentrough.netskan.model.HostnameSource
import io.github.soddentrough.netskan.util.NetBiosInfo
import io.github.soddentrough.netskan.util.ProtocolParsers
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

data class NameResolutionResult(
    val hostname: String?,
    val source: HostnameSource,
    val mac: String?,
    val workgroup: String? = null
)

class NameResolutionEngine {

    suspend fun enrichHostIdentity(
        ip: String,
        dnsServers: List<String>,
        network: Network?
    ): NameResolutionResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val nbDeferred = async { queryNetBios(ip, network) }
            val ptrDeferred = async { resolveReverseDns(ip, dnsServers, network) }

            val nb = nbDeferred.await()
            val ptr = ptrDeferred.await()

            val nbHostname = nb?.hostname
            val (chosenHost, chosenSource) = when {
                !ptr.isNullOrBlank() && ptr != ip -> ptr to HostnameSource.DNS_PTR
                !nbHostname.isNullOrBlank() && nbHostname != ip -> nbHostname to HostnameSource.NETBIOS
                else -> null to HostnameSource.NONE
            }

            NameResolutionResult(
                hostname = chosenHost,
                source = chosenSource,
                mac = nb?.mac,
                workgroup = nb?.workgroup
            )
        }
    }

    private suspend fun resolveReverseDns(
        ip: String,
        dnsServers: List<String>,
        network: Network?
    ): String? = coroutineScope {
        val jobs = ArrayList<Deferred<String?>>(dnsServers.size + 2)
        for (server in dnsServers) {
            jobs.add(async { querySinglePtr(ip, server, 53, 550, network) })
        }
        // RFC 6762 mDNS unicast-response PTR & RFC 4795 LLMNR PTR
        jobs.add(async { querySinglePtr(ip, "224.0.0.251", 5353, 500, network) })
        jobs.add(async { querySinglePtr(ip, "224.0.0.252", 5355, 500, network) })

        jobs.awaitAll().firstOrNull { !it.isNullOrBlank() }
    }

    private fun querySinglePtr(
        ip: String,
        resolverIp: String,
        port: Int,
        timeoutMs: Int,
        network: Network?
    ): String? {
        val (txId, packetBytes) = ProtocolParsers.buildPtrQueryPacket(ip, port) ?: return null
        return try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = timeoutMs
                val target = InetAddress.getByName(resolverIp)
                socket.send(DatagramPacket(packetBytes, packetBytes.size, target, port))

                val buf = ByteArray(1024)
                val reply = DatagramPacket(buf, buf.size)
                socket.receive(reply)
                // mDNS responses may carry TXID 0 per RFC 6762, whereas DNS/LLMNR echo TXID
                val verifyTx = if (port == 5353) null else txId
                ProtocolParsers.parseDnsPtrResponse(buf, reply.length, expectedTxId = verifyTx)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryNetBios(ip: String, network: Network?): NetBiosInfo? {
        val (_, queryBytes) = ProtocolParsers.buildNetBiosWildcardQuery()
        return try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = 320
                socket.send(DatagramPacket(queryBytes, queryBytes.size, InetAddress.getByName(ip), 137))

                val buf = ByteArray(1024)
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                ProtocolParsers.parseNetBiosResponse(buf, packet.length)
            }
        } catch (_: Exception) {
            null
        }
    }
}
