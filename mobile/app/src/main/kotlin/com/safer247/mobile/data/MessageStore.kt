package com.safer247.mobile.data

import android.content.Context
import com.safer247.aprs.model.AprsPacket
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
    suspend fun record(packet: AprsPacket, receivedAt: Instant): Boolean {
        val entity = packet.toMessageEntity(receivedAt) ?: return false
        dao.insert(entity)
        dao.trim(KEEP)
        return true
    }

    companion object {
        const val KEEP = 500
    }
}
