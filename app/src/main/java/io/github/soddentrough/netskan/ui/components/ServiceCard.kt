package io.github.soddentrough.netskan.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.soddentrough.netskan.model.ServiceInfo
import io.github.soddentrough.netskan.ui.icons.NetSkanSymbols
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors

@Composable
fun ServiceCard(service: ServiceInfo, hostIp: String) {
    val context = LocalContext.current
    val extColors = LocalNetSkanColors.current

    val actionIntent = remember(service.port, hostIp) {
        val uriString = when (service.port) {
            80, 631, 5000, 8080, 8000, 9000 -> "http://$hostIp:${service.port}"
            443, 8443 -> "https://$hostIp:${service.port}"
            22 -> "ssh://$hostIp:22"
            21 -> "ftp://$hostIp:21"
            23 -> "telnet://$hostIp:23"
            445 -> "smb://$hostIp"
            3389 -> "rdp://full%20address=s:$hostIp:3389"
            5900 -> "vnc://$hostIp:5900"
            else -> null
        }
        uriString?.let { Intent(Intent.ACTION_VIEW, it.toUri()) }
    }

    val actionIcon = when (service.port) {
        80, 443, 631, 5000, 8080, 8000, 8443, 9000 -> NetSkanSymbols.Globe
        22, 23 -> NetSkanSymbols.Terminal
        21, 445 -> NetSkanSymbols.Folder
        3389, 5900 -> NetSkanSymbols.Workstation
        else -> null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            1.dp,
            if (service.tlsVerified == false) {
                extColors.warningAccent.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = "${service.port}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Text(
                    text = service.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )

                if (service.version != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = service.version,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1
                        )
                    }
                }

                if (actionIntent != null && actionIcon != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            try {
                                val chooser = Intent.createChooser(actionIntent, "Open ${service.name}")
                                context.startActivity(chooser)
                            } catch (_: Exception) {
                                Toast.makeText(
                                    context,
                                    "No compatible client installed for ${service.name} (port ${service.port}).",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = actionIcon,
                            contentDescription = "Launch ${service.name}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (service.sslSubject != null || service.sslIssuer != null || service.tlsVerified != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (service.tlsVerified == false) NetSkanSymbols.Warning else NetSkanSymbols.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (service.tlsVerified == false) extColors.warningAccent else extColors.onlineDot
                    )
                    val tlsStatus = when (service.tlsVerified) {
                        true -> "CA Trusted"
                        false -> "Self-Signed / Untrusted"
                        null -> "TLS"
                    }
                    val certLine = listOfNotNull(
                        tlsStatus,
                        service.sslSubject,
                        service.sslIssuer?.let { "Issuer: $it" },
                        service.alpnProtocol?.let { "ALPN: $it" }
                    ).joinToString(" • ")

                    Text(
                        text = certLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (service.tlsVerified == false) extColors.warningAccent else MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (!service.banner.isNullOrBlank()) {
                Text(
                    text = service.banner,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3
                )
            }
        }
    }
}
