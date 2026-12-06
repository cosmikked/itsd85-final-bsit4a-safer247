package com.safer247.mobile.location

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.first

private val Context.fixStore by preferencesDataStore(name = "location")

/**
 * Remembers the last position the phone got, in its own small file, so a message can still carry
 * a position (with its age) when the GPS has no fix right now, and across app restarts.
 * 100 % local, no network.
 */
class FixStore(context: Context) {

    private val store = context.applicationContext.fixStore

    suspend fun load(): PositionFix? {
        val prefs = try {
            store.data.first()
        } catch (_: IOException) {
            return null
        }
        val lat = prefs[LAT] ?: return null
        val lon = prefs[LON] ?: return null
        val at = prefs[AT] ?: return null
        return PositionFix(lat, lon, at)
    }

    suspend fun save(fix: PositionFix) {
        store.edit { prefs ->
            prefs[LAT] = fix.latitude
            prefs[LON] = fix.longitude
            prefs[AT] = fix.atMillis
        }
    }

    private companion object {
        val LAT = doublePreferencesKey("lat")
        val LON = doublePreferencesKey("lon")
        val AT = longPreferencesKey("at_millis")
    }
}
