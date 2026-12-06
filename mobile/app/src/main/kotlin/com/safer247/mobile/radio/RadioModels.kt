package com.safer247.mobile.radio

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.Payload

/** Human-readable sender or source label for notifications and compact summaries. */
fun AprsPacket.displaySender(): String = when (this) {
    is AprsPacket.Safer247 -> payload.sender
    is AprsPacket.TextMessage -> sourceCall
    is AprsPacket.Position -> sourceCall
    is AprsPacket.Other -> sourceCall
}
