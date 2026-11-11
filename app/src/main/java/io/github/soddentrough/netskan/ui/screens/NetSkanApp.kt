package io.github.soddentrough.netskan.ui.screens

import android.net.Network
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.github.soddentrough.netskan.ScannerViewModel
import io.github.soddentrough.netskan.data.InMemoryInventoryStore
import io.github.soddentrough.netskan.data.ScannerBackend
import io.github.soddentrough.netskan.model.*
import io.github.soddentrough.netskan.ui.theme.NetSkanTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.Serializable

@Serializable
data object HostListRoute : NavKey

@Serializable
data class HostDetailRoute(val hostId: String) : NavKey

@Composable
fun NetSkanApp(
    viewModel: ScannerViewModel,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    initialSelectedHostId: String? = null
) {
    val isInspection = LocalInspectionMode.current
    val backStack = rememberNavBackStack(HostListRoute)
    var selectedHostId by rememberSaveable { mutableStateOf(initialSelectedHostId) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 840.dp

        if (isExpandedLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                MainScreen(
                    viewModel = viewModel,
                    selectedHostId = selectedHostId,
                    onHostSelected = { host ->
                        selectedHostId = host.id
                    },
                    onRequestPermissions = onRequestPermissions,
                    onOpenAppSettings = onOpenAppSettings,
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                )

                VerticalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )

                HostDetailScreen(
                    hostId = selectedHostId ?: "",
                    viewModel = viewModel,
                    showBackButton = false,
                    onBack = { selectedHostId = null },
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                )
            }
        } else if (isInspection) {
            // Headless LayoutLib / Compose Preview lacks Activity NavigationEventDispatcherOwner
            MainScreen(
                viewModel = viewModel,
                selectedHostId = selectedHostId,
                onHostSelected = { selectedHostId = it.id },
                onRequestPermissions = onRequestPermissions,
                onOpenAppSettings = onOpenAppSettings
            )
        } else {
            NavDisplay(
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                },
                entryProvider = entryProvider {
                    entry<HostListRoute> {
                        MainScreen(
                            viewModel = viewModel,
                            selectedHostId = selectedHostId,
                            onHostSelected = { host ->
                                selectedHostId = host.id
                                val currentTop = backStack.lastOrNull()
                                if (currentTop !is HostDetailRoute || currentTop.hostId != host.id) {
                                    backStack.add(HostDetailRoute(host.id))
                                }
                            },
                            onRequestPermissions = onRequestPermissions,
                            onOpenAppSettings = onOpenAppSettings
                        )
                    }
                    entry<HostDetailRoute> { route ->
                        HostDetailScreen(
                            hostId = route.hostId,
                            viewModel = viewModel,
                            showBackButton = true,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.removeAt(backStack.lastIndex)
                                }
                            }
                        )
                    }
                }
            )
        }
    }
}

private class PreviewScannerBackend(private val sampleNetwork: NetworkInfo) : ScannerBackend {
    override fun observeNetworks(): Flow<List<NetworkInfo>> = flowOf(listOf(sampleNetwork))
    override suspend fun queryCurrentNetworks(): List<NetworkInfo> = listOf(sampleNetwork)
    override fun acquireMulticastLock() = Unit
    override fun releaseMulticastLock() = Unit
    override fun scanSubnetFlow(
        networkInfo: NetworkInfo,
        scope: ScanScope,
        seedIps: List<String>,
        onProgress: (Float) -> Unit
    ): Flow<Host> = emptyFlow()

    override fun discoverMdnsFlow(network: Network?): Flow<Host> = emptyFlow()
    override fun discoverSsdpFlow(network: Network?): Flow<Host> = emptyFlow()
    override suspend fun inspectPort(ip: String, port: Int, hostname: String?, network: Network?): ServiceHint? = null
    override suspend fun measureLatency(ip: String, preferredPort: Int, network: Network?): Float = 1.4f
    override suspend fun sendWakeOnLan(mac: String, broadcastIp: String?, network: Network?): Boolean = true
}

@Composable
private fun rememberPreviewViewModel(): ScannerViewModel {
    return remember {
        val sampleNet = NetworkInfo(
            displayName = "Lab-Core-6GHz",
            ssid = "Lab-Core-6GHz",
            localIp = "10.0.14.55",
            gatewayIp = "10.0.12.1",
            interfaceName = "wlan0",
            prefixLength = 22,
            networkAddress = "10.0.12.0",
            broadcastAddress = "10.0.15.255",
            startIp = "10.0.12.1",
            endIp = "10.0.15.254",
            usableHostCount = 1022L,
            transport = TransportKind.WIFI
        )
        val vm = ScannerViewModel(
            backend = PreviewScannerBackend(sampleNet),
            inventoryStore = InMemoryInventoryStore()
        )
        vm.applyHostUpdate(
            Host(
                id = "gw-1",
                ip = "10.0.12.1",
                hostname = "opnsense-core.lan",
                hostnameSource = HostnameSource.DNS_PTR,
                mac = "68:72:51:10:20:30",
                vendor = "Ubiquiti Inc",
                deviceCategory = DeviceCategory.ROUTER,
                isReachable = true,
                openPorts = listOf(53, 80, 443),
                latencyMs = 0.85f
            )
        )
        vm.applyHostUpdate(
            Host(
                id = "pve-1",
                ip = "10.0.14.10",
                hostname = "proxmox-rack1.lan",
                hostnameSource = HostnameSource.DNS_PTR,
                mac = "BC:24:11:AA:BB:CC",
                vendor = "Proxmox Server Solutions GmbH",
                os = "Linux (Debian)",
                deviceCategory = DeviceCategory.SERVER,
                isReachable = true,
                isPinned = true,
                openPorts = listOf(22, 8006),
                securityBadges = setOf(SecurityBadge.NEW_OPEN_PORTS),
                baselinePorts = listOf(22),
                latencyMs = 1.42f,
                customNotes = "Hypervisor Cluster Node 01"
            )
        )
        vm
    }
}

@Preview(name = "NetSkan Dark", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun NetSkanDarkPreview() {
    NetSkanTheme(darkTheme = true) {
        NetSkanApp(
            viewModel = rememberPreviewViewModel(),
            onRequestPermissions = {},
            onOpenAppSettings = {}
        )
    }
}

@Preview(name = "NetSkan Light", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun NetSkanLightPreview() {
    NetSkanTheme(darkTheme = false) {
        NetSkanApp(
            viewModel = rememberPreviewViewModel(),
            onRequestPermissions = {},
            onOpenAppSettings = {}
        )
    }
}

@Preview(name = "NetSkan Two-Pane Tablet", showBackground = true, widthDp = 1024, heightDp = 768)
@Composable
private fun NetSkanTwoPanePreview() {
    NetSkanTheme(darkTheme = true) {
        NetSkanApp(
            viewModel = rememberPreviewViewModel(),
            onRequestPermissions = {},
            onOpenAppSettings = {},
            initialSelectedHostId = "pve-1"
        )
    }
}
