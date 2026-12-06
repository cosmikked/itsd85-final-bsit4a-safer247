package com.safer247.mobile.ui.message

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.safer247.mobile.ui.components.TxStatusLine
import com.safer247.mobile.ui.components.TxStatusNote
import com.safer247.mobile.ui.formatCoordinates
import com.safer247.mobile.ui.formatDateTime
import com.safer247.mobile.ui.formatClock
import com.safer247.mobile.ui.report.DetailRow
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import java.time.Instant
import java.time.ZoneId

/**
 * "Your message" (prototype S4, Design canvas direction A): a quick message this phone sent. It shows how the
 * send went, the text, and the facts that went with it, and offers `RETRANSMIT`. Opened by tapping your own
 * row in the Feed; the screen stays open while a retransmit goes out and shows the result.
 *
 * [id] is the database row id. If that row has since been trimmed off the 500-message list, the screen says so.
 */
@Composable
fun SentMessageScreen(store: MessageStore, id: Long, onBack: () -> Unit) {
    var loaded by remember(id) { mutableStateOf(false) }
    var message by remember(id) { mutableStateOf<MessageEntity?>(null) }
    LaunchedEffect(id) {
        store.message(id).collect {
            message = it
            loaded = true
        }
    }

    Box(Modifier.fillMaxSize().background(SaferColors.Screen)) {
        Column(Modifier.fillMaxSize()) {
            AppBar(title = "Your message", onBack = onBack)
            HorizontalDivider(color = SaferColors.Hairline)
            val row = message
            when {
                !loaded -> Unit
                row == null || !row.outgoing -> Text(
                    "This message is no longer on this phone.",
                    style = SaferType.Body,
                    color = SaferColors.Grey700,
                    modifier = Modifier.padding(SaferDimens.Gutter)
                )
                else -> MessageBody(row, store)
            }
        }
        SaferToast(
            visible = message?.txStatus == TxStatus.SENDING,
            text = "Sending…",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 112.dp)
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MessageBody(row: MessageEntity, store: MessageStore) {
    val zone = ZoneId.systemDefault()
    val position = if (row.latitude != null && row.longitude != null) formatCoordinates(row.latitude, row.longitude) else null

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .background(SaferColors.White)
            .verticalScroll(rememberScrollState())
            .padding(SaferDimens.Gutter),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TxStatusLine(row.txStatus)
        Text(
            row.body,
            style = SaferType.Title.copy(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
            color = SaferColors.Ink
        )
        HorizontalDivider(color = SaferColors.Hairline)
        DetailRow("FROM", "You (${row.sender})")
        DetailRow("SENT", formatDateTime(Instant.ofEpochMilli(row.receivedAtMillis), zone))
        DetailRow("ATTEMPTS", "${row.attempts} · ${formatClock(Instant.ofEpochMilli(row.receivedAtMillis), zone)}", mono = true)
        DetailRow("POSITION", position ?: "No position sent", mono = position != null)
        TxStatusNote(row.txStatus)
    }

    if (Retransmit.payloadFor(row) != null) {
        RetransmitControls(
            row = row,
            store = store,
            modifier = Modifier
                .background(SaferColors.Screen)
                .padding(horizontal = SaferDimens.Gutter)
                .padding(top = 11.dp, bottom = 18.dp)
        )
    }
}
