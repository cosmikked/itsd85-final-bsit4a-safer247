package com.safer247.mobile.radio

import com.safer247.aprs.AprsTx
import com.safer247.aprs.protocol.EncodedTxPacket
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.IncidentType
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.location.PositionFix
import java.time.Instant

/**
 * The rules for a report typed on the phone, and how it becomes a packet. Pure, so it is tested on
 * the computer. The report screen previews with [encode] and sending uses the same function, so what
 * is previewed is exactly what goes on the air.
 */
object ReportDraft {

    const val MAX_DESCRIPTION: Int = AprsTx.MAX_IR_LENGTH
    const val MAX_OTHER_NAME: Int = IncidentType.MAX_NAME_LENGTH

    /** The tile that asks for a free-text name. */
    const val OTHER = "Other"

    /** The six tiles, in order: the five baseline types, then `Other`. */
    val choices: List<String> = IncidentType.entries.map { it.displayName } + OTHER

    /** Printable ASCII only, at most [MAX_DESCRIPTION] characters; see [cleanPrintableAscii]. */
    fun cleanDescription(input: String): CleanedText = cleanPrintableAscii(input, MAX_DESCRIPTION)

    /**
     * What the `Other` name field should hold: printable ASCII without the characters the radio tag
     * uses as separators (`|`, `[`, `]`), no leading space, at most [MAX_OTHER_NAME] characters.
     */
    fun cleanOtherName(input: String): CleanedText {
        val ascii = cleanPrintableAscii(input, Int.MAX_VALUE)
        val usable = ascii.text.filter { it != '|' && it != '[' && it != ']' }.trimStart()
        val capped = usable.take(MAX_OTHER_NAME)
        return CleanedText(
            capped,
            droppedUnsupported = ascii.droppedUnsupported || usable.length != ascii.text.trimStart().length,
            cutToLimit = capped.length != usable.length
        )
    }

    /**
     * The type name that goes on the air, or null if the choice is not complete yet. A baseline tile
     * sends its own name. For `Other`, the typed name is trimmed and checked; a name that is a baseline
     * type in any letter case, or a legacy 3-letter code (`FRE`), is sent as that baseline name so the
     * console matches it.
     */
    fun resolveTypeName(choice: String, otherName: String): String? {
        if (choice != OTHER) return choice.takeIf { it in choices }
        val name = otherName.trim()
        return if (IncidentType.isValidName(name)) IncidentType.canonicalName(name) else null
    }

    /** A report needs a type and a description that is not only spaces. */
    fun isSendable(typeName: String?, description: String): Boolean =
        typeName != null && description.isNotBlank()

    /** The packet: with a [fix] a position report carrying the tag, without one the `:ALL` text fallback. */
    fun encode(sender: String, typeName: String, reportId: String, description: String, fix: PositionFix?): EncodedTxPacket =
        AprsTx().encodePacket(
            payload = Payload.IncidentReport(sender, typeName, reportId, description.trim()),
            location = fix?.let { GeoPoint(it.latitude, it.longitude) },
            timestamp = fix?.let { Instant.ofEpochMilli(it.atMillis) } ?: Instant.now()
        )

    /** A new report ID such as `RPT-4A9K2M`. */
    fun newReportId(): String = AprsTx.generateReportId()
}
