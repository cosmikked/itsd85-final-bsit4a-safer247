package com.safer247.mobile.ui.report

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.radio.Retransmit
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.RetransmitControls
import com.safer247.mobile.ui.components.SaferToast
import com.safer247.mobile.ui.components.TxStatusNote
import com.safer247.mobile.ui.formatClock
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SecondaryButton
import com.safer247.mobile.ui.formatCoordinates
import com.safer247.mobile.ui.formatDateTime
import com.safer247.mobile.ui.senderLabel
import com.safer247.mobile.ui.theme.IncidentColors
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import java.time.Instant
import java.time.ZoneId

/**
 * Report Detail (prototype S3): everything the feed row leaves out, as a plain label/value list.
 * The main action is to answer on the channel, because on a radio net replying is the real response.
 *
 * [id] is the database row id. If that row has since been trimmed off the 500-message list, the
 * screen says so instead of showing nothing.
 */
@Composable
fun ReportDetailScreen(
    store: MessageStore,
    id: Long,
    onBack: () -> Unit,
    onReply: () -> Unit
) {
    var loaded by remember(id) { mutableStateOf(false) }
    var report by remember(id) { mutableStateOf<MessageEntity?>(null) }
    LaunchedEffect(id) {
        store.message(id).collect {
            report = it
            loaded = true
        }
    }

    Box(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        Column(Modifier.fillMaxSize()) {
            AppBar(title = "Report", onBack = onBack)
            HorizontalDivider(color = SaferColors.Hairline)
            val row = report
            when {
                !loaded -> Unit
                row == null -> Text(
                    "This report is no longer on this phone.",
                    style = SaferType.Body,
                    color = SaferColors.Grey700,
                    modifier = Modifier.padding(SaferDimens.Gutter)
                )
                else -> ReportBody(row, store, onReply)
            }
        }
        SaferToast(
            visible = report?.outgoing == true && report?.txStatus == TxStatus.SENDING,
            text = "Sending…",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 170.dp)
        )
    }
}

@Composable
private fun ColumnScope.ReportBody(row: MessageEntity, store: MessageStore, onReply: () -> Unit) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val colors = IncidentColors.forName(row.typeName.orEmpty())
    val position = if (row.latitude != null && row.longitude != null) {
        formatCoordinates(row.latitude, row.longitude)
    } else {
        null
    }
    var copied by remember(row.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .background(SaferColors.White)
            .verticalScroll(rememberScrollState())
            .padding(SaferDimens.Gutter),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            row.typeName.orEmpty().uppercase(),
            style = SaferType.Label.copy(fontSize = 15.sp, lineHeight = 18.sp),
            color = colors.ink
        )
        Text(
            row.body,
            style = SaferType.Title.copy(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
            color = SaferColors.Ink
        )
        HorizontalDivider(color = SaferColors.Hairline)
        DetailRow("FROM", if (row.outgoing) "You (${row.sender})" else senderLabel(row.sender))
        DetailRow(if (row.outgoing) "SENT" else "RECEIVED", formatDateTime(Instant.ofEpochMilli(row.receivedAtMillis), zone))
        if (row.outgoing) {
            DetailRow(
                "STATUS",
                when (row.txStatus) {
                    TxStatus.SENDING -> "Sending…"
                    TxStatus.FAILED -> "Not sent"
                    else -> "Sent"
                }
            )
        }
        if (row.outgoing) {
            val at = Instant.ofEpochMilli(row.receivedAtMillis)
            DetailRow("ATTEMPTS", "${row.attempts} · ${formatClock(at, zone)}", mono = true)
        }
        DetailRow("POSITION", position ?: "No position sent", mono = position != null)
        DetailRow("REPORT ID", row.reportId ?: "-", mono = true)
        if (row.outgoing) TxStatusNote(row.txStatus)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SaferColors.Screen)
            .padding(horizontal = SaferDimens.Gutter, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Replying to your own report makes no sense: you can send it again instead.
        if (!row.outgoing) {
            PrimaryButton("REPLY ON CHANNEL", onClick = onReply, modifier = Modifier.fillMaxWidth())
        } else if (Retransmit.payloadFor(row) != null) {
            RetransmitControls(row = row, store = store)
        }
        if (position != null) {
            SecondaryButton(
                text = if (copied) "COPIED" else "COPY COORDINATES",
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Coordinates", position))
                    copied = true
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun DetailRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, style = SaferType.SectionLabel, color = SaferColors.Grey600, modifier = Modifier.width(92.dp).padding(top = 3.dp))
        Text(
            value,
            style = if (mono) SaferType.CallSign.copy(fontSize = 14.sp, lineHeight = 20.sp) else SaferType.BodyLarge,
            color = SaferColors.Ink,
            modifier = Modifier.weight(1f)
        )
    }
}
