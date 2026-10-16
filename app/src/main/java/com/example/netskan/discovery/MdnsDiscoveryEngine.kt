package com.example.netskan.discovery

import android.content.Context
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.example.netskan.Host
import com.example.netskan.NetworkUtils
import com.example.netskan.OuiDatabase
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Collections
import java.util.concurrent.Executors

class MdnsDiscoveryEngine(private val context: Context) {

    private val serviceTypes = listOf(
        "_workstation._tcp",
        "_ssh._tcp",
        "_http._tcp",
        "_https._tcp",
        "_googlecast._tcp",
        "_ipp._tcp",
        "_airplay._tcp",
        "_raop._tcp",
        "_smb._tcp",
        "_printer._tcp",
        "_companion-link._tcp",
        "_hap._tcp",
        "_matter._tcp",
        "_spotify-connect._tcp",
        "_esphomelib._tcp"
    )

    fun discover(network: Network? = null): Flow<Host> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            close()
            return@callbackFlow
        }

        val executor = Executors.newSingleThreadExecutor()
        val activeDiscoveryListeners = Collections.synchronizedList(mutableListOf<NsdManager.DiscoveryListener>())
        val activeServiceCallbacks = Collections.synchronizedList(mutableListOf<NsdManager.ServiceInfoCallback>())

        fun registerResolution(service: NsdServiceInfo) {
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}

                override fun onServiceUpdated(si: NsdServiceInfo) {
                    val addresses = si.hostAddresses
                    val ipv4 = addresses.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
                    val allIpv4 = addresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }.distinct()
                    val ipv6Addresses = addresses.filterIsInstance<Inet6Address>()

                    if (ipv4 != null) {
                        val (model, macHint) = parseAttributes(si)
                        val eui64Mac = macHint ?: ipv6Addresses.firstNotNullOfOrNull { NetworkUtils.extractMacFromIpv6Eui64(it) }
                        val vendor = eui64Mac?.let { OuiDatabase.lookupVendor(it) }

                        val host = Host(
                            ip = ipv4,
                            allIps = allIpv4,
                            hostname = si.serviceName,
                            mac = eui64Mac,
                            vendor = vendor,
                            deviceModel = model,
                            isReachable = true,
                            openPorts = if (si.port > 0) listOf(si.port) else emptyList(),
                            services = listOf("mDNS: ${si.serviceType.removeSuffix(".")}")
                        )
                        trySend(host)
                    }
                }

                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            }

            try {
                nsdManager.registerServiceInfoCallback(service, executor, callback)
                activeServiceCallbacks.add(callback)
            } catch (_: Exception) {}
        }

        serviceTypes.forEach { type ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    registerResolution(service)
                }
                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(regType: String) {}
                override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {}
            }

            try {
                if (network != null) {
                    nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, network, executor, listener)
                } else {
                    nsdManager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                }
                activeDiscoveryListeners.add(listener)
            } catch (_: Exception) {}
        }

        val timerJob = launch {
            delay(4000)
            close()
        }

        awaitClose {
            timerJob.cancel()
            activeServiceCallbacks.forEach { cb ->
                try {
                    nsdManager.unregisterServiceInfoCallback(cb)
                } catch (_: Exception) {}
            }
            activeServiceCallbacks.clear()

            activeDiscoveryListeners.forEach { listener ->
                try {
                    nsdManager.stopServiceDiscovery(listener)
                } catch (_: Exception) {}
            }
            activeDiscoveryListeners.clear()
            executor.shutdownNow()
        }
    }.flowOn(Dispatchers.IO)

    private fun parseAttributes(info: NsdServiceInfo): Pair<String?, String?> {
        return try {
            val attrs = info.attributes
            val model = (attrs["md"]?.let { String(it) }
                ?: attrs["model"]?.let { String(it) }
                ?: attrs["fn"]?.let { String(it) }
                ?: attrs["name"]?.let { String(it) }
                ?: attrs["ty"]?.let { String(it) })?.trim()

            // Many mDNS services (AirPlay, GoogleCast, HomeKit, Philips Hue) advertise MAC in TXT records
            val rawMac = (attrs["deviceid"]?.let { String(it) }
                ?: attrs["mac"]?.let { String(it) }
                ?: attrs["id"]?.let { String(it) })?.trim()

            val validMac = rawMac?.takeIf { NetworkUtils.parseMacBytes(it) != null }?.uppercase()
            Pair(model, validMac)
        } catch (_: Exception) {
            Pair(null, null)
        }
    }
}
