package com.safer247.mobile.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.safer247.mobile.identity.CallSign
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.identity.OnboardingQr
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SectionLabel
import com.safer247.mobile.ui.components.TextAction
import com.safer247.mobile.ui.theme.PlexMono
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/** Prototype O1: scan the onboarding card. The manual fallback is a quiet word, not a button. */
@Composable
fun ScanScreen(
    onIdentity: (Identity) -> Unit,
    onManual: () -> Unit
) {
    val context = LocalContext.current
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { cameraGranted = it }

    var cameraUnavailable by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var accepted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!cameraGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = "Welcome")
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = SaferDimens.Gutter, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Scan your onboarding card", style = SaferType.Title.copy(fontSize = 22.sp, lineHeight = 28.sp))
            Text(
                "Your dispatcher prints one for you. Hold its QR code inside the frame. No internet needed.",
                style = SaferType.Body,
                color = SaferColors.Grey900
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(SaferDimens.ButtonRadius))
                    .background(SaferColors.Ink),
                contentAlignment = Alignment.Center
            ) {
                if (cameraGranted && !cameraUnavailable) {
                    QrScanner(
                        modifier = Modifier.fillMaxSize(),
                        onUnavailable = { cameraUnavailable = true },
                        onText = { text ->
                            if (!accepted) {
                                when (val result = OnboardingQr.parse(text)) {
                                    is OnboardingQr.Result.Valid -> {
                                        accepted = true // the same code is seen on many frames
                                        onIdentity(result.identity)
                                    }
                                    is OnboardingQr.Result.Invalid -> error = result.reason.message()
                                }
                            }
                        }
                    )
                    // Frame guide, drawn over the preview.
                    Box(
                        Modifier
                            .fillMaxWidth(0.62f)
                            .aspectRatio(1f)
                            .border(2.dp, SaferColors.White, RoundedCornerShape(6.dp))
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(SaferDimens.Gutter),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            if (cameraUnavailable) "The camera could not be opened." else "The camera is off.",
                            style = SaferType.Body,
                            color = SaferColors.White
                        )
                        if (!cameraGranted) {
                            PrimaryButton("ALLOW CAMERA", onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) })
                        }
                    }
                }
            }

            error?.let { Text(it, style = SaferType.Body, color = SaferColors.AlertText) }
        }

        Box(Modifier.fillMaxWidth().padding(bottom = 18.dp), contentAlignment = Alignment.Center) {
            TextAction("NO CARD? ENTER CALL SIGN", onClick = onManual, color = SaferColors.Grey700)
        }
    }
}

private fun OnboardingQr.Reason.message(): String = when (this) {
    OnboardingQr.Reason.NOT_SAFER247 -> "That is not a SAFER 247 card."
    OnboardingQr.Reason.UNSUPPORTED_VERSION -> "This card is from a newer version. Update the app."
    OnboardingQr.Reason.MALFORMED,
    OnboardingQr.Reason.WRONG_TYPE,
    OnboardingQr.Reason.BAD_CALL_SIGN -> "This card could not be read. Ask your dispatcher to print it again."
}

/** Prototype O2: no card, type the call sign. Warns that HQ will see it as Unregistered. */
@Composable
fun ManualScreen(
    onBack: () -> Unit,
    onIdentity: (Identity) -> Unit
) {
    var text by remember { mutableStateOf("") }
    val callSign = CallSign.normalize(text)
    val showError = text.isNotBlank() && callSign == null

    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = "Enter call sign", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(SaferDimens.Gutter),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Amber rule, like the report cards: a warning, not an error.
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min) // so the amber bar is as tall as the text, not the screen
                    .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
                    .background(SaferColors.White)
            ) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(SaferColors.Warning))
                Text(
                    "You will appear as Unregistered at HQ until an admin approves this call sign.",
                    style = SaferType.Body,
                    color = SaferColors.Grey900,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Column {
                SectionLabel("Call sign")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.uppercase().take(CALL_SIGN_INPUT_LIMIT) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = showError,
                    textStyle = SaferType.CallSign.copy(fontFamily = PlexMono, fontSize = 18.sp, lineHeight = 24.sp),
                    placeholder = { Text("FIRE-01", style = SaferType.CallSign.copy(fontSize = 18.sp), color = SaferColors.Grey400) },
                    supportingText = {
                        Text(
                            if (showError) "Use up to 24 letters, numbers or dashes, without | [ ]."
                            else "Up to 24 letters, numbers or dashes. Letters become capitals.",
                            style = SaferType.Meta.copy(fontSize = 11.5.sp)
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { callSign?.let { onIdentity(Identity(it)) } }),
                    shape = RoundedCornerShape(SaferDimens.ButtonRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = SaferColors.White,
                        unfocusedContainerColor = SaferColors.White,
                        focusedBorderColor = SaferColors.Ink,
                        unfocusedBorderColor = SaferColors.Grey600
                    )
                )
            }
        }
        PrimaryButton(
            "CONTINUE",
            onClick = { callSign?.let { onIdentity(Identity(it)) } },
            enabled = callSign != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SaferDimens.Gutter)
                .padding(top = 11.dp, bottom = 14.dp)
        )
    }
}

/** Longer than a call sign so an over-long paste is visibly rejected, not silently cut. */
private const val CALL_SIGN_INPUT_LIMIT = 40

/** Prototype O3: shown after a scan, the manual fallback and a re-scan from Setup. */
@Composable
fun ConfirmScreen(
    identity: Identity,
    onDone: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = "You're set up")
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = SaferDimens.Gutter, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionLabel("Call sign")
            Text(
                identity.callSign,
                style = SaferType.CallSign.copy(fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = 0.6.sp)
            )
            identity.displayName?.let { Text(it, style = SaferType.BodyLarge) }
            identity.teamType?.let { Text("$it team", style = SaferType.Body, color = SaferColors.Grey700) }
            Text(
                "This call sign is locked to this phone. To change it, scan a new card in Setup. Your messages are kept.",
                style = SaferType.Body,
                color = SaferColors.Grey900,
                modifier = Modifier.padding(top = 18.dp)
            )
        }
        PrimaryButton(
            "OPEN FEED",
            onClick = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SaferDimens.Gutter)
                .padding(top = 11.dp, bottom = 14.dp)
        )
    }
}
