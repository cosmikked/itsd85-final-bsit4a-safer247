package com.safer247.mobile.ui.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.data.AckState
import com.safer247.mobile.data.PinnedDispatch
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.components.SecondaryButton
import com.safer247.mobile.ui.components.TextAction
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferType

/**
 * The pinned Dispatch card (Design canvas option C): one 64 dp red-tinted row with the dispatch text
 * and a one-tap `EN ROUTE` button, pinned under the status strip on every tab. Tapping the row
 * opens the full card (whole text, report code, a bigger button, `DISMISS`).
 *
 * `EN ROUTE` sends the ordinary quick message `ACK <report code> En route` (the console files it as a
 * note on the incident). The button is only a label for that; nothing on the air is new.
 *
 * [stamp] is the time the dispatch was heard. [busy] is true while another message is going out:
 * the radio can only send one at a time, so the button waits.
 */
@Composable
fun DispatchCard(
    pinned: PinnedDispatch,
    stamp: String,
    busy: Boolean,
    onEnRoute: (reportCode: String) -> Unit,
    onDismiss: () -> Unit,
    onReply: () -> Unit
) {
    var expanded by rememberSaveable(pinned.dispatch.messageId) { mutableStateOf(false) }
    val code = pinned.dispatch.reportCode
    val enRoute = { if (code != null) onEnRoute(code) }

    Column(Modifier.fillMaxWidth().background(SaferColors.AlertTint)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(EDGE_BAR_WIDTH).fillMaxHeight().background(SaferColors.Alert))
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (expanded) "Show less" else "Show the whole dispatch"
                        ) { expanded = !expanded }
                        .heightIn(min = 64.dp)
                        .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SaferIcon(SaferIcons.Warning, SaferColors.AlertInk, size = 14.dp)
                            Text("DISPATCH · $stamp", style = SaferType.SectionLabel, color = SaferColors.AlertInk)
                        }
                        Text(
                            pinned.dispatch.summary,
                            style = SaferType.RowTitle.copy(fontSize = 16.sp, lineHeight = 20.sp),
                            color = SaferColors.Ink,
                            maxLines = if (expanded) 4 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!expanded) CompactAction(pinned.ack, hasCode = code != null, busy = busy, onEnRoute = enRoute)
                    SaferIcon(
                        SaferIcons.ChevronRight,
                        SaferColors.Grey700,
                        Modifier.width(32.dp).rotate(if (expanded) -90f else 90f),
                        size = 18.dp
                    )
                }
                if (expanded) {
                    Column(
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (code != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                Text("REPORT", style = SaferType.Meta, color = SaferColors.Grey600)
                                Text(code, style = SaferType.CallSign.copy(fontSize = 13.sp), color = SaferColors.Grey900)
                            }
                            FullAction(pinned.ack, busy = busy, onEnRoute = enRoute)
                        } else {
                            Text(
                                "This dispatch has no report code, so it can't be confirmed from here.",
                                style = SaferType.Caption,
                                color = SaferColors.Grey900
                            )
                            SecondaryButton("REPLY ON CHANNEL", onClick = onReply, modifier = Modifier.fillMaxWidth())
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextAction("DISMISS", onClick = onDismiss)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = SaferColors.AlertBorder)
    }
}

/** What sits at the right of the one-line card: the button, or how the confirmation is going. */
@Composable
private fun CompactAction(ack: AckState, hasCode: Boolean, busy: Boolean, onEnRoute: () -> Unit) {
    if (!hasCode) return
    when (ack) {
        AckState.None -> SmallButton("EN ROUTE", enabled = !busy, outlined = false, onClick = onEnRoute)
        AckState.Failed -> SmallButton("RETRY", enabled = !busy, outlined = true, onClick = onEnRoute)
        AckState.Sending -> Text("SENDING…", style = SaferType.SectionLabel, color = SaferColors.Grey700)
        AckState.Acked -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            SaferIcon(SaferIcons.Check, SaferColors.AllowedInk, size = 14.dp)
            Text("SENT", style = SaferType.SectionLabel, color = SaferColors.AllowedInk)
        }
    }
}

/** The big version, in the opened card. */
@Composable
private fun FullAction(ack: AckState, busy: Boolean, onEnRoute: () -> Unit) {
    when (ack) {
        AckState.None -> PrimaryButton("EN ROUTE", onClick = onEnRoute, enabled = !busy, modifier = Modifier.fillMaxWidth())
        AckState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Not sent. Check the speaker volume.", style = SaferType.Caption, color = SaferColors.AlertText)
            PrimaryButton("TRY AGAIN", onClick = onEnRoute, enabled = !busy, modifier = Modifier.fillMaxWidth())
        }
        AckState.Sending -> StatusBox { Text("SENDING EN ROUTE…", style = SaferType.SectionLabel.copy(fontSize = 12.sp), color = SaferColors.Grey700) }
        AckState.Acked -> StatusBox {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SaferIcon(SaferIcons.Check, SaferColors.AllowedInk, size = 16.dp)
                Text("EN ROUTE SENT", style = SaferType.SectionLabel.copy(fontSize = 12.sp), color = SaferColors.AllowedInk)
            }
        }
    }
}

@Composable
private fun StatusBox(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) { content() }
}

/** 48 dp tall button for the one-line card (a gloved thumb); [outlined] is the red retry. */
@Composable
private fun SmallButton(label: String, enabled: Boolean, outlined: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val base = Modifier
        .heightIn(min = 48.dp)
        .widthIn(min = 72.dp)
        .clip(shape)
    val styled = when {
        !enabled -> base.background(SaferColors.Strip)
        outlined -> base.background(SaferColors.White).border(1.5.dp, SaferColors.Alert, shape)
        else -> base.background(SaferColors.Accent)
    }
    Box(
        modifier = styled
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = SaferType.Label.copy(fontSize = 12.sp),
            color = when {
                !enabled -> SaferColors.Grey600
                outlined -> SaferColors.AlertText
                else -> SaferColors.White
            },
            maxLines = 1,
            softWrap = false
        )
    }
}
