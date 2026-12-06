package com.safer247.mobile.ui

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private val MONTHS = arrayOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

/**
 * Who a message is from, as the responder reads it: the command center's call sign `S247` is shown
 * as "Command Center" (PRD §5, mobile RX); every other sender is its UPPERCASE call sign.
 */
fun senderLabel(sender: String): String =
    if (sender.equals("S247", ignoreCase = true)) "Command Center" else sender.uppercase()

/** Feed timestamp: `14:22` for today, `18 SEP 14:22` for any other day (24-hour, phone's time zone). */
fun formatStamp(at: Instant, now: Instant, zone: ZoneId): String {
    val time = at.atZone(zone)
    val sameDay = time.toLocalDate() == now.atZone(zone).toLocalDate()
    val clock = String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
    return if (sameDay) clock else "${time.dayOfMonth} ${MONTHS[time.monthValue - 1]} $clock"
}

/** `7 DEC`: a day without a time, for the Find day button. */
fun formatDay(date: java.time.LocalDate): String = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"

/** `14:09`: the time of day only, for a value that already sits next to a date. */
fun formatClock(at: Instant, zone: ZoneId): String {
    val time = at.atZone(zone)
    return String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
}

/** Report Detail timestamp: always with the date, `14:09 · 18 SEP`. */
fun formatDateTime(at: Instant, zone: ZoneId): String {
    val time = at.atZone(zone)
    return String.format(Locale.US, "%02d:%02d · %d %s", time.hour, time.minute, time.dayOfMonth, MONTHS[time.monthValue - 1])
}

/** `7.8921, 125.2886`: four decimals (about 11 m), a dot for the decimal point in every locale. */
fun formatCoordinates(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
