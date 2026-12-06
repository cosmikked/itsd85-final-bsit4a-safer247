package com.safer247.mobile.identity

import org.json.JSONException
import org.json.JSONObject

/**
 * Reads the Personal Onboarding QR (PRD §5.1): `S247:1:` + `{"t":"onboard","r":{"cs","dn","tm"}}`.
 * Pure logic with no camera or Android UI, so it is unit-tested on the JVM.
 */
object OnboardingQr {

    enum class Reason {
        /** Not a SAFER 247 QR at all (a menu link, a barcode...). */
        NOT_SAFER247,

        /** `S247:` but a version this app does not know. */
        UNSUPPORTED_VERSION,

        /** Right prefix, but the JSON is broken or missing the responder block / call sign. */
        MALFORMED,

        /** A valid SAFER 247 QR of another kind than `onboard`. */
        WRONG_TYPE,

        /** The call sign is empty, too long or has characters the radio cannot send. */
        BAD_CALL_SIGN
    }

    sealed interface Result {
        data class Valid(val identity: Identity) : Result
        data class Invalid(val reason: Reason) : Result
    }

    private const val MAGIC = "S247:"
    private const val SUPPORTED_VERSION = "1"

    fun parse(scanned: String): Result {
        val text = scanned.trim()
        if (!text.startsWith(MAGIC)) return Result.Invalid(Reason.NOT_SAFER247)

        val afterMagic = text.removePrefix(MAGIC)
        val versionEnd = afterMagic.indexOf(':')
        if (versionEnd < 0) return Result.Invalid(Reason.MALFORMED)
        if (afterMagic.substring(0, versionEnd) != SUPPORTED_VERSION) {
            return Result.Invalid(Reason.UNSUPPORTED_VERSION)
        }

        val root = try {
            JSONObject(afterMagic.substring(versionEnd + 1))
        } catch (_: JSONException) {
            return Result.Invalid(Reason.MALFORMED)
        }

        if (root.opt("t") != "onboard") return Result.Invalid(Reason.WRONG_TYPE)

        val responder = root.optJSONObject("r") ?: return Result.Invalid(Reason.MALFORMED)
        val rawCallSign = responder.opt("cs") as? String ?: return Result.Invalid(Reason.MALFORMED)
        val callSign = CallSign.normalize(rawCallSign) ?: return Result.Invalid(Reason.BAD_CALL_SIGN)

        return Result.Valid(
            Identity(
                callSign = callSign,
                displayName = responder.stringOrNull("dn"),
                teamType = responder.stringOrNull("tm")
            )
        )
    }

    /**
     * A real string, trimmed, or null. Not `optString`: on Android that turns a JSON `null` into
     * the text "null".
     */
    private fun JSONObject.stringOrNull(key: String): String? =
        (opt(key) as? String)?.trim()?.ifEmpty { null }
}
