package com.safer247.mobile.data

/** A dispatch addressed to this phone, read from a Command Center quick message. */
data class Dispatch(
    val messageId: Long,
    val receivedAtMillis: Long,
    /** What the dispatcher wrote, without the `DISPATCH <call sign>:` start and the `(RPT-...)` end. */
    val summary: String,
    /** The report this is about; null if the text carries none (then it cannot be confirmed). */
    val reportCode: String?
)

/** Whether this phone has confirmed "en route" for a dispatch. */
enum class AckState { None, Sending, Acked, Failed }

data class PinnedDispatch(val dispatch: Dispatch, val ack: AckState)

/**
 * The dispatch convention (PRD §4.0): the console sends an ordinary quick message
 * `[QM|S247]DISPATCH <CALL>: <Type> at <Barangay> (<RPT_ID>)`, and a unit confirms with an ordinary
 * quick message `ACK <RPT_ID> En route`. Nothing new goes on the air; this only reads what is already
 * stored. Pure, so it is tested on the computer.
 */
object DispatchParser {

    private const val COMMAND_CENTER = "S247"
    private val TRAILING_CODE = Regex("""\(([A-Za-z0-9-]{1,12})\)\s*$""")
    private val LOOSE_CODE = Regex("""\bRPT-[A-Za-z0-9]{1,8}\b""", RegexOption.IGNORE_CASE)

    /** The confirmation text the console recognises (`ACK <code> ...` becomes a note on the incident). */
    fun ackText(reportCode: String): String = "ACK $reportCode En route"

    /** The dispatch in [message] if it is one for [myCallSign], else null. */
    fun parse(message: MessageEntity, myCallSign: String): Dispatch? {
        if (message.outgoing || message.kind != MessageKind.QUICK) return null
        if (!message.sender.equals(COMMAND_CENTER, ignoreCase = true)) return null

        val start = Regex(
            """^\s*DISPATCH\s+${Regex.escape(myCallSign.trim())}\s*:\s*(.*)$""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val rest = start.matchEntire(message.body)?.groupValues?.get(1)?.trim() ?: return null

        val trailing = TRAILING_CODE.find(rest)
        val (summary, code) = if (trailing != null) {
            rest.removeRange(trailing.range).trim() to trailing.groupValues[1].uppercase()
        } else {
            rest to LOOSE_CODE.find(rest)?.value?.uppercase()
        }
        return Dispatch(
            messageId = message.id,
            receivedAtMillis = message.receivedAtMillis,
            summary = summary.ifBlank { "You have been dispatched" },
            reportCode = code
        )
    }

    /**
     * The dispatch to pin at the top of the Feed: the newest one for this phone with an id above
     * [dismissedUpToId], and whether it has been confirmed. [messages] is the feed, newest first.
     *
     * Confirmed means an own quick message sent after it that says `ACK <same code> ...`. A message
     * still sending counts as [AckState.Sending]; one that failed leaves the button available again.
     */
    fun pinned(messages: List<MessageEntity>, myCallSign: String, dismissedUpToId: Long): PinnedDispatch? {
        val dispatch = messages.firstNotNullOfOrNull { parse(it, myCallSign) }
            ?.takeIf { it.messageId > dismissedUpToId } ?: return null
        val code = dispatch.reportCode ?: return PinnedDispatch(dispatch, AckState.None)

        val ack = Regex("""^\s*ACK\s+${Regex.escape(code)}\b""", RegexOption.IGNORE_CASE)
        val replies = messages.filter { it.outgoing && it.id > dispatch.messageId && ack.containsMatchIn(it.body) }
        val state = when {
            replies.any { it.txStatus == TxStatus.SENT } -> AckState.Acked
            replies.any { it.txStatus == TxStatus.SENDING } -> AckState.Sending
            replies.any { it.txStatus == TxStatus.FAILED } -> AckState.Failed
            else -> AckState.None
        }
        return PinnedDispatch(dispatch, state)
    }
}
