package io.github.soddentrough.netskan.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.ui.theme.LocalNetSkanColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class RadarBlip(
    val hostId: String,
    val normalizedX: Float, // -1f..1f
    val normalizedY: Float, // -1f..1f
    val isGateway: Boolean,
    val hasAlert: Boolean
)

/**
 * GPU-accelerated Polar Topology Radar HUD:
 * - Static rings & crosshairs cached once in [drawWithCache].
 * - Rotating sweep beam rendered in a separate [graphicsLayer] (`rotationZ = angle`) so rotation
 *   is offloaded 100% to the GPU RenderThread with zero per-frame Shader allocations.
 * - Discovered reachable hosts are plotted by latency ring and deterministic azimuth; tapping a blip selects that host.
 */
@Composable
fun TopologyRadarHud(
    hosts: List<Host>,
    gatewayIp: String?,
    isScanning: Boolean,
    onSelectHost: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val alertColor = LocalNetSkanColors.current.warningAccent
    val onlineColor = LocalNetSkanColors.current.onlineDot

    val onlineHosts = remember(hosts) { hosts.filter { it.isReachable } }
    val blips = remember(onlineHosts, gatewayIp) {
        onlineHosts.mapIndexed { idx, host ->
            if (host.ip == gatewayIp) {
                RadarBlip(host.id, 0f, 0f, isGateway = true, hasAlert = host.securityBadges.isNotEmpty())
            } else {
                val rtt = host.latencyMs ?: 6f
                val ringRadius = when {
                    rtt < 2.0f -> 0.34f
                    rtt < 12.0f -> 0.62f
                    else -> 0.86f
                }
                // Golden-angle spiral distribution mixed with stable hash so nodes never overlap
                val angleRad = ((idx * 137.508 + (host.ip.hashCode() and 0xFF) * 0.35) % 360.0) * (PI / 180.0)
                RadarBlip(
                    hostId = host.id,
                    normalizedX = (cos(angleRad) * ringRadius).toFloat(),
                    normalizedY = (sin(angleRad) * ringRadius).toFloat(),
                    isGateway = false,
                    hasAlert = host.securityBadges.isNotEmpty()
                )
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            primaryColor.copy(alpha = 0.25f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(112.dp),
                contentAlignment = Alignment.Center
            ) {
                // Layer 1: Static concentric rings, crosshairs, and interactive host blips
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(blips) {
                            detectTapGestures { tapOffset ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val r = minOf(cx, cy)
                                val hitThresholdPx = 22.dp.toPx()
                                val hit = blips.minByOrNull { b ->
                                    val bx = cx + b.normalizedX * r
                                    val by = cy + b.normalizedY * r
                                    hypot(tapOffset.x - bx, tapOffset.y - by)
                                }?.takeIf { b ->
                                    val bx = cx + b.normalizedX * r
                                    val by = cy + b.normalizedY * r
                                    hypot(tapOffset.x - bx, tapOffset.y - by) <= hitThresholdPx
                                }
                                if (hit != null) onSelectHost(hit.hostId)
                            }
                        }
                        .drawWithCache {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val r = size.minDimension / 2f
                            val strokePx = 1.dp.toPx()

                            onDrawBehind {
                                drawCircle(primaryColor, radius = r * 0.34f, center = center, style = Stroke(strokePx), alpha = 0.22f)
                                drawCircle(primaryColor, radius = r * 0.66f, center = center, style = Stroke(strokePx), alpha = 0.18f)
                                drawCircle(primaryColor, radius = r, center = center, style = Stroke(strokePx), alpha = 0.28f)

                                drawLine(
                                    primaryColor.copy(alpha = 0.14f),
                                    Offset(center.x - r, center.y),
                                    Offset(center.x + r, center.y),
                                    strokePx
                                )
                                drawLine(
                                    primaryColor.copy(alpha = 0.14f),
                                    Offset(center.x, center.y - r),
                                    Offset(center.x, center.y + r),
                                    strokePx
                                )

                                for (b in blips) {
                                    val pos = Offset(center.x + b.normalizedX * r, center.y + b.normalizedY * r)
                                    val blipColor = when {
                                        b.isGateway -> secondaryColor
                                        b.hasAlert -> alertColor
                                        else -> onlineColor
                                    }
                                    drawCircle(blipColor.copy(alpha = 0.28f), radius = 6.dp.toPx(), center = pos)
                                    drawCircle(blipColor, radius = if (b.isGateway) 4.dp.toPx() else 3.dp.toPx(), center = pos)
                                }
                            }
                        }
                ) {}

                // Layer 2: GPU RenderThread-rotated radar sweep beam (only active while scanning)
                if (isScanning) {
                    GpuRadarSweepBeam(
                        color = primaryColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (isScanning) "ACTIVE TOPOLOGY SWEEP" else "SUBNET TOPOLOGY HUD",
                    style = MaterialTheme.typography.labelLarge,
                    color = primaryColor
                )
                Text(
                    text = "${onlineHosts.size} online • ${hosts.count { !it.isReachable }} offline/saved",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val alertCount = hosts.count { it.securityBadges.isNotEmpty() }
                val avgRtt = onlineHosts.mapNotNull { it.latencyMs }.takeIf { it.isNotEmpty() }?.average()
                Text(
                    text = buildString {
                        append("Avg RTT: ")
                        append(avgRtt?.let { "%.2f ms".format(it) } ?: "--")
                        if (alertCount > 0) append(" • $alertCount Alert${if (alertCount > 1) "s" else ""}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (alertCount > 0) alertColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Rings: <2ms / <12ms / >12ms • Tap node to inspect",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun GpuRadarSweepBeam(
    color: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "gpu_radar_sweep")
    val angle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beam_angle"
    )

    Spacer(
        modifier = modifier
            .graphicsLayer {
                rotationZ = angle
            }
            .drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension / 2f
                val sweepBrush = Brush.sweepGradient(
                    0f to Color.Transparent,
                    0.76f to Color.Transparent,
                    0.93f to color.copy(alpha = 0.24f),
                    1f to color.copy(alpha = 0.62f),
                    center = center
                )
                val beamWidth = 1.5.dp.toPx()

                onDrawBehind {
                    drawArc(
                        brush = sweepBrush,
                        startAngle = 270f,
                        sweepAngle = 90f,
                        useCenter = true
                    )
                    drawLine(
                        color = color.copy(alpha = 0.9f),
                        start = center,
                        end = Offset(center.x + radius, center.y),
                        strokeWidth = beamWidth
                    )
                }
            }
    )
}
