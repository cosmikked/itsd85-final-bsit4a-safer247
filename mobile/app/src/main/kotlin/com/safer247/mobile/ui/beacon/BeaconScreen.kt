package com.safer247.mobile.ui.beacon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.radio.BeaconOutcome
import com.safer247.mobile.radio.BeaconResult
import com.safer247.mobile.radio.BeaconSchedule
import com.safer247.mobile.radio.BeaconScheduler
import com.safer247.mobile.radio.BeaconState
import com.safer247.mobile.radio.RadioForegroundService
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.ui.PositionState
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.Callout
import com.safer247.mobile.ui.components.CalloutKind
import com.safer247.mobile.ui.components.PositionFact
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SaferToast
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.formatStamp
import com.safer247.mobile.ui.rememberPositionState
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** A skipped or failed attempt is shown for this long, then the screen goes back to normal. */
private const val NOTICE_MS = 15 * 60_000L

/**
 * Beacon tab (Design canvas option 2, status card): a card that says `Off`, or counts down while repeating;
 * below it the actions. `BEACON MY POSITION NOW` sends one beacon; the Repeat card sends one now and then one
 * every 5 minutes for the chosen time. While repeating the card shows the time left and the next beacon, a
 * tally says how the rounds went, and `STOP REPEATING` ends it. The extra one-shot button stays available.
 *
 * The state lives in [BeaconScheduler], not here, so leaving the tab changes nothing. A beacon needs a recent
 * position (15 minutes); without one the attempt is skipped and the screen says so, it is never sent late.
 */
@Composable
fun BeaconScreen(callSign: String) {
    val context = LocalContext.current
    val position = rememberPositionState()
    val state by BeaconScheduler.state.collectAsState()
    val lastBeacon by BeaconScheduler.lastBeacon.collectAsState()
    val lastResult by BeaconScheduler.lastResult.collectAsState()
    val sending by BeaconScheduler.sending.collectAsState()
    val transmitting by RadioRepository.isTransmitting.collectAsState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    // Position in the background needs the service to declare the location type, which Android only allows
    // once location is granted: starting it again updates the type.
    LaunchedEffect(position.granted) {
        if (position.granted) RadioForegroundService.start(context)
    }

    var duration by rememberSaveable { mutableIntStateOf(BeaconSchedule.DEFAULT_DURATION_MIN) }
    val running = state as? BeaconState.Repeating
    val canSend = position.granted && !sending && !transmitting

    Box(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        Column(Modifier.fillMaxSize()) {
            AppBar(title = "Beacon")
            HorizontalDivider(color = SaferColors.Hairline)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SaferDimens.PagePad, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (running == null) OffCard(position, lastBeacon?.atMs) else RunningCard(running, now)

                if (running != null) StatsCard(running, lastBeacon?.atMs)

                if (!position.granted) {
                    Callout(CalloutKind.Error, "Location is off", "A beacon needs your position. Turn it on to send one.")
                    PrimaryButton("TURN ON LOCATION", onClick = position.request, modifier = Modifier.fillMaxWidth())
                } else {
                    Notice(lastResult, running, now)
                }

                if (running != null) {
                    BeaconButton("STOP REPEATING", null, Look.Danger, 64.dp, enabled = true, onClick = BeaconScheduler::stop)
                    BeaconButton(
                        "BEACON MY POSITION NOW", null, Look.Outline, 56.dp, enabled = canSend,
                        onClick = { BeaconScheduler.sendNow(context, callSign) }
                    )
                    Text(
                        "The extra beacon does not change the schedule. $MISSED",
                        style = SaferType.Caption,
                        color = SaferColors.Grey900,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    BeaconButton(
                        "BEACON MY POSITION NOW", "ONE SHOT · ABOUT 4 SECONDS", Look.Dark, 76.dp, enabled = canSend,
                        onClick = { BeaconScheduler.sendNow(context, callSign) }
                    )
                    RepeatCard(
                        duration = duration,
                        onDuration = { duration = it },
                        enabled = canSend,
                        onStart = { BeaconScheduler.start(context, callSign, duration) }
                    )
                    Text(MISSED, style = SaferType.Caption, color = SaferColors.Grey900, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
        // Floats over the screen so showing it never moves anything.
        SaferToast(
            visible = sending,
            text = "Sending position…",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)
        )
    }
}

private const val MISSED = "Messages arriving while your position is being sent may be missed."

/** `14:33` for a moment in time, in the phone's time zone. */
private fun clock(ms: Long): String = formatStamp(Instant.ofEpochMilli(ms), Instant.now(), ZoneId.systemDefault())

/** The card while not beaconing: `Off`, what it means, and the position a beacon would carry. */
@Composable
private fun OffCard(position: PositionState, lastSentMs: Long?) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SaferColors.White)
            .border(1.5.dp, SaferColors.Ink, shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).border(2.5.dp, SaferColors.Grey700, CircleShape))
            Text("BEACON", style = SaferType.SectionLabel.copy(fontSize = 11.sp), color = SaferColors.Grey700)
        }
        Text("Off", style = SaferType.Headline.copy(fontSize = 52.sp, lineHeight = 54.sp), color = SaferColors.Ink)
        Text("Not sending your position. Still listening for messages.", style = SaferType.Caption, color = SaferColors.Grey900)
        HorizontalDivider(color = SaferColors.Hairline)
        Row(verticalAlignment = Alignment.Top) {
            Text("POSITION", style = SaferType.SectionLabel, color = SaferColors.Grey600, modifier = Modifier.width(88.dp).padding(top = 3.dp))
            Box(Modifier.weight(1f)) { PositionFact(position, noPositionText = "No recent position.") }
        }
        HorizontalDivider(color = SaferColors.Hairline)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LAST BEACON", style = SaferType.SectionLabel, color = SaferColors.Grey600, modifier = Modifier.width(88.dp))
            Text(lastSentMs?.let { "Sent ${clock(it)}" } ?: "None yet", style = SaferType.BodyLarge, color = SaferColors.Ink)
        }
    }
}

/** The card while repeating: the time left in large type, and when the next beacon goes out. */
@Composable
private fun RunningCard(state: BeaconState.Repeating, now: Long) {
    val shape = RoundedCornerShape(20.dp)
    val remaining = BeaconSchedule.remainingMs(state.startMs, state.durationMin, now)
    val next = BeaconSchedule.nextDueMs(state.startMs, state.durationMin, now)
    val onBlue = SaferColors.White
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(SaferColors.AccentTintInk).padding(24.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(onBlue, CircleShape))
                Text("BEACON ON", style = SaferType.SectionLabel.copy(fontSize = 11.sp), color = onBlue)
            }
            Text("EVERY 5 MIN", style = SaferType.SectionLabel.copy(fontSize = 11.sp), color = onBlue.copy(alpha = 0.8f))
        }
        Spacer(Modifier.height(22.dp))
        Text(
            BeaconSchedule.formatCountdown(remaining),
            style = SaferType.Field.copy(fontSize = 64.sp, lineHeight = 64.sp, fontWeight = FontWeight.Bold),
            color = onBlue
        )
        Spacer(Modifier.height(6.dp))
        Text("remaining", style = SaferType.Detail, color = onBlue.copy(alpha = 0.85f))
        Spacer(Modifier.height(22.dp))
        HorizontalDivider(color = onBlue.copy(alpha = 0.22f))
        Spacer(Modifier.height(16.dp))
        if (next != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Text("Next beacon in", style = SaferType.BodyLarge, color = onBlue.copy(alpha = 0.9f))
                Text(
                    BeaconSchedule.formatCountdown(next - now),
                    style = SaferType.CallSign.copy(fontSize = 22.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
                    color = onBlue
                )
            }
        } else {
            Text("Last beacon sent. Turning off soon.", style = SaferType.BodyLarge, color = onBlue.copy(alpha = 0.9f))
        }
    }
}

/** How the scheduled rounds went (three numbers) and when the last beacon went out. */
@Composable
private fun StatsCard(state: BeaconState.Repeating, lastSentMs: Long?) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Stat(state.tally.sent, "SENT", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(SaferColors.Hairline))
            Stat(state.tally.skipped, "SKIPPED", Modifier.weight(1f))
            Box(Modifier.width(1.dp).fillMaxHeight().background(SaferColors.Hairline))
            Stat(state.tally.failed, "FAILED", Modifier.weight(1f))
        }
        HorizontalDivider(color = SaferColors.Hairline)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("LAST BEACON", style = SaferType.SectionLabel, color = SaferColors.Grey600)
            Text(lastSentMs?.let { "Sent ${clock(it)}" } ?: "None yet", style = SaferType.BodyLarge, color = SaferColors.Ink)
        }
    }
}

@Composable
private fun Stat(count: Int, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(count.toString(), style = SaferType.Headline.copy(fontSize = 30.sp, lineHeight = 30.sp), color = SaferColors.Ink)
        Text(label, style = SaferType.SectionLabel, color = SaferColors.Grey600)
    }
}

/** The Repeat card: the three durations, then the button that names the one chosen. */
@Composable
private fun RepeatCard(duration: Int, onDuration: (Int) -> Unit, enabled: Boolean, onStart: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text("Repeat", style = SaferType.RowTitle.copy(fontWeight = FontWeight.Bold), color = SaferColors.Ink)
            Text("EVERY 5 MIN", style = SaferType.SectionLabel.copy(fontSize = 11.sp), color = SaferColors.Grey700)
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BeaconSchedule.DURATIONS_MIN.forEach { minutes ->
                DurationChip(minutes, selected = minutes == duration, onClick = { onDuration(minutes) }, modifier = Modifier.weight(1f))
            }
        }
        PrimaryButton("START REPEATING · $duration MIN", onClick = onStart, enabled = enabled, modifier = Modifier.fillMaxWidth())
    }
}

/** A duration choice: the chosen one is filled dark with a check, so it never depends on colour alone. */
@Composable
private fun DurationChip(minutes: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(if (selected) SaferColors.Ink else SaferColors.White)
            .border(1.5.dp, if (selected) SaferColors.Ink else SaferColors.Grey400, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) SaferIcon(SaferIcons.Check, SaferColors.White, size = 16.dp)
        Text(
            "$minutes min",
            style = SaferType.RowTitle.copy(fontWeight = FontWeight.Bold),
            color = if (selected) SaferColors.White else SaferColors.Ink
        )
    }
}

/** What the newest attempt says, if it was skipped or failed and is recent. Sent attempts need no notice. */
@Composable
private fun Notice(result: BeaconResult?, running: BeaconState.Repeating?, now: Long) {
    if (result == null || result.outcome == BeaconOutcome.SENT || now - result.atMs > NOTICE_MS) return
    when (result.outcome) {
        BeaconOutcome.SKIPPED ->
            if (running != null) {
                val next = BeaconSchedule.nextDueMs(running.startMs, running.durationMin, now)
                Callout(
                    CalloutKind.Warning,
                    "Skipped ${clock(result.atMs)}, no recent position",
                    if (next != null) "Nothing was sent. Next try ${clock(next)}." else "Nothing was sent."
                )
            } else {
                Callout(CalloutKind.Warning, "No recent position", "Nothing was sent. Try again when the position above is recent.")
            }
        BeaconOutcome.FAILED ->
            Callout(CalloutKind.Error, "Could not send ${clock(result.atMs)}", "Check the speaker volume. Your position was not sent.")
        BeaconOutcome.SENT -> Unit
    }
}

private enum class Look { Dark, Outline, Danger }

/** A big action button; [sub] is a small second line (`ONE SHOT · ABOUT 4 SECONDS`). */
@Composable
private fun BeaconButton(label: String, sub: String?, look: Look, minHeight: Dp, enabled: Boolean, onClick: () -> Unit) {
    val container = when (look) {
        Look.Dark -> SaferColors.Ink
        Look.Outline -> SaferColors.White
        Look.Danger -> SaferColors.Alert
    }
    val content = if (look == Look.Outline) SaferColors.Ink else SaferColors.White
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
        shape = MaterialTheme.shapes.medium,
        border = if (look == Look.Outline) androidx.compose.foundation.BorderStroke(1.5.dp, if (enabled) SaferColors.Ink else SaferColors.Grey400) else null,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = SaferColors.Strip,
            disabledContentColor = SaferColors.Grey600
        )
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = SaferType.Button.copy(fontSize = 16.sp))
            if (sub != null) Text(sub, style = SaferType.SectionLabel.copy(fontSize = 11.sp), color = content.copy(alpha = 0.85f))
        }
    }
}
