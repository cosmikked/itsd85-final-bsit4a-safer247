package com.safer247.mobile.location

/**
 * Where the phone was, and when. Pure data plus the rules about how old is too old, so the
 * rules can be tested without a phone.
 *
 * A position goes on the air with the time it was measured (not the time of sending), so an old
 * saved position never pretends to be current. The APRS timestamp is time-of-day only, which is
 * why a fix older than [MAX_AGE_MS] (24 h) is not used at all: the receiver could not tell it from
 * today's.
 */
data class PositionFix(
    val latitude: Double,
    val longitude: Double,
    val atMillis: Long
) {
    private fun ageMillis(nowMillis: Long): Long = (nowMillis - atMillis).coerceAtLeast(0L)

    /** Old enough that the composer shows it in amber (the responder has probably moved). */
    fun isStale(nowMillis: Long): Boolean = ageMillis(nowMillis) > STALE_AFTER_MS

    /** Young enough to put on the air at all. */
    fun isUsable(nowMillis: Long): Boolean = ageMillis(nowMillis) <= MAX_AGE_MS

    /** "just now", "12 min ago", "3 h ago". */
    fun ageLabel(nowMillis: Long): String {
        val minutes = ageMillis(nowMillis) / 60_000L
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            else -> "${minutes / 60} h ago"
        }
    }

    companion object {
        const val STALE_AFTER_MS: Long = 15 * 60_000L
        const val MAX_AGE_MS: Long = 24 * 60 * 60_000L

        /** The most recently measured of [fixes], ignoring missing ones. */
        fun newest(fixes: List<PositionFix?>): PositionFix? = fixes.filterNotNull().maxByOrNull { it.atMillis }
    }
}
