package io.github.soddentrough.netskan.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.soddentrough.netskan.HostFilterChip
import io.github.soddentrough.netskan.PermissionStatus
import io.github.soddentrough.netskan.ScannerViewModel
import io.github.soddentrough.netskan.data.ExportFormat
import io.github.soddentrough.netskan.data.ExportFormatter
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.NetworkInfo
import io.github.soddentrough.netskan.model.TransportKind
import io.github.soddentrough.netskan.ui.components.HostItem
import io.github.soddentrough.netskan.ui.components.LargeSubnetWarningDialog
import io.github.soddentrough.netskan.ui.components.TopologyRadarHud
import io.github.soddentrough.netskan.ui.icons.NetSkanSymbols
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: ScannerViewModel,
    selectedHostId: String?,
    onHostSelected: (Host) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allHosts by viewModel.hosts.collectAsStateWithLifecycle()
    val filteredHosts by viewModel.filteredHosts.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val scanPhaseLabel by viewModel.scanPhaseLabel.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val availableNetworks by viewModel.availableNetworks.collectAsStateWithLifecycle()
    val selectedNetwork by viewModel.selectedNetwork.collectAsStateWithLifecycle()
    val hasPerformedScan by viewModel.hasPerformedScan.collectAsStateWithLifecycle()
    val largeSubnetPrompt by viewModel.largeSubnetPrompt.collectAsStateWithLifecycle()
    val permissionStatus by viewModel.permissionStatus.collectAsStateWithLifecycle()

    var showSearchBar by rememberSaveable { mutableStateOf(false) }
    var showRadarHud by rememberSaveable { mutableStateOf(true) }
    var showExportMenu by remember { mutableStateOf(false) }

    if (largeSubnetPrompt != null) {
        LargeSubnetWarningDialog(
            networkInfo = largeSubnetPrompt!!,
            onSelectScope = { scope -> viewModel.confirmLargeSubnetScan(scope) },
            onDismiss = { viewModel.dismissLargeSubnetPrompt() }
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = NetSkanSymbols.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "NETSKAN",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            showSearchBar = !showSearchBar
                            if (!showSearchBar) viewModel.setSearchQuery("")
                        }
                    ) {
                        Icon(
                            imageVector = if (showSearchBar) NetSkanSymbols.Close else NetSkanSymbols.Search,
                            contentDescription = if (showSearchBar) "Close Search" else "Search Hosts"
                        )
                    }

                    IconButton(onClick = { showRadarHud = !showRadarHud }) {
                        Icon(
                            imageVector = NetSkanSymbols.Radar,
                            contentDescription = if (showRadarHud) "Hide Topology Radar" else "Show Topology Radar",
                            tint = if (showRadarHud) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    if (allHosts.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { showExportMenu = true }) {
                                Icon(
                                    imageVector = NetSkanSymbols.Share,
                                    contentDescription = "Export Audit Report"
                                )
                            }
                            DropdownMenu(
                                expanded = showExportMenu,
                                onDismissRequest = { showExportMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Audit Report (.md)") },
                                    leadingIcon = {
                                        Icon(NetSkanSymbols.Document, contentDescription = null)
                                    },
                                    onClick = {
                                        showExportMenu = false
                                        val content = viewModel.generateExportContent(ExportFormat.MARKDOWN)
                                        ExportFormatter.shareExportFile(context, ExportFormat.MARKDOWN, content)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Structured Data (.json)") },
                                    leadingIcon = {
                                        Icon(NetSkanSymbols.Code, contentDescription = null)
                                    },
                                    onClick = {
                                        showExportMenu = false
                                        val content = viewModel.generateExportContent(ExportFormat.JSON)
                                        ExportFormatter.shareExportFile(context, ExportFormat.JSON, content)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Spreadsheet (.csv)") },
                                    leadingIcon = {
                                        Icon(NetSkanSymbols.Table, contentDescription = null)
                                    },
                                    onClick = {
                                        showExportMenu = false
                                        val content = viewModel.generateExportContent(ExportFormat.CSV)
                                        ExportFormatter.shareExportFile(context, ExportFormat.CSV, content)
                                    }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    if (isScanning) {
                        FilledTonalButton(
                            onClick = { viewModel.stopScan() },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = NetSkanSymbols.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("STOP", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Button(
                            onClick = { viewModel.requestScan() },
                            enabled = selectedNetwork != null,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = NetSkanSymbols.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("SCAN", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (permissionStatus.shouldShowWarning) {
                PermissionWarningBanner(
                    status = permissionStatus,
                    onGrantClick = onRequestPermissions,
                    onSettingsClick = onOpenAppSettings
                )
            }

            NetworkInterfaceBar(
                selectedNetwork = selectedNetwork,
                availableNetworks = availableNetworks,
                onSelectNetwork = { viewModel.selectNetwork(it) },
                onRefreshInterfaces = {
                    viewModel.triggerNetworkRefresh()
                    Toast.makeText(context, "Refreshed network interfaces", Toast.LENGTH_SHORT).show()
                }
            )

            AnimatedVisibility(visible = isScanning) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = scanPhaseLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${(scanProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { scanProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = showRadarHud && (allHosts.isNotEmpty() || isScanning)) {
                TopologyRadarHud(
                    hosts = allHosts,
                    gatewayIp = selectedNetwork?.gatewayIp,
                    isScanning = isScanning,
                    onSelectHost = { hostId ->
                        allHosts.firstOrNull { it.id == hostId }?.let(onHostSelected)
                    }
                )
            }

            AnimatedVisibility(visible = showSearchBar) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text("Filter IP, hostname, MAC, vendor, port, note...") },
                    leadingIcon = { Icon(NetSkanSymbols.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                Icon(NetSkanSymbols.Close, contentDescription = "Clear query")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (allHosts.isNotEmpty()) {
                FilterChipRow(
                    selectedChip = selectedFilter,
                    allHosts = allHosts,
                    onSelectChip = { viewModel.setFilterChip(it) }
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    selectedNetwork == null -> {
                        EmptyStateCard(
                            icon = NetSkanSymbols.WifiOff,
                            title = "No Active LAN Interface",
                            subtitle = "Connect to Wi-Fi, Ethernet, or a local VPN tunnel, then tap Refresh Interfaces.",
                            actionLabel = "Refresh Interfaces",
                            onAction = { viewModel.triggerNetworkRefresh() }
                        )
                    }

                    filteredHosts.isNotEmpty() -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 20.dp)
                        ) {
                            items(
                                items = filteredHosts,
                                key = { it.id }
                            ) { host ->
                                HostItem(
                                    host = host,
                                    isSelected = host.id == selectedHostId,
                                    onClick = { onHostSelected(host) }
                                )
                            }
                        }
                    }

                    allHosts.isNotEmpty() -> {
                        EmptyStateCard(
                            icon = NetSkanSymbols.FilterOff,
                            title = "No Matching Hosts",
                            subtitle = "None of the ${allHosts.size} recorded devices match the active search or filter.",
                            actionLabel = "Clear Filters",
                            onAction = {
                                viewModel.setSearchQuery("")
                                viewModel.setFilterChip(HostFilterChip.ALL)
                            }
                        )
                    }

                    !hasPerformedScan && !isScanning -> {
                        val hostCountStr = NumberFormat.getIntegerInstance().format(selectedNetwork?.usableHostCount ?: 0L)
                        EmptyStateCard(
                            icon = NetSkanSymbols.Radar,
                            title = "Ready to Sweep ${selectedNetwork?.cidrDisplay ?: "Subnet"}",
                            subtitle = "Non-blocking NIO TCP + ICMP liveness sweep across $hostCountStr usable addresses, enriched with mDNS, SSDP/UPnP, DNS PTR, NetBIOS, and 40k IEEE OUI records.",
                            actionLabel = "Start Subnet Scan",
                            onAction = { viewModel.requestScan() }
                        )
                    }

                    !isScanning -> {
                        EmptyStateCard(
                            icon = NetSkanSymbols.Shield,
                            title = "Zero Reachable Hosts Responded",
                            subtitle = "Check whether Guest Wi-Fi / AP Client Isolation is enabled, or verify Android Local Network permission is granted.",
                            actionLabel = "Scan Again",
                            onAction = { viewModel.requestScan() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionWarningBanner(
    status: PermissionStatus,
    onGrantClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val warnColor = LocalNetSkanColors.current.warningAccent
    val message = when {
        !status.hasLocalNetworkPermission ->
            "Local Network permission is denied. Android 17+ blocks LAN discovery sockets until granted."
        else ->
            "Location permission is not granted. LAN scanning works normally, but Android hides the Wi-Fi SSID label."
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = warnColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, warnColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = NetSkanSymbols.Warning,
                contentDescription = null,
                tint = warnColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onGrantClick,
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("Grant", fontWeight = FontWeight.Bold)
            }
            TextButton(
                onClick = onSettingsClick,
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("Settings")
            }
        }
    }
}

private fun TransportKind.iconVector(): ImageVector = when (this) {
    TransportKind.WIFI -> NetSkanSymbols.Wifi
    TransportKind.ETHERNET -> NetSkanSymbols.Ethernet
    TransportKind.VPN -> NetSkanSymbols.VpnLock
    TransportKind.CELLULAR -> NetSkanSymbols.Cellular
    TransportKind.OTHER -> NetSkanSymbols.CellTower
}

@Composable
private fun NetworkInterfaceBar(
    selectedNetwork: NetworkInfo?,
    availableNetworks: List<NetworkInfo>,
    onSelectNetwork: (NetworkInfo) -> Unit,
    onRefreshInterfaces: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val warnColor = LocalNetSkanColors.current.warningAccent

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = availableNetworks.size > 1) { expanded = true }
                ) {
                    Icon(
                        imageVector = selectedNetwork?.transport?.iconVector() ?: NetSkanSymbols.WifiOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (selectedNetwork != null) {
                                    buildString {
                                        append(selectedNetwork.displayName)
                                        selectedNetwork.interfaceName?.let { append(" ($it)") }
                                    }
                                } else {
                                    "Disconnected"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (availableNetworks.size > 1) {
                                Icon(
                                    imageVector = NetSkanSymbols.ArrowDropDown,
                                    contentDescription = "Switch Interface",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (selectedNetwork?.isLargeSubnet == true) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = warnColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "LARGE SUBNET",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = warnColor,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        if (selectedNetwork != null) {
                            val formattedCount = remember(selectedNetwork.usableHostCount) {
                                NumberFormat.getIntegerInstance().format(selectedNetwork.usableHostCount)
                            }
                            Text(
                                text = "${selectedNetwork.cidrDisplay} ($formattedCount hosts) • IP ${selectedNetwork.localIp ?: "-"} • GW ${selectedNetwork.gatewayIp ?: "-"}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    availableNetworks.forEach { net ->
                        val countStr = NumberFormat.getIntegerInstance().format(net.usableHostCount)
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(net.transport.iconVector(), contentDescription = null)
                            },
                            text = {
                                Column {
                                    Text(
                                        text = "${net.displayName} (${net.interfaceName ?: "net"})",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${net.cidrDisplay} • $countStr usable • ${net.localIp ?: ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            },
                            onClick = {
                                expanded = false
                                onSelectNetwork(net)
                            }
                        )
                    }
                }
            }

            IconButton(
                onClick = onRefreshInterfaces,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = NetSkanSymbols.Refresh,
                    contentDescription = "Refresh Network Interfaces",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun FilterChipRow(
    selectedChip: HostFilterChip,
    allHosts: List<Host>,
    onSelectChip: (HostFilterChip) -> Unit
) {
    val onlineCount = remember(allHosts) { allHosts.count { it.isReachable } }
    val alertCount = remember(allHosts) { allHosts.count { it.securityBadges.isNotEmpty() } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HostFilterChip.entries.forEach { chip ->
            val chipLabel = when (chip) {
                HostFilterChip.ALL -> "All (${allHosts.size})"
                HostFilterChip.ONLINE -> "Online ($onlineCount)"
                HostFilterChip.ALERTS -> if (alertCount > 0) "Alerts ($alertCount)" else chip.label
                else -> chip.label
            }
            FilterChip(
                selected = selectedChip == chip,
                onClick = { onSelectChip(chip) },
                label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) }
            )
        }
    }
}

@Composable
private fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            modifier = Modifier.widthIn(max = 440.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}
