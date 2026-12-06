package com.safer247.mobile.identity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Call signs are UPPERCASE and trimmed (PRD US-05) and must be legal as the APRS sender in
 * `[QM|<SENDER>]` etc., so the phone never builds a packet it cannot transmit.
 */
class CallSignTest {

    @Test
    fun `normalize trims and upper-cases`() {
        assertEquals("FIRE-01", CallSign.normalize("  fire-01 "))
    }

    @Test
    fun `normalize keeps an already normal call sign`() {
        assertEquals("BASE-1", CallSign.normalize("BASE-1"))
    }

    @Test
    fun `normalize accepts 24 characters and rejects 25`() {
        assertEquals("A".repeat(24), CallSign.normalize("a".repeat(24)))
        assertNull(CallSign.normalize("A".repeat(25)))
    }

    @Test
    fun `normalize rejects blank input`() {
        assertNull(CallSign.normalize(""))
        assertNull(CallSign.normalize("   "))
    }

    @Test
    fun `normalize rejects characters that would break the wire format`() {
        for (bad in listOf("FIRE|01", "FIRE[01", "FIRE]01", "FIRE\n01", "FIREé01")) {
            assertNull(CallSign.normalize(bad), "<$bad> should be rejected")
        }
    }
}
