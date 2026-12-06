package com.safer247.mobile.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where the phone is, using only Android's own location service (no Google Play services, no
 * network call of ours). Two steps so a screen never waits on the GPS:
 *
 * - [quick] answers at once from what the phone already knows (Android's last known position and
 *   the one we saved).
 * - [fresh] asks the GPS for a new position and gives up after a few seconds.
 *
 * Every real position from Android is saved to [FixStore]. Anything older than
 * [PositionFix.MAX_AGE_MS] is never returned.
 */
class LocationProvider(context: Context) {

    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val saved = FixStore(app)

    private fun has(permission: String) =
        ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasPrecise() = has(Manifest.permission.ACCESS_FINE_LOCATION)

    /** Some location access is on (the user may have chosen "approximate" only, which is coarse). */
    fun hasPermission(): Boolean = hasPrecise() || has(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** The newest position the phone already has: Android's last known, or our own saved one. */
    @SuppressLint("MissingPermission")
    suspend fun quick(nowMillis: Long = System.currentTimeMillis()): PositionFix? {
        val known = if (hasPermission()) lastKnown() else null
        known?.let { saved.save(it) }
        return PositionFix.newest(listOf(known, saved.load())).takeIf { it?.isUsable(nowMillis) == true }
    }

    /** Asks the GPS (or, failing that, the network) for a new position; null if none within [timeoutMs]. */
    @SuppressLint("MissingPermission")
    suspend fun fresh(timeoutMs: Long = 4_000L): PositionFix? {
        if (!hasPermission()) return null
        val provider = when {
            hasPrecise() && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> return null
        }
        val location = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(app)) {
                        cont.resume(it)
                    }
                } catch (_: SecurityException) {
                    cont.resume(null)
                }
            }
        }
        return location?.toFix()?.also { saved.save(it) }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): PositionFix? {
        val fixes = manager.getProviders(true).map { name ->
            try {
                manager.getLastKnownLocation(name)?.toFix()
            } catch (_: SecurityException) {
                null
            }
        }
        return PositionFix.newest(fixes)
    }

    private fun Location.toFix(): PositionFix? =
        if (latitude.isNaN() || longitude.isNaN() || (latitude == 0.0 && longitude == 0.0)) null
        else PositionFix(latitude, longitude, time)
}
