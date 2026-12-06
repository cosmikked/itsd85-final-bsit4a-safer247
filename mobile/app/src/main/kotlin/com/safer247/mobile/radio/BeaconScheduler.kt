package com.safer247.mobile.radio

import android.content.Context
import com.safer247.mobile.location.LocationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** The position and time of the last beacon that went out. Kept in memory only. */
data class LastBeacon(val atMs: Long, val latitude: Double, val longitude: Double)

/**
 * Sends position beacons: one now, or one every 5 minutes for 15 / 30 / 60 minutes (the rules are in
 * [BeaconSchedule]). Process-wide like [RadioRepository], so it keeps going while the screen is off
 * (the foreground service keeps the process alive and the location access) and every screen reads the
 * same state.
 *
 * Nothing is saved. When the app is swiped away the service stops and [stop] runs, so repeating is off
 * again at the next start. A beacon is never stored as a Feed row.
 */
object BeaconScheduler {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val oneShotBusy = AtomicBoolean(false)

    private val _state = MutableStateFlow<BeaconState>(BeaconState.Off)
    val state: StateFlow<BeaconState> = _state.asStateFlow()

    private val _lastBeacon = MutableStateFlow<LastBeacon?>(null)

    /** The last beacon that was sent, scheduled or not. */
    val lastBeacon: StateFlow<LastBeacon?> = _lastBeacon.asStateFlow()

    private val _lastResult = MutableStateFlow<BeaconResult?>(null)

    /** The newest attempt of any kind, so the screen can say "skipped" or "could not send". */
    val lastResult: StateFlow<BeaconResult?> = _lastResult.asStateFlow()

    private val _sending = MutableStateFlow(false)

    /** True while a beacon is being put on the air (about 4 s). */
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    /** The beacon words for the ongoing notification, refreshed every 30 s; null when not repeating. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val notificationLabel: Flow<String?> = _state.transformLatest { s ->
        if (s is BeaconState.Repeating) {
            while (true) {
                emit(BeaconSchedule.notificationLabel(s, System.currentTimeMillis()))
                delay(30_000L)
            }
        } else {
            emit(null)
        }
    }

    fun notificationLabelNow(): String? = BeaconSchedule.notificationLabel(_state.value, System.currentTimeMillis())

    /** One beacon now. Does nothing if one is already being sent. */
    fun sendNow(context: Context, callSign: String) {
        if (!oneShotBusy.compareAndSet(false, true)) return
        val provider = LocationProvider(context.applicationContext)
        scope.launch {
            try {
                attempt(provider, callSign, waitForQuietChannel = false)
            } finally {
                oneShotBusy.set(false)
            }
        }
    }

    /** Starts repeating: a beacon at once, then every 5 minutes, off after [durationMin]. */
    fun start(context: Context, callSign: String, durationMin: Int) {
        stop()
        val provider = LocationProvider(context.applicationContext)
        val startMs = System.currentTimeMillis()
        _state.value = BeaconState.Repeating(startMs, durationMin)
        job = scope.launch {
            for (index in 0 until BeaconSchedule.roundCount(durationMin)) {
                val wait = BeaconSchedule.roundTimeMs(startMs, index) - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                val result = attempt(provider, callSign, waitForQuietChannel = true)
                _state.update { s ->
                    if (s is BeaconState.Repeating && s.startMs == startMs) {
                        s.copy(tally = s.tally + result.outcome, lastRound = result)
                    } else {
                        s
                    }
                }
            }
            // The last round is not at the very end: wait out the rest of the chosen time, then turn off.
            val rest = BeaconSchedule.endMs(startMs, durationMin) - System.currentTimeMillis()
            if (rest > 0) delay(rest)
            _state.update { s -> if (s is BeaconState.Repeating && s.startMs == startMs) BeaconState.Off else s }
        }
    }

    /** Stops repeating at once. A beacon already being played is cut off. */
    fun stop() {
        job?.cancel()
        job = null
        _state.value = BeaconState.Off
    }

    /**
     * One attempt: for a scheduled round wait for a quiet channel (up to 30 s, then send anyway), use the
     * newest position the phone has if it is recent (else ask the GPS for a new one), skip if there is none, otherwise send.
     */
    private suspend fun attempt(provider: LocationProvider, callSign: String, waitForQuietChannel: Boolean): BeaconResult {
        if (waitForQuietChannel) {
            var waited = 0L
            while (!BeaconSchedule.shouldSendNow(waited, RadioRepository.isChannelBusy.value || RadioRepository.isTransmitting.value)) {
                delay(BeaconSchedule.BUSY_RETRY_MS)
                waited += BeaconSchedule.BUSY_RETRY_MS
            }
        }
        _sending.value = true
        try {
            // Use the position the phone already has when it is recent, so the sound starts at once. Only when
            // there is none (or it is older than 15 min) ask the GPS for a new one, which can take up to 4 s.
            val fix = BeaconSchedule.fixToSend(provider.quick(), System.currentTimeMillis())
                ?: BeaconSchedule.fixToSend(provider.fresh(), System.currentTimeMillis())
            val now = System.currentTimeMillis()
            val result = when {
                fix == null -> BeaconResult(BeaconOutcome.SKIPPED, now)
                RadioRepository.sendBeacon(callSign, fix) -> {
                    _lastBeacon.value = LastBeacon(now, fix.latitude, fix.longitude)
                    BeaconResult(BeaconOutcome.SENT, now)
                }
                else -> BeaconResult(BeaconOutcome.FAILED, now)
            }
            _lastResult.value = result
            return result
        } finally {
            _sending.value = false
        }
    }
}
