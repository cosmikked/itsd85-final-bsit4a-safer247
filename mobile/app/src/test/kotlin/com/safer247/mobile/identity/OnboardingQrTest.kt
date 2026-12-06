package com.safer247.mobile.identity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * PRD §5.1: the Personal Onboarding QR is `S247:1:` followed by compact JSON
 * `{"t":"onboard","r":{"cs":...,"dn":...,"tm":...}}`. The payload strings below are exactly what
 * the command center backend produces (`backend/app/services/qr_catalog.py`).
 */
class OnboardingQrTest {

    private fun payload(json: String) = "S247:1:$json"

    private fun valid(text: String): Identity {
        val result = OnboardingQr.parse(text)
        return assertIs<OnboardingQr.Result.Valid>(result, "result was $result").identity
    }

    private fun invalid(text: String): OnboardingQr.Reason {
        val result = OnboardingQr.parse(text)
        return assertIs<OnboardingQr.Result.Invalid>(result, "result was $result").reason
    }

    @Test
    fun `parses the example payload from the PRD`() {
        val identity = valid("""S247:1:{"t":"onboard","r":{"cs":"FIRE-01","dn":"Juan Dela Cruz","tm":"Fire"}}""")
        assertEquals(Identity(callSign = "FIRE-01", displayName = "Juan Dela Cruz", teamType = "Fire"), identity)
    }

    @Test
    fun `normalizes the call sign to upper case`() {
        val identity = valid(payload("""{"t":"onboard","r":{"cs":" fire-01 ","dn":null,"tm":null}}"""))
        assertEquals("FIRE-01", identity.callSign)
    }

    @Test
    fun `null or blank display name and team become null`() {
        val identity = valid(payload("""{"t":"onboard","r":{"cs":"R-12","dn":"  ","tm":null}}"""))
        assertEquals(Identity(callSign = "R-12", displayName = null, teamType = null), identity)
    }

    @Test
    fun `tolerates whitespace around the scanned text`() {
        valid("  \n" + payload("""{"t":"onboard","r":{"cs":"R-12","dn":null,"tm":null}}""") + "\r\n")
    }

    @Test
    fun `a QR that is not ours is rejected`() {
        assertEquals(OnboardingQr.Reason.NOT_SAFER247, invalid("https://example.com/menu"))
        assertEquals(OnboardingQr.Reason.NOT_SAFER247, invalid(""))
    }

    @Test
    fun `an unknown version is rejected`() {
        assertEquals(
            OnboardingQr.Reason.UNSUPPORTED_VERSION,
            invalid("""S247:2:{"t":"onboard","r":{"cs":"R-12"}}""")
        )
    }

    @Test
    fun `broken JSON is rejected`() {
        assertEquals(OnboardingQr.Reason.MALFORMED, invalid("S247:1:{not json"))
        assertEquals(OnboardingQr.Reason.MALFORMED, invalid("S247:1:"))
    }

    @Test
    fun `any QR type other than onboard is rejected`() {
        assertEquals(
            OnboardingQr.Reason.WRONG_TYPE,
            invalid(payload("""{"t":"roster","r":{"cs":"R-12","dn":null,"tm":null}}"""))
        )
    }

    @Test
    fun `a missing responder block or call sign is malformed`() {
        assertEquals(OnboardingQr.Reason.MALFORMED, invalid(payload("""{"t":"onboard"}""")))
        assertEquals(OnboardingQr.Reason.MALFORMED, invalid(payload("""{"t":"onboard","r":{"dn":"x"}}""")))
    }

    @Test
    fun `a call sign that cannot be sent over RF is rejected`() {
        for (cs in listOf("", "   ", "A".repeat(25), "FIRE|01")) {
            assertEquals(
                OnboardingQr.Reason.BAD_CALL_SIGN,
                invalid(payload("""{"t":"onboard","r":{"cs":"$cs","dn":null,"tm":null}}""")),
                "call sign <$cs>"
            )
        }
    }
}
