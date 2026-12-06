package com.safer247.mobile.data

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.Payload
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which decoded packets reach the feed, and what is kept from them. */
class MessageMappingTest {

    private val at = Instant.parse("2026-09-18T06:22:00Z")

    private fun safer(payload: Payload, location: GeoPoint? = null) = AprsPacket.Safer247(
        sourceCall = "S247",
        destCall = "APRS",
        rawInfo = "",
        tnc2 = "",
        payload = payload,
        location = location
    )

    @Test
    fun `a quick message becomes a QM row`() {
        val row = safer(Payload.QuickMessage("BASE-1", "Road at Km 14 cleared.")).toMessageEntity(at)
        assertNotNull(row)
        assertEquals(MessageKind.QUICK, row.kind)
        assertEquals("BASE-1", row.sender)
        assertEquals("Road at Km 14 cleared.", row.body)
        assertEquals(at.toEpochMilli(), row.receivedAtMillis)
        assertNull(row.typeName)
        assertNull(row.reportId)
        assertFalse(row.isReport)
    }

    @Test
    fun `an incident report becomes an IR row with its type, id and description`() {
        val row = safer(Payload.IncidentReport("R-07", "Landslide", "RPT-4A9K2M", "Slope failure across single lane.")).toMessageEntity(at)
        assertNotNull(row)
        assertEquals(MessageKind.REPORT, row.kind)
        assertEquals("R-07", row.sender)
        assertEquals("Landslide", row.typeName)
        assertEquals("RPT-4A9K2M", row.reportId)
        assertEquals("Slope failure across single lane.", row.body)
        assertTrue(row.isReport)
    }

    @Test
    fun `an unlisted type name is kept as typed`() {
        val row = safer(Payload.IncidentReport("R-07", "Sinkhole", "RPT-1", "Road gone.")).toMessageEntity(at)
        assertEquals("Sinkhole", row?.typeName)
    }

    @Test
    fun `the sender position is carried over`() {
        val row = safer(Payload.QuickMessage("R-12", "Staging area."), GeoPoint(7.8921, 125.2886)).toMessageEntity(at)
        assertEquals(7.8921, row?.latitude)
        assertEquals(125.2886, row?.longitude)
    }

    @Test
    fun `no position stays null`() {
        val row = safer(Payload.QuickMessage("R-12", "Staging area.")).toMessageEntity(at)
        assertNull(row?.latitude)
        assertNull(row?.longitude)
    }

    @Test
    fun `beacons and photo brackets are not stored`() {
        assertNull(safer(Payload.Beacon("R-12")).toMessageEntity(at))
        assertNull(safer(Payload.QuickPhoto("R-12", "caption")).toMessageEntity(at))
        assertNull(safer(Payload.ImageEnd("R-12")).toMessageEntity(at))
    }

    @Test
    fun `packets that are not SAFER 247 are not stored`() {
        assertNull(AprsPacket.Other("N0CALL", "APRS", "hello").toMessageEntity(at))
        assertNull(AprsPacket.TextMessage("N0CALL", "APRS", "", "ALL", "hi").toMessageEntity(at))
        assertNull(AprsPacket.Position("N0CALL", "APRS", "", 7.0, 125.0, "/-", "home").toMessageEntity(at))
    }
}
