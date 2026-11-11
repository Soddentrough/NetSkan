package io.github.soddentrough.netskan.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.soddentrough.netskan.ScannerViewModel
import io.github.soddentrough.netskan.model.HostnameSource
import io.github.soddentrough.netskan.model.SecurityBadge
import io.github.soddentrough.netskan.ui.components.DeviceNotesDialog
import io.github.soddentrough.netskan.ui.components.ManualMacDialog
import io.github.soddentrough.netskan.ui.components.ServiceCard
import io.github.soddentrough.netskan.ui.components.iconVector
import io.github.soddentrough.netskan.ui.icons.NetSkanSymbols
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LAST_SEEN_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostDetailScreen(
    hostId: String,
    viewModel: ScannerViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extColors = LocalNetSkanColors.current
    val hosts by viewModel.hosts.collectAsStateWithLifecycle()
    val host = hosts.firstOrNull { it.id == hostId }

    var showMacDialog by remember { mutableStateOf(false) }
    var showNotesDialog by remember { mutableStateOf(false) }

    if (host == null) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text("Device Details") },
                    navigationIcon = {
                        if (showBackButton) {
                            IconButton(onClick = onBack) {
                                Icon(NetSkanSymbols.ArrowBack, contentDescription = "Back")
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Select a host from the topology list to inspect.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    if (showMacDialog) {
        ManualMacDialog(
            initialMac = host.effectiveMac,
            onDismiss = { showMacDialog = false },
            onSave = { newMac -> viewModel.setManualMac(host.id, newMac) }
        )
    }

    if (showNotesDialog) {
        DeviceNotesDialog(
            initialNotes = host.customNotes,
            onDismiss = { showNotesDialog = false },
            onSave = { notes -> viewModel.setCustomNotes(host.id, notes) }
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = host.hostname ?: host.ip,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${host.ip} • ${host.deviceCategory.label}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(NetSkanSymbols.ArrowBack, contentDescription = "Back")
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Summary Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = host.deviceCategory.iconVector(),
                            contentDescription = host.deviceCategory.label,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (host.isReachable) {
                                    extColors.onlineDot.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Text(
                                    text = if (host.isReachable) "ONLINE" else "OFFLINE (SAVED)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (host.isReachable) {
                                        extColors.onlineDot
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }

                            host.latencyMs?.let { rtt ->
                                Text(
                                    text = "%.2f ms".format(rtt),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = host.hostname ?: host.ip,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        val vendorSummary = listOfNotNull(host.vendor, host.displayModel)
                            .distinct()
                            .joinToString(" • ")
                            .ifEmpty { "Unknown Hardware Vendor" }

                        Text(
                            text = vendorSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Quick Actions Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionPill(
                    icon = NetSkanSymbols.Speed,
                    label = "Ping",
                    onClick = { viewModel.testHostLatency(host.id) }
                )

                ActionPill(
                    icon = NetSkanSymbols.Bolt,
                    label = "Wake (WOL)",
                    onClick = {
                        if (host.effectiveMac == null) {
                            Toast.makeText(
                                context,
                                "Assign a MAC address first to send Wake-on-LAN magic packets.",
                                Toast.LENGTH_SHORT
                            ).show()
                            showMacDialog = true
                        } else {
                            viewModel.wakeOnLan(host.id) { sent ->
                                val msg = if (sent) {
                                    "Sent Wake-on-LAN magic packet to ${host.effectiveMac}"
                                } else {
                                    "Failed to transmit Wake-on-LAN packet"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )

                ActionPill(
                    icon = NetSkanSymbols.Pin,
                    label = if (host.isPinned) "Pinned" else "Pin",
                    highlighted = host.isPinned,
                    onClick = { viewModel.togglePinHost(host.id) }
                )

                ActionPill(
                    icon = NetSkanSymbols.Edit,
                    label = "MAC",
                    onClick = { showMacDialog = true }
                )

                ActionPill(
                    icon = NetSkanSymbols.Note,
                    label = "Note",
                    highlighted = !host.customNotes.isNullOrBlank(),
                    onClick = { showNotesDialog = true }
                )

                if (!host.isReachable || host.isPinned) {
                    ActionPill(
                        icon = NetSkanSymbols.Delete,
                        label = "Forget",
                        onClick = {
                            viewModel.removeSavedHost(host.id)
                            if (showBackButton) onBack()
                        }
                    )
                }
            }

            // Security Posture & Baseline Drift Alerts
            if (host.securityBadges.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extColors.warningAccent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, extColors.warningAccent.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = NetSkanSymbols.Warning,
                                contentDescription = null,
                                tint = extColors.warningAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SECURITY & BASELINE ALERTS",
                                style = MaterialTheme.typography.labelLarge,
                                color = extColors.warningAccent
                            )
                        }

                        host.securityBadges.forEach { badge ->
                            val detail = when (badge) {
                                SecurityBadge.NEW_DEVICE ->
                                    "New device not present in the previously saved network baseline."
                                SecurityBadge.NEW_OPEN_PORTS -> {
                                    val addedPorts = host.openPorts.filter { it !in host.baselinePorts }
                                    "Port drift detected: new TCP port(s) ${addedPorts.joinToString(", ")} opened since baseline (${host.baselinePorts.joinToString(", ").ifEmpty { "none" }})."
                                }
                                SecurityBadge.MAC_CHANGED ->
                                    "Hardware MAC address changed for this IP compared to saved baseline."
                                SecurityBadge.UNAUTHENTICATED_SERVICE ->
                                    "Service responded without authentication or transport encryption (e.g. Telnet or unauthenticated Redis)."
                                SecurityBadge.UNTRUSTED_TLS ->
                                    "One or more TLS endpoints presented a self-signed, expired, or hostname-mismatched certificate."
                            }
                            Text(
                                text = "• ${badge.label}: $detail",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Network & Hardware Identity Card
            SectionCard(title = "NETWORK & HARDWARE IDENTITY") {
                IdentityRow(
                    label = "Primary IPv4",
                    value = host.ip,
                    monospace = true,
                    onCopy = { copyToClipboard(context, "IPv4 Address", host.ip) }
                )

                val secondaryIps = remember(host.allIps, host.ip) {
                    host.allIps.filter { it != host.ip }
                }
                if (secondaryIps.isNotEmpty()) {
                    IdentityRow(
                        label = "Additional IPv4",
                        value = secondaryIps.joinToString(", "),
                        monospace = true,
                        onCopy = { copyToClipboard(context, "Additional IPv4", secondaryIps.joinToString(", ")) }
                    )
                }

                if (host.ipv6Addresses.isNotEmpty()) {
                    IdentityRow(
                        label = "IPv6 Addresses",
                        value = host.ipv6Addresses.joinToString("\n"),
                        monospace = true,
                        onCopy = { copyToClipboard(context, "IPv6 Addresses", host.ipv6Addresses.joinToString(", ")) }
                    )
                }

                val macDisplay = buildString {
                    append(host.effectiveMac ?: "Not disclosed (Android ARP privacy)")
                    if (host.manualMac != null) append(" [Manual]")
                    if (host.isRandomizedMac) append(" [Randomized LAA]")
                }
                IdentityRow(
                    label = "MAC Address",
                    value = macDisplay,
                    monospace = host.effectiveMac != null,
                    onCopy = host.effectiveMac?.let { mac ->
                        { copyToClipboard(context, "MAC Address", mac) }
                    }
                )

                if (host.hostname != null) {
                    val sourceTag = when (host.hostnameSource) {
                        HostnameSource.DNS_PTR -> "Reverse DNS PTR"
                        HostnameSource.NETBIOS -> "NetBIOS NBSTAT"
                        HostnameSource.MDNS_WORKSTATION -> "mDNS Workstation"
                        HostnameSource.UPNP_FRIENDLY -> "UPnP XML Description"
                        HostnameSource.MDNS_SERVICE -> "mDNS Service Instance"
                        HostnameSource.SYSTEM_LABEL -> "Local Interface"
                        HostnameSource.USER_CUSTOM -> "Custom"
                        HostnameSource.NONE -> "Discovered"
                    }
                    IdentityRow(
                        label = "Hostname ($sourceTag)",
                        value = host.hostname,
                        monospace = true,
                        onCopy = { copyToClipboard(context, "Hostname", host.hostname) }
                    )
                }

                if (host.os != null) {
                    IdentityRow(label = "OS Fingerprint", value = host.os)
                }

                if (host.openPorts.isNotEmpty()) {
                    val portsStr = host.openPorts.joinToString(", ")
                    IdentityRow(
                        label = "Open TCP Ports",
                        value = portsStr,
                        monospace = true,
                        onCopy = { copyToClipboard(context, "Open Ports", portsStr) }
                    )
                }

                IdentityRow(
                    label = "Last Seen",
                    value = LAST_SEEN_FORMATTER.format(Instant.ofEpochMilli(host.lastSeenEpochMs)),
                    monospace = true
                )

                if (!host.customNotes.isNullOrBlank()) {
                    IdentityRow(
                        label = "Asset Notes",
                        value = host.customNotes
                    )
                }
            }

            // Deep Port & TLS Service Inspection
            SectionCard(
                title = "DEEP SERVICE & TLS INSPECTION",
                headerAction = {
                    Button(
                        onClick = { viewModel.performServiceScan(host.id) },
                        enabled = !host.isDetailedScanning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = NetSkanSymbols.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (host.isDetailedScanning) "Scanning..." else "Deep Scan",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            ) {
                if (host.isDetailedScanning) {
                    LinearProgressIndicator(
                        progress = { host.detailedScanProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (host.detailedServices.isEmpty() && !host.isDetailedScanning) {
                    Text(
                        text = "Run Deep Inspection to grab protocol banners (HTTP, SSH, FTP, SMTP, POP3, IMAP, MySQL, VNC, Redis) and verify X.509 TLS certificates with SNI & ALPN.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        host.detailedServices.forEach { svc ->
                            ServiceCard(service = svc, hostIp = host.ip)
                        }
                    }
                }
            }

            // Multicast / Broadcast Discovery Advertisements
            if (host.services.isNotEmpty()) {
                SectionCard(title = "MULTICAST & UPnP ADVERTISEMENTS") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        host.services.forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = entry,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ActionPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        colors = if (highlighted) {
            ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                contentColor = MaterialTheme.colorScheme.primary
            )
        } else {
            ButtonDefaults.outlinedButtonColors()
        },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SectionCard(
    title: String,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false)
                )
                headerAction?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun IdentityRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (onCopy != null) {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = NetSkanSymbols.Copy,
                    contentDescription = "Copy $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
