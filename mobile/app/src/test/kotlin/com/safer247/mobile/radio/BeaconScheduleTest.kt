package com.safer247.mobile.radio

import com.safer247.mobile.location.PositionFix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The timing, wording and position rules of the repeating beacon. */
class BeaconScheduleTest {

    private val start = 1_800_000_000_000L
    private val minute = 60_000L

    @Test
    fun `15 30 and 60 minutes give 3 6 and 12 beacons`() {
        assertEquals(3, BeaconSchedule.roundCount(15))
        assertEquals(6, BeaconSchedule.roundCount(30))
        assertEquals(12, BeaconSchedule.roundCount(60))
        assertEquals(listOf(15, 30, 60), BeaconSchedule.DURATIONS_MIN)
    }

    @Test
    fun `the first beacon is at the start and the rest are 5 minutes apart`() {
        assertEquals(start, BeaconSchedule.roundTimeMs(start, 0))
        assertEquals(start + 5 * minute, BeaconSchedule.roundTimeMs(start, 1))
        assertEquals(start + 10 * minute, BeaconSchedule.roundTimeMs(start, 2))
    }

    @Test
    fun `no beacon is due at or after the end`() {
        // 15 min: rounds at 0, 5, 10. After the one at 10 nothing is left, even though the 15 minutes run on.
        assertEquals(start + 5 * minute, BeaconSchedule.nextDueMs(start, 15, start))
        assertEquals(start + 10 * minute, BeaconSchedule.nextDueMs(start, 15, start + 5 * minute))
        assertNull(BeaconSchedule.nextDueMs(start, 15, start + 10 * minute))
        assertNull(BeaconSchedule.nextDueMs(start, 15, start + 14 * minute))
    }

    @Test
    fun `time left counts down and never goes below zero`() {
        assertEquals(15 * minute, BeaconSchedule.remainingMs(start, 15, start))
        assertEquals(0L, BeaconSchedule.remainingMs(start, 15, start + 20 * minute))
        // 60 min run, 36 min 48 s in: 23 min 12 s left, shown as 23 whole minutes.
        val now = start + 36 * minute + 48_000L
        assertEquals(23, BeaconSchedule.minutesLeft(start, 60, now))
        assertEquals("23:12", BeaconSchedule.formatCountdown(BeaconSchedule.remainingMs(start, 60, now)))
    }

    @Test
    fun `countdown formatting`() {
        assertEquals("3:12", BeaconSchedule.formatCountdown(192_000L))
        assertEquals("0:01", BeaconSchedule.formatCountdown(1L))
        assertEquals("0:00", BeaconSchedule.formatCountdown(0L))
        assertEquals("60:00", BeaconSchedule.formatCountdown(60 * minute))
    }

    @Test
    fun `strip text says off or on with the minutes left`() {
        assertEquals("BEACON OFF", BeaconSchedule.stripText(BeaconState.Off, start))
        val on = BeaconState.Repeating(start, 60)
        assertEquals("BEACON ON · 60 MIN", BeaconSchedule.stripText(on, start))
        assertEquals("BEACON ON · 23 MIN", BeaconSchedule.stripText(on, start + 36 * minute + 48_000L))
        assertEquals("BEACON ON · <1 MIN", BeaconSchedule.stripText(on, start + 60 * minute - 10_000L))
    }

    @Test
    fun `notification text only appears while repeating`() {
        assertNull(BeaconSchedule.notificationLabel(BeaconState.Off, start))
        val on = BeaconState.Repeating(start, 30)
        assertEquals("Beaconing, 22 min left", BeaconSchedule.notificationLabel(on, start + 7 * minute + 30_000L))
        assertEquals("Beaconing, less than 1 min left", BeaconSchedule.notificationLabel(on, start + 30 * minute - 1_000L))
    }

    @Test
    fun `tally counts each outcome and reads as a sentence`() {
        val tally = BeaconTally() + BeaconOutcome.SENT + BeaconOutcome.SENT + BeaconOutcome.SKIPPED + BeaconOutcome.FAILED
        assertEquals(BeaconTally(sent = 2, skipped = 1, failed = 1), tally)
        assertEquals("2 sent · 1 skipped · 1 failed", tally.label())
        assertEquals("0 sent · 0 skipped · 0 failed", BeaconTally().label())
    }

    @Test
    fun `a position at most 15 minutes old is sent`() {
        val now = start
        val fresh = PositionFix(7.8974, 125.2831, atMillis = now - 14 * minute)
        assertEquals(fresh, BeaconSchedule.fixToSend(fresh, now))
        val justNow = PositionFix(7.8974, 125.2831, atMillis = now)
        assertEquals(justNow, BeaconSchedule.fixToSend(justNow, now))
    }

    @Test
    fun `an older position or none at all is skipped`() {
        val now = start
        assertNull(BeaconSchedule.fixToSend(PositionFix(7.8974, 125.2831, atMillis = now - 16 * minute), now))
        assertNull(BeaconSchedule.fixToSend(PositionFix(7.8974, 125.2831, atMillis = now - 25 * 60 * minute), now))
        assertNull(BeaconSchedule.fixToSend(null, now))
    }

    @Test
    fun `a busy channel is waited out for 30 seconds and then ignored`() {
        assertTrue(BeaconSchedule.shouldSendNow(0L, channelBusy = false))
        assertFalse(BeaconSchedule.shouldSendNow(0L, channelBusy = true))
        assertFalse(BeaconSchedule.shouldSendNow(25_000L, channelBusy = true))
        assertTrue(BeaconSchedule.shouldSendNow(30_000L, channelBusy = true))
        assertTrue(BeaconSchedule.shouldSendNow(45_000L, channelBusy = true))
    }
}
