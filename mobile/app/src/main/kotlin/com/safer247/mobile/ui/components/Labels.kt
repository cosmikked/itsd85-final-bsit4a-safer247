package com.safer247.mobile.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.IncidentColors
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferType

/**
 * Incident type as upper-case text in its colour (`LANDSLIDE`). Baseline types use the console's
 * colours; any other name, such as one a dispatcher typed or an `Other` report, is neutral grey
 * (PRD: "unknown type names -> neutral grey badge"). Colour is never the only signal: the name is
 * always spelled out.
 */
@Composable
fun TypeBadge(typeName: String, modifier: Modifier = Modifier) {
    Text(
        text = typeName.uppercase(),
        style = SaferType.Label,
        color = IncidentColors.forName(typeName).ink,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** Small mono heading that splits a list or settings screen (`READING`, `SETUP`). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = SaferType.SectionLabel,
        color = SaferColors.Grey600,
        modifier = modifier.padding(vertical = 8.dp)
    )
}
