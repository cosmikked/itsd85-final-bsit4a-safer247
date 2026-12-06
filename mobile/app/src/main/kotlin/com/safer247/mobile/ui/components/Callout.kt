package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

enum class CalloutKind {
    /** Amber: something the user should know before continuing (not an error). */
    Warning,

    /** Red: something went wrong. */
    Error
}

/**
 * A boxed message with an icon, a bold heading and one explanation. The icon and heading carry the
 * meaning, so the tint is never the only signal.
 */
@Composable
fun Callout(kind: CalloutKind, title: String, body: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    val isError = kind == CalloutKind.Error
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isError) SaferColors.AlertTint else SaferColors.WarningTint)
            .border(1.dp, if (isError) SaferColors.AlertBorder else SaferColors.WarningBorder, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        SaferIcon(
            icon = if (isError) SaferIcons.AlertCircle else SaferIcons.Warning,
            tint = if (isError) SaferColors.AlertText else SaferColors.Ink,
            modifier = Modifier.padding(top = 1.dp),
            size = 22.dp
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = SaferType.RowTitle, color = if (isError) SaferColors.AlertInk else SaferColors.Ink)
            Text(body, style = SaferType.Detail, color = SaferColors.Grey900)
        }
    }
}
