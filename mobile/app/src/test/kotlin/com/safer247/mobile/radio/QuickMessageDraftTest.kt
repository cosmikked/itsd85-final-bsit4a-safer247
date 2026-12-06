package com.safer247.mobile.radio

import com.safer247.aprs.AprsTx
import com.safer247.mobile.location.PositionFix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What may be typed as a quick message, and the packet it becomes. */
class QuickMessageDraftTest {

    private val fix = PositionFix(7.8974, 125.2831, atMillis = 1_800_000_000_000L)

    @Test
    fun `plain text passes through unchanged`() {
        val cleaned = QuickMessageDraft.clean("Road at Km 14 cleared, 2 trucks through.")
        assertEquals("Road at Km 14 cleared, 2 trucks through.", cleaned.text)
        assertFalse(cleaned.droppedUnsupported)
        assertFalse(cleaned.cutToLimit)
    }

    @Test
    fun `emoji accents and curly quotes are dropped`() {
        val cleaned = QuickMessageDraft.clean("Café “ok” 😀")
        assertEquals("Caf ok ", cleaned.text)
        assertTrue(cleaned.droppedUnsupported)
    }

    @Test
    fun `a line break becomes a space and is not reported as unsupported`() {
        val cleaned = QuickMessageDraft.clean("line one\nline two\r\nline three")
        assertEquals("line one line two line three", cleaned.text)
        assertFalse(cleaned.droppedUnsupported)
    }

    @Test
    fun `text is cut at 175 characters`() {
        val cleaned = QuickMessageDraft.clean("a".repeat(200))
        assertEquals(175, cleaned.text.length)
        assertTrue(cleaned.cutToLimit)
        assertFalse(cleaned.droppedUnsupported)
    }

    @Test
    fun `exactly 175 characters is not reported as cut`() {
        assertFalse(QuickMessageDraft.clean("a".repeat(175)).cutToLimit)
    }

    @Test
    fun `blank text is not sendable`() {
        assertFalse(QuickMessageDraft.isSendable(""))
        assertFalse(QuickMessageDraft.isSendable("    "))
        assertTrue(QuickMessageDraft.isSendable(" go "))
    }

    @Test
    fun `without a position the packet is the plain ALL message`() {
        val encoded = QuickMessageDraft.encode("BASE-1", "  Road clear  ", fix = null)
        assertEquals(":ALL      :[QM|BASE-1]Road clear", encoded.infoField)
    }

    @Test
    fun `with a position the packet is a position report carrying the message`() {
        val encoded = QuickMessageDraft.encode("BASE-1", "Road clear", fix)
        assertTrue(encoded.infoField.startsWith("/"), encoded.infoField)
        assertTrue(encoded.infoField.endsWith("[QM|BASE-1]Road clear"), encoded.infoField)
        assertTrue(encoded.infoField.contains("N/"), encoded.infoField)
        assertTrue(encoded.infoField.contains("E>"), encoded.infoField)
    }

    @Test
    fun `the packet carries the time of the fix, not the time of sending`() {
        // 1_800_000_000 s after the epoch is 08:00:00 UTC (it is 20833 whole days plus 28800 s).
        val encoded = QuickMessageDraft.encode("BASE-1", "Road clear", fix)
        assertTrue(encoded.infoField.startsWith("/080000h"), encoded.infoField)
    }

    @Test
    fun `the longest message with a position and the longest call sign still fits the packet`() {
        val sender = "A".repeat(AprsTx.MAX_SENDER_LENGTH)
        val text = "b".repeat(QuickMessageDraft.MAX_LENGTH)
        val encoded = QuickMessageDraft.encode(sender, text, fix)
        assertTrue(encoded.infoField.length <= AprsTx.MAX_INFO_BYTES, "${encoded.infoField.length}")
    }

    @Test
    fun `a longer message takes longer on the air`() {
        val short = QuickMessageDraft.airtimeSeconds(QuickMessageDraft.encode("BASE-1", "ok", fix))
        val long = QuickMessageDraft.airtimeSeconds(QuickMessageDraft.encode("BASE-1", "x".repeat(175), fix))
        assertTrue(short in 1..3, "short=$short")
        assertTrue(long > short, "short=$short long=$long")
        assertTrue(long <= 6, "long=$long")
    }
}
