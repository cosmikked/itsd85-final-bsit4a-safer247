package com.safer247.mobile.identity

/**
 * Who this phone is. [callSign] is the only part the radio needs (it becomes the APRS sender);
 * [displayName] and [teamType] come from the onboarding QR and are null after the manual fallback.
 */
data class Identity(
    val callSign: String,
    val displayName: String? = null,
    val teamType: String? = null
) {
    /**
     * True for a call sign typed in the manual fallback: it has no name or team, so HQ shows it as
     * Unregistered. (An ID card always carries a name and team, PRD §5.1.)
     */
    val enteredByHand: Boolean get() = displayName == null && teamType == null
}
