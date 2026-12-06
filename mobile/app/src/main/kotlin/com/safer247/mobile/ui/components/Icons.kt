package com.safer247.mobile.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The few icons the app uses, drawn as 24 x 24 outlines (2 dp round strokes). The path strings are
 * the same SVG paths as the Design canvas, so the phone and the design match, and no icon library
 * is needed for these shapes.
 */
object SaferIcons {
    val ChevronRight by lazy { icon("ChevronRight", "M9 6l6 6-6 6") }
    val ChevronLeft by lazy { icon("ChevronLeft", "M15 6l-6 6 6 6") }
    val Check by lazy { icon("Check", "M5 12l4.5 4.5L19 7", strokeWidth = 2.6f) }
    val Lock by lazy {
        icon("Lock", "M7 11h10a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2z", "M8 11V8a4 4 0 0 1 8 0v3")
    }
    val AlertCircle by lazy {
        icon("AlertCircle", "M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 7.5v5.5M12 16.5h.01", strokeWidth = 2.2f)
    }
    val Warning by lazy { icon("Warning", "M12 3l10 18H2L12 3z", "M12 10v4.5M12 17.5h.01", strokeWidth = 2.2f) }
    val CameraOff by lazy {
        icon(
            "CameraOff",
            "M3 7h4l2-3h6l2 3h4v12H3z",
            "M8.5 13a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0",
            "M4 3l16 18",
            strokeWidth = 1.8f
        )
    }
    val QrCode by lazy {
        icon(
            "QrCode",
            "M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z",
            "M15 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z",
            "M4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1z",
            "M14 14h3v3h-3zM21 14v.01M14 21h.01M17.5 21H21v-3.5"
        )
    }
    val Feed by lazy { icon("Feed", "M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01") }
    val Beacon by lazy {
        icon(
            "Beacon",
            "M10.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0-3.6 0",
            "M7.8 7.8a6 6 0 0 0 0 8.4M16.2 7.8a6 6 0 0 1 0 8.4M4.9 4.9a10 10 0 0 0 0 14.2M19.1 4.9a10 10 0 0 1 0 14.2"
        )
    }
    // Incident types (New Report). Same paths as the Design canvas (option A, six bands).
    val Fire by lazy {
        icon("Fire", "M12 3c.8 3 4.5 5 4.5 9.2a4.5 4.5 0 0 1-9 0c0-1.6.7-2.8 1.7-3.8.3 1.3 1 2 1.7 2.3C10.6 8.3 10.8 5.4 12 3z")
    }
    val Flood by lazy {
        icon(
            "Flood",
            "M2 7.5c2.2 0 2.2-1.6 5-1.6s2.8 1.6 5 1.6 2.8-1.6 5-1.6 2.8 1.6 5 1.6",
            "M2 13c2.2 0 2.2-1.6 5-1.6s2.8 1.6 5 1.6 2.8-1.6 5-1.6 2.8 1.6 5 1.6",
            "M2 18.5c2.2 0 2.2-1.6 5-1.6s2.8 1.6 5 1.6 2.8-1.6 5-1.6 2.8 1.6 5 1.6"
        )
    }
    val Car by lazy {
        icon(
            "Car",
            "M3 15l1.8-5a2 2 0 0 1 1.9-1.4h10.6a2 2 0 0 1 1.9 1.4L21 15v4H3z",
            "M5.9 19a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0",
            "M14.9 19a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0"
        )
    }
    val Cross by lazy { icon("Cross", "M9 3h6v6h6v6h-6v6H9v-6H3V9h6z") }
    val Hill by lazy { icon("Hill", "M2 20l7-12 4 6 3-4 6 10z") }
    val Dots by lazy { icon("Dots", "M5 12h.01M12 12h.01M19 12h.01", strokeWidth = 3.6f) }

    /** The icon for a report type tile; any name that is not one of the five baseline types gets [Dots]. */
    fun forIncidentType(typeName: String): ImageVector = when (typeName.lowercase()) {
        "fire" -> Fire
        "flood" -> Flood
        "vehicular accident" -> Car
        "medical" -> Cross
        "landslide" -> Hill
        else -> Dots
    }

    val Setup by lazy {
        icon(
            "Setup",
            "M4 7h9M19 7h1M4 17h1M11 17h9",
            "M13.8 7a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0",
            "M5.8 17a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0",
            strokeWidth = 2.2f
        )
    }
}

private fun icon(name: String, vararg paths: String, strokeWidth: Float = 2f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { d ->
            addPath(
                pathData = addPathNodes(d),
                stroke = SolidColor(Color.Black), // replaced by the tint at the call site
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
    }.build()

/** A decorative icon. Screens put the meaning in the text next to it, so it has no description. */
@Composable
fun SaferIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = modifier.size(size))
}
