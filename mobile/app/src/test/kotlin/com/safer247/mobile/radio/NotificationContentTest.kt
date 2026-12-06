package com.safer247.mobile.radio

import com.safer247.aprs.afsk.RxState
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.data.MessageKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the phone's notifications say, and which messages get one. */
class NotificationContentTest {

    private val chatter = MessageEntity(
        id = 5, receivedAtMillis = 1L, kind = MessageKind.QUICK, sender = "DY1XYZ", body = "Road clear at Km 4."
    )
    private val report = MessageEntity(
        id = 6, receivedAtMillis = 1L, kind = MessageKind.REPORT, sender = "dy1xyz",
        body = "Slope failure across single lane.", typeName = "Landslide", reportId = "RPT-7K2"
    )
    private val dispatch = chatter.copy(
        id = 7, sender = "S247", body = "DISPATCH FIRE-01: Fire at Halapitan (RPT-4A9K2M)"
    )

    @Test
    fun `a quick message is announced by its sender`() {
        val alert = NotificationContent.forMessage(chatter, "FIRE-01")!!
        assertEquals(AlertKind.MESSAGE, alert.kind)
        assertEquals("DY1XYZ", alert.title)
        assertEquals("Road clear at Km 4.", alert.text)
        assertEquals(AlertTarget.FEED, alert.target)
        assertEquals(5L, alert.messageId)
    }

    @Test
    fun `a message from the command center says Command Center`() {
        val alert = NotificationContent.forMessage(chatter.copy(sender = "S247", body = "All units report."), "FIRE-01")!!
        assertEquals("Command Center", alert.title)
    }

    @Test
    fun `a report shows its type and ID and opens its detail`() {
        val alert = NotificationContent.forMessage(report, "FIRE-01")!!
        assertEquals(AlertKind.REPORT, alert.kind)
        assertEquals("Landslide · RPT-7K2", alert.title)
        assertEquals("Slope failure across single lane.", alert.text)
        assertEquals("DY1XYZ", alert.subText)
        assertEquals(AlertTarget.REPORT, alert.target)
    }

    @Test
    fun `a dispatch for this phone is its own kind with the report code for EN ROUTE`() {
        val alert = NotificationContent.forMessage(dispatch, "FIRE-01")!!
        assertEquals(AlertKind.DISPATCH, alert.kind)
        assertEquals("DISPATCH · Fire at Halapitan", alert.title)
        assertEquals("Report RPT-4A9K2M", alert.text)
        assertEquals("RPT-4A9K2M", alert.reportCode)
        assertEquals(AlertTarget.FEED, alert.target)
    }

    @Test
    fun `a dispatch without a report code cannot be confirmed`() {
        val alert = NotificationContent.forMessage(dispatch.copy(body = "DISPATCH FIRE-01: Go to the hall"), "FIRE-01")!!
        assertEquals(AlertKind.DISPATCH, alert.kind)
        assertNull(alert.reportCode)
        assertEquals("You have been dispatched", alert.text)
    }

    @Test
    fun `a dispatch for another unit is ordinary chatter`() {
        val alert = NotificationContent.forMessage(dispatch, "AMB-02")!!
        assertEquals(AlertKind.MESSAGE, alert.kind)
        assertEquals("Command Center", alert.title)
    }

    @Test
    fun `with no call sign yet nothing is treated as a dispatch`() {
        assertEquals(AlertKind.MESSAGE, NotificationContent.forMessage(dispatch, null)!!.kind)
    }

    @Test
    fun `a message this phone sent never notifies`() {
        assertNull(NotificationContent.forMessage(chatter.copy(outgoing = true), "FIRE-01"))
    }

    @Test
    fun `blank text still gets a readable line`() {
        assertEquals("(empty message)", NotificationContent.forMessage(chatter.copy(body = " "), "FIRE-01")!!.text)
        assertEquals("(no description)", NotificationContent.forMessage(report.copy(body = ""), "FIRE-01")!!.text)
        assertEquals("Incident report", NotificationContent.forMessage(report.copy(typeName = null, reportId = null), "FIRE-01")!!.title)
    }

    @Test
    fun `the always-on row names the state and the call sign`() {
        assertEquals("SAFER 247 · Listening on channel", NotificationContent.ongoingTitle(RxState.Listening))
        assertEquals("FIRE-01", NotificationContent.ongoingText(RxState.Listening, "FIRE-01", null))
        assertEquals(
            "FIRE-01 · Beaconing, 22 min left",
            NotificationContent.ongoingText(RxState.Listening, "FIRE-01", "Beaconing, 22 min left")
        )
        assertEquals("Listening for messages", NotificationContent.ongoingText(RxState.Listening, null, null))
    }

    @Test
    fun `sending and error states say so`() {
        assertEquals("SAFER 247 · Transmitting", NotificationContent.ongoingTitle(RxState.MutedForTx))
        assertEquals("SAFER 247 · Radio problem", NotificationContent.ongoingTitle(RxState.Error("No microphone")))
        assertEquals("No microphone", NotificationContent.ongoingText(RxState.Error("No microphone"), "FIRE-01", null))
    }

    @Test
    fun `stack summary line`() {
        assertEquals("1 new message", NotificationContent.summaryText(1))
        assertEquals("4 new messages", NotificationContent.summaryText(4))
    }
}
