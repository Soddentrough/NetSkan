package io.github.soddentrough.netskan.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.soddentrough.netskan.model.DeviceCategory
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.ui.icons.NetSkanSymbols
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors

fun DeviceCategory.iconVector(): ImageVector = when (this) {
    DeviceCategory.ROUTER -> NetSkanSymbols.Router
    DeviceCategory.DESKTOP -> NetSkanSymbols.Workstation
    DeviceCategory.LAPTOP -> NetSkanSymbols.Laptop
    DeviceCategory.MOBILE -> NetSkanSymbols.Smartphone
    DeviceCategory.SMART_TV -> NetSkanSymbols.Tv
    DeviceCategory.CONSOLE -> NetSkanSymbols.Gamepad
    DeviceCategory.AUDIO -> NetSkanSymbols.Speaker
    DeviceCategory.PRINTER -> NetSkanSymbols.Printer
    DeviceCategory.NAS -> NetSkanSymbols.Storage
    DeviceCategory.IOT -> NetSkanSymbols.Sensors
    DeviceCategory.SERVER -> NetSkanSymbols.Server
    DeviceCategory.GENERIC -> NetSkanSymbols.Devices
}

@Composable
fun HostItem(
    host: Host,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false
) {
    val extColors = LocalNetSkanColors.current
    val hasAlert = host.securityBadges.isNotEmpty()
    val borderBrush = if (isSelected) {
        Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary))
    } else if (hasAlert) {
        Brush.linearGradient(listOf(extColors.warningAccent.copy(alpha = 0.7f), MaterialTheme.colorScheme.error.copy(alpha = 0.6f)))
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = if (host.isReachable) 0.42f else 0.16f),
                MaterialTheme.colorScheme.secondary.copy(alpha = if (host.isReachable) 0.36f else 0.14f)
            )
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (host.isReachable) 3.dp else 1.dp),
        border = BorderStroke(if (isSelected) 1.8.dp else 1.dp, borderBrush)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 13.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (host.isReachable) {
                            Brush.linearGradient(
                                listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                            )
                        } else {
                            Brush.linearGradient(
                                listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = host.deviceCategory.iconVector(),
                    contentDescription = host.deviceCategory.label,
                    modifier = Modifier.size(25.dp),
                    tint = if (host.isReachable) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Spacer(modifier = Modifier.width(13.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.hostname ?: host.ip,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (host.isReachable) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (host.isPinned) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                            imageVector = NetSkanSymbols.Pin,
                            contentDescription = "Pinned Device",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (host.deviceCategory != DeviceCategory.GENERIC) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = host.deviceCategory.label.uppercase(),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.ip,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (host.openPorts.isNotEmpty()) {
                        Text(
                            text = " • ${host.openPorts.size} port${if (host.openPorts.size > 1) "s" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                val metaLine = listOfNotNull(
                    host.vendor,
                    host.displayModel,
                    host.os,
                    host.customNotes?.let { "Note: $it" }
                ).distinct().joinToString(" • ")

                if (metaLine.isNotEmpty()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (host.securityBadges.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        host.securityBadges.take(2).forEach { badge ->
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = extColors.warningAccent.copy(alpha = 0.16f),
                                border = BorderStroke(0.8.dp, extColors.warningAccent.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = badge.label,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = extColors.warningAccent,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                val statusDesc = if (host.isReachable) "Online" else "Offline"
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (host.isReachable) extColors.onlineDot else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        )
                        .semantics { contentDescription = statusDesc }
                )
                host.latencyMs?.let { rtt ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (rtt < 10f) "%.1fms".format(rtt) else "${rtt.toInt()}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
