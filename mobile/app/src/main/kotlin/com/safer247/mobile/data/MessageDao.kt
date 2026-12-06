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

    /** Deletes everything except the newest [keep] rows. */
    @Query(
        "DELETE FROM messages WHERE id NOT IN " +
            "(SELECT id FROM messages ORDER BY receivedAtMillis DESC, id DESC LIMIT :keep)"
    )
    suspend fun trim(keep: Int)
}
