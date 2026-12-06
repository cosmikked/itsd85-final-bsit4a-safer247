package com.safer247.mobile.ui.message

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.location.LocationProvider
import com.safer247.mobile.location.PositionFix
import com.safer247.mobile.radio.QuickMessageDraft
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.Callout
import com.safer247.mobile.ui.components.CalloutKind
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SecondaryButton
import com.safer247.mobile.ui.formatCoordinates
import com.safer247.mobile.ui.rememberPermission
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import kotlinx.coroutines.delay

/**
 * Quick Message (prototype S5): one field, one SEND. Who it is from and where you are are stated
 * as facts that go with the message, not fields to fill in.
 *
 * SEND hands the message to [RadioRepository.send] and leaves at once ([onSent]); the Feed's own
 * row then shows it going out. If the channel looks busy, SEND first shows a warning with
 * `SEND ANYWAY`: the warning never blocks, because "busy" is only a tone heard by the microphone
 * and noise can cause it.
 */
@Composable
fun QuickMessageScreen(
    callSign: String,
    store: MessageStore,
    onBack: () -> Unit,
    onSent: () -> Unit
) {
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

    var text by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }

    // The position shows at once from what the phone already knows, then improves when the GPS answers.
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
    val usableFix = fix?.takeIf { it.isUsable(now) }

    val channelBusy by RadioRepository.isChannelBusy.collectAsState()
    val transmitting by RadioRepository.isTransmitting.collectAsState()
    var warned by remember { mutableStateOf(false) }
    LaunchedEffect(channelBusy) { if (!channelBusy) warned = false }
    val showBusy = warned && channelBusy

    val sendable = QuickMessageDraft.isSendable(text)
    val airtime = remember(text, usableFix, callSign) {
        if (!sendable) null
        else runCatching { QuickMessageDraft.airtimeSeconds(QuickMessageDraft.encode(callSign, text, usableFix)) }.getOrNull()
    }

    val sendNow: () -> Unit = {
        RadioRepository.send(Payload.QuickMessage(callSign, text.trim()), usableFix, store)
        onSent()
    }
    val onSendTapped: () -> Unit = {
        if (channelBusy) {
            warned = true
        } else {
            sendNow()
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(
        Modifier
            .fillMaxSize()
            .background(SaferColors.Screen)
            .imePadding()
    ) {
        AppBar(title = "Quick message", onBack = onBack)
        HorizontalDivider(color = SaferColors.Hairline)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad, vertical = 16.dp)
        ) {
            Text("MESSAGE", style = SaferType.Overline, color = SaferColors.Grey700)
            Spacer(Modifier.height(8.dp))
            MessageField(
                value = text,
                onValueChange = { typed ->
                    val cleaned = QuickMessageDraft.clean(typed)
                    text = cleaned.text
                    note = when {
                        cleaned.droppedUnsupported -> "Some characters can't be sent (emoji, accents, curly quotes)."
                        cleaned.cutToLimit -> "${QuickMessageDraft.MAX_LENGTH} characters is the most one message can carry."
                        else -> null
                    }
                },
                modifier = Modifier.focusRequester(focus)
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = note ?: if (airtime != null) "About $airtime s on the air." else " ",
                    style = SaferType.Caption,
                    color = if (note != null) SaferColors.AlertText else SaferColors.Grey900,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${text.length} / ${QuickMessageDraft.MAX_LENGTH}",
                    style = SaferType.Step.copy(fontSize = 13.sp),
                    color = if (text.length >= QuickMessageDraft.MAX_LENGTH) SaferColors.AlertText else SaferColors.Grey700,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            Spacer(Modifier.height(24.dp))
            Text("SENT WITH YOUR MESSAGE", style = SaferType.Overline, color = SaferColors.Grey700)
            Spacer(Modifier.height(8.dp))
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(SaferColors.White)
                    .border(1.dp, SaferColors.HairlineStrong, shape)
            ) {
                FactRow("FROM") {
                    Text(callSign, style = SaferType.CallSign.copy(fontSize = 15.sp, lineHeight = 20.sp), color = SaferColors.Ink)
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = SaferColors.Hairline)
                FactRow("POSITION") {
                    PositionFact(
                        fix = usableFix,
                        now = now,
                        finding = finding && location.granted,
                        locationOn = location.granted,
                        onTurnOn = location.request
                    )
                }
            }
            if (transmitting) {
                Spacer(Modifier.height(12.dp))
                Text("Still sending your last message.", style = SaferType.Caption, color = SaferColors.Grey900)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SaferColors.Screen)
                .padding(horizontal = SaferDimens.PagePad)
                .padding(top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showBusy) {
                Callout(
                    kind = CalloutKind.Warning,
                    title = "Channel busy",
                    body = "Someone may be on the air. Wait for a pause, or send anyway."
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("WAIT", onClick = { warned = false }, modifier = Modifier.weight(1f))
                    PrimaryButton("SEND ANYWAY", onClick = sendNow, modifier = Modifier.weight(2f))
                }
            } else {
                PrimaryButton(
                    "SEND",
                    onClick = onSendTapped,
                    enabled = sendable && !transmitting,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun MessageField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp)
            .clip(shape)
            .background(SaferColors.White)
            .border(2.dp, SaferColors.Ink, shape),
        textStyle = SaferType.BodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp, color = SaferColors.Ink),
        cursorBrush = SolidColor(SaferColors.Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            keyboardType = KeyboardType.Ascii
        ),
        decorationBox = { inner ->
            Box(Modifier.padding(16.dp)) {
                if (value.isEmpty()) {
                    Text(
                        "Type your message",
                        style = SaferType.BodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
                        color = SaferColors.Grey600
                    )
                }
                inner()
            }
        }
    )
}

/** One label and its value, with the label in a fixed-width column so values line up. */
@Composable
private fun FactRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = SaferType.SectionLabel, color = SaferColors.Grey600, modifier = Modifier.width(88.dp).padding(top = 3.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/**
 * Where this message says you are: the coordinates and how old they are (an `OLD` tag after
 * 15 minutes), a short wait note while the GPS looks, or "No position" with a way to turn location on.
 */
@Composable
private fun PositionFact(
    fix: PositionFix?,
    now: Long,
    finding: Boolean,
    locationOn: Boolean,
    onTurnOn: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            fix != null -> {
                Text(
                    formatCoordinates(fix.latitude, fix.longitude),
                    style = SaferType.CallSign.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    color = SaferColors.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(fix.ageLabel(now), style = SaferType.Caption, color = SaferColors.Grey900)
                    if (fix.isStale(now)) {
                        val chip = RoundedCornerShape(6.dp)
                        Text(
                            "OLD",
                            style = SaferType.SectionLabel,
                            color = SaferColors.Ink,
                            modifier = Modifier
                                .clip(chip)
                                .background(SaferColors.WarningTint)
                                .border(1.dp, SaferColors.WarningBorder, chip)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            finding -> Text("Finding your position…", style = SaferType.Caption, color = SaferColors.Grey900)
            else -> Text("No position. Sending text only.", style = SaferType.Caption, color = SaferColors.Grey900)
        }
        if (!locationOn) {
            Text(
                "Location is off. Turn it on to send where you are.",
                style = SaferType.Caption,
                color = SaferColors.AlertText
            )
            Text(
                "Turn on location",
                style = SaferType.RowTitle.copy(fontSize = 15.sp),
                color = SaferColors.White,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SaferColors.Accent)
                    .clickable(role = Role.Button, onClick = onTurnOn)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}
