package com.safer247.mobile.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** The two kinds of message the feed shows. Stored as these short codes (the same tags as on the air). */
object MessageKind {
    const val QUICK = "QM"
    const val REPORT = "IR"
}

/** How far a message this phone sent has got. Stored as these words. */
object TxStatus {
    const val SENDING = "SENDING"
    const val SENT = "SENT"
    const val FAILED = "FAILED"
}

/**
 * One message in the feed: heard on the radio, or sent by this phone ([outgoing]). Only SAFER 247
 * quick messages and incident reports are kept (see [toMessageEntity]).
 *
 * [body] is the message text for a quick message and the description for a report; the three
 * report-only fields are null for a quick message. Coordinates are null when the sender's phone
 * had no GPS fix. For a message this phone sent, [sender] is its own call sign, [receivedAtMillis]
 * is the time it was sent, and [txStatus] says whether it is still going out, went out, or failed;
 * for a message heard on the radio [outgoing] is false and [txStatus] is null. A retransmit reuses the
 * same row: [receivedAtMillis] becomes the time of the newest attempt and [attempts] goes up by one.
 */
@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receivedAtMillis: Long,
    val kind: String,
    val sender: String,
    val body: String,
    val typeName: String? = null,
    val reportId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val outgoing: Boolean = false,
    val txStatus: String? = null,
    /** How many times this phone has sent it: 1 for the first send, +1 for every retransmit. */
    val attempts: Int = 1
) {
    val isReport: Boolean get() = kind == MessageKind.REPORT
}
