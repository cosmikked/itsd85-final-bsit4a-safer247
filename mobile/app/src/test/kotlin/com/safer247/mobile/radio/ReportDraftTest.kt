package com.safer247.mobile.radio

import com.safer247.mobile.location.PositionFix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What may be typed as a report, and the packet it becomes. */
class ReportDraftTest {

    private val fix = PositionFix(7.8974, 125.2831, atMillis = 1_800_000_000_000L)

    @Test
    fun `the six tiles are the five baseline types then Other`() {
        assertEquals(
            listOf("Fire", "Flood", "Vehicular Accident", "Medical", "Landslide", "Other"),
            ReportDraft.choices
        )
    }

    @Test
    fun `description is capped at 155 and one line of plain ASCII`() {
        val long = ReportDraft.cleanDescription("a".repeat(200))
        assertEquals(155, long.text.length)
        assertTrue(long.cutToLimit)
        assertFalse(ReportDraft.cleanDescription("a".repeat(155)).cutToLimit)
        assertEquals("one two", ReportDraft.cleanDescription("one\ntwo").text)
        val accents = ReportDraft.cleanDescription("Café 😀")
        assertEquals("Caf ", accents.text)
        assertTrue(accents.droppedUnsupported)
    }

    @Test
    fun `other name drops separators accents and leading spaces and stops at 24`() {
        assertEquals("Sinkhole", ReportDraft.cleanOtherName("Sinkhole").text)
        val separators = ReportDraft.cleanOtherName("Sink|hole[1]")
        assertEquals("Sinkhole1", separators.text)
        assertTrue(separators.droppedUnsupported)
        assertEquals("Sinkhole", ReportDraft.cleanOtherName("   Sinkhole").text)
        assertEquals("Caf", ReportDraft.cleanOtherName("Café").text)
        val long = ReportDraft.cleanOtherName("a".repeat(30))
        assertEquals(24, long.text.length)
        assertTrue(long.cutToLimit)
    }

    @Test
    fun `a baseline tile resolves to its own name`() {
        assertEquals("Fire", ReportDraft.resolveTypeName("Fire", ""))
        assertEquals("Vehicular Accident", ReportDraft.resolveTypeName("Vehicular Accident", "ignored"))
    }

    @Test
    fun `nothing chosen or an unknown tile is incomplete`() {
        assertNull(ReportDraft.resolveTypeName("", ""))
        assertNull(ReportDraft.resolveTypeName("Earthquake", ""))
    }

    @Test
    fun `other needs a valid name`() {
        assertNull(ReportDraft.resolveTypeName(ReportDraft.OTHER, ""))
        assertNull(ReportDraft.resolveTypeName(ReportDraft.OTHER, "   "))
        assertNull(ReportDraft.resolveTypeName(ReportDraft.OTHER, "a".repeat(25)))
        assertNull(ReportDraft.resolveTypeName(ReportDraft.OTHER, "Sink|hole"))
        assertEquals("Sinkhole", ReportDraft.resolveTypeName(ReportDraft.OTHER, "  Sinkhole  "))
    }

    @Test
    fun `other that names a baseline type is sent as that baseline`() {
        assertEquals("Fire", ReportDraft.resolveTypeName(ReportDraft.OTHER, "fire"))
        assertEquals("Fire", ReportDraft.resolveTypeName(ReportDraft.OTHER, "FRE"))
        assertEquals("Landslide", ReportDraft.resolveTypeName(ReportDraft.OTHER, "LANDSLIDE"))
    }

    @Test
    fun `a report needs a type and a description`() {
        assertTrue(ReportDraft.isSendable("Fire", "Smoke from a house"))
        assertFalse(ReportDraft.isSendable(null, "Smoke from a house"))
        assertFalse(ReportDraft.isSendable("Fire", "   "))
        assertFalse(ReportDraft.isSendable("Fire", ""))
    }

    @Test
    fun `with a position the packet is a position report carrying the tag`() {
        val encoded = ReportDraft.encode("FIRE-01", "Fire", "RPT-4A9K2M", " Smoke from a house ", fix)
        assertTrue(encoded.infoField.startsWith("/"), encoded.infoField)
        assertTrue(encoded.infoField.contains("[IR|FIRE-01|Fire|RPT-4A9K2M]Smoke from a house"), encoded.infoField)
    }

    @Test
    fun `without a position the packet is the text fallback`() {
        val encoded = ReportDraft.encode("FIRE-01", "Fire", "RPT-4A9K2M", "Smoke from a house", null)
        assertTrue(encoded.infoField.startsWith(":ALL      :"), encoded.infoField)
        assertTrue(encoded.infoField.contains("[IR|FIRE-01|Fire|RPT-4A9K2M]Smoke from a house"), encoded.infoField)
    }

    @Test
    fun `the longest possible report still fits one packet`() {
        val encoded = ReportDraft.encode(
            sender = "S".repeat(24),
            typeName = "T".repeat(24),
            reportId = "RPT-" + "A".repeat(8),
            description = "d".repeat(155),
            fix = fix
        )
        assertTrue(encoded.infoField.toByteArray(Charsets.US_ASCII).size <= 256, "${encoded.infoField.length} bytes")
    }

    @Test
    fun `report ids look like RPT followed by six letters or digits`() {
        repeat(50) { assertTrue(Regex("^RPT-[A-Z0-9]{6}$").matches(ReportDraft.newReportId())) }
    }
}
