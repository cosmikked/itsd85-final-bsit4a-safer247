package com.safer247.mobile.radio

import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import com.safer247.mobile.data.TxStatus
import com.safer247.mobile.location.PositionFix

/**
 * The rules of sending a message or report again, as plain functions so they are tested on the computer.
 *
 * A retransmit says the same thing again: the same text and the same stored position, and a report keeps its
 * report ID (so HQ treats it as the same incident). The channel gives no delivery confirmation, so sending
 * again is normal practice. The one thing to avoid is sending an identical quick message too soon after
 * a successful one: HQ drops an identical `[QM]` from the same sender within 15 seconds of it arriving as a
 * radio echo. The row's time is when the send started and a send takes about 4 seconds on the air, so the
 * wait is counted from the start with that allowance added.
 */
object Retransmit {

    /** HQ ignores an identical message from the same sender this long after it arrives. */
    const val ECHO_WINDOW_MS: Long = 15_000L

    /** About how long a send takes on the air (a little over 4 s), counted before the echo window starts. */
    const val AIRTIME_ALLOWANCE_MS: Long = 5_000L

    /** From the start of a send to the earliest safe retransmit. */
    const val WAIT_MS: Long = ECHO_WINDOW_MS + AIRTIME_ALLOWANCE_MS

    /**
     * How long until this row may be sent again. Only a send that went out ([TxStatus.SENT]) makes the
     * next one wait; a send that failed never reached the air, and one still going out is handled by the
     * button being disabled. [lastAttemptMs] is the row's time (the newest attempt).
     */
    fun waitMs(txStatus: String?, lastAttemptMs: Long, nowMs: Long): Long =
        if (txStatus != TxStatus.SENT) 0L else (lastAttemptMs + WAIT_MS - nowMs).coerceIn(0L, WAIT_MS)

    /** The button words: `RETRANSMIT`, or `RETRANSMIT IN 9 S` while waiting (a part of a second counts as a whole). */
    fun buttonLabel(waitMs: Long): String =
        if (waitMs <= 0L) "RETRANSMIT" else "RETRANSMIT IN ${(waitMs + 999L) / 1000L} S"

    /** The payload that repeats [row], or null if it is not something this phone sent. */
    fun payloadFor(row: MessageEntity): Payload? {
        if (!row.outgoing) return null
        return when (row.kind) {
            MessageKind.QUICK -> Payload.QuickMessage(row.sender, row.body)
            MessageKind.REPORT -> {
                val type = row.typeName ?: return null
                val id = row.reportId ?: return null
                Payload.IncidentReport(row.sender, type, id, row.body)
            }
            else -> null
        }
    }

    /** The stored position again (no new GPS reading), with the time of this attempt; null if none was stored. */
    fun fixFor(row: MessageEntity, nowMs: Long): PositionFix? {
        val lat = row.latitude ?: return null
        val lon = row.longitude ?: return null
        return PositionFix(lat, lon, nowMs)
    }
}
