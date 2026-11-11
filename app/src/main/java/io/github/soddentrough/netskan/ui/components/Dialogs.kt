package io.github.soddentrough.netskan.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.soddentrough.netskan.model.MacAddress
import io.github.soddentrough.netskan.model.NetworkInfo
import io.github.soddentrough.netskan.model.ScanScope
import io.github.soddentrough.netskan.ui.icons.NetSkanSymbols
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors
import java.text.NumberFormat

/**
 * Prompts the user before sweeping networks larger than /23 (> 510 usable addresses),
 * never silently truncating or misreporting CIDR host counts.
 */
@Composable
fun LargeSubnetWarningDialog(
    networkInfo: NetworkInfo,
    onSelectScope: (ScanScope) -> Unit,
    onDismiss: () -> Unit
) {
    val formattedCount = remember(networkInfo.usableHostCount) {
        NumberFormat.getIntegerInstance().format(networkInfo.usableHostCount)
    }
    val warnColor = LocalNetSkanColors.current.warningAccent

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = NetSkanSymbols.Warning,
                contentDescription = null,
                tint = warnColor,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = "Large Network Detected (/${networkInfo.prefixLength})",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${networkInfo.cidrDisplay} contains $formattedCount usable IPv4 addresses (larger than a /23 subnet).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "• Local /24 Neighborhood (~1.5s): Scans the 254 addresses around ${networkInfo.localIp}, plus Gateway & saved devices.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "• Full /${networkInfo.prefixLength} Sweep: Probes up to ${minOf(networkInfo.usableHostCount, 65_534L)} addresses across the entire subnet.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = { onSelectScope(ScanScope.LOCAL_NEIGHBORHOOD_24) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Scan Local /24 Neighborhood (Recommended)")
                }
                OutlinedButton(
                    onClick = { onSelectScope(ScanScope.FULL_SUBNET) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Scan Full /${networkInfo.prefixLength} ($formattedCount hosts)")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun ManualMacDialog(
    initialMac: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var macInput by remember { mutableStateOf(initialMac ?: "") }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign Hardware MAC") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "Android restricts /proc/net/arp reads for privacy. Saving a MAC persists locally across restarts, unlocking offline Wake-on-LAN and IEEE OUI vendor lookup.",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                OutlinedTextField(
                    value = macInput,
                    onValueChange = {
                        macInput = it
                        isError = false
                    },
                    label = { Text("MAC Address") },
                    placeholder = { Text("00:11:22:33:44:55") },
                    isError = isError,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                if (isError) {
                    Text(
                        text = "Enter 12 valid hexadecimal digits (e.g. AA:BB:CC:DD:EE:FF).",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = MacAddress.parse(macInput)
                    if (parsed != null) {
                        onSave(parsed.format())
                        onDismiss()
                    } else {
                        isError = true
                    }
                }
            ) {
                Text("Save & Pin")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun DeviceNotesDialog(
    initialNotes: String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var notesInput by remember(initialNotes) { mutableStateOf(initialNotes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Asset Notes & Tag") },
        text = {
            OutlinedTextField(
                value = notesInput,
                onValueChange = { notesInput = it },
                label = { Text("Persistent Device Notes") },
                placeholder = { Text("e.g. Rack 2 Proxmox Node, Living Room Apple TV...") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(notesInput)
                    onDismiss()
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
