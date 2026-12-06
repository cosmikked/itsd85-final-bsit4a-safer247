package com.safer247.mobile.ui

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.safer247.mobile.location.LocationProvider
import com.safer247.mobile.location.PositionFix
import kotlinx.coroutines.delay

/**
 * Where the phone is, for a screen that sends a position with a message or report.
 *
 * [fix] is the position that will be sent (null when there is none, or when it is too old to use);
 * [finding] is true while the GPS is still looking; [now] ticks every 30 s so "5 min ago" and the
 * `OLD` tag keep up; [granted] and [request] are the location permission.
 */
class PositionState(
    val fix: PositionFix?,
    val finding: Boolean,
    val now: Long,
    val granted: Boolean,
    val request: () -> Unit
)

/**
 * Asks for location once when the screen first opens (if it is off), shows the position the phone
 * already knows at once, then improves it when the GPS answers. Used by Quick Message and New Report.
 */
@Composable
fun rememberPositionState(): PositionState {
    val context = LocalContext.current
    val provider = remember { LocationProvider(context) }
    // Android 12+ needs precise and approximate location asked for together.
    val location = rememberPermission(
        permission = Manifest.permission.ACCESS_FINE_LOCATION,
        alsoRequest = listOf(Manifest.permission.ACCESS_COARSE_LOCATION)
    ) { provider.hasPermission() }

    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked) {
            asked = true
            if (!location.granted) location.request()
        }
    }

    var fix by remember { mutableStateOf<PositionFix?>(null) }
    var finding by remember { mutableStateOf(true) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(location.granted) {
        finding = true
        fix = provider.quick()
        provider.fresh()?.let { fix = it }
        finding = false
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    return PositionState(
        fix = fix?.takeIf { it.isUsable(now) },
        finding = finding && location.granted,
        now = now,
        granted = location.granted,
        request = location.request
    )
}
