package com.safer247.mobile.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The phone's one database file (`safer247.db`). Version 1; the schema is not exported because
 * v1.0 has no migrations to manage. The identity lives in its own DataStore file, so replacing
 * the identity never touches this.
 */
@Database(entities = [MessageEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun messageDao(): MessageDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** One shared instance for the UI and the radio service (they run in the same process). */
        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "safer247.db"
                ).build().also { instance = it }
            }
    }
}
