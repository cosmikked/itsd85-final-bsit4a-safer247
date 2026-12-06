package com.safer247.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/** Main action on a screen: solid accent blue, 58 dp tall (e.g. `QUICK MESSAGE`, `SEND REPORT`). */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = SaferDimens.ActionHeight),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = SaferColors.Accent,
            contentColor = SaferColors.White,
            disabledContainerColor = SaferColors.Strip,
            disabledContentColor = SaferColors.Grey600
        )
    ) {
        Text(text, style = SaferType.Button)
    }
}

/** Second action beside a primary one: white with an ink outline (e.g. `REPORT`, `CANCEL`). */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = SaferDimens.ActionHeight),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.5.dp, if (enabled) SaferColors.Ink else SaferColors.Grey400),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = SaferColors.White,
            contentColor = SaferColors.Ink,
            disabledContainerColor = SaferColors.White,
            disabledContentColor = SaferColors.Grey600
        )
    ) {
        // One word on one line; the button grows with the text instead of wrapping it.
        Text(text, style = SaferType.Label, maxLines = 1, softWrap = false)
    }
}

/**
 * A single word used as a button (`BACK`, `FIND`, `RETRANSMIT`): the prototype uses words, not
 * icons. The touch target is at least 48 x 48 dp even though the text is small.
 */
@Composable
fun TextAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = SaferColors.Accent
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = SaferType.Action, color = color)
    }
}
