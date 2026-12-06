package com.safer247.mobile.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The phone's one database file (`safer247.db`). The schema is not exported. Version 2 (M.8) adds
 * the two columns for messages this phone sends; [MIGRATION_1_2] keeps everything already stored.
 * The identity lives in its own DataStore file, so replacing the identity never touches this.
 */
@Database(entities = [MessageEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun messageDao(): MessageDao

    companion object {
        /** Version 1 had only received messages: they all become `outgoing = 0` with no status. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN outgoing INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN txStatus TEXT")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        /** One shared instance for the UI and the radio service (they run in the same process). */
        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "safer247.db"
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
    }
}
