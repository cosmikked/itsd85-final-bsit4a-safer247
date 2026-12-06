package com.safer247.mobile.ui

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/** The words and numbers on the feed and report screens. Time zone is fixed so results never depend on the machine. */
class FormattingTest {

    private val manila: ZoneId = ZoneOffset.ofHours(8)
    private val now: Instant = Instant.parse("2026-09-18T07:30:00Z") // 15:30 on 18 Sep in UTC+8

    @Test
    fun `S247 is shown as Command Center in any letter case`() {
        assertEquals("Command Center", senderLabel("S247"))
        assertEquals("Command Center", senderLabel("s247"))
    }

    @Test
    fun `other senders are shown in capitals`() {
        assertEquals("BASE-1", senderLabel("BASE-1"))
        assertEquals("FIRE-01", senderLabel("fire-01"))
    }

    @Test
    fun `a message from today shows only the time`() {
        assertEquals("14:22", formatStamp(Instant.parse("2026-09-18T06:22:00Z"), now, manila))
    }

    @Test
    fun `a message from another day shows the date and the time`() {
        assertEquals("17 SEP 23:05", formatStamp(Instant.parse("2026-09-17T15:05:00Z"), now, manila))
    }

    @Test
    fun `the day changes at local midnight, not at UTC midnight`() {
        // 16:30 UTC on 17 Sep is 00:30 on 18 Sep in UTC+8, so it is "today".
        assertEquals("00:30", formatStamp(Instant.parse("2026-09-17T16:30:00Z"), now, manila))
    }

    @Test
    fun `detail time always includes the date`() {
        assertEquals("14:09 · 18 SEP", formatDateTime(Instant.parse("2026-09-18T06:09:00Z"), manila))
    }

    @Test
    fun `coordinates use four decimals and a dot`() {
        assertEquals("7.8921, 125.2886", formatCoordinates(7.89214, 125.28859))
        assertEquals("-7.0000, 0.5000", formatCoordinates(-7.0, 0.5))
    }
}
