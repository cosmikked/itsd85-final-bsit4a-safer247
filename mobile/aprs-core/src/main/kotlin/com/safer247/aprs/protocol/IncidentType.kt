package com.safer247.aprs.protocol

enum class IncidentType(
    val code: String,
    val displayName: String
) {
    FIRE("FRE",  "Fire"),
    FLOOD("FLD", "Flood"),
    VEHICULAR("VEH", "Vehicular Accident"),
    MEDICAL("MED", "Medical"),
    LANDSLIDE("LND", "Landslide");

    companion object {
        /** Longest `<TYPE_NAME>` allowed in `[IR|<SENDER>|<TYPE_NAME>|<RPT_ID>]` (PRD §5). */
        const val MAX_NAME_LENGTH = 24

        private val byCode = entries.associateBy { it.code }

        /** Parses a 3-character wire code (case-insensitive) back into an IncidentType. */
        fun fromCode(code: String): IncidentType? =
            byCode[code.trim().uppercase()]

        /**
         * True if [name] is a legal wire `<TYPE_NAME>`: 1-[MAX_NAME_LENGTH] printable ASCII
         * characters, no `|`, `[` or `]`, and no leading or trailing space.
         */
        fun isValidName(name: String): Boolean =
            name.isNotEmpty() &&
                name.length <= MAX_NAME_LENGTH &&
                name == name.trim() &&
                name.all { it.code in 0x20..0x7E && it != '|' && it != '[' && it != ']' }

        /**
         * Maps a received name to its canonical spelling: a legacy 3-char code (`FRE`, ...) or a
         * baseline name in any letter case becomes the baseline display name; any other name is
         * returned as received.
         */
        fun canonicalName(raw: String): String {
            val name = raw.trim()
            return fromCode(name)?.displayName
                ?: entries.firstOrNull { it.displayName.equals(name, ignoreCase = true) }?.displayName
                ?: name
        }
    }
}
