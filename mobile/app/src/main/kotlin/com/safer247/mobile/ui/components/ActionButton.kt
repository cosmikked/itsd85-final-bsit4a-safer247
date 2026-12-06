package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

enum class ActionKind { Primary, Outline }

/**
 * Full-width 60 dp button used on the onboarding and setup screens: big enough for a gloved thumb,
 * with a 14 dp radius and an optional icon. With [iconAtEnd] the label sits left and the icon right
 * (a "go to" button); otherwise label and icon are centred together (an action).
 *
 * Disabled buttons turn flat grey so the state is visible without colour.
 */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ActionKind = ActionKind.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    iconAtEnd: Boolean = false
) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    val container = when {
        !enabled -> SaferColors.DisabledFill
        kind == ActionKind.Primary -> SaferColors.Accent
        else -> SaferColors.White
    }
    val content = when {
        !enabled -> SaferColors.Grey700
        kind == ActionKind.Primary -> SaferColors.White
        else -> SaferColors.Ink
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SaferDimens.BigButtonHeight)
            .clip(shape)
            .background(container)
            .then(if (kind == ActionKind.Outline && enabled) Modifier.border(2.dp, SaferColors.Ink, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        horizontalArrangement = if (icon != null && iconAtEnd) {
            Arrangement.SpaceBetween
        } else {
            Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null && !iconAtEnd) SaferIcon(icon, content, size = 22.dp)
        Text(text, style = SaferType.ActionLabel, color = content)
        if (icon != null && iconAtEnd) SaferIcon(icon, content, size = 22.dp)
    }
}
