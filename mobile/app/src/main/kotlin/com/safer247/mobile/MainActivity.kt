package com.safer247.mobile

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.safer247.mobile.radio.RadioForegroundService
import com.safer247.mobile.radio.RadioRepository

/**
 * Phase M.1 stub. Proves the radio layer copied from the earlier project still works:
 * asks for the microphone, starts [RadioForegroundService], and shows what
 * [RadioRepository] reports. The real screens replace this from M.4 onward.
 *
 * The class name and package stay the same because the manifest launcher entry and the
 * service's notification tap-intent both point at `com.safer247.mobile.MainActivity`.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RadioStubScreen(onStartService = { RadioForegroundService.start(this) })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        RadioRepository.setAppInForeground(true)
    }

    override fun onStop() {
        RadioRepository.setAppInForeground(false)
        super.onStop()
    }
}

@Composable
private fun RadioStubScreen(onStartService: () -> Unit) {
    val rxState by RadioRepository.rxState.collectAsState()
    val running by RadioRepository.isServiceRunning.collectAsState()
    val count by RadioRepository.receivedCount.collectAsState()
    val lastSender by RadioRepository.lastReceivedSender.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) onStartService()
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

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("SAFER 247", style = MaterialTheme.typography.headlineMedium)
        Text("Radio layer check (Phase M.1 stub)")
        Text("Service running: $running")
        Text("RX state: $rxState")
        Text("Packets received: $count")
        Text("Last sender: ${lastSender ?: "-"}")
        Button(onClick = onStartService) { Text("Start listening") }
    }
}
