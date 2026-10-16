package com.example.netskan

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

object HostMerger {
    fun mergeHostIntoList(
        currentList: List<Host>,
        newHost: Host,
        currentNetwork: NetworkInfo?
    ): List<Host> {
        val updatedList = currentList.toMutableList()

        val hostWithLabel = if (newHost.hostname == null) {
            when {
                newHost.ip == currentNetwork?.localIp -> newHost.copy(hostname = "This Device")
                newHost.ip == currentNetwork?.gatewayIp -> newHost.copy(hostname = "Network Gateway")
                else -> newHost
            }
        } else newHost

        val effectiveNewMac = hostWithLabel.effectiveMac
        val index = when {
            effectiveNewMac != null && effectiveNewMac != "00:00:00:00:00:00" -> {
                val macIdx = updatedList.indexOfFirst { it.effectiveMac == effectiveNewMac }
                if (macIdx != -1) macIdx
                else updatedList.indexOfFirst { it.ip == hostWithLabel.ip || it.allIps.contains(hostWithLabel.ip) }
            }
            else -> {
                updatedList.indexOfFirst { it.ip == hostWithLabel.ip || it.allIps.contains(hostWithLabel.ip) }
            }
        }

        if (index != -1) {
            val existing = updatedList[index]
            val mergedIps = (existing.allIps + existing.ip + hostWithLabel.ip + hostWithLabel.allIps)
                .filter { it.isNotEmpty() }
                .distinct()
                .sortedBy { NetworkUtils.ipv4ToInt(it) }

            val mergedServices = (existing.services + hostWithLabel.services).distinct()
            val mergedPorts = (existing.openPorts + hostWithLabel.openPorts).distinct().sorted()

            val merged = existing.copy(
                ip = if (hostWithLabel.isReachable) hostWithLabel.ip else existing.ip,
                allIps = mergedIps,
                hostname = hostWithLabel.hostname ?: existing.hostname,
                mac = hostWithLabel.mac ?: existing.mac,
                manualMac = existing.manualMac ?: hostWithLabel.manualMac,
                vendor = hostWithLabel.vendor ?: existing.vendor,
                os = hostWithLabel.os ?: existing.os,
                deviceModel = hostWithLabel.deviceModel ?: existing.deviceModel,
                services = mergedServices,
                openPorts = mergedPorts,
                isReachable = existing.isReachable || hostWithLabel.isReachable
            )
            updatedList[index] = merged.copy(
                deviceCategory = merged.determineCategory(isGateway = merged.ip == currentNetwork?.gatewayIp)
            )
        } else {
            val initialized = hostWithLabel.copy(
                allIps = (listOf(hostWithLabel.ip) + hostWithLabel.allIps).distinct().sortedBy { NetworkUtils.ipv4ToInt(it) }
            )
            updatedList.add(
                initialized.copy(
                    deviceCategory = initialized.determineCategory(isGateway = initialized.ip == currentNetwork?.gatewayIp)
                )
            )
        }

        return updatedList.sortedBy { NetworkUtils.ipv4ToInt(it.ip) }
    }

    private fun escapeMd(text: String?): String =
        text?.replace("|", "\\|")?.replace("\n", " ")?.replace("\r", "")?.ifBlank { "-" } ?: "-"

    private fun escapeJson(text: String): String = buildString(text.length + 8) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun jsonNullableString(value: String?): String =
        if (value != null) "\"${escapeJson(value)}\"" else "null"

    private fun escapeCsv(text: String?): String {
        val raw = text ?: ""
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    fun generateReportMarkdown(net: NetworkInfo?, hostList: List<Host>): String {
        val sb = StringBuilder()
        sb.append("# NetSkan Network Audit Report 📡\n\n")
        sb.append("**Network:** ${escapeMd(net?.ssid ?: "Unknown")} (${escapeMd(net?.interfaceName ?: "N/A")})\n")
        sb.append("**Subnet:** ${net?.cidrDisplay ?: "N/A"}\n")
        sb.append("**Gateway:** ${net?.gatewayIp ?: "N/A"}\n")
        sb.append("**Discovered Hosts:** ${hostList.size}\n\n")
        sb.append("| IP Address | Hostname | Category | Vendor / Model | OS | MAC Address | Open Ports | Services | Notes |\n")
        sb.append("| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n")
        hostList.forEach { h ->
            val ports = if (h.openPorts.isEmpty()) "-" else h.openPorts.joinToString(", ")
            val srv = if (h.detailedServices.isEmpty()) {
                h.services.joinToString(", ").ifEmpty { "-" }
            } else {
                h.detailedServices.joinToString(", ") { "${it.name} (${it.port})" }
            }
            val vendorOrModel = listOfNotNull(h.vendor, h.deviceModel).distinct().joinToString(" - ").ifEmpty { "-" }
            val macStr = h.effectiveMac ?: "-"
            sb.append(
                "| ${escapeMd(h.ip)} | ${escapeMd(h.hostname)} | ${h.deviceCategory.name} | ${escapeMd(vendorOrModel)} | ${escapeMd(h.os)} | ${escapeMd(macStr)} | $ports | ${escapeMd(srv)} | ${escapeMd(h.customNotes)} |\n"
            )
        }
        return sb.toString()
    }

    fun generateReportJson(net: NetworkInfo?, hostList: List<Host>): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"network\": ${jsonNullableString(net?.ssid ?: "Unknown")},\n")
        sb.append("  \"subnet\": ${jsonNullableString(net?.cidrDisplay ?: "")},\n")
        sb.append("  \"gateway\": ${jsonNullableString(net?.gatewayIp)},\n")
        sb.append("  \"hosts\": [\n")
        hostList.forEachIndexed { index, h ->
            sb.append("    {\n")
            sb.append("      \"ip\": ${jsonNullableString(h.ip)},\n")
            sb.append("      \"hostname\": ${jsonNullableString(h.hostname)},\n")
            sb.append("      \"category\": \"${h.deviceCategory.name}\",\n")
            sb.append("      \"vendor\": ${jsonNullableString(h.vendor)},\n")
            sb.append("      \"model\": ${jsonNullableString(h.deviceModel)},\n")
            sb.append("      \"os\": ${jsonNullableString(h.os)},\n")
            sb.append("      \"mac\": ${jsonNullableString(h.effectiveMac)},\n")
            sb.append("      \"openPorts\": [${h.openPorts.joinToString(",")}],\n")
            sb.append("      \"isReachable\": ${h.isReachable},\n")
            sb.append("      \"notes\": ${jsonNullableString(h.customNotes)}\n")
            sb.append("    }${if (index < hostList.size - 1) "," else ""}\n")
        }
        sb.append("  ]\n")
        sb.append("}\n")
        return sb.toString()
    }

    fun generateReportCsv(hostList: List<Host>): String {
        val sb = StringBuilder()
        sb.append("IP,Hostname,Category,Vendor,Model,OS,MAC,OpenPorts,Notes\n")
        hostList.forEach { h ->
            val ports = h.openPorts.joinToString(";")
            sb.append(
                "${escapeCsv(h.ip)},${escapeCsv(h.hostname)},${escapeCsv(h.deviceCategory.name)},${escapeCsv(h.vendor)},${escapeCsv(h.deviceModel)},${escapeCsv(h.os)},${escapeCsv(h.effectiveMac)},${escapeCsv(ports)},${escapeCsv(h.customNotes)}\n"
            )
        }
        return sb.toString()
    }
}

class ScannerViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = NetworkScannerRepository(application)

    private val _hosts = MutableStateFlow<List<Host>>(emptyList())
    val hosts: StateFlow<List<Host>> = _hosts.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilterChip = MutableStateFlow("All")
    val selectedFilterChip: StateFlow<String> = _selectedFilterChip.asStateFlow()

    val filteredHosts: StateFlow<List<Host>> = combine(_hosts, _searchQuery, _selectedFilterChip) { hostList, query, chip ->
        hostList.filter { host ->
            val matchesQuery = query.isBlank() ||
                host.ip.contains(query, ignoreCase = true) ||
                (host.hostname?.contains(query, ignoreCase = true) == true) ||
                (host.vendor?.contains(query, ignoreCase = true) == true) ||
                (host.os?.contains(query, ignoreCase = true) == true) ||
                (host.mac?.contains(query, ignoreCase = true) == true) ||
                (host.manualMac?.contains(query, ignoreCase = true) == true) ||
                (host.deviceModel?.contains(query, ignoreCase = true) == true) ||
                (host.customNotes?.contains(query, ignoreCase = true) == true) ||
                host.openPorts.any { it.toString().contains(query) } ||
                host.services.any { it.contains(query, ignoreCase = true) } ||
                host.detailedServices.any { it.name.contains(query, ignoreCase = true) || it.banner?.contains(query, ignoreCase = true) == true }

            val matchesChip = when (chip) {
                "All" -> true
                "Online" -> host.isReachable
                "Web" -> host.openPorts.any { it in listOf(80, 443, 8000, 8080, 9000, 8443) } ||
                         host.services.any { it.contains("http", true) }
                "SSH" -> host.openPorts.contains(22) || host.services.any { it.contains("ssh", true) }
                "SMB" -> host.openPorts.any { it in listOf(139, 445) } || host.services.any { it.contains("smb", true) }
                "Media/IoT" -> host.deviceCategory in listOf(DeviceCategory.SMART_TV, DeviceCategory.AUDIO, DeviceCategory.IOT, DeviceCategory.PRINTER) ||
                               host.services.any { it.contains("cast", true) || it.contains("airplay", true) || it.contains("upnp", true) }
                "Apple" -> host.vendor?.contains("Apple", true) == true || host.services.any { it.contains("airplay", true) || it.contains("companion-link", true) }
                "Linux" -> host.os?.contains("Linux", true) == true || host.os?.contains("Android", true) == true || host.hostname?.contains("fedora", true) == true || host.vendor?.contains("Raspberry", true) == true
                "Windows" -> host.os?.contains("Windows", true) == true || host.openPorts.contains(3389)
                else -> true
            }

            matchesQuery && matchesChip
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    private val _availableNetworks = MutableStateFlow<List<NetworkInfo>>(emptyList())
    val availableNetworks: StateFlow<List<NetworkInfo>> = _availableNetworks.asStateFlow()

    private val _selectedNetwork = MutableStateFlow<NetworkInfo?>(null)
    val selectedNetwork: StateFlow<NetworkInfo?> = _selectedNetwork.asStateFlow()

    private val _networkInfo = MutableStateFlow<NetworkInfo?>(null)
    val networkInfo: StateFlow<NetworkInfo?> = _networkInfo.asStateFlow()

    private val _hasPerformedScan = MutableStateFlow(false)
    val hasPerformedScan: StateFlow<Boolean> = _hasPerformedScan.asStateFlow()

    private var scanJob: Job? = null

    init {
        triggerNetworkRefresh()
    }

    fun triggerNetworkRefresh() {
        viewModelScope.launch {
            refreshNetworkInfo()
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilterChip(chip: String) {
        _selectedFilterChip.value = chip
    }

    suspend fun refreshNetworkInfo() {
        val networks = repository.getAvailableNetworks()
        _availableNetworks.value = networks
        val currentSelectedIp = _selectedNetwork.value?.localIp
        val matched = networks.firstOrNull { it.localIp == currentSelectedIp }
        _selectedNetwork.value = matched ?: networks.firstOrNull()
        _networkInfo.value = _selectedNetwork.value
    }

    fun selectNetwork(network: NetworkInfo) {
        stopScan()
        _selectedNetwork.value = network
        _networkInfo.value = network
        _hosts.value = emptyList()
        _hasPerformedScan.value = false
    }

    fun setManualMac(ip: String, mac: String) {
        _hosts.update { list ->
            list.map { host ->
                if (host.ip == ip) {
                    val formattedMac = mac.trim().uppercase()
                    val vendor = OuiDatabase.lookupVendor(formattedMac) ?: host.vendor
                    val updated = host.copy(
                        manualMac = formattedMac,
                        vendor = vendor
                    )
                    updated.copy(deviceCategory = updated.determineCategory(isGateway = updated.ip == _selectedNetwork.value?.gatewayIp))
                } else host
            }
        }
    }

    fun setCustomNotes(ip: String, notes: String) {
        _hosts.update { list ->
            list.map { if (it.ip == ip) it.copy(customNotes = notes.trim().ifBlank { null }) else it }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _isScanning.value = false
    }

    fun startScan() {
        if (_isScanning.value) return

        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _isScanning.value = true
            _hasPerformedScan.value = true
            _scanProgress.value = 0f

            // Mark previously discovered hosts as offline until confirmed reachable in this scan
            _hosts.update { list -> list.map { it.copy(isReachable = false) } }

            repository.acquireMulticastLock()
            try {
                refreshNetworkInfo()
                val info = _selectedNetwork.value ?: return@launch
                val activeNetwork = info.network

                val discoveryJob = launch {
                    repository.discoveredHost.collect { updateHost(it) }
                }

                val mdnsJob = launch {
                    repository.discoverMDNS(activeNetwork).collect { updateHost(it) }
                }
                val ssdpJob = launch {
                    repository.discoverSSDP(activeNetwork).collect { updateHost(it) }
                }

                repository.scanSubnet(info) { progress ->
                    _scanProgress.value = progress
                }

                delay(1200)
                discoveryJob.cancel()
                mdnsJob.cancel()
                ssdpJob.cancel()
            } finally {
                repository.releaseMulticastLock()
                _isScanning.value = false
            }
        }
    }

    internal fun updateHost(newHost: Host) {
        _hosts.update { currentList ->
            HostMerger.mergeHostIntoList(currentList, newHost, _selectedNetwork.value)
        }
    }

    fun performServiceScan(host: Host) {
        viewModelScope.launch {
            _hosts.update { list ->
                list.map { if (it.ip == host.ip) it.copy(isDetailedScanning = true, detailedScanProgress = 0f) else it }
            }

            val commonPorts = mapOf(
                21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP",
                53 to "DNS", 80 to "HTTP", 110 to "POP3", 143 to "IMAP",
                443 to "HTTPS", 445 to "SMB", 3306 to "MySQL", 3389 to "RDP",
                5432 to "PostgreSQL", 5900 to "VNC", 6379 to "Redis",
                8000 to "HTTP-Alt", 8080 to "HTTP-Proxy", 8443 to "HTTPS-Alt", 9000 to "Portainer",
            )

            val detailedResults = mutableListOf<ServiceInfo>()
            val discoveredOsHints = mutableListOf<String>()
            val completedCount = AtomicInteger(0)
            val semaphore = Semaphore(6)
            val activeNetwork = _selectedNetwork.value?.network

            withContext(Dispatchers.IO) {
                coroutineScope {
                    commonPorts.keys.map { port ->
                        launch {
                            semaphore.withPermit {
                                val hint = repository.getServiceHint(host.ip, port, activeNetwork)
                                if (hint != null) {
                                    synchronized(detailedResults) {
                                        detailedResults.add(
                                            ServiceInfo(
                                                port = port,
                                                name = commonPorts[port] ?: "Unknown",
                                                banner = hint.banner,
                                                version = hint.version,
                                                sslSubject = hint.sslSubject
                                            )
                                        )
                                        hint.osHint?.let { discoveredOsHints.add(it) }
                                    }
                                }
                                val done = completedCount.incrementAndGet()
                                if (done % 4 == 0 || done == commonPorts.size) {
                                    _hosts.update { list ->
                                        list.map {
                                            if (it.ip == host.ip) it.copy(detailedScanProgress = done.toFloat() / commonPorts.size) else it
                                        }
                                    }
                                }
                            }
                        }
                    }.joinAll()
                }
            }

            val currentGatewayIp = _selectedNetwork.value?.gatewayIp
            _hosts.update { list ->
                list.map {
                    if (it.ip == host.ip) {
                        val sortedServices = detailedResults.sortedBy { s -> s.port }
                        val mergedPorts = (it.openPorts + sortedServices.map { s -> s.port }).distinct().sorted()
                        val bestOs = discoveredOsHints.firstOrNull { os -> !os.contains("/") }
                            ?: discoveredOsHints.firstOrNull()
                            ?: it.os
                        val updated = it.copy(
                            os = bestOs,
                            openPorts = mergedPorts,
                            detailedServices = sortedServices,
                            isDetailedScanning = false,
                            detailedScanProgress = 1f
                        )
                        updated.copy(
                            deviceCategory = updated.determineCategory(isGateway = updated.ip == currentGatewayIp)
                        )
                    } else it
                }
            }
        }
    }

    fun testHostLatency(host: Host) {
        viewModelScope.launch {
            val portToTest = host.openPorts.firstOrNull() ?: 80
            val latency = repository.measureLatency(host.ip, portToTest, network = _selectedNetwork.value?.network)
            _hosts.update { list ->
                list.map { if (it.ip == host.ip) it.copy(latencyMs = latency) else it }
            }
        }
    }

    fun wakeOnLan(host: Host, onResult: (Boolean) -> Unit) {
        val mac = host.effectiveMac
        if (mac == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val net = _selectedNetwork.value
            val success = repository.sendWakeOnLan(mac, net?.broadcastAddress, net?.network)
            onResult(success)
        }
    }

    fun generateReportMarkdown(): String =
        HostMerger.generateReportMarkdown(_selectedNetwork.value, _hosts.value)

    fun generateReportJson(): String =
        HostMerger.generateReportJson(_selectedNetwork.value, _hosts.value)

    fun generateReportCsv(): String =
        HostMerger.generateReportCsv(_hosts.value)
}
