package com.safer247.mobile.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.radio.QuickMessageDraft
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.radio.ReportDraft
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.FactDivider
import com.safer247.mobile.ui.components.FactRow
import com.safer247.mobile.ui.components.FactsCard
import com.safer247.mobile.ui.components.MessageField
import com.safer247.mobile.ui.components.PositionFact
import com.safer247.mobile.ui.components.SendBar
import com.safer247.mobile.ui.rememberPositionState
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/**
 * New report, step 2 of 2 (prototype S7): the type is the screen title, the description is the one
 * field, and who it is from, where you are and the report ID are stated as facts that go with it.
 * The report ID is made before sending so it can be quoted by voice, and it is the exact ID sent.
 *
 * SEND REPORT hands the report to [RadioRepository.send] and leaves at once ([onSent]); the Feed's own
 * report row then shows it going out. As in Quick Message, a busy channel or a missing position warns but
 * never blocks.
 */
@Composable
fun ReportDescribeScreen(
    callSign: String,
    typeName: String,
    reportId: String,
    description: String,
    onDescription: (String) -> Unit,
    store: MessageStore,
    onBack: () -> Unit,
    onSent: () -> Unit
) {
    val position = rememberPositionState()
    val usableFix = position.fix
    var note by remember { mutableStateOf<String?>(null) }

    val channelBusy by RadioRepository.isChannelBusy.collectAsState()
    val transmitting by RadioRepository.isTransmitting.collectAsState()
    var warned by remember { mutableStateOf(false) }
    LaunchedEffect(channelBusy) { if (!channelBusy) warned = false }
    val showBusy = warned && channelBusy

    val sendable = ReportDraft.isSendable(typeName, description)
    val airtime = remember(description, usableFix, callSign, typeName, reportId) {
        if (!sendable) null
        else runCatching {
            QuickMessageDraft.airtimeSeconds(ReportDraft.encode(callSign, typeName, reportId, description, usableFix))
        }.getOrNull()
    }

    val sendNow: () -> Unit = {
        RadioRepository.send(Payload.IncidentReport(callSign, typeName, reportId, description.trim()), usableFix, store)
        onSent()
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(
        Modifier
            .fillMaxSize()
            .background(SaferColors.Screen)
            .imePadding()
    ) {
        AppBar(title = "$typeName · 2 of 2", onBack = onBack)
        HorizontalDivider(color = SaferColors.Hairline)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad, vertical = 16.dp)
        ) {
            Text("WHAT IS HAPPENING?", style = SaferType.Overline, color = SaferColors.Grey700)
            Spacer(Modifier.height(8.dp))
            MessageField(
                value = description,
                onValueChange = { typed ->
                    val cleaned = ReportDraft.cleanDescription(typed)
                    onDescription(cleaned.text)
                    note = when {
                        cleaned.droppedUnsupported -> "Some characters can't be sent (emoji, accents, curly quotes)."
                        cleaned.cutToLimit -> "${ReportDraft.MAX_DESCRIPTION} characters is the most a report can carry."
                        else -> null
                    }
                },
                placeholder = "What you see, where exactly, who needs help",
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
                    "${description.length} / ${ReportDraft.MAX_DESCRIPTION}",
                    style = SaferType.Step.copy(fontSize = 13.sp),
                    color = if (description.length >= ReportDraft.MAX_DESCRIPTION) SaferColors.AlertText else SaferColors.Grey700,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }

            Spacer(Modifier.height(24.dp))
            Text("SENT WITH YOUR REPORT", style = SaferType.Overline, color = SaferColors.Grey700)
            Spacer(Modifier.height(8.dp))
            FactsCard {
                FactRow("FROM") {
                    Text(callSign, style = SaferType.CallSign.copy(fontSize = 15.sp, lineHeight = 20.sp), color = SaferColors.Ink)
                }
                FactDivider()
                FactRow("POSITION") {
                    PositionFact(position, noPositionText = "No position. HQ will not see this on the map.")
                }
                FactDivider()
                FactRow("REPORT ID") {
                    Text(reportId, style = SaferType.CallSign.copy(fontSize = 15.sp, lineHeight = 20.sp), color = SaferColors.Ink)
                }
            }
            if (transmitting) {
                Spacer(Modifier.height(12.dp))
                Text("Still sending your last message.", style = SaferType.Caption, color = SaferColors.Grey900)
            }
        }

        SendBar(
            label = "SEND REPORT",
            enabled = sendable && !transmitting,
            showBusy = showBusy,
            onSend = { if (channelBusy) warned = true else sendNow() },
            onWait = { warned = false },
            onSendAnyway = sendNow
        )
    }
}
