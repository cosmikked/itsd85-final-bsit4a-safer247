package com.safer247.mobile.ui.find

import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Find matches: words, report types and days. */
class FindFilterTest {

    private val zone = ZoneId.of("Asia/Manila")
    private val today = LocalDate.of(2026, 12, 7)
    private fun at(day: LocalDate, hour: Int = 12): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val now = at(today, 15)

    private fun chatter(id: Long, sender: String, body: String, day: LocalDate = today) =
        MessageEntity(id = id, receivedAtMillis = at(day), kind = MessageKind.QUICK, sender = sender, body = body)

    private fun report(id: Long, type: String, reportId: String, body: String, day: LocalDate = today) =
        MessageEntity(
            id = id, receivedAtMillis = at(day), kind = MessageKind.REPORT, sender = "DY1ABC",
            body = body, typeName = type, reportId = reportId
        )

    private val rows = listOf(
        chatter(1, "S247", "DISPATCH FIRE-01: Fire at Halapitan (RPT-4A9K2M)"),
        chatter(2, "DY1XYZ", "Road clear at Km 4, passing now."),
        report(3, "Fire", "RPT-4A9K2M", "House fire, two storeys."),
        report(4, "flood", "RPT-77", "River rising at the bridge.", today.minusDays(3)),
        report(5, "Earthquake", "RPT-88", "Cracks in the school wall.", today.minusDays(10)),
    )

    private fun ids(filter: FindFilter) = filter.apply(rows, now, zone).map { it.id }

    @Test
    fun `an empty filter shows everything and is not active`() {
        assertFalse(FindFilter().isActive)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), ids(FindFilter()))
    }

    @Test
    fun `words match text, call sign, type and report ID in any letter case`() {
        assertEquals(listOf(2L), ids(FindFilter(query = "ROAD CLEAR")))
        assertEquals(listOf(2L), ids(FindFilter(query = "dy1xyz")))
        assertEquals(listOf(1L, 3L), ids(FindFilter(query = "rpt-4a9")))
        assertEquals(listOf(5L), ids(FindFilter(query = "earthquake")))
    }

    @Test
    fun `HQ messages are found by the words Command Center`() {
        assertEquals(listOf(1L), ids(FindFilter(query = "command")))
    }

    @Test
    fun `a search with only spaces is not active`() {
        assertFalse(FindFilter(query = "   ").isActive)
        assertEquals(5, ids(FindFilter(query = "  ")).size)
    }

    @Test
    fun `a type chip shows reports of that type only and hides chatter`() {
        assertEquals(listOf(3L), ids(FindFilter(types = setOf("Fire"))))
        // The stored name is lower case: still the Flood chip.
        assertEquals(listOf(4L), ids(FindFilter(types = setOf("Flood"))))
    }

    @Test
    fun `several chips show reports of any of them`() {
        assertEquals(listOf(3L, 4L), ids(FindFilter(types = setOf("Fire", "Flood"))))
    }

    @Test
    fun `Other is any report whose type is not a baseline`() {
        assertEquals(listOf(5L), ids(FindFilter(types = setOf("Other"))))
    }

    @Test
    fun `a legacy three letter code counts as its baseline type`() {
        assertEquals("Fire", FindFilter.typeChip("FRE"))
        assertEquals("Vehicular Accident", FindFilter.typeChip("veh"))
        assertEquals("Other", FindFilter.typeChip("Sinkhole"))
    }

    @Test
    fun `Today keeps today only`() {
        assertEquals(listOf(1L, 2L, 3L), ids(FindFilter(whenMode = FindWhen.Today)))
    }

    @Test
    fun `7 days is today and the 6 days before`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(FindFilter(whenMode = FindWhen.Week)))
        val edge = chatter(9, "DY1XYZ", "edge", today.minusDays(6))
        val tooOld = chatter(10, "DY1XYZ", "old", today.minusDays(7))
        assertTrue(FindFilter(whenMode = FindWhen.Week).matches(edge, now, zone))
        assertFalse(FindFilter(whenMode = FindWhen.Week).matches(tooOld, now, zone))
    }

    @Test
    fun `a picked day keeps that day only`() {
        val day = today.minusDays(3).toEpochDay()
        assertEquals(listOf(4L), ids(FindFilter(whenMode = FindWhen.Day, dayEpoch = day)))
    }

    @Test
    fun `a picked day with no day chosen yet is no date filter`() {
        val filter = FindFilter(whenMode = FindWhen.Day, dayEpoch = null)
        assertFalse(filter.isActive)
        assertEquals(5, ids(filter).size)
    }

    @Test
    fun `a message late at night belongs to its own local day`() {
        val lateToday = chatter(11, "DY1XYZ", "late", today).copy(receivedAtMillis = at(today, 23) + 59 * 60_000L)
        val earlyTomorrow = chatter(12, "DY1XYZ", "early", today.plusDays(1)).copy(receivedAtMillis = at(today.plusDays(1), 0))
        val filter = FindFilter(whenMode = FindWhen.Today)
        assertTrue(filter.matches(lateToday, now, zone))
        assertTrue(filter.matches(earlyTomorrow, now, zone)) // not before today
    }

    @Test
    fun `words, type and day all have to match`() {
        val filter = FindFilter(query = "river", types = setOf("Flood"), whenMode = FindWhen.Week)
        assertEquals(listOf(4L), ids(filter))
        assertEquals(emptyList(), ids(filter.copy(query = "river fire")))
    }

    @Test
    fun `big button words`() {
        assertEquals("NO MATCHES", FindFilter.showLabel(0, filterActive = true))
        assertEquals("NO MATCHES", FindFilter.showLabel(0, filterActive = false))
        assertEquals("SHOW 1 MESSAGE", FindFilter.showLabel(1, filterActive = true))
        assertEquals("SHOW 3 MESSAGES", FindFilter.showLabel(3, filterActive = true))
        assertEquals("SHOW ALL 47 MESSAGES", FindFilter.showLabel(47, filterActive = false))
    }

    @Test
    fun `the type chips are the five baselines then Other`() {
        assertEquals(listOf("Fire", "Flood", "Vehicular Accident", "Medical", "Landslide", "Other"), FindFilter.TYPE_CHIPS)
    }
}
