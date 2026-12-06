package com.safer247.mobile.identity

import com.safer247.aprs.AprsTx

object CallSign {
    /**
     * Trims and upper-cases [raw] (PRD US-05: `fire-01` and `FIRE-01` are the same unit), or
     * returns null if it could not be sent as an APRS sender. The check runs before upper-casing so
     * a non-ASCII letter can never turn into ASCII (for example `ß` becoming `SS`).
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        return if (AprsTx.isValidSender(trimmed)) trimmed.uppercase() else null
    }
}
