package com.safer247.mobile.ui.setup

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.location.LocationProvider
import com.safer247.mobile.ui.components.ActionButton
import com.safer247.mobile.ui.components.ActionKind
import com.safer247.mobile.ui.components.IdentityCard
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.rememberPermission
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/**
 * Setup (prototype S-setup, Design canvas 2026-12): who this phone is, a way to change it, and
 * whether the permissions the radio depends on are still on. Everything here is something the
 * responder can act on; fixed facts (the channel, "no internet") are deliberately left out.
 *
 */
@Composable
fun SetupScreen(
    identity: Identity?,
    onRescan: () -> Unit
) {
    val microphone = rememberPermission(Manifest.permission.RECORD_AUDIO) {
        ContextCompat.checkSelfPermission(it, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    // Notifications: "on" means the user can actually see them (on Android 13+ that includes the
    // permission; before that they can still be switched off in Settings).
    val notifications = rememberPermission(
        permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
    ) { NotificationManagerCompat.from(it).areNotificationsEnabled() }

    val context = LocalContext.current
    val locationProvider = remember { LocationProvider(context) }
    val location = rememberPermission(
        permission = Manifest.permission.ACCESS_FINE_LOCATION,
        alsoRequest = listOf(Manifest.permission.ACCESS_COARSE_LOCATION)
    ) { locationProvider.hasPermission() }

    Column(
        Modifier
            .fillMaxSize()
            .background(SaferColors.Screen)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = SaferDimens.PagePad)
    ) {
        Text(
            "Setup",
            style = SaferType.Headline,
            color = SaferColors.Ink,
            modifier = Modifier
                .padding(top = 8.dp)
                .heightIn(min = 48.dp)
                .semantics { heading() }
        )
        Spacer(Modifier.height(12.dp))

        if (identity != null) {
            IdentityCard(identity)
            Spacer(Modifier.height(14.dp))
            ActionButton(
                text = if (identity.enteredByHand) "Scan your ID card" else "Scan a new card",
                onClick = onRescan,
                kind = if (identity.enteredByHand) ActionKind.Primary else ActionKind.Outline,
                icon = SaferIcons.QrCode
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "This replaces your call sign. Your messages stay on this phone.",
                style = SaferType.Caption,
                color = SaferColors.Grey900,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(26.dp))
        Text("PERMISSIONS", style = SaferType.Overline, color = SaferColors.Grey700)
        Spacer(Modifier.height(8.dp))
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(SaferColors.White)
                .border(1.dp, SaferColors.HairlineStrong, shape)
        ) {
            PermissionRow(
                name = "Microphone",
                reasonOn = "Hear radio messages",
                reasonOff = "Off: you will not hear the radio",
                granted = microphone.granted,
                onTurnOn = microphone.request
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = SaferColors.Hairline)
            PermissionRow(
                name = "Notifications",
                reasonOn = "Alert you when a message arrives",
                reasonOff = "Off: you will not be alerted",
                granted = notifications.granted,
                onTurnOn = notifications.request
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = SaferColors.Hairline)
            PermissionRow(
                name = "Location",
                reasonOn = "Send your position with messages",
                reasonOff = "Off: messages go without your position",
                granted = location.granted,
                onTurnOn = location.request
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** One permission: what it is for, and either "Allowed" or a 44 dp "Turn on" button. */
@Composable
private fun PermissionRow(
    name: String,
    reasonOn: String,
    reasonOff: String,
    granted: Boolean,
    onTurnOn: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = SaferType.RowTitle, color = SaferColors.Ink)
            Text(
                if (granted) reasonOn else reasonOff,
                style = SaferType.Caption,
                color = if (granted) SaferColors.Grey900 else SaferColors.AlertText
            )
        }
        if (granted) {
            Row(
                modifier = Modifier.padding(start = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SaferIcon(SaferIcons.Check, SaferColors.AllowedInk, size = 18.dp)
                Text("Allowed", style = SaferType.RowTitle.copy(fontSize = 15.sp), color = SaferColors.AllowedInk)
            }
        } else {
            val shape = RoundedCornerShape(12.dp)
            Text(
                "Turn on",
                style = SaferType.RowTitle.copy(fontSize = 15.sp),
                color = SaferColors.White,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .heightIn(min = 44.dp)
                    .clip(shape)
                    .background(SaferColors.Accent)
                    .clickable(role = Role.Button, onClick = onTurnOn)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}
