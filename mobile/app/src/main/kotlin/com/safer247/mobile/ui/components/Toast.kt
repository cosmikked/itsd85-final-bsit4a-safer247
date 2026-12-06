package com.safer247.mobile.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferType

/**
 * A small dark pill that floats over a screen while something is happening (`Sending position…`), so the
 * message never pushes the screen's own content around. Place it inside a `Box` and align it, for example
 * `Modifier.align(Alignment.BottomCenter)`. It is not clickable and does not take focus; screen readers
 * announce it politely when it appears.
 */
@Composable
fun SaferToast(visible: Boolean, text: String, modifier: Modifier = Modifier, busy: Boolean = true) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 }
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(SaferColors.Ink)
                .heightIn(min = 52.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = SaferColors.White,
                    trackColor = SaferColors.White.copy(alpha = 0.25f),
                    strokeWidth = 2.5.dp
                )
            }
            Text(text, style = SaferType.Button, color = SaferColors.White)
        }
    }
}
