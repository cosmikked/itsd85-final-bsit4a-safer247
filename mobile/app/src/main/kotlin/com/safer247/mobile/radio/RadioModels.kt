package com.safer247.mobile.radio

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.Payload
import java.time.Instant

enum class PayloadMode(val label: String) {
    QUICK_MESSAGE("Quick Msg"),
    INCIDENT_REPORT("Incident"),
    BEACON("Beacon")
}

sealed interface TxStatus {
    data object Idle : TxStatus
    data object Sending : TxStatus
    data object AudioComplete : TxStatus
    data class Failed(val error: String) : TxStatus
}

sealed interface FeedItem {
    val id: Long
    val timestamp: Instant

    data class Received(
        override val id: Long,
        override val timestamp: Instant,
        val packet: AprsPacket
    ) : FeedItem

    data class Transmitted(
        override val id: Long,
        override val timestamp: Instant,
        val mode: PayloadMode,
        val payload: Payload,
        val includeGps: Boolean,
        val tnc2: String,
        val frameBytes: Int?,
        val status: TxStatus
    ) : FeedItem
}

/** Human-readable sender or source label for notifications and compact summaries. */
fun AprsPacket.displaySender(): String = when (this) {
    is AprsPacket.Safer247 -> payload.sender
    is AprsPacket.TextMessage -> sourceCall
    is AprsPacket.Position -> sourceCall
    is AprsPacket.Other -> sourceCall
}

/** Short title used for VOX-safe background notifications. */
fun AprsPacket.notificationTitle(): String = when (this) {
    is AprsPacket.Safer247 -> when (val p = payload) {
        is Payload.QuickMessage -> "APRS Message · ${p.sender}"
        is Payload.IncidentReport -> "Incident (${p.incidentType.displayName}) · ${p.sender}"
        is Payload.Beacon -> "Location Beacon · ${p.sender}"
        is Payload.QuickPhoto -> "Photo Incoming · ${p.sender}"
        is Payload.ImageEnd -> "Photo Complete · ${p.sender}"
    }

    is AprsPacket.TextMessage -> "APRS Message · $sourceCall"
    is AprsPacket.Position -> "APRS Position · $sourceCall"
    is AprsPacket.Other -> "APRS Packet · $sourceCall"
}

/** Short body preview used for VOX-safe background notifications. */
fun AprsPacket.notificationPreview(): String = when (this) {
    is AprsPacket.Safer247 -> when (val p = payload) {
        is Payload.QuickMessage -> p.message.ifBlank { "(empty message)" }
        is Payload.IncidentReport -> buildString {
            append("[${p.reportId}] ")
            append(p.description.ifBlank { p.incidentType.displayName })
        }

        is Payload.Beacon -> location?.let {
            String.format("%.4f, %.4f", it.latitude, it.longitude)
        } ?: "Location beacon received"

        is Payload.QuickPhoto -> p.caption.ifBlank { "SSTV photo bracket received" }
        is Payload.ImageEnd -> p.reportId?.let { "Photo trailer for $it" } ?: "Photo trailer received"
    }

    is AprsPacket.TextMessage -> messageText.ifBlank { rawInfo }
    is AprsPacket.Position -> comment.ifBlank {
        String.format("%.4f, %.4f", latitude, longitude)
    }

    is AprsPacket.Other -> rawInfo
}
