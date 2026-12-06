package com.safer247.mobile.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Which messages are a dispatch for this phone, and whether it has confirmed. */
class DispatchParserTest {

    private val me = "FIRE-01"

    private fun heard(id: Long, body: String, sender: String = "S247") = MessageEntity(
        id = id, receivedAtMillis = id * 1000, kind = MessageKind.QUICK, sender = sender, body = body
    )

    private fun sent(id: Long, body: String, status: String) = MessageEntity(
        id = id, receivedAtMillis = id * 1000, kind = MessageKind.QUICK, sender = me, body = body,
        outgoing = true, txStatus = status
    )

    private val dispatch = "DISPATCH FIRE-01: Fire at Halapitan (RPT-4A9K2M)"

    @Test
    fun `a dispatch for this call sign is read`() {
        val parsed = assertNotNull(DispatchParser.parse(heard(1, dispatch), me))
        assertEquals("Fire at Halapitan", parsed.summary)
        assertEquals("RPT-4A9K2M", parsed.reportCode)
        assertEquals(1L, parsed.messageId)
    }

    @Test
    fun `letter case of the call sign and the keyword does not matter`() {
        assertNotNull(DispatchParser.parse(heard(1, "dispatch fire-01: Fire at Halapitan (RPT-4A9K2M)"), me))
        assertNotNull(DispatchParser.parse(heard(1, dispatch, sender = "s247"), me))
    }

    @Test
    fun `a dispatch for another unit is not mine`() {
        assertNull(DispatchParser.parse(heard(1, "DISPATCH FIRE-02: Fire at Halapitan (RPT-4A9K2M)"), me))
        assertNull(DispatchParser.parse(heard(1, "DISPATCH FIRE-011: Fire (RPT-4A9K2M)"), me))
    }

    @Test
    fun `only the command center can dispatch`() {
        assertNull(DispatchParser.parse(heard(1, dispatch, sender = "BASE-1"), me))
    }

    @Test
    fun `the word dispatch elsewhere in a message is not a dispatch`() {
        assertNull(DispatchParser.parse(heard(1, "Please DISPATCH FIRE-01: now"), me))
        assertNull(DispatchParser.parse(heard(1, "Road clear, no dispatch needed"), me))
    }

    @Test
    fun `your own messages and reports are never a dispatch`() {
        assertNull(DispatchParser.parse(sent(1, dispatch, TxStatus.SENT), me))
        val report = heard(1, dispatch).copy(kind = MessageKind.REPORT)
        assertNull(DispatchParser.parse(report, me))
    }

    @Test
    fun `a shortened summary keeps the report code`() {
        val parsed = assertNotNull(DispatchParser.parse(heard(1, "DISPATCH FIRE-01: Vehicular Accident at San Vicente and long...  (RPT-7K2M4Q)"), me))
        assertEquals("RPT-7K2M4Q", parsed.reportCode)
        assertEquals("Vehicular Accident at San Vicente and long...", parsed.summary)
    }

    @Test
    fun `a report code is found even without the brackets`() {
        val parsed = assertNotNull(DispatchParser.parse(heard(1, "DISPATCH FIRE-01: go to rpt-4a9k2m now"), me))
        assertEquals("RPT-4A9K2M", parsed.reportCode)
    }

    @Test
    fun `no report code gives null`() {
        val parsed = assertNotNull(DispatchParser.parse(heard(1, "DISPATCH FIRE-01: Fire at Halapitan"), me))
        assertNull(parsed.reportCode)
        assertEquals("Fire at Halapitan", parsed.summary)
    }

    @Test
    fun `the ack text is what the console recognises`() {
        assertEquals("ACK RPT-4A9K2M En route", DispatchParser.ackText("RPT-4A9K2M"))
    }

    @Test
    fun `the newest dispatch is pinned`() {
        val feed = listOf(
            heard(5, "DISPATCH FIRE-01: Flood at Dalwangan (RPT-NEW001)"),
            heard(2, dispatch)
        )
        assertEquals("RPT-NEW001", DispatchParser.pinned(feed, me, 0)?.dispatch?.reportCode)
    }

    @Test
    fun `no dispatch means nothing is pinned`() {
        assertNull(DispatchParser.pinned(listOf(heard(1, "Road clear")), me, 0))
        assertNull(DispatchParser.pinned(emptyList(), me, 0))
    }

    @Test
    fun `a dismissed dispatch stays hidden but a newer one is pinned again`() {
        val old = listOf(heard(2, dispatch))
        assertNull(DispatchParser.pinned(old, me, dismissedUpToId = 2))
        val newer = listOf(heard(7, "DISPATCH FIRE-01: Flood at Dalwangan (RPT-NEW001)")) + old
        assertEquals(7L, DispatchParser.pinned(newer, me, dismissedUpToId = 2)?.dispatch?.messageId)
    }

    @Test
    fun `before any reply the state is none`() {
        assertEquals(AckState.None, DispatchParser.pinned(listOf(heard(2, dispatch)), me, 0)?.ack)
    }

    @Test
    fun `a reply that is sending, sent or failed sets the state`() {
        fun stateWith(status: String) = DispatchParser.pinned(
            listOf(sent(3, "ACK RPT-4A9K2M En route", status), heard(2, dispatch)), me, 0
        )?.ack
        assertEquals(AckState.Sending, stateWith(TxStatus.SENDING))
        assertEquals(AckState.Acked, stateWith(TxStatus.SENT))
        assertEquals(AckState.Failed, stateWith(TxStatus.FAILED))
    }

    @Test
    fun `a failed reply followed by a sent one is acknowledged`() {
        val feed = listOf(
            sent(4, "ACK RPT-4A9K2M En route", TxStatus.SENT),
            sent(3, "ACK RPT-4A9K2M En route", TxStatus.FAILED),
            heard(2, dispatch)
        )
        assertEquals(AckState.Acked, DispatchParser.pinned(feed, me, 0)?.ack)
    }

    @Test
    fun `a reply for another report or from before the dispatch does not count`() {
        val otherReport = listOf(sent(3, "ACK RPT-OTHER1 En route", TxStatus.SENT), heard(2, dispatch))
        assertEquals(AckState.None, DispatchParser.pinned(otherReport, me, 0)?.ack)
        val earlier = listOf(heard(5, dispatch), sent(3, "ACK RPT-4A9K2M En route", TxStatus.SENT))
        assertEquals(AckState.None, DispatchParser.pinned(earlier, me, 0)?.ack)
    }

    @Test
    fun `a dispatch with no code can never be confirmed`() {
        val feed = listOf(sent(3, "ACK En route", TxStatus.SENT), heard(2, "DISPATCH FIRE-01: Fire at Halapitan"))
        assertEquals(AckState.None, DispatchParser.pinned(feed, me, 0)?.ack)
    }
}
