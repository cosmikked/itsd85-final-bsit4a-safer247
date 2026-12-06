package com.safer247.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * What a screen needs to know about one Android permission: whether it is [granted], whether the
 * only way left to turn it on is the system Settings page ([needsSettings]), and a [request] that
 * does the right thing in either case (asks, or opens Settings).
 */
class PermissionUi(
    val granted: Boolean,
    val needsSettings: Boolean,
    val request: () -> Unit
)

/**
 * Tracks a permission for a screen. [isGranted] decides what "on" means (a plain permission check,
 * or for notifications whether they are enabled at all). [permission] is what to ask for; null
 * means this Android version has nothing to ask for, so the only fix is Settings.
 *
 * The state is re-read every time the app returns to the screen, so it is right after the user
 * comes back from Settings.
 *
 * [alsoRequest] lists permissions that must be asked for in the same dialog (Android 12+ requires
 * precise and approximate location together).
 *
 * Android stops showing the permission dialog after the user has refused twice. We notice that
 * (no rationale left after a refusal) and switch [PermissionUi.request] to open Settings instead,
 * so the button never silently does nothing.
 */
@Composable
fun rememberPermission(
    permission: String?,
    alsoRequest: List<String> = emptyList(),
    isGranted: (Context) -> Boolean
): PermissionUi {
    val context = LocalContext.current
    val latestIsGranted by rememberUpdatedState(isGranted)
    var granted by remember { mutableStateOf(isGranted(context)) }
    var refusedThisSession by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        granted = latestIsGranted(context)
        if (permission != null && results[permission] != true) refusedThisSession = true
    }

    val owner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = latestIsGranted(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val activity = context.findActivity()
    val needsSettings = !granted && (
        permission == null ||
            (refusedThisSession && activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission))
        )

    return PermissionUi(granted, needsSettings) {
        if (needsSettings || permission == null) {
            openAppSettings(context)
        } else {
            launcher.launch((listOf(permission) + alsoRequest).toTypedArray())
        }
    }
}

/** Opens this app's page in Android Settings (Permissions and Notifications are one tap away). */
fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

internal tailrec fun Context.findLifecycleOwner(): LifecycleOwner = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> error("This screen must be shown inside an Activity")
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
