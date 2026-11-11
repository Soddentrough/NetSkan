package io.github.soddentrough.netskan

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.soddentrough.netskan.data.*
import io.github.soddentrough.netskan.discovery.PortServiceInspector
import io.github.soddentrough.netskan.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

enum class HostFilterChip(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    PINNED("Pinned / WOL"),
    ALERTS("Security Alerts"),
    WEB("Web"),
    SSH("SSH"),
    SMB("SMB"),
    MEDIA_IOT("Media / IoT"),
    APPLE("Apple"),
    LINUX("Linux"),
    WINDOWS("Windows")
}

data class PermissionStatus(
    val hasLocalNetworkPermission: Boolean = true,
    val hasLocationPermission: Boolean = true
) {
    val shouldShowWarning: Boolean
        get() = !hasLocalNetworkPermission || !hasLocationPermission
}

class ScannerViewModel(
    private val backend: ScannerBackend,
    private val inventoryStore: InventoryStore
) : ViewModel() {

    private val _hosts = MutableStateFlow<List<Host>>(emptyList())
    val hosts: StateFlow<List<Host>> = _hosts.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow(HostFilterChip.ALL)
    val selectedFilter: StateFlow<HostFilterChip> = _selectedFilter.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scanPhaseLabel = MutableStateFlow("Idle")
    val scanPhaseLabel: StateFlow<String> = _scanPhaseLabel.asStateFlow()

    private val _scanProgress = MutableStateFlow(0f)
    val scanProgress: StateFlow<Float> = _scanProgress.asStateFlow()

    private val _availableNetworks = MutableStateFlow<List<NetworkInfo>>(emptyList())
    val availableNetworks: StateFlow<List<NetworkInfo>> = _availableNetworks.asStateFlow()

    private val _selectedNetwork = MutableStateFlow<NetworkInfo?>(null)
    val selectedNetwork: StateFlow<NetworkInfo?> = _selectedNetwork.asStateFlow()

    private val _hasPerformedScan = MutableStateFlow(false)
    val hasPerformedScan: StateFlow<Boolean> = _hasPerformedScan.asStateFlow()

    private val _largeSubnetPrompt = MutableStateFlow<NetworkInfo?>(null)
    val largeSubnetPrompt: StateFlow<NetworkInfo?> = _largeSubnetPrompt.asStateFlow()

    private val _permissionStatus = MutableStateFlow(PermissionStatus())
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    private var scanJob: Job? = null
    private var loadedInventoryKey: String? = null
    private var hadSavedBaselineOnCurrentNetwork: Boolean = false

    val filteredHosts: StateFlow<List<Host>> = combine(
        _hosts,
        _searchQuery,
        _selectedFilter
    ) { hostList, rawQuery, chip ->
        val query = rawQuery.trim()
        hostList.filter { host ->
            val matchesQuery = query.isEmpty() ||
                host.ip.contains(query, ignoreCase = true) ||
                host.allIps.any { it.contains(query, ignoreCase = true) } ||
                host.ipv6Addresses.any { it.contains(query, ignoreCase = true) } ||
                (host.hostname?.contains(query, ignoreCase = true) == true) ||
                (host.vendor?.contains(query, ignoreCase = true) == true) ||
                (host.os?.contains(query, ignoreCase = true) == true) ||
                (host.effectiveMac?.contains(query, ignoreCase = true) == true) ||
                (host.deviceModel?.contains(query, ignoreCase = true) == true) ||
                (host.customNotes?.contains(query, ignoreCase = true) == true) ||
                host.openPorts.any { it.toString().contains(query) } ||
                host.services.any { it.contains(query, ignoreCase = true) } ||
                host.detailedServices.any {
                    it.name.contains(query, ignoreCase = true) ||
                        it.banner?.contains(query, ignoreCase = true) == true ||
                        it.sslSubject?.contains(query, ignoreCase = true) == true
                }

            val matchesChip = when (chip) {
                HostFilterChip.ALL -> true
                HostFilterChip.ONLINE -> host.isReachable
                HostFilterChip.PINNED -> host.isPinned || host.manualMac != null || host.customNotes != null
                HostFilterChip.ALERTS -> host.securityBadges.isNotEmpty()
                HostFilterChip.WEB -> host.openPorts.any { it in setOf(80, 443, 5000, 8000, 8080, 8443, 9000) } ||
                    host.services.any { it.contains("_http", true) }
                HostFilterChip.SSH -> host.openPorts.contains(22) ||
                    host.services.any { it.contains("_ssh", true) }
                HostFilterChip.SMB -> host.openPorts.any { it in setOf(139, 445) } ||
                    host.services.any { it.contains("_smb", true) }
                HostFilterChip.MEDIA_IOT -> host.deviceCategory in setOf(
                    DeviceCategory.SMART_TV,
                    DeviceCategory.AUDIO,
                    DeviceCategory.IOT,
                    DeviceCategory.PRINTER
                ) || host.services.any {
                    it.contains("cast", true) ||
                        it.contains("airplay", true) ||
                        it.contains("matter", true) ||
                        it.contains("upnp", true)
                }
                HostFilterChip.APPLE -> host.vendor?.contains("Apple", true) == true ||
                    host.services.any { it.contains("airplay", true) || it.contains("companion-link", true) }
                HostFilterChip.LINUX -> host.os?.contains("Linux", true) == true ||
                    host.os?.contains("Android", true) == true ||
                    host.hostname?.contains("fedora", true) == true ||
                    host.vendor?.contains("Raspberry", true) == true
                HostFilterChip.WINDOWS -> host.os?.contains("Windows", true) == true ||
                    host.openPorts.contains(3389)
            }

            matchesQuery && matchesChip
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        observeActiveNetworks()
    }

    private fun observeActiveNetworks() {
        viewModelScope.launch {
            backend.observeNetworks().collect { networks ->
                _availableNetworks.value = networks
                val current = _selectedNetwork.value
                val updatedSelection = if (current != null) {
                    networks.firstOrNull {
                        it.interfaceName == current.interfaceName && it.localIp == current.localIp
                    } ?: networks.firstOrNull()
                } else {
                    networks.firstOrNull()
                }
                if (updatedSelection != _selectedNetwork.value) {
                    _selectedNetwork.value = updatedSelection
                    loadPersistedHostsIfNeeded(updatedSelection)
                }
            }
        }
    }

    private suspend fun loadPersistedHostsIfNeeded(network: NetworkInfo?) {
        val key = network?.inventoryKey ?: return
        if (key == loadedInventoryKey) return
        loadedInventoryKey = key
        val saved = inventoryStore.loadHostsForNetwork(key)
        hadSavedBaselineOnCurrentNetwork = saved.isNotEmpty()
        if (saved.isNotEmpty()) {
            _hosts.update { current ->
                var merged = current
                for (host in saved) {
                    merged = HostMerger.mergeHostIntoList(merged, host, network, hasExistingBaseline = false)
                }
                merged
            }
        }
    }

    fun updatePermissionStatus(hasLocalNetwork: Boolean, hasLocation: Boolean) {
        _permissionStatus.value = PermissionStatus(
            hasLocalNetworkPermission = hasLocalNetwork,
            hasLocationPermission = hasLocation
        )
        triggerNetworkRefresh()
    }

    fun triggerNetworkRefresh() {
        viewModelScope.launch {
            val fresh = backend.queryCurrentNetworks()
            _availableNetworks.value = fresh
            val current = _selectedNetwork.value
            val matched = fresh.firstOrNull {
                it.interfaceName == current?.interfaceName && it.localIp == current?.localIp
            } ?: fresh.firstOrNull()
            _selectedNetwork.value = matched
            loadPersistedHostsIfNeeded(matched)
        }
    }

    fun selectNetwork(network: NetworkInfo) {
        stopScan()
        val changed = _selectedNetwork.value?.inventoryKey != network.inventoryKey
        _selectedNetwork.value = network
        if (changed) {
            _hasPerformedScan.value = false
            _hosts.value = emptyList()
            loadedInventoryKey = null
        }
        viewModelScope.launch {
            loadPersistedHostsIfNeeded(network)
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilterChip(chip: HostFilterChip) {
        _selectedFilter.value = chip
    }

    fun dismissLargeSubnetPrompt() {
        _largeSubnetPrompt.value = null
    }

    /**
     * Initiates a scan. If the selected network is larger than /23 (prefixLength < 23, > 510 hosts),
     * prompts the user first to choose between a fast local /24 neighborhood sweep or full CIDR scan.
     */
    fun requestScan() {
        if (_isScanning.value) return
        val net = _selectedNetwork.value ?: return
        if (net.isLargeSubnet) {
            _largeSubnetPrompt.value = net
        } else {
            executeScan(ScanScope.FULL_SUBNET)
        }
    }

    fun confirmLargeSubnetScan(scope: ScanScope) {
        _largeSubnetPrompt.value = null
        executeScan(scope)
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _isScanning.value = false
        _scanPhaseLabel.value = "Idle"
    }

    private fun executeScan(scope: ScanScope) {
        if (_isScanning.value) return
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _isScanning.value = true
            _hasPerformedScan.value = true
            _scanProgress.value = 0f
            _scanPhaseLabel.value = "Preparing network interfaces..."

            // Mark known hosts offline until confirmed reachable in this scan
            _hosts.update { list -> list.map { it.copy(isReachable = false) } }

            backend.acquireMulticastLock()
            try {
                val freshNetworks = backend.queryCurrentNetworks()
                if (freshNetworks.isNotEmpty()) {
                    _availableNetworks.value = freshNetworks
                    val cur = _selectedNetwork.value
                    _selectedNetwork.value = freshNetworks.firstOrNull {
                        it.interfaceName == cur?.interfaceName && it.localIp == cur?.localIp
                    } ?: freshNetworks.firstOrNull()
                }

                val info = _selectedNetwork.value ?: return@launch
                loadPersistedHostsIfNeeded(info)

                val seedIps = _hosts.value.map { it.ip }
                val activeNetwork = info.network

                _scanPhaseLabel.value = when (scope) {
                    ScanScope.LOCAL_NEIGHBORHOOD_24 -> "Sweeping local /24 + mDNS & UPnP..."
                    ScanScope.FULL_SUBNET -> "Sweeping ${info.cidrDisplay} + mDNS & UPnP..."
                }

                coroutineScope {
                    val broadcastJob = launch {
                        merge(
                            backend.discoverMdnsFlow(activeNetwork),
                            backend.discoverSsdpFlow(activeNetwork)
                        ).collect { discovered ->
                            applyHostUpdate(discovered)
                        }
                    }

                    backend.scanSubnetFlow(
                        networkInfo = info,
                        scope = scope,
                        seedIps = seedIps,
                        onProgress = { p -> _scanProgress.value = p }
                    ).collect { discovered ->
                        applyHostUpdate(discovered)
                    }

                    _scanPhaseLabel.value = "Finalizing multicast responses..."
                    // Allow remaining SSDP/mDNS waves to settle briefly if subnet finished faster
                    withTimeoutOrNull(900L) {
                        broadcastJob.join()
                    }
                    broadcastJob.cancel()
                }

                persistCurrentInventory()
            } finally {
                backend.releaseMulticastLock()
                _isScanning.value = false
                _scanPhaseLabel.value = "Idle"
            }
        }
    }

    internal fun applyHostUpdate(incoming: Host) {
        _hosts.update { currentList ->
            HostMerger.mergeHostIntoList(
                currentList = currentList,
                incoming = incoming,
                currentNetwork = _selectedNetwork.value,
                hasExistingBaseline = hadSavedBaselineOnCurrentNetwork
            )
        }
    }

    private suspend fun persistCurrentInventory() {
        val netKey = _selectedNetwork.value?.inventoryKey ?: return
        val snapshot = _hosts.value
        if (snapshot.isNotEmpty()) {
            inventoryStore.upsertHosts(netKey, snapshot)
        }
    }

    fun setManualMac(hostId: String, rawMac: String) {
        val normalizedMac = MacAddress.parse(rawMac)?.format() ?: return
        _hosts.update { list ->
            list.map { host ->
                if (host.id == hostId) {
                    val vendorLabel = OuiDatabase.resolve(normalizedMac).displayLabel ?: host.vendor
                    val updated = host.copy(
                        manualMac = normalizedMac,
                        vendor = vendorLabel,
                        isPinned = true
                    )
                    updated.copy(
                        deviceCategory = updated.determineCategory(
                            isGateway = updated.ip == _selectedNetwork.value?.gatewayIp
                        )
                    )
                } else {
                    host
                }
            }
        }
        viewModelScope.launch { persistCurrentInventory() }
    }

    fun setCustomNotes(hostId: String, notes: String) {
        val cleanNotes = notes.trim().ifBlank { null }
        _hosts.update { list ->
            list.map {
                if (it.id == hostId) {
                    it.copy(
                        customNotes = cleanNotes,
                        isPinned = if (cleanNotes != null) true else it.isPinned
                    )
                } else {
                    it
                }
            }
        }
        viewModelScope.launch { persistCurrentInventory() }
    }

    fun togglePinHost(hostId: String) {
        _hosts.update { list ->
            list.map { if (it.id == hostId) it.copy(isPinned = !it.isPinned) else it }
        }
        viewModelScope.launch { persistCurrentInventory() }
    }

    fun removeSavedHost(hostId: String) {
        val netKey = _selectedNetwork.value?.inventoryKey
        _hosts.update { list -> list.filterNot { it.id == hostId } }
        if (netKey != null) {
            viewModelScope.launch { inventoryStore.deleteHost(netKey, hostId) }
        }
    }

    fun performServiceScan(hostId: String) {
        val targetHost = _hosts.value.firstOrNull { it.id == hostId } ?: return
        if (targetHost.isDetailedScanning) return

        viewModelScope.launch {
            _hosts.update { list ->
                list.map { if (it.id == hostId) it.copy(isDetailedScanning = true, detailedScanProgress = 0f) else it }
            }

            // Combine standard 22 security ports with any extra ports already discovered via mDNS/sweep
            val portMap = LinkedHashMap(PortServiceInspector.INSPECTED_PORTS)
            for (openPort in targetHost.openPorts) {
                portMap.putIfAbsent(openPort, "TCP Port $openPort")
            }

            val detailedResults = mutableListOf<ServiceInfo>()
            val discoveredOsHints = mutableListOf<String>()
            val extraBadges = mutableSetOf<SecurityBadge>()
            val completedCount = AtomicInteger(0)
            val semaphore = Semaphore(8)
            val activeNetwork = _selectedNetwork.value?.network

            withContext(Dispatchers.IO) {
                coroutineScope {
                    portMap.entries.map { (port, label) ->
                        launch {
                            semaphore.withPermit {
                                val hint = backend.inspectPort(
                                    ip = targetHost.ip,
                                    port = port,
                                    hostname = targetHost.hostname,
                                    network = activeNetwork
                                )
                                if (hint != null) {
                                    synchronized(detailedResults) {
                                        detailedResults.add(
                                            ServiceInfo(
                                                port = port,
                                                name = label,
                                                banner = hint.banner,
                                                version = hint.version,
                                                sslSubject = hint.sslSubject,
                                                sslIssuer = hint.sslIssuer,
                                                tlsVerified = hint.tlsVerified,
                                                alpnProtocol = hint.alpnProtocol
                                            )
                                        )
                                        hint.osHint?.let { discoveredOsHints.add(it) }
                                        if (hint.isUnauthenticatedWarning) {
                                            extraBadges.add(SecurityBadge.UNAUTHENTICATED_SERVICE)
                                        }
                                        if (hint.tlsVerified == false) {
                                            extraBadges.add(SecurityBadge.UNTRUSTED_TLS)
                                        }
                                    }
                                }
                                val done = completedCount.incrementAndGet()
                                if (done % 4 == 0 || done == portMap.size) {
                                    _hosts.update { list ->
                                        list.map {
                                            if (it.id == hostId) {
                                                it.copy(detailedScanProgress = done.toFloat() / portMap.size)
                                            } else {
                                                it
                                            }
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
                list.map { h ->
                    if (h.id == hostId) {
                        val sortedServices = detailedResults.sortedBy { it.port }
                        val mergedPorts = (h.openPorts + sortedServices.map { it.port }).distinct().sorted()
                        val bestOs = discoveredOsHints.firstOrNull { !it.contains('/') }
                            ?: discoveredOsHints.firstOrNull()
                            ?: h.os
                        val badges = h.securityBadges + extraBadges
                        val updated = h.copy(
                            os = bestOs,
                            openPorts = mergedPorts,
                            detailedServices = sortedServices,
                            securityBadges = badges,
                            isDetailedScanning = false,
                            detailedScanProgress = 1f
                        )
                        updated.copy(
                            deviceCategory = updated.determineCategory(
                                isGateway = updated.ip == currentGatewayIp
                            )
                        )
                    } else {
                        h
                    }
                }
            }
            persistCurrentInventory()
        }
    }

    fun testHostLatency(hostId: String) {
        val targetHost = _hosts.value.firstOrNull { it.id == hostId } ?: return
        viewModelScope.launch {
            val portToTest = targetHost.openPorts.firstOrNull() ?: 80
            val rtt = backend.measureLatency(
                ip = targetHost.ip,
                preferredPort = portToTest,
                network = _selectedNetwork.value?.network
            )
            _hosts.update { list ->
                list.map {
                    if (it.id == hostId) {
                        it.copy(latencyMs = rtt, isReachable = rtt != null || it.isReachable)
                    } else {
                        it
                    }
                }
            }
        }
    }

    fun wakeOnLan(hostId: String, onResult: (Boolean) -> Unit) {
        val targetHost = _hosts.value.firstOrNull { it.id == hostId }
        val mac = targetHost?.effectiveMac
        if (mac == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val net = _selectedNetwork.value
            val success = backend.sendWakeOnLan(mac, net?.broadcastAddress, net?.network)
            onResult(success)
        }
    }

    fun generateExportContent(format: ExportFormat): String {
        val net = _selectedNetwork.value
        val snapshot = _hosts.value
        return when (format) {
            ExportFormat.MARKDOWN -> ExportFormatter.generateMarkdown(net, snapshot)
            ExportFormat.JSON -> ExportFormatter.generateJson(net, snapshot)
            ExportFormat.CSV -> ExportFormatter.generateCsv(snapshot)
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appCtx = context.applicationContext
                    return ScannerViewModel(
                        backend = NetworkScannerRepository(appCtx),
                        inventoryStore = SqliteInventoryStore(appCtx)
                    ) as T
                }
            }
    }
}
