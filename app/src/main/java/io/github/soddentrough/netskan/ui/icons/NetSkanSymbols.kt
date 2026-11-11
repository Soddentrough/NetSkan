package io.github.soddentrough.netskan.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight, zero-bloat Material Symbols vector icons replacing the deprecated
 * `androidx.compose.material:material-icons-extended` monolithic dependency.
 */
object NetSkanSymbols {

    private inline fun symbol(
        name: String,
        autoMirror: Boolean = false,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }.build()

    val Radar: ImageVector by lazy {
        symbol("Radar") {
            moveTo(12f, 2f)
            arcToRelative(10f, 10f, 0f, true, false, 10f, 10f)
            arcToRelative(10f, 10f, 0f, false, false, -10f, -10f)
            close()
            moveTo(12f, 20f)
            arcToRelative(8f, 8f, 0f, true, true, 8f, -8f)
            arcToRelative(8f, 8f, 0f, false, true, -8f, 8f)
            close()
            moveTo(12f, 6f)
            arcToRelative(6f, 6f, 0f, true, false, 6f, 6f)
            arcToRelative(6f, 6f, 0f, false, false, -6f, -6f)
            close()
            moveTo(12f, 16f)
            arcToRelative(4f, 4f, 0f, true, true, 4f, -4f)
            arcToRelative(4f, 4f, 0f, false, true, -4f, 4f)
            close()
            moveTo(12f, 10.2f)
            arcToRelative(1.8f, 1.8f, 0f, true, false, 1.8f, 1.8f)
            lineTo(18.5f, 7.3f)
            lineTo(17.1f, 5.9f)
            lineTo(13.1f, 9.9f)
            arcTo(1.8f, 1.8f, 0f, false, false, 12f, 10.2f)
            close()
        }
    }

    val Search: ImageVector by lazy {
        symbol("Search") {
            moveTo(15.5f, 14f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            arcToRelative(6.5f, 6.5f, 0f, true, false, -0.7f, 0.7f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(5f, 4.99f)
            lineTo(20.49f, 19f)
            close()
            moveTo(9.5f, 14f)
            arcTo(4.5f, 4.5f, 0f, true, true, 14f, 9.5f)
            arcTo(4.5f, 4.5f, 0f, false, true, 9.5f, 14f)
            close()
        }
    }

    val Close: ImageVector by lazy {
        symbol("Close") {
            moveTo(19f, 6.41f)
            lineTo(17.59f, 5f)
            lineTo(12f, 10.59f)
            lineTo(6.41f, 5f)
            lineTo(5f, 6.41f)
            lineTo(10.59f, 12f)
            lineTo(5f, 17.59f)
            lineTo(6.41f, 19f)
            lineTo(12f, 13.41f)
            lineTo(17.59f, 19f)
            lineTo(19f, 17.59f)
            lineTo(13.41f, 12f)
            close()
        }
    }

    val ArrowBack: ImageVector by lazy {
        symbol("ArrowBack", autoMirror = true) {
            moveTo(20f, 11f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12f, 4f)
            lineToRelative(-8f, 8f)
            lineToRelative(8f, 8f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13f)
            horizontalLineTo(20f)
            close()
        }
    }

    val ArrowDropDown: ImageVector by lazy {
        symbol("ArrowDropDown") {
            moveTo(7f, 10f)
            lineToRelative(5f, 5f)
            lineToRelative(5f, -5f)
            close()
        }
    }

    val Share: ImageVector by lazy {
        symbol("Share") {
            moveTo(18f, 16.08f)
            curveToRelative(-0.76f, 0f, -1.44f, 0.3f, -1.96f, 0.77f)
            lineTo(8.91f, 12.7f)
            curveToRelative(0.05f, -0.23f, 0.09f, -0.46f, 0.09f, -0.7f)
            reflectiveCurveToRelative(-0.04f, -0.47f, -0.09f, -0.7f)
            lineToRelative(7.05f, -4.11f)
            curveToRelative(0.54f, 0.5f, 1.25f, 0.81f, 2.04f, 0.81f)
            arcToRelative(3f, 3f, 0f, true, false, -2.88f, -3.84f)
            lineTo(8.04f, 8.28f)
            arcToRelative(3f, 3f, 0f, true, false, 0f, 7.44f)
            lineToRelative(7.12f, 4.16f)
            arcTo(2.99f, 2.99f, 0f, true, false, 18f, 16.08f)
            close()
        }
    }

    val Stop: ImageVector by lazy {
        symbol("Stop") {
            moveTo(6f, 6f)
            horizontalLineToRelative(12f)
            verticalLineToRelative(12f)
            horizontalLineTo(6f)
            close()
        }
    }

    val Refresh: ImageVector by lazy {
        symbol("Refresh") {
            moveTo(17.65f, 6.35f)
            arcTo(7.96f, 7.96f, 0f, false, false, 12f, 4f)
            arcToRelative(8f, 8f, 0f, true, false, 7.73f, 10f)
            horizontalLineToRelative(-2.08f)
            arcTo(6f, 6f, 0f, true, true, 12f, 6f)
            curveToRelative(1.66f, 0f, 3.14f, 0.69f, 4.22f, 1.78f)
            lineTo(13f, 11f)
            horizontalLineToRelative(7f)
            verticalLineTo(4f)
            close()
        }
    }

    val Wifi: ImageVector by lazy {
        symbol("Wifi") {
            moveTo(1f, 9f)
            lineToRelative(2f, 2f)
            curveToRelative(4.97f, -4.97f, 13.03f, -4.97f, 18f, 0f)
            lineToRelative(2f, -2f)
            curveTo(16.93f, 2.93f, 7.08f, 2.93f, 1f, 9f)
            close()
            moveTo(9f, 17f)
            lineToRelative(3f, 3f)
            lineToRelative(3f, -3f)
            curveToRelative(-1.65f, -1.66f, -4.34f, -1.66f, -6f, 0f)
            close()
            moveTo(5f, 13f)
            lineToRelative(2f, 2f)
            curveToRelative(2.76f, -2.76f, 7.24f, -2.76f, 10f, 0f)
            lineToRelative(2f, -2f)
            curveTo(15.14f, 9.14f, 8.87f, 9.14f, 5f, 13f)
            close()
        }
    }

    val WifiOff: ImageVector by lazy {
        symbol("WifiOff") {
            moveTo(22.99f, 9f)
            curveTo(19.15f, 5.16f, 13.8f, 3.76f, 8.84f, 4.78f)
            lineToRelative(2.52f, 2.52f)
            curveToRelative(3.47f, -0.17f, 6.99f, 1.05f, 9.63f, 3.7f)
            close()
            moveTo(1f, 4.27f)
            lineToRelative(2.28f, 2.28f)
            curveTo(2.43f, 7.26f, 1.67f, 8.08f, 1f, 9f)
            lineToRelative(2f, 2f)
            curveToRelative(0.64f, -0.64f, 1.33f, -1.19f, 2.07f, -1.66f)
            lineToRelative(2.26f, 2.26f)
            curveTo(6.47f, 12.01f, 5.68f, 12.46f, 5f, 13f)
            lineToRelative(2f, 2f)
            curveToRelative(0.68f, -0.68f, 1.51f, -1.14f, 2.39f, -1.38f)
            lineTo(11.77f, 16f)
            horizontalLineTo(9f)
            lineToRelative(3f, 3f)
            lineToRelative(2.29f, -2.29f)
            lineTo(18.73f, 21f)
            lineTo(20f, 19.73f)
            lineTo(2.27f, 3f)
            close()
        }
    }

    val Ethernet: ImageVector by lazy {
        symbol("Ethernet") {
            moveTo(13f, 22f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(-7f)
            horizontalLineToRelative(-3f)
            verticalLineToRelative(-4f)
            horizontalLineToRelative(-5f)
            verticalLineTo(9f)
            horizontalLineToRelative(3f)
            verticalLineTo(2f)
            horizontalLineTo(8f)
            verticalLineToRelative(7f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(2f)
            horizontalLineTo(6f)
            verticalLineToRelative(4f)
            horizontalLineTo(3f)
            verticalLineToRelative(7f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(-7f)
            horizontalLineTo(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-3f)
            close()
        }
    }

    val VpnLock: ImageVector by lazy {
        symbol("VpnLock") {
            moveTo(12f, 1f)
            lineTo(3f, 5f)
            verticalLineToRelative(6f)
            curveToRelative(0f, 5.55f, 3.84f, 10.74f, 9f, 12f)
            curveToRelative(5.16f, -1.26f, 9f, -6.45f, 9f, -12f)
            verticalLineTo(5f)
            close()
            moveTo(15f, 16f)
            horizontalLineTo(9f)
            verticalLineToRelative(-4f)
            horizontalLineToRelative(1f)
            verticalLineToRelative(-1f)
            arcToRelative(2f, 2f, 0f, true, true, 4f, 0f)
            verticalLineToRelative(1f)
            horizontalLineToRelative(1f)
            close()
        }
    }

    val Cellular: ImageVector by lazy {
        symbol("Cellular") {
            moveTo(17f, 4f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(16f)
            horizontalLineToRelative(-3f)
            close()
            moveTo(5f, 14f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(6f)
            horizontalLineTo(5f)
            close()
            moveTo(11f, 9f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(11f)
            horizontalLineToRelative(-3f)
            close()
        }
    }

    val Router: ImageVector by lazy {
        symbol("Router") {
            moveTo(19f, 13f)
            horizontalLineToRelative(-2f)
            verticalLineTo(9f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(4f)
            horizontalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(4f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(14f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineToRelative(-4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(8f, 18f)
            horizontalLineTo(6f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(2f)
            close()
            moveTo(11.5f, 18f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(2f)
            close()
            moveTo(15f, 18f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(2f)
            close()
        }
    }

    val Workstation: ImageVector by lazy {
        symbol("Workstation") {
            moveTo(20f, 18f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(10f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineTo(0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(24f)
            verticalLineToRelative(-2f)
            close()
            moveTo(4f, 6f)
            horizontalLineToRelative(16f)
            verticalLineToRelative(10f)
            horizontalLineTo(4f)
            close()
        }
    }

    val Laptop: ImageVector by lazy {
        symbol("Laptop") {
            moveTo(20f, 18f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(11f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineTo(0f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(20f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            close()
            moveTo(4f, 5f)
            horizontalLineToRelative(16f)
            verticalLineToRelative(11f)
            horizontalLineTo(4f)
            close()
        }
    }

    val Smartphone: ImageVector by lazy {
        symbol("Smartphone") {
            moveTo(17f, 1.01f)
            lineTo(7f, 1f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(18f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(10f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(3f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -1.99f)
            close()
            moveTo(17f, 19f)
            horizontalLineTo(7f)
            verticalLineTo(5f)
            horizontalLineToRelative(10f)
            close()
        }
    }

    val Tv: ImageVector by lazy {
        symbol("Tv") {
            moveTo(21f, 3f)
            horizontalLineTo(3f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(12f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(5f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(5f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(21f, 17f)
            horizontalLineTo(3f)
            verticalLineTo(5f)
            horizontalLineToRelative(18f)
            close()
        }
    }

    val Speaker: ImageVector by lazy {
        symbol("Speaker") {
            moveTo(17f, 2f)
            horizontalLineTo(7f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(16f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(10f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(12f, 6f)
            arcToRelative(2f, 2f, 0f, true, true, -2f, 2f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
            close()
            moveTo(12f, 19f)
            arcToRelative(4f, 4f, 0f, true, true, 4f, -4f)
            arcToRelative(4f, 4f, 0f, false, true, -4f, 4f)
            close()
        }
    }

    val Printer: ImageVector by lazy {
        symbol("Printer") {
            moveTo(19f, 8f)
            horizontalLineTo(5f)
            arcToRelative(3f, 3f, 0f, false, false, -3f, 3f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(4f)
            verticalLineToRelative(4f)
            horizontalLineToRelative(12f)
            verticalLineToRelative(-4f)
            horizontalLineToRelative(4f)
            verticalLineToRelative(-6f)
            arcToRelative(3f, 3f, 0f, false, false, -3f, -3f)
            close()
            moveTo(16f, 19f)
            horizontalLineTo(8f)
            verticalLineToRelative(-5f)
            horizontalLineToRelative(8f)
            close()
            moveTo(18f, 3f)
            horizontalLineTo(6f)
            verticalLineToRelative(4f)
            horizontalLineToRelative(12f)
            close()
        }
    }

    val Storage: ImageVector by lazy {
        symbol("Storage") {
            moveTo(2f, 20f)
            horizontalLineToRelative(20f)
            verticalLineToRelative(-4f)
            horizontalLineTo(2f)
            close()
            moveTo(4f, 17f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineTo(4f)
            close()
            moveTo(2f, 4f)
            verticalLineToRelative(4f)
            horizontalLineToRelative(20f)
            verticalLineTo(4f)
            close()
            moveTo(6f, 7f)
            horizontalLineTo(4f)
            verticalLineTo(5f)
            horizontalLineToRelative(2f)
            close()
            moveTo(2f, 14f)
            horizontalLineToRelative(20f)
            verticalLineToRelative(-4f)
            horizontalLineTo(2f)
            close()
            moveTo(4f, 11f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineTo(4f)
            close()
        }
    }

    val Sensors: ImageVector by lazy {
        symbol("Sensors") {
            moveTo(12f, 9f)
            arcToRelative(3f, 3f, 0f, true, false, 3f, 3f)
            arcToRelative(3f, 3f, 0f, false, false, -3f, -3f)
            close()
            moveTo(7.76f, 16.24f)
            lineToRelative(-1.42f, 1.42f)
            arcToRelative(8f, 8f, 0f, false, true, 0f, -11.32f)
            lineToRelative(1.42f, 1.42f)
            arcToRelative(6f, 6f, 0f, false, false, 0f, 8.48f)
            close()
            moveTo(17.66f, 6.34f)
            arcToRelative(8f, 8f, 0f, false, true, 0f, 11.32f)
            lineToRelative(-1.42f, -1.42f)
            arcToRelative(6f, 6f, 0f, false, false, 0f, -8.48f)
            close()
        }
    }

    val Server: ImageVector by lazy {
        symbol("Server") {
            moveTo(20f, 13f)
            horizontalLineTo(4f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, 1f)
            verticalLineToRelative(6f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, 1f)
            horizontalLineToRelative(16f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineToRelative(-6f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            close()
            moveTo(7f, 18f)
            arcToRelative(1f, 1f, 0f, true, true, 1f, -1f)
            arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
            close()
            moveTo(20f, 3f)
            horizontalLineTo(4f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, 1f)
            verticalLineToRelative(6f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, 1f)
            horizontalLineToRelative(16f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineTo(4f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            close()
            moveTo(7f, 8f)
            arcToRelative(1f, 1f, 0f, true, true, 1f, -1f)
            arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
            close()
        }
    }

    val Devices: ImageVector by lazy {
        symbol("Devices") {
            moveTo(4f, 6f)
            horizontalLineToRelative(18f)
            verticalLineTo(4f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(11f)
            horizontalLineTo(0f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(14f)
            verticalLineToRelative(-3f)
            horizontalLineTo(4f)
            close()
            moveTo(23f, 8f)
            horizontalLineToRelative(-6f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, 1f)
            verticalLineToRelative(10f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, 1f)
            horizontalLineToRelative(6f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineTo(9f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            close()
            moveTo(22f, 17f)
            horizontalLineToRelative(-4f)
            verticalLineToRelative(-7f)
            horizontalLineToRelative(4f)
            close()
        }
    }

    val Bolt: ImageVector by lazy {
        symbol("Bolt") {
            moveTo(11f, 21f)
            horizontalLineToRelative(-1f)
            lineToRelative(1f, -7f)
            horizontalLineTo(7.5f)
            curveToRelative(-0.88f, 0f, -0.33f, -0.75f, -0.31f, -0.78f)
            lineTo(13f, 3f)
            horizontalLineToRelative(1f)
            lineToRelative(-1f, 7f)
            horizontalLineToRelative(3.51f)
            curveToRelative(0.4f, 0f, 0.62f, 0.19f, 0.4f, 0.66f)
            close()
        }
    }

    val Speed: ImageVector by lazy {
        symbol("Speed") {
            moveTo(20.38f, 8.57f)
            lineToRelative(-1.23f, 1.85f)
            arcToRelative(8f, 8f, 0f, false, true, -0.22f, 7.58f)
            horizontalLineTo(5.07f)
            arcTo(8f, 8f, 0f, false, true, 15.58f, 6.85f)
            lineToRelative(1.85f, -1.23f)
            arcTo(10f, 10f, 0f, false, false, 3.35f, 19f)
            arcToRelative(2f, 2f, 0f, false, false, 1.72f, 1f)
            horizontalLineToRelative(13.85f)
            arcToRelative(2f, 2f, 0f, false, false, 1.74f, -1f)
            arcToRelative(10f, 10f, 0f, false, false, -0.27f, -10.44f)
            close()
            moveTo(10.59f, 15.41f)
            arcToRelative(2f, 2f, 0f, false, false, 2.83f, 0f)
            lineToRelative(5.66f, -8.49f)
            lineToRelative(-8.49f, 5.66f)
            arcToRelative(2f, 2f, 0f, false, false, 0f, 2.83f)
            close()
        }
    }

    val Edit: ImageVector by lazy {
        symbol("Edit") {
            moveTo(3f, 17.25f)
            verticalLineTo(21f)
            horizontalLineToRelative(3.75f)
            lineTo(17.81f, 9.94f)
            lineToRelative(-3.75f, -3.75f)
            close()
            moveTo(20.71f, 7.04f)
            arcToRelative(1f, 1f, 0f, false, false, 0f, -1.41f)
            lineToRelative(-2.34f, -2.34f)
            arcToRelative(1f, 1f, 0f, false, false, -1.41f, 0f)
            lineToRelative(-1.83f, 1.83f)
            lineToRelative(3.75f, 3.75f)
            close()
        }
    }

    val Note: ImageVector by lazy {
        symbol("Note") {
            moveTo(3f, 10f)
            horizontalLineToRelative(11f)
            verticalLineToRelative(2f)
            horizontalLineTo(3f)
            close()
            moveTo(3f, 6f)
            horizontalLineToRelative(11f)
            verticalLineToRelative(2f)
            horizontalLineTo(3f)
            close()
            moveTo(3f, 14f)
            horizontalLineToRelative(7f)
            verticalLineToRelative(2f)
            horizontalLineTo(3f)
            close()
            moveTo(19f, 13f)
            lineToRelative(2f, 2f)
            lineToRelative(-5.5f, 5.5f)
            horizontalLineTo(13.5f)
            verticalLineToRelative(-2f)
            close()
        }
    }

    val Pin: ImageVector by lazy {
        symbol("Pin") {
            moveTo(16f, 9f)
            verticalLineTo(4f)
            horizontalLineToRelative(1f)
            verticalLineTo(2f)
            horizontalLineTo(7f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(1f)
            verticalLineToRelative(5f)
            curveToRelative(0f, 1.66f, -1.34f, 3f, -3f, 3f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(5.97f)
            verticalLineToRelative(7f)
            lineToRelative(1f, 1f)
            lineToRelative(1f, -1f)
            verticalLineToRelative(-7f)
            horizontalLineTo(19f)
            verticalLineToRelative(-2f)
            curveToRelative(-1.66f, 0f, -3f, -1.34f, -3f, -3f)
            close()
        }
    }

    val Delete: ImageVector by lazy {
        symbol("Delete") {
            moveTo(6f, 19f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(8f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(7f)
            horizontalLineTo(6f)
            close()
            moveTo(19f, 4f)
            horizontalLineToRelative(-3.5f)
            lineToRelative(-1f, -1f)
            horizontalLineToRelative(-5f)
            lineToRelative(-1f, 1f)
            horizontalLineTo(5f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(14f)
            close()
        }
    }

    val Copy: ImageVector by lazy {
        symbol("Copy") {
            moveTo(16f, 1f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(14f)
            horizontalLineToRelative(2f)
            verticalLineTo(3f)
            horizontalLineToRelative(12f)
            close()
            moveTo(19f, 5f)
            horizontalLineTo(8f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(14f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(11f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(7f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(19f, 21f)
            horizontalLineTo(8f)
            verticalLineTo(7f)
            horizontalLineToRelative(11f)
            close()
        }
    }

    val Lock: ImageVector by lazy {
        symbol("Lock") {
            moveTo(18f, 8f)
            horizontalLineToRelative(-1f)
            verticalLineTo(6f)
            arcToRelative(5f, 5f, 0f, false, false, -10f, 0f)
            verticalLineToRelative(2f)
            horizontalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(10f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(12f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(10f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(9f, 6f)
            arcToRelative(3f, 3f, 0f, false, true, 6f, 0f)
            verticalLineToRelative(2f)
            horizontalLineTo(9f)
            close()
        }
    }

    val Warning: ImageVector by lazy {
        symbol("Warning") {
            moveTo(1f, 21f)
            horizontalLineToRelative(22f)
            lineTo(12f, 2f)
            close()
            moveTo(13f, 18f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(2f)
            close()
            moveTo(13f, 14f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(-4f)
            horizontalLineToRelative(2f)
            close()
        }
    }

    val Globe: ImageVector by lazy {
        symbol("Globe") {
            moveTo(12f, 2f)
            arcToRelative(10f, 10f, 0f, true, false, 10f, 10f)
            arcTo(10f, 10f, 0f, false, false, 12f, 2f)
            close()
            moveTo(11f, 19.93f)
            arcTo(8f, 8f, 0f, false, true, 4.07f, 13f)
            horizontalLineTo(7f)
            verticalLineToRelative(2f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            verticalLineToRelative(1f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 1.93f)
            close()
            moveTo(17.9f, 17.39f)
            arcTo(2f, 2f, 0f, false, false, 16f, 16f)
            horizontalLineToRelative(-1f)
            verticalLineToRelative(-3f)
            arcToRelative(1f, 1f, 0f, false, false, -1f, -1f)
            horizontalLineTo(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(2f)
            arcToRelative(1f, 1f, 0f, false, false, 1f, -1f)
            verticalLineTo(7f)
            horizontalLineToRelative(2f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineToRelative(-0.41f)
            arcToRelative(8f, 8f, 0f, false, true, 2.9f, 12.8f)
            close()
        }
    }

    val Terminal: ImageVector by lazy {
        symbol("Terminal") {
            moveTo(20f, 4f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(12f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(16f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(20f, 18f)
            horizontalLineTo(4f)
            verticalLineTo(8f)
            horizontalLineToRelative(16f)
            close()
            moveTo(7.5f, 17f)
            lineToRelative(-1.41f, -1.41f)
            lineTo(8.67f, 13f)
            lineToRelative(-2.58f, -2.59f)
            lineTo(7.5f, 9f)
            lineToRelative(4f, 4f)
            close()
            moveTo(12f, 15f)
            horizontalLineToRelative(6f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-6f)
            close()
        }
    }

    val Folder: ImageVector by lazy {
        symbol("Folder") {
            moveTo(10f, 4f)
            horizontalLineTo(4f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(12f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(16f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(8f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            horizontalLineToRelative(-8f)
            close()
        }
    }

    val Document: ImageVector by lazy {
        symbol("Document") {
            moveTo(14f, 2f)
            horizontalLineTo(6f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(16f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(12f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(8f)
            close()
            moveTo(16f, 18f)
            horizontalLineTo(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(8f)
            close()
            moveTo(16f, 14f)
            horizontalLineTo(8f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(8f)
            close()
            moveTo(13f, 9f)
            verticalLineTo(3.5f)
            lineTo(18.5f, 9f)
            close()
        }
    }

    val Code: ImageVector by lazy {
        symbol("Code") {
            moveTo(9.4f, 16.6f)
            lineTo(4.8f, 12f)
            lineToRelative(4.6f, -4.6f)
            lineTo(8f, 6f)
            lineToRelative(-6f, 6f)
            lineToRelative(6f, 6f)
            close()
            moveTo(14.6f, 16.6f)
            lineToRelative(4.6f, -4.6f)
            lineToRelative(-4.6f, -4.6f)
            lineTo(16f, 6f)
            lineToRelative(6f, 6f)
            lineToRelative(-6f, 6f)
            close()
        }
    }

    val Table: ImageVector by lazy {
        symbol("Table") {
            moveTo(19f, 3f)
            horizontalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
            verticalLineToRelative(14f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
            horizontalLineToRelative(14f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
            verticalLineTo(5f)
            arcToRelative(2f, 2f, 0f, false, false, -2f, -2f)
            close()
            moveTo(9f, 19f)
            horizontalLineTo(5f)
            verticalLineToRelative(-9f)
            horizontalLineToRelative(4f)
            close()
            moveTo(19f, 19f)
            horizontalLineToRelative(-8f)
            verticalLineToRelative(-9f)
            horizontalLineToRelative(8f)
            close()
            moveTo(19f, 8f)
            horizontalLineTo(5f)
            verticalLineTo(5f)
            horizontalLineToRelative(14f)
            close()
        }
    }

    val CellTower: ImageVector by lazy {
        symbol("CellTower") {
            moveTo(7.3f, 14.7f)
            lineToRelative(1.2f, -1.2f)
            arcToRelative(5f, 5f, 0f, true, true, 7f, 0f)
            lineToRelative(1.2f, 1.2f)
            arcToRelative(6.7f, 6.7f, 0f, true, false, -9.4f, 0f)
            close()
            moveTo(12f, 11f)
            lineTo(8.5f, 22f)
            horizontalLineToRelative(2.1f)
            lineToRelative(0.6f, -2f)
            horizontalLineToRelative(1.6f)
            lineToRelative(0.6f, 2f)
            horizontalLineToRelative(2.1f)
            close()
        }
    }

    val FilterOff: ImageVector by lazy {
        symbol("FilterOff") {
            moveTo(10.83f, 8f)
            horizontalLineTo(21f)
            verticalLineTo(6f)
            horizontalLineTo(8.83f)
            close()
            moveTo(15.83f, 13f)
            horizontalLineTo(18f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(-4.17f)
            close()
            moveTo(14f, 16.83f)
            verticalLineTo(18f)
            horizontalLineToRelative(-4f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(3.17f)
            lineTo(2.81f, 5.64f)
            lineTo(4.22f, 4.22f)
            lineToRelative(15.56f, 15.56f)
            lineToRelative(-1.41f, 1.41f)
            close()
        }
    }

    val Shield: ImageVector by lazy {
        symbol("Shield") {
            moveTo(12f, 1f)
            lineTo(3f, 5f)
            verticalLineToRelative(6f)
            curveToRelative(0f, 5.55f, 3.84f, 10.74f, 9f, 12f)
            curveToRelative(5.16f, -1.26f, 9f, -6.45f, 9f, -12f)
            verticalLineTo(5f)
            close()
            moveTo(10f, 17f)
            lineToRelative(-4f, -4f)
            lineToRelative(1.41f, -1.41f)
            lineTo(10f, 14.17f)
            lineToRelative(6.59f, -6.59f)
            lineTo(18f, 9f)
            close()
        }
    }

    val Gamepad: ImageVector by lazy {
        symbol("Gamepad") {
            moveTo(21f, 6f)
            horizontalLineTo(3f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(8f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(18f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(8f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(11f, 13f)
            horizontalLineTo(8f)
            verticalLineToRelative(3f)
            horizontalLineTo(6f)
            verticalLineToRelative(-3f)
            horizontalLineTo(3f)
            verticalLineToRelative(-2f)
            horizontalLineToRelative(3f)
            verticalLineTo(8f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(2f)
            close()
            moveTo(15.5f, 15f)
            curveToRelative(-0.83f, 0f, -1.5f, -0.67f, -1.5f, -1.5f)
            reflectiveCurveToRelative(0.67f, -1.5f, 1.5f, -1.5f)
            reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
            reflectiveCurveToRelative(-0.67f, 1.5f, -1.5f, 1.5f)
            close()
            moveTo(19.5f, 12f)
            curveToRelative(-0.83f, 0f, -1.5f, -0.67f, -1.5f, -1.5f)
            reflectiveCurveToRelative(0.67f, -1.5f, 1.5f, -1.5f)
            reflectiveCurveToRelative(1.5f, 0.67f, 1.5f, 1.5f)
            reflectiveCurveToRelative(-0.67f, 1.5f, -1.5f, 1.5f)
            close()
        }
    }
}
