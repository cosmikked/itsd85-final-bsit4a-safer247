package com.safer247.mobile.data

import android.content.Context
import com.safer247.aprs.model.AprsPacket
import com.safer247.mobile.location.PositionFix
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * The one place the rest of the app reads and writes received messages: the radio service calls
 * [record]; the Feed and Report Detail screens observe the flows. The database keeps the newest
 * [KEEP] messages.
 */
class MessageStore(private val dao: MessageDao) {

    constructor(context: Context) : this(AppDatabase.get(context).messageDao())

    val all: Flow<List<MessageEntity>> = dao.observeAll()
    val reports: Flow<List<MessageEntity>> = dao.observeReports()

    fun message(id: Long): Flow<MessageEntity?> = dao.observe(id)

    /** Saves [packet] if the feed shows it; returns whether it was saved. */
    suspend fun record(packet: AprsPacket, receivedAt: Instant): Boolean = recordSaved(packet, receivedAt) != null

    /** Like [record], but returns the saved row (with its id), or null when the feed does not show this packet. */
    suspend fun recordSaved(packet: AprsPacket, receivedAt: Instant): MessageEntity? {
        val entity = packet.toMessageEntity(receivedAt) ?: return null
        val id = dao.insert(entity)
        dao.trim(KEEP)
        return entity.copy(id = id)
    }

    /**
     * Saves a message this phone is about to send, marked SENDING, and returns its row id so
     * the result can be recorded with [markTx]. [at] is the send time; [fix] is the position that
     * goes with it, if any. A report passes [kind] = [MessageKind.REPORT] with its [typeName] and
     * [reportId], and [text] is its description.
     */
    suspend fun recordOutgoing(
        sender: String,
        text: String,
        fix: PositionFix?,
        at: Instant,
        kind: String = MessageKind.QUICK,
        typeName: String? = null,
        reportId: String? = null
    ): Long {
        val id = dao.insert(
            MessageEntity(
                receivedAtMillis = at.toEpochMilli(),
                kind = kind,
                sender = sender,
                body = text,
                typeName = typeName,
                reportId = reportId,
                latitude = fix?.latitude,
                longitude = fix?.longitude,
                outgoing = true,
                txStatus = TxStatus.SENDING
            )
        )
        dao.trim(KEEP)
        return id
    }

    /** A retransmit of row [id] is about to go out: SENDING again, time [at], one more attempt. */
    suspend fun recordRetransmit(id: Long, at: Instant) = dao.restart(id, at.toEpochMilli())

    /** Records how a send ended: [TxStatus.SENT] or [TxStatus.FAILED]. */
    suspend fun markTx(id: Long, status: String) = dao.setTxStatus(id, status)

    /** Called once when the app starts: a send that was cut off by the app being killed did not finish. */
    suspend fun failUnfinishedSends() = dao.failUnfinished()

    companion object {
        const val KEEP = 500
    }
}
