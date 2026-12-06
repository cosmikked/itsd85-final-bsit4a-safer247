package com.safer247.mobile.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.safer247.aprs.AprsTx
import com.safer247.mobile.identity.CallSign
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.identity.OnboardingQr
import com.safer247.mobile.ui.components.ActionButton
import com.safer247.mobile.ui.components.ActionKind
import com.safer247.mobile.ui.components.Callout
import com.safer247.mobile.ui.components.CalloutKind
import com.safer247.mobile.ui.components.IdentityCard
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.rememberPermission
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

private val ViewportRadius = 20.dp

// ---------------------------------------------------------------------------------------------
// O1 · Scan your ID card
// ---------------------------------------------------------------------------------------------

/**
 * Prototype O1: scan the onboarding card. Three looks: live camera, a red "wrong QR" state, and a
 * "camera is off" panel. [onCancel] is given only when the screen was opened from Setup (a re-scan),
 * so a first launch has no way back.
 */
@Composable
fun ScanScreen(
    onIdentity: (Identity) -> Unit,
    onManual: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    val camera = rememberPermission(Manifest.permission.CAMERA) {
        ContextCompat.checkSelfPermission(it, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<OnboardingQr.Reason?>(null) }
    var accepted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!camera.granted) camera.request()
    }

    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad)
        ) {
            OnboardingHeader(step = 1, onBack = onCancel, backDescription = "Cancel and go back")
            Spacer(Modifier.height(16.dp))
            Text("Scan your ID card", style = SaferType.Headline, color = SaferColors.Ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "Hold the QR code on your card inside the frame.",
                style = SaferType.Lead,
                color = SaferColors.Grey900
            )
            Spacer(Modifier.height(24.dp))

            if (camera.granted && !cameraUnavailable) {
                CameraViewport(
                    problem = problem,
                    onText = { text ->
                        if (!accepted) {
                            when (val result = OnboardingQr.parse(text)) {
                                is OnboardingQr.Result.Valid -> {
                                    accepted = true // the same code is seen on many frames
                                    onIdentity(result.identity)
                                }
                                is OnboardingQr.Result.Invalid -> problem = result.reason
                            }
                        }
                    },
                    onUnavailable = { cameraUnavailable = true }
                )
            } else {
                CameraOffPanel(
                    title = if (cameraUnavailable) "The camera could not be opened" else "The camera is off",
                    body = if (cameraUnavailable) {
                        "Close other apps that use the camera, then try again. Or enter your call sign by hand."
                    } else {
                        "Allow camera access so the app can read the QR on your card."
                    },
                    buttonLabel = if (camera.needsSettings) "Open settings" else "Allow camera",
                    showButton = !cameraUnavailable,
                    onButton = camera.request
                )
            }

            Spacer(Modifier.height(16.dp))
            val shown = problem
            if (shown != null) {
                val text = shown.describe()
                Callout(CalloutKind.Error, text.title, text.body)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    SaferIcon(SaferIcons.Lock, SaferColors.Grey900, size = 20.dp)
                    Text(
                        "Works offline. Your card never leaves this phone.",
                        style = SaferType.Detail,
                        color = SaferColors.Grey900
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        ActionButton(
            text = "No card? Enter call sign",
            onClick = onManual,
            kind = ActionKind.Outline,
            icon = SaferIcons.ChevronRight,
            iconAtEnd = true,
            modifier = Modifier
                .padding(horizontal = SaferDimens.PagePad)
                .padding(top = 8.dp, bottom = 20.dp)
        )
    }
}

private class ProblemText(val chip: String, val title: String, val body: String)

private fun OnboardingQr.Reason.describe(): ProblemText = when (this) {
    OnboardingQr.Reason.NOT_SAFER247 -> ProblemText(
        chip = "Not a SAFER 247 card",
        title = "That QR is not from SAFER 247",
        body = "Scan the QR on your own ID card. If it will not scan, ask your dispatcher to print it again."
    )
    OnboardingQr.Reason.UNSUPPORTED_VERSION -> ProblemText(
        chip = "Card is newer than the app",
        title = "This card needs a newer app",
        body = "Update SAFER 247, then scan the card again."
    )
    OnboardingQr.Reason.MALFORMED,
    OnboardingQr.Reason.WRONG_TYPE,
    OnboardingQr.Reason.BAD_CALL_SIGN -> ProblemText(
        chip = "Card could not be read",
        title = "This card could not be read",
        body = "Ask your dispatcher to print it again."
    )
}

/** The live camera with corner brackets, a sweeping line and a status chip, in a rounded square. */
@Composable
private fun CameraViewport(
    problem: OnboardingQr.Reason?,
    onText: (String) -> Unit,
    onUnavailable: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(ViewportRadius))
            .background(SaferColors.CameraBg),
        contentAlignment = Alignment.Center
    ) {
        QrScanner(modifier = Modifier.fillMaxSize(), onText = onText, onUnavailable = onUnavailable)
        CornerBrackets(
            color = if (problem == null) SaferColors.White else SaferColors.AlertMark,
            modifier = Modifier.fillMaxSize(0.62f)
        )
        if (problem == null) ScanSweep(Modifier.fillMaxSize(0.62f))
        ScanChip(
            text = problem?.describe()?.chip ?: "Looking for your card",
            isError = problem != null,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)
        )
    }
}

/** Four rounded L-shaped corners that frame where the QR code should be. */
@Composable
private fun CornerBrackets(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val strokeWidth = 5.dp.toPx()
        val arm = 48.dp.toPx()
        val radius = 16.dp.toPx()
        val half = strokeWidth / 2
        // One corner, drawn top-left; the other three are mirrored copies of it.
        val corner = Path().apply {
            moveTo(half, arm)
            lineTo(half, half + radius)
            arcTo(Rect(half, half, half + 2 * radius, half + 2 * radius), 180f, 90f, false)
            lineTo(arm, half)
        }
        val center = Offset(size.width / 2, size.height / 2)
        for (sx in listOf(1f, -1f)) {
            for (sy in listOf(1f, -1f)) {
                withTransform({ scale(sx, sy, center) }) {
                    drawPath(corner, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Butt))
                }
            }
        }
    }
}

/** A thin line that sweeps up and down inside the frame, so it is clear the camera is working. */
@Composable
private fun ScanSweep(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "sweep")
    val progress by transition.animateFloat(
        initialValue = 0.12f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "sweep"
    )
    Canvas(modifier) {
        val inset = 20.dp.toPx()
        val y = size.height * progress
        drawLine(
            color = SaferColors.ScanLine,
            start = Offset(inset, y),
            end = Offset(size.width - inset, y),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

/** Status pill at the bottom of the camera: grey with a pulsing dot while looking, red on a problem. */
@Composable
private fun ScanChip(text: String, isError: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (isError) SaferColors.AlertText else Color(0x29FFFFFF))
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isError) {
            Box(Modifier.size(8.dp).alpha(pulse).background(SaferColors.ScanDot, CircleShape))
        }
        Text(text, style = SaferType.RowTitle.copy(fontSize = 14.sp, lineHeight = 18.sp), color = SaferColors.White)
    }
}

/** Replaces the camera when it is off (permission refused) or cannot be opened. */
@Composable
private fun CameraOffPanel(
    title: String,
    body: String,
    buttonLabel: String,
    showButton: Boolean,
    onButton: () -> Unit
) {
    val shape = RoundedCornerShape(ViewportRadius)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(72.dp).background(SaferColors.Strip, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            SaferIcon(SaferIcons.CameraOff, SaferColors.Ink, size = 34.dp)
        }
        Text(title, style = SaferType.Title.copy(fontSize = 21.sp, lineHeight = 26.sp), color = SaferColors.Ink)
        Text(
            body,
            style = SaferType.Detail.copy(fontSize = 16.sp),
            color = SaferColors.Grey900,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (showButton) {
            ActionButton(buttonLabel, onClick = onButton, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// O2 · Enter call sign by hand
// ---------------------------------------------------------------------------------------------

/** Prototype O2: no card, type the call sign. Warns that HQ will see it as Unregistered. */
@Composable
fun ManualScreen(
    onBack: () -> Unit,
    onIdentity: (Identity) -> Unit
) {
    var text by remember { mutableStateOf("") }
    val callSign = CallSign.normalize(text)
    val tooLong = text.trim().length > AprsTx.MAX_SENDER_LENGTH
    val error = when {
        text.isBlank() || callSign != null -> null
        tooLong -> "Too long. A call sign is ${AprsTx.MAX_SENDER_LENGTH} characters at most."
        else -> "Use letters, numbers and dashes. The characters | [ ] are not allowed."
    }
    val submit = { callSign?.let { onIdentity(Identity(it)) }; Unit }

    Column(
        Modifier
            .fillMaxSize()
            .background(SaferColors.Screen)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad)
        ) {
            OnboardingHeader(step = 1, onBack = onBack, backDescription = "Back to scanning")
            Spacer(Modifier.height(16.dp))
            Text("Enter your call sign", style = SaferType.Headline, color = SaferColors.Ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "This is the name HQ and other units see when you transmit.",
                style = SaferType.Lead,
                color = SaferColors.Grey900
            )
            Spacer(Modifier.height(20.dp))
            Callout(
                kind = CalloutKind.Warning,
                title = "You will appear as Unregistered",
                body = "HQ shows you as Unregistered until an admin approves this call sign."
            )
            Spacer(Modifier.height(24.dp))
            Text("CALL SIGN", style = SaferType.Overline, color = SaferColors.Grey700)
            Spacer(Modifier.height(8.dp))
            CallSignField(
                value = text,
                onValueChange = { text = it.uppercaseAscii().take(CALL_SIGN_INPUT_LIMIT) },
                isError = error != null,
                onDone = submit
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = error ?: "Up to ${AprsTx.MAX_SENDER_LENGTH} characters. Letters become capitals.",
                    style = SaferType.Caption,
                    color = if (error != null) SaferColors.AlertText else SaferColors.Grey900,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${text.length} / ${AprsTx.MAX_SENDER_LENGTH}",
                    style = SaferType.Step.copy(fontSize = 13.sp),
                    color = SaferColors.Grey700,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        ActionButton(
            text = "Continue",
            onClick = { submit() },
            enabled = callSign != null,
            modifier = Modifier
                .padding(horizontal = SaferDimens.PagePad)
                .padding(top = 8.dp, bottom = 20.dp)
        )
    }
}

/**
 * Longer than a call sign, so a too-long paste is visibly rejected (and says so) instead of being
 * silently cut at 24.
 */
private const val CALL_SIGN_INPUT_LIMIT = 40

/**
 * Upper-cases only a-z. `String.uppercase()` would also turn `ß` into `SS`, which would let a
 * non-ASCII letter slip through as a valid call sign; this keeps it as typed so it is rejected.
 */
private fun String.uppercaseAscii(): String =
    map { if (it in 'a'..'z') it.uppercaseChar() else it }.joinToString("")

@Composable
private fun CallSignField(
    value: String,
    onValueChange: (String) -> Unit,
    isError: Boolean,
    onDone: () -> Unit
) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(shape)
            .background(SaferColors.White)
            .border(2.dp, if (isError) SaferColors.AlertText else SaferColors.Ink, shape),
        singleLine = true,
        textStyle = SaferType.Field.copy(color = SaferColors.Ink),
        cursorBrush = SolidColor(SaferColors.Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text("FIRE-01", style = SaferType.Field, color = SaferColors.Grey600)
                }
                inner()
            }
        }
    )
}

// ---------------------------------------------------------------------------------------------
// O3 · You're set up
// ---------------------------------------------------------------------------------------------

/** Prototype O3: shown after a scan, the manual fallback and a re-scan from Setup. */
@Composable
fun ConfirmScreen(
    identity: Identity,
    onDone: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad)
        ) {
            OnboardingHeader(step = 2, onBack = null)
            Spacer(Modifier.height(16.dp))
            Text("You're set up", style = SaferType.Headline, color = SaferColors.Ink)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your call sign is locked to this phone. To change it, scan a new card in Setup. Your messages are kept.",
                style = SaferType.Lead,
                color = SaferColors.Grey900
            )
            Spacer(Modifier.height(24.dp))
            IdentityCard(identity)
            Spacer(Modifier.height(16.dp))
        }
        ActionButton(
            text = "Open feed",
            onClick = onDone,
            modifier = Modifier
                .padding(horizontal = SaferDimens.PagePad)
                .padding(top = 8.dp, bottom = 20.dp)
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Shared header
// ---------------------------------------------------------------------------------------------

/** `SAFER 247` (or a 48 dp back button) on the left, `STEP n OF 2` on the right. */
@Composable
private fun OnboardingHeader(step: Int, onBack: (() -> Unit)?, backDescription: String = "Back") {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            val shape = RoundedCornerShape(SaferDimens.CardRadius)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(shape)
                    .background(SaferColors.White)
                    .border(1.dp, SaferColors.HairlineStrong, shape)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backDescription },
                contentAlignment = Alignment.Center
            ) {
                SaferIcon(SaferIcons.ChevronLeft, SaferColors.Ink)
            }
        } else {
            Text("SAFER 247", style = SaferType.Brand, color = SaferColors.Ink)
        }
        Text("STEP $step OF 2", style = SaferType.Step, color = SaferColors.Grey700)
    }
}
