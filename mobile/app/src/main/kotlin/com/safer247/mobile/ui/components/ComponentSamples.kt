package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.Safer247Theme
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens

/**
 * Throwaway M.4b check: every shared component once, with the prototype's own example text.
 * Shown in Android Studio's Preview pane and in the stub screen on the device. Removed in M.4c.
 */
@Composable
fun ComponentSamples() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel("Components (M.4b)")

        Column(Modifier.background(SaferColors.White)) {
            AppBar(title = "Channel", actionLabel = "FIND", onAction = {})
            StatusStrip(left = "CABLE · LISTENING", right = "BEACON OFF")
        }
        Column(Modifier.background(SaferColors.White)) {
            AppBar(title = "Report detail", onBack = {})
            StatusStrip(left = "SENDING…", right = "BEACON ON · 30 MIN", dotColor = SaferColors.Warning)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("QUICK MESSAGE", onClick = {}, modifier = Modifier.weight(1f))
            SecondaryButton("REPORT", onClick = {})
        }
        PrimaryButton("SEND REPORT", onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth())

        Column(Modifier.background(SaferColors.White).padding(12.dp)) {
            listOf("Fire", "Flood", "Vehicular Accident", "Medical", "Landslide", "Gas leak").forEach {
                TypeBadge(it)
            }
            SectionLabel("Reading")
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun ComponentSamplesPreview() {
    Safer247Theme {
        Column(Modifier.background(SaferColors.Surface).padding(SaferDimens.Gutter)) { ComponentSamples() }
    }
}
