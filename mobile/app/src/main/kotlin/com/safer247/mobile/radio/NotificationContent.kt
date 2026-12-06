package com.safer247.mobile.radio

import com.safer247.aprs.afsk.RxState
import com.safer247.mobile.data.DispatchParser
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import com.safer247.mobile.ui.senderLabel

/** What kind of alert a received message becomes. Each has its own channel, look and vibration. */
enum class AlertKind { DISPATCH, REPORT, MESSAGE }

/** Where tapping an alert goes: the Feed, or the Report Detail of the message. */
enum class AlertTarget { FEED, REPORT }

/**
 * What one alert says. [reportCode] is only set for a dispatch that carries a report code: it is what the
 * `EN ROUTE` button confirms.
 */
data class AlertContent(
    val kind: AlertKind,
    val title: String,
    val text: String,
    val subText: String?,
    val messageId: Long,
    val target: AlertTarget,
    val reportCode: String? = null
)

/**
 * The words of the phone's notifications (prototype S12), as plain functions so they are tested on the
 * computer. Only what the Feed shows is announced: quick messages and incident reports from others.
 * Beacons, plain APRS and unknown packets, and messages this phone sent, are never notified.
 */
object NotificationContent {

    /** At most this many alerts are kept in the shade; older ones are replaced. */
    const val MAX_ALERTS = 20

    /** The alert for [row] heard on the radio, or null when it should not notify. */
    fun forMessage(row: MessageEntity, myCallSign: String?): AlertContent? {
        if (row.outgoing) return null

        if (myCallSign != null) {
            DispatchParser.parse(row, myCallSign)?.let { dispatch ->
                return AlertContent(
                    kind = AlertKind.DISPATCH,
                    title = "DISPATCH · ${dispatch.summary}",
                    text = dispatch.reportCode?.let { "Report $it" } ?: "You have been dispatched",
                    subText = null,
                    messageId = row.id,
                    target = AlertTarget.FEED,
                    reportCode = dispatch.reportCode
                )
            }
        }

        return when (row.kind) {
            MessageKind.REPORT -> AlertContent(
                kind = AlertKind.REPORT,
                title = listOf(row.typeName, row.reportId).filter { !it.isNullOrBlank() }.joinToString(" · ").ifBlank { "Incident report" },
                text = row.body.ifBlank { "(no description)" },
                subText = senderLabel(row.sender),
                messageId = row.id,
                target = AlertTarget.REPORT
            )
            MessageKind.QUICK -> AlertContent(
                kind = AlertKind.MESSAGE,
                title = senderLabel(row.sender),
                text = row.body.ifBlank { "(empty message)" },
                subText = null,
                messageId = row.id,
                target = AlertTarget.FEED
            )
            else -> null
        }
    }

    /** The first line of the always-on row. Only this row ever says the phone is listening. */
    fun ongoingTitle(rx: RxState): String = when (rx) {
        RxState.Idle -> "SAFER 247 · Starting"
        RxState.Listening -> "SAFER 247 · Listening on channel"
        RxState.MutedForTx -> "SAFER 247 · Transmitting"
        is RxState.Error -> "SAFER 247 · Radio problem"
    }

    /** The second line: the call sign, then the beacon state while beaconing. */
    fun ongoingText(rx: RxState, callSign: String?, beaconLabel: String?): String = when (rx) {
        is RxState.Error -> rx.message
        RxState.Idle -> "Starting the receiver"
        else -> listOfNotNull(callSign, beaconLabel).joinToString(" · ").ifEmpty { "Listening for messages" }
    }

    /** The collapsed stack's line. */
    fun summaryText(count: Int): String = if (count == 1) "1 new message" else "$count new messages"
}
