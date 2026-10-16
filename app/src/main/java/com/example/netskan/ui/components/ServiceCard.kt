package com.example.netskan.ui.components

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.example.netskan.ServiceInfo

@Composable
fun ServiceCard(service: ServiceInfo, hostIp: String) {
    val context = LocalContext.current
    val actionIntent = remember(service.port, hostIp) {
        val uriString = when (service.port) {
            80, 8080, 8000, 9000 -> "http://$hostIp:${service.port}"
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
        80, 443, 8080, 8000, 8443, 9000 -> Icons.Default.Language
        22, 23 -> Icons.Default.Terminal
        21, 445 -> Icons.Default.Folder
        3389, 5900 -> Icons.Default.DesktopWindows
        else -> null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${service.port}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = service.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )

                if (actionIntent != null && actionIcon != null) {
                    IconButton(
                        onClick = {
                            try {
                                val title = when (service.port) {
                                    22 -> "Open SSH Client"
                                    23 -> "Open Telnet Client"
                                    21 -> "Open FTP Client"
                                    445 -> "Open SMB Share"
                                    3389 -> "Open RDP Client"
                                    5900 -> "Open VNC Client"
                                    else -> "Open with..."
                                }
                                val chooser = Intent.createChooser(actionIntent, title)
                                context.startActivity(chooser)
                            } catch (_: Exception) {
                                val msg = when (service.port) {
                                    22 -> "No SSH client found (e.g. Termius or JuiceSSH)."
                                    21, 445 -> "No SMB/FTP file manager found."
                                    3389 -> "No RDP client found (e.g. Microsoft Remote Desktop)."
                                    5900 -> "No VNC client found."
                                    else -> "No app found to handle this protocol"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = actionIcon,
                            contentDescription = "Open Action",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (service.version != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = service.version,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (service.sslSubject != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = service.sslSubject,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (service.banner != null && service.banner != "Port Open" && !service.banner.startsWith("HTTPS (")) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = service.banner,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}
