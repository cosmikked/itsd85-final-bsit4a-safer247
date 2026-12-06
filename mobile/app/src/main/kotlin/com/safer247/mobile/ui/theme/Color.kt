package com.safer247.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import com.safer247.aprs.protocol.IncidentType

/**
 * Colour tokens, taken from `design/mobile-prototype.html` (its `oklch()` values converted to sRGB).
 * Light theme only (PRD §8 / Phase M defaults).
 */
object SaferColors {
    // Ink and greys (text, hairlines)
    val Ink = Color(0xFF141412)
    val Grey900 = Color(0xFF3C3C36)
    val Grey700 = Color(0xFF5A5A52)
    val Grey600 = Color(0xFF6B6B64)
    val Grey400 = Color(0xFF9A9A92)

    // Surfaces
    val White = Color(0xFFFFFFFF)
    val Screen = Color(0xFFFAFAF8)
    val Surface = Color(0xFFF4F4F0)
    val Strip = Color(0xFFEFEFEA)
    val Hairline = Color(0x12000000) // 7 % black dividers
    val HairlineStrong = Color(0x1A000000) // 10 % black borders

    // Brand and status
    val Accent = Color(0xFF005EB3)
    val AccentPressed = Color(0xFF004092)
    val Listening = Color(0xFF2A904B)
    val Alert = Color(0xFFC21919)
    val AlertText = Color(0xFFA50000)
    val Warning = Color(0xFFCD9C1F) // fill only: fails AA as text on white

    // Tints, borders and camera colours for the onboarding / setup redesign (Design canvas, 2026-12).
    val AccentTint = Color(0xFFE3EEFA)
    val AccentTintInk = Color(0xFF0F3C7A) // text on AccentTint, 9:1
    val WarningTint = Color(0xFFFFF4CC)
    val WarningBorder = Color(0xFFE5C96E)
    val AlertTint = Color(0xFFFDEDEA)
    val AlertBorder = Color(0xFFF2C3BB)
    val AlertInk = Color(0xFF7B1B12) // heading on AlertTint
    val AlertMark = Color(0xFFF28571) // red scan brackets on the dark camera view
    val AllowedInk = Color(0xFF1E6B3A) // "Allowed" text on white
    val DisabledFill = Color(0xFFE4E4DE)
    val CameraBg = Color(0xFF1A1A18)
    val ScanLine = Color(0xFF7FBBF5)
    val ScanDot = Color(0xFF6FD08C)
}

/**
 * Badge colours for an incident type: [fill] for rules/dots/chips, [ink] for text on white
 * (all [ink] values are >= 4.5:1 on white).
 *
 * The five baseline hex values match the `incident_types` seed in the command center backend
 * (`backend/app/db/seed.py`), so a Landslide badge looks the same on the phone and the console.
 */
data class TypeColors(val fill: Color, val ink: Color)

object IncidentColors {
    private val fire = TypeColors(Color(0xFFDC2626), Color(0xFFB91C1C))
    private val flood = TypeColors(Color(0xFF2563EB), Color(0xFF1D4ED8))
    private val vehicular = TypeColors(Color(0xFFEAB308), Color(0xFF854D0E))
    private val medical = TypeColors(Color(0xFF16A34A), Color(0xFF15803D))
    private val landslide = TypeColors(Color(0xFF7C3AED), Color(0xFF6D28D9))

    /** Neutral grey for any name that is not one of the five baseline types ("unlisted"). */
    val Unlisted = TypeColors(SaferColors.Grey400, SaferColors.Grey700)

    /** Colours for a received or selected type name; unknown names get [Unlisted]. */
    fun forName(typeName: String): TypeColors =
        when (IncidentType.entries.firstOrNull { it.displayName.equals(typeName, ignoreCase = true) }) {
            IncidentType.FIRE -> fire
            IncidentType.FLOOD -> flood
            IncidentType.VEHICULAR -> vehicular
            IncidentType.MEDICAL -> medical
            IncidentType.LANDSLIDE -> landslide
            null -> Unlisted
        }
}
