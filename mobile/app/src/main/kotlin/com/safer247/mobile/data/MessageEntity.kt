package com.safer247.mobile.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** The two kinds of message the feed shows. Stored as these short codes (the same tags as on the air). */
object MessageKind {
    const val QUICK = "QM"
    const val REPORT = "IR"
}

/**
 * One message heard on the radio, as stored on the phone. Only SAFER 247 quick messages and
 * incident reports are kept (see [toMessageEntity]).
 *
 * [body] is the message text for a quick message and the description for a report; the three
 * report-only fields are null for a quick message. Coordinates are null when the sender's phone
 * had no GPS fix.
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
    val longitude: Double? = null
) {
    val isReport: Boolean get() = kind == MessageKind.REPORT
}
