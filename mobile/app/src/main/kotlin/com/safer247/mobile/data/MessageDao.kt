package com.safer247.mobile.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Database access for the feed. Flows re-emit by themselves whenever a row is added or removed. */
@Dao
interface MessageDao {

    @Query("SELECT * FROM messages ORDER BY receivedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE kind = 'IR' ORDER BY receivedAtMillis DESC, id DESC")
    fun observeReports(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE id = :id")
    fun observe(id: Long): Flow<MessageEntity?>

    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Query("UPDATE messages SET txStatus = :status WHERE id = :id")
    suspend fun setTxStatus(id: Long, status: String)

    /** A retransmit starts: the same row goes back to SENDING with the new attempt time and one more attempt. */
    @Query("UPDATE messages SET txStatus = 'SENDING', receivedAtMillis = :at, attempts = attempts + 1 WHERE id = :id")
    suspend fun restart(id: Long, at: Long)

    /** Any message still marked SENDING was cut off (the app was killed mid-send): it did not finish. */
    @Query("UPDATE messages SET txStatus = 'FAILED' WHERE txStatus = 'SENDING'")
    suspend fun failUnfinished()

    /** Deletes everything except the newest [keep] rows. */
    @Query(
        "DELETE FROM messages WHERE id NOT IN " +
            "(SELECT id FROM messages ORDER BY receivedAtMillis DESC, id DESC LIMIT :keep)"
    )
    suspend fun trim(keep: Int)
}
