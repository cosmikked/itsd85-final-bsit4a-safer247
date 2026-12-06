package com.safer247.mobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.radio.RadioRepository
import com.safer247.mobile.radio.Retransmit
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferType
import kotlinx.coroutines.delay

/**
 * The `RETRANSMIT` button of "Your message" and Report Detail (Design canvas direction A). It is one big dark
 * button with three looks: ready, waiting (`RETRANSMIT IN 9 S`, counted down here, right after a send that
 * went out, because HQ drops an identical message that comes too soon), and disabled while a send is going out.
 * If the channel looks busy when it is tapped, the same `WAIT` / `SEND ANYWAY` warning as the composers
 * appears; it never blocks.
 *
 * It restarts the same database row through [RadioRepository.retransmit], so the screen showing [row] updates
 * by itself (Sending…, then Sent or Not sent).
 */
@Composable
fun RetransmitControls(row: MessageEntity, store: MessageStore, modifier: Modifier = Modifier) {
    val channelBusy by RadioRepository.isChannelBusy.collectAsState()
    val transmitting by RadioRepository.isTransmitting.collectAsState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(row.receivedAtMillis, row.txStatus) {
        now = System.currentTimeMillis()
        while (Retransmit.waitMs(row.txStatus, row.receivedAtMillis, now) > 0L) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    val waitMs = Retransmit.waitMs(row.txStatus, row.receivedAtMillis, now)
    val enabled = waitMs == 0L && row.txStatus != TxStatus.SENDING && !transmitting

    var warned by remember { mutableStateOf(false) }
    LaunchedEffect(channelBusy) { if (!channelBusy) warned = false }
    val showBusy = warned && channelBusy

    val sendNow = {
        warned = false
        RadioRepository.retransmit(row, store)
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showBusy) {
            Callout(
                kind = CalloutKind.Warning,
                title = "Channel busy",
                body = "Someone may be on the air. Wait for a pause, or send anyway."
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("WAIT", onClick = { warned = false }, modifier = Modifier.weight(1f))
                InkButton("SEND ANYWAY", enabled = true, onClick = sendNow, height = 58, modifier = Modifier.weight(2f))
            }
        } else {
            InkButton(
                label = Retransmit.buttonLabel(waitMs),
                enabled = enabled,
                onClick = { if (channelBusy) warned = true else sendNow() },
                height = 64,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun InkButton(label: String, enabled: Boolean, onClick: () -> Unit, height: Int, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = height.dp),
        shape = MaterialTheme.shapes.medium,
        border = if (enabled) null else BorderStroke(1.dp, SaferColors.HairlineStrong),
        colors = ButtonDefaults.buttonColors(
            containerColor = SaferColors.Ink,
            contentColor = SaferColors.White,
            disabledContainerColor = SaferColors.Strip,
            disabledContentColor = SaferColors.Grey600
        )
    ) {
        Text(label, style = SaferType.Button.copy(fontSize = 17.sp))
    }
}

/** `SENT`, `NOT SENT` or `SENDING…` with an icon, so the state never depends on colour alone. */
@Composable
fun TxStatusLine(status: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        when (status) {
            TxStatus.SENDING -> {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = SaferColors.Ink,
                    trackColor = SaferColors.HairlineStrong,
                    strokeWidth = 2.5.dp
                )
                Text("SENDING…", style = SaferType.Overline, color = SaferColors.Grey700)
            }
            TxStatus.FAILED -> {
                SaferIcon(SaferIcons.AlertCircle, SaferColors.AlertText, size = 16.dp)
                Text("NOT SENT", style = SaferType.Overline, color = SaferColors.AlertText)
            }
            else -> {
                SaferIcon(SaferIcons.Check, SaferColors.AllowedInk, size = 16.dp)
                Text("SENT", style = SaferType.Overline, color = SaferColors.AllowedInk)
            }
        }
    }
}

/**
 * What the status means in plain words, never "delivered": the channel gives no delivery confirmation, and
 * a failed send only tells us this phone could not play the audio.
 */
@Composable
fun TxStatusNote(status: String?) {
    if (status == TxStatus.FAILED) {
        Callout(
            kind = CalloutKind.Error,
            title = "Nothing went out on the channel",
            body = "Your phone could not play the audio. Check the speaker volume."
        )
    } else {
        Text(
            "This channel gives no delivery confirmation. Sending again is normal practice when conditions are poor.",
            style = SaferType.Caption,
            color = SaferColors.Grey900
        )
    }
}
