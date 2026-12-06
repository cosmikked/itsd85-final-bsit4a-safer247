package com.safer247.mobile.location

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The age rules for a saved position. */
class PositionFixTest {

    private val now = 1_800_000_000_000L
    private fun fix(minutesAgo: Long) = PositionFix(7.8974, 125.2831, now - minutesAgo * 60_000L)

    @Test
    fun `a fix under a minute old is just now`() {
        assertEquals("just now", fix(0).ageLabel(now))
    }

    @Test
    fun `minutes then hours`() {
        assertEquals("12 min ago", fix(12).ageLabel(now))
        assertEquals("59 min ago", fix(59).ageLabel(now))
        assertEquals("1 h ago", fix(60).ageLabel(now))
        assertEquals("3 h ago", fix(3 * 60 + 40).ageLabel(now))
    }

    @Test
    fun `a fix from the future (clock change) is treated as just now`() {
        assertEquals("just now", fix(-5).ageLabel(now))
    }

    @Test
    fun `stale only after 15 minutes`() {
        assertFalse(fix(15).isStale(now))
        assertTrue(fix(16).isStale(now))
    }

    @Test
    fun `usable up to 24 hours, not beyond`() {
        assertTrue(fix(24 * 60).isUsable(now))
        assertFalse(fix(24 * 60 + 1).isUsable(now))
    }

    @Test
    fun `newest picks the most recent and ignores missing fixes`() {
        val old = fix(30)
        val recent = fix(2)
        assertEquals(recent, PositionFix.newest(listOf(old, null, recent)))
        assertNull(PositionFix.newest(listOf(null, null)))
        assertNull(PositionFix.newest(emptyList()))
    }
}
