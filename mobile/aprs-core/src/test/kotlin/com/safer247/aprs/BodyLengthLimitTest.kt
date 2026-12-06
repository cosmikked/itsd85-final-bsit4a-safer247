package com.safer247.aprs

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.Payload
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Phase M.3: PRD §5 locks the body budget. `[QM]` text is at most 175 printable-ASCII chars and
 * `[IR]` description at most 155. The tests use the literal numbers on purpose so that changing
 * a limit means changing the PRD, the backend codec and these tests together.
 */
class BodyLengthLimitTest {

    private val tx = AprsTx()
    private val rx = AprsRx()
    private val fixedTime = Instant.parse("2026-11-24T06:43:00Z")
    private val bukidnon = GeoPoint(latitude = 7.9186, longitude = 125.3286)
    private val locations = listOf<GeoPoint?>(bukidnon, null)

    private fun quickMessage(length: Int) =
        Payload.QuickMessage(sender = "Responder Alpha", message = "m".repeat(length))

    private fun incidentReport(length: Int) = Payload.IncidentReport(
        sender = "Responder Alpha",
        typeName = "Vehicular Accident",
        reportId = "RPT-4A9K2M",
        description = "d".repeat(length)
    )

    @Test
    fun `quick message of exactly 175 chars is sent and decoded, with and without GPS`() {
        for (location in locations) {
            val payload = quickMessage(175)
            val encoded = tx.encodePacket(payload, location = location, timestamp = fixedTime)
            val decoded = assertIs<AprsPacket.Safer247>(rx.decodeAx25(encoded.ax25Bytes))
            assertEquals(payload, decoded.payload, "location=$location")
        }
    }

    @Test
    fun `quick message of 176 chars is rejected, with and without GPS`() {
        for (location in locations) {
            assertFailsWith<IllegalArgumentException>("location=$location") {
                tx.encodePacket(quickMessage(176), location = location, timestamp = fixedTime)
            }
        }
    }

    @Test
    fun `incident report description of exactly 155 chars is sent and decoded, with and without GPS`() {
        for (location in locations) {
            val payload = incidentReport(155)
            val encoded = tx.encodePacket(payload, location = location, timestamp = fixedTime)
            val decoded = assertIs<AprsPacket.Safer247>(rx.decodeAx25(encoded.ax25Bytes))
            assertEquals(payload, decoded.payload, "location=$location")
        }
    }

    @Test
    fun `incident report description of 156 chars is rejected, with and without GPS`() {
        for (location in locations) {
            assertFailsWith<IllegalArgumentException>("location=$location") {
                tx.encodePacket(incidentReport(156), location = location, timestamp = fixedTime)
            }
        }
    }
}
