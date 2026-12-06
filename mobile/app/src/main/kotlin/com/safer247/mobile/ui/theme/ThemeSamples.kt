package com.safer247.mobile.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * Throwaway M.4a check: every colour, text style and incident badge colour in one place, shown in
 * Android Studio's Preview pane and inside the stub screen on the device. Removed in M.4c.
 */
@Composable
fun ThemeSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("TOKENS (M.4a)", style = SaferType.SectionLabel, color = SaferColors.Grey600)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                SaferColors.Ink, SaferColors.Grey700, SaferColors.Grey400, SaferColors.Accent,
                SaferColors.Listening, SaferColors.Alert, SaferColors.Warning
            ).forEach { Swatch(it) }
        }

        Text("Channel", style = SaferType.Title)
        Text("Road at Km 14 cleared. Convoy may proceed.", style = SaferType.Body)
        Text("Slope failure across single lane, no casualties.", style = SaferType.BodyLarge)
        Text("LANDSLIDE", style = SaferType.Label, color = IncidentColors.forName("Landslide").ink)
        Text("BASE-1", style = SaferType.CallSign)
        Text("FIND", style = SaferType.Action, color = SaferColors.Accent)
        Text("14:22 · HALAPITAN", style = SaferType.Meta, color = SaferColors.Grey600)
        Text("CABLE · LISTENING", style = SaferType.Strip, color = SaferColors.Grey900)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Fire", "Flood", "Vehicular Accident", "Medical", "Landslide", "Gas leak").forEach { name ->
                val colors = IncidentColors.forName(name)
                Box(
                    Modifier
                        .background(colors.fill, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(name.take(4).uppercase(), style = SaferType.Meta, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Color) {
    Box(Modifier.size(32.dp).background(color, RoundedCornerShape(4.dp)))
}

@Preview(showBackground = true, widthDp = 360, heightDp = 480)
@Composable
private fun ThemeSamplesPreview() {
    Safer247Theme {
        Box(Modifier.background(SaferColors.White).padding(SaferDimens.Gutter)) { ThemeSamples() }
    }
}
