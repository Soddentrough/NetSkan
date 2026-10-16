package com.example.netskan.discovery

import android.net.Network
import com.example.netskan.NetworkUtils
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
            val macBytes = NetworkUtils.parseMacBytes(mac) ?: return@withContext false
            val magicPacketBytes = ByteArray(6 + 16 * macBytes.size)
            for (i in 0 until 6) magicPacketBytes[i] = 0xFF.toByte()
            for (i in 0 until 16) {
                System.arraycopy(macBytes, 0, magicPacketBytes, 6 + i * macBytes.size, macBytes.size)
            }

            val broadcastTargets = listOfNotNull("255.255.255.255", broadcastIp).distinct()

            var sentAtLeastOnce = false
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.broadcast = true

                for (targetIp in broadcastTargets) {
                    try {
                        val inetTarget = InetAddress.getByName(targetIp)
                        // Send on both standard WOL ports: 9 and 7
                        socket.send(DatagramPacket(magicPacketBytes, magicPacketBytes.size, inetTarget, 9))
                        socket.send(DatagramPacket(magicPacketBytes, magicPacketBytes.size, inetTarget, 7))
                        sentAtLeastOnce = true
                    } catch (_: Exception) {}
                }
            }
            sentAtLeastOnce
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
