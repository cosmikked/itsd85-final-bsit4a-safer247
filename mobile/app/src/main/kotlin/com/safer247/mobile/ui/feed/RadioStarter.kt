package com.safer247.mobile.ui.feed

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.safer247.mobile.radio.RadioForegroundService
import com.safer247.mobile.ui.PermissionUi
import com.safer247.mobile.ui.rememberPermission

/**
 * Gets the radio listening whenever the Feed is on screen (replaces the temporary M.1 radio check).
 *
 * - Asks once for the microphone, plus notifications on Android 13+, if either is missing.
 * - Starts [RadioForegroundService] as soon as the microphone is allowed. Starting it again while it
 *   is already running is harmless.
 *
 * Returns the microphone state so the Feed can show its "Microphone is off" banner.
 */
@Composable
fun rememberRadioStarter(): PermissionUi {
    val context = LocalContext.current
    val microphone = rememberPermission(Manifest.permission.RECORD_AUDIO) {
        ContextCompat.checkSelfPermission(it, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results[Manifest.permission.RECORD_AUDIO] == true) RadioForegroundService.start(context)
    }

    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (asked) return@LaunchedEffect
        asked = true
        val missing = buildList {
            if (!microphone.granted) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }

    LaunchedEffect(microphone.granted) {
        if (microphone.granted) RadioForegroundService.start(context)
    }
    return microphone
}
