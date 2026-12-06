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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.aprs.afsk.RxState
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.DispatchParser
import com.safer247.mobile.data.DispatchStateStore
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.location.LocationProvider
import com.safer247.mobile.radio.BeaconSchedule
import com.safer247.mobile.radio.BeaconScheduler
import com.safer247.mobile.radio.BeaconState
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.find.FindFilter
import com.safer247.mobile.ui.components.SaferIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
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
    callSign: String?,
    dispatchState: DispatchStateStore,
    onFind: () -> Unit,
    onOpenReport: (Long) -> Unit,
    onOpenSent: (Long) -> Unit,
    filter: FindFilter,
    onClearFilter: () -> Unit,
    onQuickMessage: () -> Unit,
    onNewReport: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mic = rememberRadioStarter()
    val rxState by RadioRepository.rxState.collectAsState()
    val channelBusy by RadioRepository.isChannelBusy.collectAsState()
    val txError by RadioRepository.lastTxError.collectAsState()
    // null = the database has not answered yet (shows nothing, instead of flashing "Nothing heard").
    val all: List<MessageEntity>? by store.all.collectAsState(initial = null)
    val reports: List<MessageEntity>? by store.reports.collectAsState(initial = null)
    var tab by rememberSaveable { mutableStateOf(FeedTab.All) }

    // The newest dispatch for this phone, pinned above the list until it is dismissed. Until the
    // stored "dismissed" number is read, assume everything is dismissed so a hidden card never flashes.
    val dismissedUpTo by dispatchState.dismissedUpToId.collectAsState(initial = Long.MAX_VALUE)
    val transmitting by RadioRepository.isTransmitting.collectAsState()
    val pinned = remember(all, callSign, dismissedUpTo) {
        val feed = all
        if (feed == null || callSign == null) null else DispatchParser.pinned(feed, callSign, dismissedUpTo)
    }
    val locationProvider = remember { LocationProvider(context) }

    // Messages that arrived while this screen is open are shown as "new" for a few seconds. What is
    // already in the database when the screen opens is not new.
    val fresh = remember { mutableStateListOf<Long>() }
    var knownNewestId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(all) {
        val list = all ?: return@LaunchedEffect
        val known = knownNewestId
        val newest = list.maxOfOrNull { it.id } ?: 0L
        if (known == null) {
            knownNewestId = newest
        } else if (newest > known) {
            fresh.addAll(list.filter { it.id > known && !it.outgoing }.map { it.id })
            knownNewestId = newest
        }
    }
    LaunchedEffect(fresh.size) {
        if (fresh.isNotEmpty()) {
            delay(NEW_HIGHLIGHT_MS)
            fresh.clear()
        }
    }

    // The strip's right side: `BEACON OFF`, or `BEACON ON · 22 MIN`, refreshed every 30 s while repeating.
    val beacon by BeaconScheduler.state.collectAsState()
    var beaconNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(beacon) {
        beaconNow = System.currentTimeMillis()
        while (beacon is BeaconState.Repeating) {
            delay(30_000L)
            beaconNow = System.currentTimeMillis()
        }
    }

    // The list the current tab shows, narrowed by Find. The pinned Dispatch card above is never filtered out.
    val tabRows = if (tab == FeedTab.All) all else reports
    val visibleRows = remember(tabRows, filter) {
        tabRows?.let { filter.apply(it, System.currentTimeMillis(), ZoneId.systemDefault()) }
    }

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
        StatusStrip(left = strip, right = BeaconSchedule.stripText(beacon, beaconNow), dotColor = dot)
        if (filter.isActive) FilterBar(matches = visibleRows?.size ?: 0, onClear = onClearFilter)
        if (!mic.granted) AlertBanner("Microphone is off. You will not hear the radio.", "TURN ON", mic.request)
        txError?.let { AlertBanner(it, "DISMISS", RadioRepository::dismissTxError) }
        pinned?.let { card ->
            DispatchCard(
                pinned = card,
                stamp = formatStamp(Instant.ofEpochMilli(card.dispatch.receivedAtMillis), Instant.now(), ZoneId.systemDefault()),
                busy = transmitting,
                onEnRoute = { code ->
                    if (callSign != null) scope.launch {
                        // One tap: use the position the phone already has, do not wait for the GPS.
                        val fix = locationProvider.quick()
                        RadioRepository.send(Payload.QuickMessage(callSign, DispatchParser.ackText(code)), fix, store)
                    }
                },
                onDismiss = { scope.launch { dispatchState.dismiss(card.dispatch.messageId) } },
                onReply = onQuickMessage
            )
        }

        val rows = visibleRows
        Box(Modifier.weight(1f).fillMaxWidth().background(SaferColors.White)) {
            when {
                rows == null -> Unit
                // Find narrowed everything away: say so, instead of "Nothing heard yet".
                rows.isEmpty() && filter.isActive && !tabRows.isNullOrEmpty() -> FilteredEmpty(onClearFilter)
                rows.isEmpty() -> EmptyFeed(tab = tab, listening = listening)
                // A separate list per tab, so each keeps its own scroll position and "new" count.
                else -> key(tab) { FeedList(rows, fresh, onOpenReport, onOpenSent) }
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

/** Width of the coloured bar on the edge of a report (left, in the type colour) and of your own message (right, blue). */
internal val EDGE_BAR_WIDTH = 8.dp

/** How long a just-arrived message stays highlighted, before it fades back to a normal row. */
private const val NEW_HIGHLIGHT_MS = 3_000L

/**
 * The message list. Newest is at the top. If the responder has scrolled down to read older
 * messages, a new arrival must not move the list under their thumb, so a blue "N new messages" pill
 * appears at the top instead; tapping it jumps to the newest. If they are at the top, the list
 * simply shows the new message.
 */
@Composable
private fun FeedList(
    rows: List<MessageEntity>,
    fresh: List<Long>,
    onOpenReport: (Long) -> Unit,
    onOpenSent: (Long) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val newestId = rows.firstOrNull()?.id ?: 0L

    // "At the top" is decided when a scroll ends, not by looking at the list after a new row is
    // inserted (an insertion can shift the list without the user having scrolled anywhere).
    var atTop by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .filter { !it }
            .collect { atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
    }

    // A message the user has just sent always brings the list back to the top, so they see it go out.
    val newestIsOwn = rows.firstOrNull()?.outgoing == true
    LaunchedEffect(newestId) { if (newestIsOwn) atTop = true }

    // Everything newer than this id counts as "not seen yet" while the user is scrolled away.
    var seenId by remember { mutableLongStateOf(newestId) }
    LaunchedEffect(newestId, atTop) {
        if (atTop) {
            seenId = newestId
            listState.scrollToItem(0) // keep the newest message in view
        }
    }
    val unseen = if (atTop) 0 else rows.count { it.id > seenId && !it.outgoing }

    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(rows, key = { it.id }) { message ->
                val stamp = formatStamp(Instant.ofEpochMilli(message.receivedAtMillis), now, zone)
                val isNew = message.id in fresh
                if (message.isReport) {
                    ReportRow(message, stamp, isNew, onClick = { onOpenReport(message.id) })
                } else {
                    QuickMessageRow(message, stamp, isNew, onOpenSent = { onOpenSent(message.id) })
                }
            }
        }
        if (unseen > 0) {
            val label = if (unseen == 1) "1 new message" else "$unseen new messages"
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .shadow(6.dp, RoundedCornerShape(24.dp))
                    .clip(RoundedCornerShape(24.dp))
                    .background(SaferColors.Accent)
                    .clickable(role = Role.Button, onClickLabel = "Go to the newest message") {
                        scope.launch { listState.animateScrollToItem(0) }
                    }
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SaferIcon(SaferIcons.ChevronRight, SaferColors.White, Modifier.rotate(-90f), 18.dp)
                Text(label, style = SaferType.RowTitle.copy(fontSize = 14.sp), color = SaferColors.White)
            }
        }
    }
}

/** Blue wash that is visible while a message is new and fades out over 0.6 s when it is not. */
@Composable
private fun newMessageWash(isNew: Boolean): Color {
    val color by animateColorAsState(
        targetValue = if (isNew) SaferColors.Accent.copy(alpha = 0.14f) else SaferColors.Accent.copy(alpha = 0f),
        animationSpec = tween(durationMillis = 600),
        label = "new-message-wash"
    )
    return color
}

/** Small `NEW` marker so the state is also readable without colour. */
@Composable
private fun NewMarker() {
    Text("NEW", style = SaferType.SectionLabel, color = SaferColors.Accent)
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

/**
 * One chatter row: heard on the radio (sender, text, time on one line, prototype S1) or sent by this
 * phone (the own-message layout below). A message heard on the radio is not tappable; your own opens
 * "Your message" (Sent + Retransmit).
 */
@Composable
private fun QuickMessageRow(message: MessageEntity, stamp: String, isNew: Boolean, onOpenSent: () -> Unit) {
    if (message.outgoing) {
        OwnMessageRow(message, stamp, onOpenSent)
        return
    }
    val wash = newMessageWash(isNew)
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(wash)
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
            Column(horizontalAlignment = Alignment.End) {
                Text(stamp, style = SaferType.Meta, color = SaferColors.Grey600)
                if (isNew) NewMarker()
            }
        }
        HorizontalDivider(color = SaferColors.Hairline)
    }
}

/**
 * A message this phone sent (Design canvas option D). The text reads like every other row, on the
 * left; who, when and how it went (`YOU`, the time, `SENDING…` / `SENT` / `FAILED`) stack in a
 * column on the right, and a blue bar ([EDGE_BAR_WIDTH]) marks the right edge. That mirrored edge, not a different
 * background, is what sets your own messages apart from everything you heard.
 */
@Composable
private fun OwnMessageRow(message: MessageEntity, stamp: String, onClick: () -> Unit) {
    Column(Modifier.clickable(role = Role.Button, onClickLabel = "Open your message", onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = SaferDimens.Gutter, end = 15.dp, top = 13.dp, bottom = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(message.body, style = SaferType.Body, color = SaferColors.Ink, modifier = Modifier.weight(1f))
                Column(
                    modifier = Modifier.widthIn(min = 58.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("YOU", style = SaferType.CallSign, color = SaferColors.AccentTintInk)
                    Text(stamp, style = SaferType.Meta, color = SaferColors.Grey600)
                    OwnStatus(message.txStatus)
                }
            }
            Box(Modifier.width(EDGE_BAR_WIDTH).fillMaxHeight().background(SaferColors.Accent))
        }
        HorizontalDivider(color = SaferColors.Hairline)
    }
}

/** How a message this phone sent is doing, in words (never colour alone); `SENT` also has a check. */
@Composable
private fun TxStatusMarker(status: String?) {
    when (status) {
        TxStatus.SENDING -> Text("SENDING…", style = SaferType.SectionLabel, color = SaferColors.Grey700)
        TxStatus.FAILED -> Text("FAILED", style = SaferType.SectionLabel, color = SaferColors.AlertText)
        else -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            SaferIcon(SaferIcons.Check, SaferColors.AllowedInk, size = 11.dp)
            Text("SENT", style = SaferType.SectionLabel, color = SaferColors.AllowedInk)
        }
    }
}

/** The status word plus a small `›`: your own rows open a detail screen (Sent + Retransmit). */
@Composable
private fun OwnStatus(status: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        TxStatusMarker(status)
        SaferIcon(SaferIcons.ChevronRight, SaferColors.Grey700, size = 12.dp)
    }
}

/**
 * A report: a [EDGE_BAR_WIDTH] bar and a faint tint in the type's colour, the type word, the description and
 * `sender  ·  report ID` underneath (prototype S1). Tapping opens Report Detail.
 */
@Composable
private fun ReportRow(message: MessageEntity, stamp: String, isNew: Boolean, onClick: () -> Unit) {
    val wash = newMessageWash(isNew)
    val typeName = message.typeName.orEmpty()
    val colors = IncidentColors.forName(typeName)
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .background(SaferColors.White)
                .background(colors.fill.copy(alpha = 0.06f))
                .background(wash)
                .clickable(role = Role.Button, onClickLabel = "Open report", onClick = onClick)
        ) {
            Box(Modifier.width(EDGE_BAR_WIDTH).fillMaxHeight().background(colors.fill))
            Column(
                modifier = Modifier.weight(1f).padding(start = 14.dp, end = SaferDimens.Gutter, top = 14.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(typeName, modifier = Modifier.weight(1f))
                    if (isNew) {
                        NewMarker()
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stamp, style = SaferType.Meta, color = SaferColors.Grey600)
                }
                Text(message.body, style = SaferType.BodyLarge, color = SaferColors.Ink)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    if (message.outgoing) {
                        // A report you sent: who is in words, then how far it has got.
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("YOU", style = SaferType.CallSign, color = SaferColors.AccentTintInk)
                            OwnStatus(message.txStatus)
                        }
                    } else {
                        Text(senderLabel(message.sender), style = SaferType.Meta, color = SaferColors.Grey600)
                    }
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

/** `FILTERED · 3 MATCHES` with a `CLEAR` word, under the status strip while Find is narrowing the Feed. */
@Composable
private fun FilterBar(matches: Int, onClear: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SaferColors.AccentTint)
            .padding(start = SaferDimens.Gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "FILTERED · $matches ${if (matches == 1) "MATCH" else "MATCHES"}",
            style = SaferType.Strip,
            color = SaferColors.AccentTintInk,
            modifier = Modifier.weight(1f)
        )
        TextAction("CLEAR", onClick = onClear)
    }
}

/** Find matched nothing in this tab. */
@Composable
private fun FilteredEmpty(onClear: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(SaferDimens.Gutter * 1.5f),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("No messages match", style = SaferType.Title, color = SaferColors.Ink)
        Text("Try a different word, type or day.", style = SaferType.Body, color = SaferColors.Grey700, textAlign = TextAlign.Center)
        SecondaryButton("CLEAR FILTER", onClick = onClear)
    }
}

/** A one-line red notice with one word-button: the microphone being off, or a send that failed. */
@Composable
private fun AlertBanner(message: String, actionLabel: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SaferColors.AlertTint)
            .padding(start = SaferDimens.Gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            message,
            style = SaferType.Body,
            color = SaferColors.AlertInk,
            modifier = Modifier.weight(1f).padding(vertical = 10.dp)
        )
        TextAction(actionLabel, onClick = onAction)
    }
    HorizontalDivider(color = SaferColors.AlertBorder)
}
