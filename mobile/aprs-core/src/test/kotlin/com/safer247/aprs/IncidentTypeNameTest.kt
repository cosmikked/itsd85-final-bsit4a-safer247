package com.safer247.aprs

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.IncidentType
import com.safer247.aprs.protocol.Payload
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Phase M.2: `[IR|<SENDER>|<TYPE_NAME>|<RPT_ID>]` carries a 1-24 char human-readable type name.
 * RX never drops a valid name, maps the legacy 3-char codes to the canonical baseline names,
 * and TX sends the full baseline name.
 */
class IncidentTypeNameTest {

    private val tx = AprsTx()
    private val rx = AprsRx()
    private val fixedTime = Instant.parse("2026-11-24T06:43:00Z")
    private val bukidnon = GeoPoint(latitude = 7.9186, longitude = 125.3286)

    private fun report(typeName: String, sender: String = "Responder Alpha", description: String = "Test.") =
        Payload.IncidentReport(
            sender = sender,
            typeName = typeName,
            reportId = "RPT-4A9K2M",
            description = description
        )

    private fun roundTrip(payload: Payload.IncidentReport): Payload.IncidentReport {
        val encoded = tx.encodePacket(payload, location = bukidnon, timestamp = fixedTime)
        val decoded = assertIs<AprsPacket.Safer247>(rx.decodeAx25(encoded.ax25Bytes))
        return assertIs<Payload.IncidentReport>(decoded.payload)
    }

    @Test
    fun `custom type name round-trips unchanged and is not dropped`() {
        val decoded = roundTrip(report("Gas LEAK"))
        assertEquals("Gas LEAK", decoded.typeName)
    }

    @Test
    fun `legacy 3-char codes decode to the canonical baseline names`() {
        for (type in IncidentType.entries) {
            val decoded = roundTrip(report(type.code))
            assertEquals(type.displayName, decoded.typeName, "legacy code ${type.code}")
        }
    }

    @Test
    fun `baseline names match case-insensitively and decode to canonical spelling`() {
        assertEquals("Vehicular Accident", roundTrip(report("vehicular accident")).typeName)
        assertEquals("Fire", roundTrip(report("FIRE")).typeName)
    }

    @Test
    fun `TX puts the full baseline name on the wire`() {
        val tag = tx.encodeTag(report(IncidentType.VEHICULAR.displayName))
        assertEquals("[IR|Responder Alpha|Vehicular Accident|RPT-4A9K2M]Test.", tag)
    }

    @Test
    fun `24-char type name is accepted`() {
        val name = "A".repeat(24)
        assertEquals(name, roundTrip(report(name)).typeName)
    }

    @Test
    fun `TX rejects type names that are empty, too long or contain forbidden characters`() {
        val invalid = listOf(
            "",
            "   ",
            "A".repeat(25),
            "Fire|Flood",
            "Fire]",
            "[Fire",
            "Fire\nFlood",
            "Sunogé",
            " Fire",
            "Fire "
        )
        for (name in invalid) {
            assertFailsWith<IllegalArgumentException>("type name <$name> should be rejected") {
                tx.encodeTag(report(name))
            }
        }
    }

    @Test
    fun `RX falls back to generic Position for an empty or over-long type name on the wire`() {
        val empty = rx.decodeTnc2("S247>APRS:/064300h0755.12N/12519.72E>[IR|Alpha||RPT-4A9K2M]Hello")
        assertIs<AprsPacket.Position>(empty)

        val tooLong = rx.decodeTnc2(
            "S247>APRS:/064300h0755.12N/12519.72E>[IR|Alpha|${"A".repeat(25)}|RPT-4A9K2M]Hello"
        )
        assertIs<AprsPacket.Position>(tooLong)
    }

    @Test
    fun `worst-case incident report header and 155-char description fit the 256-byte info field`() {
        val payload = report(
            typeName = "T".repeat(24),
            sender = "S".repeat(24),
            description = "d".repeat(155)
        ).copy(reportId = "R".repeat(12))

        val encoded = tx.encodePacket(payload, location = bukidnon, timestamp = fixedTime)
        assertTrue(encoded.infoField.length <= AprsTx.MAX_INFO_BYTES, "info field is ${encoded.infoField.length} chars")

        val decoded = assertIs<AprsPacket.Safer247>(rx.decodeAx25(encoded.ax25Bytes))
        assertEquals(payload, decoded.payload)
    }
}
