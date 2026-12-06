package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/**
 * Top bar: optional `BACK` word, the screen title, and optional action word (`FIND`).
 * Every screen except the feed passes [onBack].
 */
@Composable
fun AppBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(SaferColors.White)
            .heightIn(min = SaferDimens.AppBarHeight)
            .padding(horizontal = SaferDimens.Gutter),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            TextAction("BACK", onClick = onBack)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = title,
            style = SaferType.Title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        if (actionLabel != null && onAction != null) {
            TextAction(actionLabel, onClick = onAction)
        }
    }
}
