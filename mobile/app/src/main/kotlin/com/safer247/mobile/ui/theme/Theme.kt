package com.safer247.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/** Spacing and size tokens from the prototype (360 x 640 dp reference screen). */
object SaferDimens {
    /** Left and right padding of every screen. */
    val Gutter = 18.dp

    /** Gloves-and-rain touch target: action buttons are 58 dp tall (prototype: 56-64 dp). */
    val ActionHeight = 58.dp
    val ButtonRadius = 8.dp

    /** App bar, tab row and status strip heights. */
    val AppBarHeight = 52.dp
    val TabHeight = 42.dp
    val StripHeight = 30.dp

    // Onboarding and setup screens (Design canvas, 2026-12): roomier than the feed.
    val PagePad = 20.dp
    val BigButtonHeight = 60.dp
    val CardRadius = 14.dp
    val PanelRadius = 18.dp
}

private val SaferColorScheme = lightColorScheme(
    primary = SaferColors.Accent,
    onPrimary = SaferColors.White,
    background = SaferColors.Screen,
    onBackground = SaferColors.Ink,
    surface = SaferColors.White,
    onSurface = SaferColors.Ink,
    surfaceVariant = SaferColors.Surface,
    onSurfaceVariant = SaferColors.Grey700,
    outline = SaferColors.HairlineStrong,
    outlineVariant = SaferColors.Hairline,
    error = SaferColors.Alert,
    onError = SaferColors.White
)

private val SaferMaterialTypography = Typography(
    headlineMedium = SaferType.Title,
    bodyLarge = SaferType.BodyLarge,
    bodyMedium = SaferType.Body,
    labelLarge = SaferType.Button,
    labelMedium = SaferType.Label,
    labelSmall = SaferType.Meta
)

private val SaferShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(SaferDimens.ButtonRadius),
    large = RoundedCornerShape(12.dp)
)

/** Wrap every screen in this. Light only; there is no dark scheme in v1.0. */
@Composable
fun Safer247Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SaferColorScheme,
        typography = SaferMaterialTypography,
        shapes = SaferShapes,
        content = content
    )
}
