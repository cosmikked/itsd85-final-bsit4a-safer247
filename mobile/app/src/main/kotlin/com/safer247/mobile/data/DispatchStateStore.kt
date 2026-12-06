package com.safer247.mobile.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.dispatchStore by preferencesDataStore(name = "dispatch")

/**
 * Remembers which dispatch the responder dismissed (a unit may confirm by voice instead of by
 * the app), in its own small file. A dispatch with an id at or below the stored number stays hidden;
 * a newer one is pinned again. 100 % local.
 */
class DispatchStateStore(context: Context) {

    private val store = context.applicationContext.dispatchStore

    val dismissedUpToId: Flow<Long> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[DISMISSED_UP_TO] ?: 0L }

    suspend fun dismiss(upToId: Long) {
        store.edit { prefs ->
            prefs[DISMISSED_UP_TO] = maxOf(upToId, prefs[DISMISSED_UP_TO] ?: 0L)
        }
    }

    private companion object {
        val DISMISSED_UP_TO = longPreferencesKey("dismissed_up_to_id")
    }
}
