package io.github.soddentrough.netskan.discovery

import android.content.Context
import android.net.Network
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import io.github.soddentrough.netskan.data.OuiDatabase
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.HostnameSource
import io.github.soddentrough.netskan.model.MacAddress
import io.github.soddentrough.netskan.util.NetSkanLogger
import io.github.soddentrough.netskan.util.ProtocolParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Concurrent mDNS / DNS-SD discovery engine using Android 15–17 [DiscoveryRequest] APIs,
 * supporting TCP & UDP service types (including Matter `_matter._tcp`, `_matterc._udp`, and
 * Thread Border Routers `_meshcop._udp`), dual-stack IPv4/IPv6 addresses, Avahi/RAOP MAC hints,
 * and strict hostname provenance so service names never clobber real DNS hostnames.
 */
class MdnsDiscoveryEngine(private val context: Context) {

    private val primaryServiceTypes = listOf(
        "_workstation._tcp",
        "_ssh._tcp",
        "_http._tcp",
        "_https._tcp",
        "_smb._tcp",
        "_ipp._tcp",
        "_googlecast._tcp",
        "_airplay._tcp",
        "_raop._tcp"
    )

    private val extendedServiceTypes = listOf(
        "_companion-link._tcp",
        "_hap._tcp",
        "_matter._tcp",
        "_matterc._udp",
        "_meshcop._udp",
        "_printer._tcp",
        "_spotify-connect._tcp",
        "_esphomelib._tcp",
        "_mqtt._tcp"
    )

    fun discover(network: Network? = null): Flow<Host> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            close()
            return@callbackFlow
        }

        // Shared non-terminating executor prevents RejectedExecutionException on Android's ConnectivityThread
        // when NsdManager delivers asynchronous onDiscoveryStopped / onServiceInfoCallbackUnregistered IPCs.
        val executor = Dispatchers.IO.asExecutor()
        val isClosed = AtomicBoolean(false)
        val activeDiscoveryListeners = Collections.synchronizedList(mutableListOf<NsdManager.DiscoveryListener>())
        val activeServiceCallbacks = Collections.synchronizedList(mutableListOf<NsdManager.ServiceInfoCallback>())
        val registeredServiceKeys = Collections.synchronizedSet(mutableSetOf<String>())

        fun registerResolution(service: NsdServiceInfo) {
            if (isClosed.get()) return
            val dedupKey = "${service.serviceName}|${service.serviceType}"
            if (!registeredServiceKeys.add(dedupKey)) return

            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    NetSkanLogger.d("MdnsEngine", "Callback registration failed ($errorCode) for $dedupKey")
                }

                override fun onServiceUpdated(si: NsdServiceInfo) {
                    if (isClosed.get()) return
                    val addresses = si.hostAddresses
                    val ipv4List = addresses.filterIsInstance<Inet4Address>()
                        .filter { !it.isLoopbackAddress }
                        .mapNotNull { it.hostAddress }
                        .distinct()
                    val ipv6List = addresses.filterIsInstance<Inet6Address>()
                        .filter { !it.isLoopbackAddress }
                        .mapNotNull { it.hostAddress?.substringBefore('%') }
                        .distinct()

                    val primaryIp = ipv4List.firstOrNull() ?: ipv6List.firstOrNull() ?: return
                    val cleanType = si.serviceType.trimEnd('.')

                    val nameHints = ProtocolParsers.parseMdnsServiceInstance(si.serviceName, cleanType)
                    val (attrModel, attrMac, extraTag) = parseTxtAttributes(si, cleanType)

                    val eui64Mac = addresses.filterIsInstance<Inet6Address>()
                        .firstNotNullOfOrNull { ProtocolParsers.extractMacFromIpv6Eui64(it) }
                    val bestMac = attrMac ?: nameHints.extractedMac ?: eui64Mac
                    val vendorLabel = bestMac?.let { OuiDatabase.resolve(it).displayLabel }

                    val (hostname, hostnameSource) = if (nameHints.workstationHostname != null) {
                        nameHints.workstationHostname to HostnameSource.MDNS_WORKSTATION
                    } else {
                        nameHints.cleanDisplayName to HostnameSource.MDNS_SERVICE
                    }

                    val serviceSummary = buildString {
                        append("mDNS: ").append(cleanType)
                        if (!nameHints.cleanDisplayName.isNullOrBlank()) {
                            append(" (").append(nameHints.cleanDisplayName).append(')')
                        }
                        if (!extraTag.isNullOrBlank()) {
                            append(" [").append(extraTag).append(']')
                        }
                    }

                    trySend(
                        Host(
                            ip = primaryIp,
                            allIps = ipv4List,
                            ipv6Addresses = ipv6List,
                            hostname = hostname,
                            hostnameSource = hostnameSource,
                            mac = bestMac,
                            vendor = vendorLabel,
                            deviceModel = attrModel,
                            isReachable = true,
                            openPorts = if (si.port > 0) listOf(si.port) else emptyList(),
                            services = listOf(serviceSummary)
                        )
                    )
                }

                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            }

            try {
                nsdManager.registerServiceInfoCallback(service, executor, callback)
                activeServiceCallbacks.add(callback)
            } catch (e: Exception) {
                NetSkanLogger.d("MdnsEngine", "Failed to registerServiceInfoCallback: ${e.message}")
            }
        }

        fun startWave(types: List<String>): List<NsdManager.DiscoveryListener> {
            val waveListeners = mutableListOf<NsdManager.DiscoveryListener>()
            for (type in types) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {}
                    override fun onServiceFound(service: NsdServiceInfo) = registerResolution(service)
                    override fun onServiceLost(service: NsdServiceInfo) {}
                    override fun onDiscoveryStopped(regType: String) {}
                    override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                        NetSkanLogger.d("MdnsEngine", "Start discovery failed for $regType: error=$errorCode")
                    }
                    override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {}
                }

                try {
                    val request = DiscoveryRequest.Builder(type)
                        .setNetwork(network)
                        .build()
                    nsdManager.discoverServices(request, executor, listener)
                    activeDiscoveryListeners.add(listener)
                    waveListeners.add(listener)
                } catch (e: Exception) {
                    NetSkanLogger.d("MdnsEngine", "discoverServices failed for $type: ${e.message}")
                }
            }
            return waveListeners
        }

        fun stopWave(listeners: List<NsdManager.DiscoveryListener>) {
            for (l in listeners) {
                runCatching { nsdManager.stopServiceDiscovery(l) }
                activeDiscoveryListeners.remove(l)
            }
        }

        // Run in two clean 1.8s waves of 9 types so NsdManager's per-client listener quota is never saturated!
        val waveJob = launch {
            val wave1 = startWave(primaryServiceTypes)
            delay(1800)
            stopWave(wave1)

            val wave2 = startWave(extendedServiceTypes)
            delay(1800)
            stopWave(wave2)
            close()
        }

        awaitClose {
            isClosed.set(true)
            waveJob.cancel()
            synchronized(activeServiceCallbacks) {
                activeServiceCallbacks.forEach { cb ->
                    runCatching { nsdManager.unregisterServiceInfoCallback(cb) }
                }
                activeServiceCallbacks.clear()
            }
            synchronized(activeDiscoveryListeners) {
                activeDiscoveryListeners.forEach { l ->
                    runCatching { nsdManager.stopServiceDiscovery(l) }
                }
                activeDiscoveryListeners.clear()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun parseTxtAttributes(info: NsdServiceInfo, serviceType: String): Triple<String?, String?, String?> {
        return try {
            val attrs = info.attributes
            fun txt(key: String): String? = attrs[key]?.let { String(it, Charsets.UTF_8).trim() }?.takeIf { it.isNotEmpty() }

            // Ignore AirPlay/RAOP metadata capability bitmasks like md="0,1,2" when extracting model names
            val cleanMd = txt("md")?.takeUnless { v -> v.all { it.isDigit() || it == ',' || it.isWhitespace() } }
            val model = txt("model") ?: txt("am") ?: cleanMd ?: txt("ty") ?: txt("DN") ?: txt("fn")
            val rawMac = txt("deviceid") ?: txt("mac") ?: txt("id") ?: txt("bs")
            val validMac = rawMac?.let { MacAddress.parse(it)?.format() }

            val extra = when {
                serviceType.contains("_matter") -> txt("VP")?.let { "Matter VP:$it" }
                serviceType.contains("_meshcop") -> txt("nn")?.let { "Thread Mesh: $it" } ?: "Thread Border Router"
                else -> null
            }
            Triple(model, validMac, extra)
        } catch (_: Exception) {
            Triple(null, null, null)
        }
    }
}
