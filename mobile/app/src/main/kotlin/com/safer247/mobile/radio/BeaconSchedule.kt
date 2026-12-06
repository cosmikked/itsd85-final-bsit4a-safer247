package com.safer247.mobile.radio

import com.safer247.mobile.location.PositionFix
import java.util.Locale

/** How one beacon attempt ended: it went out, it was skipped (no recent position), or the audio send failed. */
enum class BeaconOutcome { SENT, SKIPPED, FAILED }

/** One attempt and when it happened (epoch milliseconds). */
data class BeaconResult(val outcome: BeaconOutcome, val atMs: Long)

/** How many scheduled rounds went each way. */
data class BeaconTally(val sent: Int = 0, val skipped: Int = 0, val failed: Int = 0) {
    operator fun plus(outcome: BeaconOutcome): BeaconTally = when (outcome) {
        BeaconOutcome.SENT -> copy(sent = sent + 1)
        BeaconOutcome.SKIPPED -> copy(skipped = skipped + 1)
        BeaconOutcome.FAILED -> copy(failed = failed + 1)
    }

    fun label(): String = "$sent sent · $skipped skipped · $failed failed"
}

/** Whether the phone is beaconing on a schedule. Nothing is saved: after a restart it is [Off]. */
sealed interface BeaconState {
    data object Off : BeaconState

    /** Repeating since [startMs] for [durationMin]; [lastRound] is the newest scheduled attempt, if any. */
    data class Repeating(
        val startMs: Long,
        val durationMin: Int,
        val tally: BeaconTally = BeaconTally(),
        val lastRound: BeaconResult? = null
    ) : BeaconState
}

/**
 * The rules of the repeating beacon, as plain functions so they are tested on the computer.
 *
 * A schedule starts with a beacon at once, then one every [INTERVAL_MS], and turns itself off at the end
 * of the chosen time. 15, 30 and 60 minutes therefore give 3, 6 and 12 beacons (at 0, 5, 10 ... minutes);
 * there is no extra send at the very end.
 */
object BeaconSchedule {

    const val INTERVAL_MS: Long = 5 * 60_000L
    val DURATIONS_MIN: List<Int> = listOf(15, 30, 60)
    const val DEFAULT_DURATION_MIN: Int = 30

    /** If the channel looks busy at a round's time, look again every 5 s and send anyway after 30 s. */
    const val BUSY_RETRY_MS: Long = 5_000L
    const val BUSY_MAX_WAIT_MS: Long = 30_000L

    fun roundCount(durationMin: Int): Int = (durationMin * 60_000L / INTERVAL_MS).toInt()

    fun roundTimeMs(startMs: Long, index: Int): Long = startMs + index * INTERVAL_MS

    fun endMs(startMs: Long, durationMin: Int): Long = startMs + durationMin * 60_000L

    /** The time of the first round that is still to come after [nowMs], or null when none is left. */
    fun nextDueMs(startMs: Long, durationMin: Int, nowMs: Long): Long? =
        (0 until roundCount(durationMin)).map { roundTimeMs(startMs, it) }.firstOrNull { it > nowMs }

    fun remainingMs(startMs: Long, durationMin: Int, nowMs: Long): Long =
        (endMs(startMs, durationMin) - nowMs).coerceAtLeast(0L)

    /** Whole minutes left (23 min 12 s left is 23). */
    fun minutesLeft(startMs: Long, durationMin: Int, nowMs: Long): Int =
        (remainingMs(startMs, durationMin, nowMs) / 60_000L).toInt()

    /** `23:12`. Rounds a part of a second up so a countdown never shows 0:00 early. */
    fun formatCountdown(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) + 999L) / 1000L
        return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }

    /** The right side of the Feed's status strip. */
    fun stripText(state: BeaconState, nowMs: Long): String = when (state) {
        BeaconState.Off -> "BEACON OFF"
        is BeaconState.Repeating -> {
            val left = minutesLeft(state.startMs, state.durationMin, nowMs)
            if (left < 1) "BEACON ON · <1 MIN" else "BEACON ON · $left MIN"
        }
    }

    /** The beacon part of the ongoing notification, or null when not repeating. */
    fun notificationLabel(state: BeaconState, nowMs: Long): String? = when (state) {
        BeaconState.Off -> null
        is BeaconState.Repeating -> {
            val left = minutesLeft(state.startMs, state.durationMin, nowMs)
            if (left < 1) "Beaconing, less than 1 min left" else "Beaconing, $left min left"
        }
    }

    /**
     * The position a beacon may carry, or null (then the round is skipped). A beacon is what HQ draws your
     * pin from and ranks the nearest responder by, so a position older than 15 minutes is not sent.
     */
    fun fixToSend(fix: PositionFix?, nowMs: Long): PositionFix? =
        fix?.takeIf { it.isUsable(nowMs) && !it.isStale(nowMs) }

    /** Send now if the channel is quiet, or if we have already waited [BUSY_MAX_WAIT_MS]. */
    fun shouldSendNow(waitedMs: Long, channelBusy: Boolean): Boolean = !channelBusy || waitedMs >= BUSY_MAX_WAIT_MS
}
