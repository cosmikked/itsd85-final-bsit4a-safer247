package com.safer247.mobile.data

import com.safer247.aprs.model.AprsPacket
import com.safer247.aprs.protocol.Payload
import java.time.Instant

/**
 * Turns a decoded packet into a row for the feed, or null if the feed has no place for it.
 *
 * Kept: SAFER 247 quick messages and incident reports. Ignored: location beacons, photo brackets
 * (photos are out of scope) and any packet that is not SAFER 247 (other ham APRS traffic heard on
 * the same audio). Pure logic, so it is unit-tested on the JVM.
 */
fun AprsPacket.toMessageEntity(receivedAt: Instant): MessageEntity? {
    if (this !is AprsPacket.Safer247) return null
    return when (val p = payload) {
        is Payload.QuickMessage -> MessageEntity(
            receivedAtMillis = receivedAt.toEpochMilli(),
            kind = MessageKind.QUICK,
            sender = p.sender,
            body = p.message,
            latitude = location?.latitude,
            longitude = location?.longitude
        )
        is Payload.IncidentReport -> MessageEntity(
            receivedAtMillis = receivedAt.toEpochMilli(),
            kind = MessageKind.REPORT,
            sender = p.sender,
            body = p.description,
            typeName = p.typeName,
            reportId = p.reportId,
            latitude = location?.latitude,
            longitude = location?.longitude
        )
        is Payload.Beacon, is Payload.QuickPhoto, is Payload.ImageEnd -> null
    }
}
