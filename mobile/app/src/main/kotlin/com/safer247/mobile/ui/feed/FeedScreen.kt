package com.safer247.mobile.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.aprs.afsk.RxState
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SecondaryButton
import com.safer247.mobile.ui.components.StatusStrip
import com.safer247.mobile.ui.components.TextAction
import com.safer247.mobile.ui.components.TypeBadge
import com.safer247.mobile.ui.formatStamp
import com.safer247.mobile.ui.senderLabel
import com.safer247.mobile.ui.theme.IncidentColors
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import java.time.Instant
import java.time.ZoneId

private enum class FeedTab(val label: String) { All("ALL"), Reports("REPORTS") }

/**
 * The Channel feed (prototype S1/S2): everything the radio has heard, newest first, with `ALL` and
 * `REPORTS` tabs, the radio status strip, and the two compose buttons docked at the bottom.
 * Reads from the database, so it survives closing the app.
 */
@Composable
fun FeedScreen(
    store: MessageStore,
    onFind: () -> Unit,
    onOpenReport: (Long) -> Unit,
    onQuickMessage: () -> Unit,
    onNewReport: () -> Unit
) {
    val mic = rememberRadioStarter()
    val rxState by RadioRepository.rxState.collectAsState()
    val channelBusy by RadioRepository.isChannelBusy.collectAsState()
    // null = the database has not answered yet (shows nothing, instead of flashing "Nothing heard").
    val all: List<MessageEntity>? by store.all.collectAsState(initial = null)
    val reports: List<MessageEntity>? by store.reports.collectAsState(initial = null)
    var tab by rememberSaveable { mutableStateOf(FeedTab.All) }

    val listening = rxState is RxState.Listening || rxState is RxState.MutedForTx
    // Half-duplex channel: say plainly when someone else is on the air (do not talk over them) or
    // when we are. "Busy" only means a carrier tone is being heard right now.
    val (strip, dot) = when (rxState) {
        is RxState.Listening ->
            if (channelBusy) "CHANNEL BUSY · RECEIVING" to SaferColors.Warning
            else "LISTENING" to SaferColors.Listening
        is RxState.MutedForTx -> "TRANSMITTING" to SaferColors.Warning
        is RxState.Error -> "RADIO ERROR" to SaferColors.Alert
        RxState.Idle -> "NOT LISTENING" to SaferColors.Grey400
    }

    Column(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        AppBar(title = "Channel", actionLabel = "FIND", onAction = onFind)
        FeedTabs(selected = tab, reportCount = reports?.size ?: 0, onSelect = { tab = it })
        StatusStrip(left = strip, right = "BEACON OFF", dotColor = dot)
        if (!mic.granted) MicOffBanner(onTurnOn = mic.request)

        val rows = if (tab == FeedTab.All) all else reports
        Box(Modifier.weight(1f).fillMaxWidth().background(SaferColors.White)) {
            when {
                rows == null -> Unit
                rows.isEmpty() -> EmptyFeed(tab = tab, listening = listening)
                else -> {
                    val now = Instant.now()
                    val zone = ZoneId.systemDefault()
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(rows, key = { it.id }) { message ->
                            val stamp = formatStamp(Instant.ofEpochMilli(message.receivedAtMillis), now, zone)
                            if (message.isReport) {
                                ReportRow(message, stamp, onClick = { onOpenReport(message.id) })
                            } else {
                                QuickMessageRow(message, stamp)
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SaferColors.Screen)
                .padding(horizontal = SaferDimens.Gutter, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PrimaryButton("QUICK MESSAGE", onClick = onQuickMessage, modifier = Modifier.weight(1f))
            SecondaryButton("REPORT", onClick = onNewReport, modifier = Modifier.widthIn(min = 100.dp))
        }
    }
}

/** `ALL` and `REPORTS` (with a red count of reports). A 2.5 dp bar marks the selected tab. */
@Composable
private fun FeedTabs(selected: FeedTab, reportCount: Int, onSelect: (FeedTab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(SaferColors.White)) {
        Row(
            modifier = Modifier.padding(horizontal = SaferDimens.Gutter).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            FeedTab.entries.forEach { tab ->
                val on = tab == selected
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(tab) })
                        .drawBehind {
                            if (on) {
                                val bar = 2.5.dp.toPx()
                                drawRect(SaferColors.Ink, Offset(0f, size.height - bar), Size(size.width, bar))
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tab.label,
                        style = SaferType.Label.copy(
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.52.sp
                        ),
                        color = if (on) SaferColors.Ink else SaferColors.Grey600
                    )
                    if (tab == FeedTab.Reports && reportCount > 0) {
                        Text("$reportCount", style = SaferType.SectionLabel, color = SaferColors.AlertText)
                    }
                }
            }
        }
        HorizontalDivider(color = SaferColors.HairlineStrong)
    }
}

/** Chatter: sender, the text, the time, on one row (prototype S1). Not tappable. */
@Composable
private fun QuickMessageRow(message: MessageEntity, stamp: String) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SaferDimens.Gutter, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                senderLabel(message.sender),
                style = SaferType.CallSign,
                color = SaferColors.Ink,
                modifier = Modifier.widthIn(min = 50.dp, max = 92.dp)
            )
            Text(message.body, style = SaferType.Body, color = SaferColors.Ink, modifier = Modifier.weight(1f))
            Text(stamp, style = SaferType.Meta, color = SaferColors.Grey600)
        }
        HorizontalDivider(color = SaferColors.Hairline)
    }
}

/**
 * A report: a 4 dp bar and a faint tint in the type's colour, the type word, the description and
 * `sender  ·  report ID` underneath (prototype S1). Tapping opens Report Detail.
 */
@Composable
private fun ReportRow(message: MessageEntity, stamp: String, onClick: () -> Unit) {
    val typeName = message.typeName.orEmpty()
    val colors = IncidentColors.forName(typeName)
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(SaferColors.White)
                .background(colors.fill.copy(alpha = 0.06f))
                .clickable(role = Role.Button, onClickLabel = "Open report", onClick = onClick)
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(colors.fill))
            Column(
                modifier = Modifier.weight(1f).padding(start = 14.dp, end = SaferDimens.Gutter, top = 14.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(typeName, modifier = Modifier.weight(1f))
                    Text(stamp, style = SaferType.Meta, color = SaferColors.Grey600)
                }
                Text(message.body, style = SaferType.BodyLarge, color = SaferColors.Ink)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(senderLabel(message.sender), style = SaferType.Meta, color = SaferColors.Grey600)
                    Text(message.reportId.orEmpty(), style = SaferType.Meta.copy(fontWeight = FontWeight.Medium), color = SaferColors.Grey700)
                }
            }
        }
        HorizontalDivider(color = SaferColors.Hairline)
    }
}

@Composable
private fun EmptyFeed(tab: FeedTab, listening: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(SaferDimens.Gutter * 1.5f),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (tab == FeedTab.All) "Nothing heard yet" else "No reports yet",
            style = SaferType.Title,
            color = SaferColors.Ink
        )
        Text(
            if (listening) "This phone is listening on the channel. New messages appear here." else "The radio is not listening. Check the microphone.",
            style = SaferType.Body,
            color = SaferColors.Grey700,
            textAlign = TextAlign.Center
        )
    }
}

/** Shown while the microphone permission is off: without it the phone hears nothing. */
@Composable
private fun MicOffBanner(onTurnOn: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SaferColors.AlertTint)
            .padding(start = SaferDimens.Gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Microphone is off. You will not hear the radio.",
            style = SaferType.Body,
            color = SaferColors.AlertInk,
            modifier = Modifier.weight(1f).padding(vertical = 10.dp)
        )
        TextAction("TURN ON", onClick = onTurnOn)
    }
    HorizontalDivider(color = SaferColors.AlertBorder)
}
