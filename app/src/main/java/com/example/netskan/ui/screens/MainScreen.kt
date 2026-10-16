package com.example.netskan.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.netskan.ScannerViewModel
import com.example.netskan.ui.components.HostItem
import com.example.netskan.ui.components.RadarSweep

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: ScannerViewModel = viewModel()) {
    val context = LocalContext.current
    val hosts by viewModel.hosts.collectAsState()
    val filteredHosts by viewModel.filteredHosts.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val selectedFilterChip by viewModel.selectedFilterChip.collectAsState()

    var selectedHostIp by rememberSaveable { mutableStateOf<String?>(null) }
    var isSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

    val selectedHost = hosts.find { it.ip == selectedHostIp }

    BackHandler(enabled = selectedHostIp != null) {
        selectedHostIp = null
    }

    if (selectedHostIp != null && selectedHost != null) {
        HostDetailScreen(
            host = selectedHost,
            onBack = { selectedHostIp = null },
            onServiceScan = { viewModel.performServiceScan(selectedHost) },
            onPingTest = { viewModel.testHostLatency(selectedHost) },
            onWakeOnLan = {
                viewModel.wakeOnLan(selectedHost) { success ->
                    val msg = if (success) "Magic WOL Packet broadcasted to ${selectedHost.effectiveMac}" else "Failed to send WOL (MAC invalid or unavailable)"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onSaveMac = { mac ->
                viewModel.setManualMac(selectedHost.ip, mac)
            },
            onSaveNotes = { notes ->
                viewModel.setCustomNotes(selectedHost.ip, notes)
            }
        )
    } else {
        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Radar,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    "NETSKAN",
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 2.sp,
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { isSearchExpanded = !isSearchExpanded }) {
                                Icon(
                                    if (isSearchExpanded) Icons.Default.Close else Icons.Default.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (hosts.isNotEmpty()) {
                                Box {
                                    IconButton(onClick = { showExportMenu = true }) {
                                        Icon(
                                            Icons.Default.Share,
                                            contentDescription = "Export Report",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showExportMenu,
                                        onDismissRequest = { showExportMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Share Markdown Report") },
                                            onClick = {
                                                showExportMenu = false
                                                val report = viewModel.generateReportMarkdown()
                                                shareText(context, report, "NetSkan Markdown Report")
                                            },
                                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Share JSON Data") },
                                            onClick = {
                                                showExportMenu = false
                                                val json = viewModel.generateReportJson()
                                                shareText(context, json, "NetSkan JSON Export")
                                            },
                                            leadingIcon = { Icon(Icons.Default.Code, contentDescription = null) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Share CSV Spreadsheet") },
                                            onClick = {
                                                showExportMenu = false
                                                val csv = viewModel.generateReportCsv()
                                                shareText(context, csv, "NetSkan CSV Export")
                                            },
                                            leadingIcon = { Icon(Icons.Default.TableChart, contentDescription = null) }
                                        )
                                    }
                                }
                            }
                            if (isScanning) {
                                OutlinedButton(
                                    onClick = { viewModel.stopScan() },
                                    modifier = Modifier.padding(end = 8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop Scan", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("STOP", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            } else if (hosts.isNotEmpty()) {
                                Button(
                                    onClick = { viewModel.startScan() },
                                    modifier = Modifier.padding(end = 8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    Icon(Icons.Default.Radar, contentDescription = "Rescan", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("SCAN", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.primary,
                            actionIconContentColor = MaterialTheme.colorScheme.primary
                        )
                    )

                    // Search and Filter Bar
                    AnimatedVisibility(
                        visible = isSearchExpanded,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Filter by IP, hostname, port, vendor, notes...") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                        }
                                    }
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            // Filter Chips Row
                            val chips = listOf("All", "Online", "Web", "SSH", "SMB", "Media/IoT", "Apple", "Linux", "Windows")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                chips.forEach { chip ->
                                    FilterChip(
                                        selected = selectedFilterChip == chip,
                                        onClick = { viewModel.setFilterChip(chip) },
                                        label = { Text(chip, fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                            selectedLabelColor = MaterialTheme.colorScheme.primary
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (isScanning) {
                        Box(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                            LinearProgressIndicator(
                                progress = { scanProgress },
                                modifier = Modifier.fillMaxSize(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Scanning network subnet (${hosts.count { it.isReachable }} active)...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${(scanProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    )
                )
            ) {
                // Network Info Bar
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    val availableNetworks by viewModel.availableNetworks.collectAsState()
                    val selectedNetwork by viewModel.selectedNetwork.collectAsState()
                    var showNetworkSelector by remember { mutableStateOf(false) }

                    Row(
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clickable(enabled = availableNetworks.size > 1) { showNetworkSelector = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when {
                                selectedNetwork?.ssid == "Mobile Data" -> Icons.Default.SignalCellularAlt
                                selectedNetwork?.ssid == "VPN" -> Icons.Default.VpnLock
                                selectedNetwork?.ssid == "Ethernet" -> Icons.Default.Lan
                                else -> Icons.Default.Wifi
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = selectedNetwork?.ssid ?: "No Active Network",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (availableNetworks.size > 1) {
                                    Icon(
                                        Icons.Default.ArrowDropDown,
                                        contentDescription = "Select Network Interface",
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            selectedNetwork?.let {
                                val subnetDesc = "${it.cidrDisplay} (${it.hostCount} hosts) • Local: ${it.localIp}"
                                Text(
                                    text = subnetDesc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = showNetworkSelector,
                            onDismissRequest = { showNetworkSelector = false }
                        ) {
                            availableNetworks.forEach { network ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(network.ssid ?: "Unknown")
                                            Text(
                                                "${network.interfaceName} - ${network.localIp}/${network.prefixLength}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    },
                                    onClick = {
                                        viewModel.selectNetwork(network)
                                        showNetworkSelector = false
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = when {
                                                network.ssid == "Mobile Data" -> Icons.Default.SignalCellularAlt
                                                network.ssid == "VPN" -> Icons.Default.VpnLock
                                                network.ssid == "Ethernet" -> Icons.Default.Lan
                                                else -> Icons.Default.Wifi
                                            },
                                            contentDescription = null
                                        )
                                    }
                                )
                            }
                        }

                        IconButton(onClick = { viewModel.triggerNetworkRefresh() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Network Interfaces", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                if (hosts.isEmpty() && !isScanning) {
                    val hasPerformedScan by viewModel.hasPerformedScan.collectAsState()
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = if (hasPerformedScan) Icons.Default.WifiOff else Icons.Default.Radar,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (hasPerformedScan) "No hosts found on this network." else "Ready to explore the network?",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(
                            onClick = { viewModel.startScan() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.padding(horizontal = 32.dp),
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("SCAN NETWORK", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (isScanning) {
                            RadarSweep(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(260.dp)
                            )
                        }

                        if (filteredHosts.isEmpty() && (searchQuery.isNotEmpty() || selectedFilterChip != "All")) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.FilterListOff, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text("No matching hosts found", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(filteredHosts, key = { it.ip }) { host ->
                                    HostItem(host = host, onClick = { selectedHostIp = host.ip })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareText(context: android.content.Context, content: String, title: String) {
    val sendIntent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, content)
        putExtra(Intent.EXTRA_TITLE, title)
        type = "text/plain"
    }
    val shareIntent = Intent.createChooser(sendIntent, "Share NetSkan Report")
    context.startActivity(shareIntent)
}
