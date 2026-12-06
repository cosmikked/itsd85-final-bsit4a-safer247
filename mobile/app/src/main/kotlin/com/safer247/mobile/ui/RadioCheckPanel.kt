package com.safer247.mobile.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.safer247.mobile.radio.RadioForegroundService
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.theme.SaferType

/**
 * The M.1 radio check, moved out of `MainActivity` so the real navigation can own the activity.
 * Asks for the microphone, starts [RadioForegroundService] and shows what [RadioRepository]
 * reports. Temporary: it disappears when the Feed (M.6) shows the same state in its status strip.
 */
@Composable
fun RadioCheckPanel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val rxState by RadioRepository.rxState.collectAsState()
    val running by RadioRepository.isServiceRunning.collectAsState()
    val count by RadioRepository.receivedCount.collectAsState()
    val lastSender by RadioRepository.lastReceivedSender.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) RadioForegroundService.start(context)
    }

    // Ask once on first launch. Android 13+ also needs the notification permission.
    LaunchedEffect(Unit) {
        val wanted = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(wanted.toTypedArray())
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Radio check (temporary)", style = SaferType.BodyLarge)
        Text("Service running: $running", style = SaferType.Body)
        Text("RX state: $rxState", style = SaferType.Body)
        Text("Packets received: $count", style = SaferType.Body)
        Text("Last sender: ${lastSender ?: "-"}", style = SaferType.Body)
        PrimaryButton("START LISTENING", onClick = { RadioForegroundService.start(context) })
    }
}
