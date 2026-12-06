package com.safer247.mobile.identity

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** What the app knows about who it is. [Loading] exists because DataStore reads asynchronously. */
sealed interface IdentityState {
    data object Loading : IdentityState
    data object None : IdentityState
    data class Present(val identity: Identity) : IdentityState
}

private val Context.identityStore by preferencesDataStore(name = "identity")

/**
 * Keeps the [Identity] on the phone, in its own small file, separate from received messages: a
 * re-scan replaces the identity and never touches the feed (PRD §5.1 guardrail). 100 % local, no
 * network.
 */
class IdentityRepository(context: Context) {

    private val store = context.applicationContext.identityStore

    val state: Flow<IdentityState> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs.toState() }

    /** Replaces the whole identity (a new card replaces the old one). */
    suspend fun save(identity: Identity) {
        store.edit { prefs ->
            prefs[CALL_SIGN] = identity.callSign
            identity.displayName?.let { prefs[DISPLAY_NAME] = it } ?: prefs.remove(DISPLAY_NAME)
            identity.teamType?.let { prefs[TEAM_TYPE] = it } ?: prefs.remove(TEAM_TYPE)
        }
    }

    private fun Preferences.toState(): IdentityState {
        val callSign = this[CALL_SIGN]
        return if (callSign.isNullOrBlank()) {
            IdentityState.None
        } else {
            IdentityState.Present(Identity(callSign, this[DISPLAY_NAME], this[TEAM_TYPE]))
        }
    }

    private companion object {
        val CALL_SIGN = stringPreferencesKey("call_sign")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val TEAM_TYPE = stringPreferencesKey("team_type")
    }
}
