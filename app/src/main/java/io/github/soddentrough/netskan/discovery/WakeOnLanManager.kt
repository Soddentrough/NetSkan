package io.github.soddentrough.netskan.discovery

import android.net.Network
import io.github.soddentrough.netskan.model.MacAddress
import io.github.soddentrough.netskan.util.NetSkanLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class WakeOnLanManager {

    suspend fun sendWakeOnLan(
        mac: String,
        broadcastIp: String? = null,
        network: Network? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val macBytes = MacAddress.parse(mac)?.toBytes() ?: return@withContext false
            val magicPacketBytes = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) magicPacketBytes[i] = 0xFF.toByte()
            for (i in 0 until 16) {
                System.arraycopy(macBytes, 0, magicPacketBytes, 6 + i * 6, 6)
            }

            val broadcastTargets = listOfNotNull(broadcastIp, "255.255.255.255").distinct()
            var sentAtLeastOnce = false

            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.broadcast = true

                for (targetIp in broadcastTargets) {
                    try {
                        val inetTarget = InetAddress.getByName(targetIp)
                        socket.send(DatagramPacket(magicPacketBytes, magicPacketBytes.size, inetTarget, 9))
                        socket.send(DatagramPacket(magicPacketBytes, magicPacketBytes.size, inetTarget, 7))
                        sentAtLeastOnce = true
                    } catch (e: Exception) {
                        NetSkanLogger.d("WakeOnLan", "Broadcast to $targetIp failed: ${e.message}")
                    }
                }
            }
            sentAtLeastOnce
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NetSkanLogger.w("WakeOnLan", "WOL socket failure", e)
            false
        }
    }
}
