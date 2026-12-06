package com.safer247.mobile.radio

import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import com.safer247.mobile.data.TxStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a retransmit sends, and when the button may be used. */
class RetransmitTest {

    private val quick = MessageEntity(
        id = 1, receivedAtMillis = 1_000_000L, kind = MessageKind.QUICK, sender = "DY1ABC",
        body = "Need water pump at Purok 3.", latitude = 7.8974, longitude = 125.2831,
        outgoing = true, txStatus = TxStatus.SENT
    )
    private val report = quick.copy(
        id = 2, kind = MessageKind.REPORT, typeName = "Fire", reportId = "K7M2", body = "House fire."
    )

    @Test
    fun `a quick message repeats with the same text and sender`() {
        assertEquals(Payload.QuickMessage("DY1ABC", "Need water pump at Purok 3."), Retransmit.payloadFor(quick))
    }

    @Test
    fun `a report repeats with the same type and report ID`() {
        assertEquals(Payload.IncidentReport("DY1ABC", "Fire", "K7M2", "House fire."), Retransmit.payloadFor(report))
    }

    @Test
    fun `a message heard on the radio or a report with no ID is not repeated`() {
        assertNull(Retransmit.payloadFor(quick.copy(outgoing = false)))
        assertNull(Retransmit.payloadFor(report.copy(reportId = null)))
        assertNull(Retransmit.payloadFor(report.copy(typeName = null)))
    }

    @Test
    fun `the stored position is reused with the new time`() {
        val fix = Retransmit.fixFor(quick, nowMs = 5_000_000L)
        assertEquals(7.8974, fix?.latitude)
        assertEquals(125.2831, fix?.longitude)
        assertEquals(5_000_000L, fix?.atMillis)
    }

    @Test
    fun `a row with no stored position sends text only`() {
        assertNull(Retransmit.fixFor(quick.copy(latitude = null, longitude = null), 5_000_000L))
        assertNull(Retransmit.fixFor(quick.copy(longitude = null), 5_000_000L))
    }

    @Test
    fun `a message that just went out makes the next one wait the echo window plus its airtime`() {
        // The row's time is the start of the send: 15 s echo window + about 5 s on the air = 20 s.
        val sentAt = 1_000_000L
        assertEquals(20_000L, Retransmit.WAIT_MS)
        assertEquals(20_000L, Retransmit.waitMs(TxStatus.SENT, sentAt, sentAt))
        assertEquals(15_000L, Retransmit.waitMs(TxStatus.SENT, sentAt, sentAt + 5_000L))
        assertEquals(0L, Retransmit.waitMs(TxStatus.SENT, sentAt, sentAt + 20_000L))
        assertEquals(0L, Retransmit.waitMs(TxStatus.SENT, sentAt, sentAt + 60_000L))
    }

    @Test
    fun `a failed or unsent message never waits`() {
        assertEquals(0L, Retransmit.waitMs(TxStatus.FAILED, 1_000_000L, 1_000_000L))
        assertEquals(0L, Retransmit.waitMs(TxStatus.SENDING, 1_000_000L, 1_000_000L))
        assertEquals(0L, Retransmit.waitMs(null, 1_000_000L, 1_000_000L))
    }

    @Test
    fun `the clock being set back never waits longer than the full wait`() {
        assertEquals(20_000L, Retransmit.waitMs(TxStatus.SENT, 1_000_000L, 900_000L))
    }

    @Test
    fun `button label counts whole seconds up`() {
        assertEquals("RETRANSMIT", Retransmit.buttonLabel(0L))
        assertEquals("RETRANSMIT IN 9 S", Retransmit.buttonLabel(9_000L))
        assertEquals("RETRANSMIT IN 9 S", Retransmit.buttonLabel(8_200L))
        assertEquals("RETRANSMIT IN 1 S", Retransmit.buttonLabel(1L))
        assertEquals("RETRANSMIT IN 15 S", Retransmit.buttonLabel(15_000L))
    }
}
