package com.safer247.mobile.ui.find

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.safer247.aprs.protocol.IncidentType
import com.safer247.mobile.data.MessageEntity
import com.safer247.mobile.radio.ReportDraft
import com.safer247.mobile.ui.senderLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Which days Find shows. */
enum class FindWhen { Any, Today, Week, Day }

/**
 * What the responder asked Find for: some words, some report types, and a day or range of days. An empty
 * filter shows everything. It is plain data and plain functions so the rules are tested on the computer; the
 * 500 stored messages are small enough to filter in memory, so there is no database query.
 *
 * - [query]: case-insensitive, anywhere in the message text, the sender (the call sign, or the words
 *   "Command Center" for HQ), the report's type name, or its report ID.
 * - [types]: the type chips chosen ([ReportDraft.choices]: the five baseline names and `Other`). Any chip
 *   chosen means reports of those types only, so chatter (which has no type) is left out.
 * - [whenMode] / [dayEpoch]: any time, today, the last 7 calendar days (today and the 6 before it), or one
 *   picked day ([dayEpoch] is `LocalDate.toEpochDay()`), all in the phone's time zone.
 */
data class FindFilter(
    val query: String = "",
    val types: Set<String> = emptySet(),
    val whenMode: FindWhen = FindWhen.Any,
    val dayEpoch: Long? = null
) {
    /** A picked day with no day chosen yet counts as no date filter. */
    private val effectiveWhen: FindWhen get() = if (whenMode == FindWhen.Day && dayEpoch == null) FindWhen.Any else whenMode

    val isActive: Boolean get() = query.isNotBlank() || types.isNotEmpty() || effectiveWhen != FindWhen.Any

    fun matches(row: MessageEntity, nowMs: Long, zone: ZoneId): Boolean =
        matchesType(row) && matchesDay(row, nowMs, zone) && matchesQuery(row)

    fun apply(rows: List<MessageEntity>, nowMs: Long, zone: ZoneId): List<MessageEntity> =
        if (!isActive) rows else rows.filter { matches(it, nowMs, zone) }

    private fun matchesType(row: MessageEntity): Boolean =
        types.isEmpty() || (row.isReport && typeChip(row.typeName.orEmpty()) in types)

    private fun matchesDay(row: MessageEntity, nowMs: Long, zone: ZoneId): Boolean {
        if (effectiveWhen == FindWhen.Any) return true
        val day = Instant.ofEpochMilli(row.receivedAtMillis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when (effectiveWhen) {
            FindWhen.Today -> !day.isBefore(today)
            FindWhen.Week -> !day.isBefore(today.minusDays(6))
            FindWhen.Day -> day == LocalDate.ofEpochDay(dayEpoch!!)
            FindWhen.Any -> true
        }
    }

    private fun matchesQuery(row: MessageEntity): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return listOfNotNull(row.body, row.sender, senderLabel(row.sender), row.typeName, row.reportId)
            .any { it.contains(q, ignoreCase = true) }
    }

    companion object {
        /** Survives rotation: the screen and the Feed keep the filter in `rememberSaveable`. */
        val Saver: Saver<FindFilter, Any> = listSaver(
            save = { listOf(it.query, ArrayList(it.types), it.whenMode.name, it.dayEpoch ?: Long.MIN_VALUE) },
            restore = {
                FindFilter(
                    query = it[0] as String,
                    types = (it[1] as List<*>).map { name -> name as String }.toSet(),
                    whenMode = FindWhen.valueOf(it[2] as String),
                    dayEpoch = (it[3] as Long).takeIf { day -> day != Long.MIN_VALUE }
                )
            }
        )

        /** The type chips: the five baseline names, then `Other`. */
        val TYPE_CHIPS: List<String> = ReportDraft.choices

        /**
         * The chip a stored type name belongs to: a baseline type (in any letter case, or by its legacy 3-letter
         * code) is that baseline; any other name, such as one typed under `Other`, is `Other`.
         */
        fun typeChip(typeName: String): String {
            val baseline = IncidentType.entries.firstOrNull {
                it.displayName.equals(typeName, ignoreCase = true) || it.code.equals(typeName, ignoreCase = true)
            }
            return baseline?.displayName ?: ReportDraft.OTHER
        }

        /** The words on Find's big button, from how many messages the draft matches. */
        fun showLabel(count: Int, filterActive: Boolean): String = when {
            count == 0 -> "NO MATCHES"
            !filterActive -> "SHOW ALL $count MESSAGES"
            count == 1 -> "SHOW 1 MESSAGE"
            else -> "SHOW $count MESSAGES"
        }
    }
}
