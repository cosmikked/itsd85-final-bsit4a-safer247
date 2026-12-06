package com.safer247.mobile.radio

import com.safer247.aprs.AprsTx
import com.safer247.aprs.afsk.AfskConfig
import com.safer247.aprs.protocol.EncodedTxPacket
import com.safer247.aprs.protocol.GeoPoint
import com.safer247.aprs.protocol.Payload
import com.safer247.mobile.location.PositionFix
import java.time.Instant
import kotlin.math.ceil

/**
 * The rules for what a responder may type as a quick message, and how it becomes a packet. Pure,
 * so it is tested on the computer. The composer previews with [encode], and sending uses the same
 * function, so what is previewed is exactly what goes on the air.
 */
object QuickMessageDraft {

    const val MAX_LENGTH: Int = AprsTx.MAX_QM_LENGTH

    /** Printable ASCII only, at most [MAX_LENGTH] characters; see [cleanPrintableAscii]. */
    fun clean(input: String): CleanedText = cleanPrintableAscii(input, MAX_LENGTH)

    /** A message of only spaces is not sent. */
    fun isSendable(text: String): Boolean = text.isNotBlank()

    /**
     * The packet for [text] from [sender]: with a [fix] it is an APRS position report carrying the
     * message; without one it is the plain `:ALL` message fallback. The packet's time is the
     * fix's own time.
     */
    fun encode(sender: String, text: String, fix: PositionFix?): EncodedTxPacket =
        AprsTx().encodePacket(
            payload = Payload.QuickMessage(sender, text.trim()),
            location = fix?.let { GeoPoint(it.latitude, it.longitude) },
            timestamp = fix?.let { Instant.ofEpochMilli(it.atMillis) } ?: Instant.now()
        )

    /**
     * About how many seconds the packet is on the air: 1200 bits per second plus extra bits for
     * the checksum and bit stuffing, plus the start-up preamble and end flags.
     */
    fun airtimeSeconds(encoded: EncodedTxPacket): Int {
        val bits = (encoded.ax25Bytes.size + 2) * 8 * 1.1
        val dataMs = bits / 1200.0 * 1000.0
        val framingMs = (AfskConfig.TX_DELAY_UNITS + AfskConfig.TX_TAIL_UNITS) * 10.0
        return ceil((dataMs + framingMs) / 1000.0).toInt()
    }
}
