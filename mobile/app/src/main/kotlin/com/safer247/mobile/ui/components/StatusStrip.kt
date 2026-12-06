package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/**
 * The single 30 dp strip under the feed tabs: radio link on the left (`CABLE · LISTENING`),
 * beacon state on the right (`BEACON OFF`). It is the only place link status lives, so it stays
 * a plain, dumb view: callers decide the words and the [dotColor].
 */
@Composable
fun StatusStrip(
    left: String,
    right: String,
    modifier: Modifier = Modifier,
    dotColor: Color = SaferColors.Listening
) {
    Column(modifier.fillMaxWidth().background(SaferColors.Strip)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SaferDimens.StripHeight)
                .padding(horizontal = SaferDimens.Gutter, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(9.dp))
            Text(left, style = SaferType.Strip, color = SaferColors.Grey900, modifier = Modifier.weight(1f))
            Text(right, style = SaferType.Strip, color = SaferColors.Grey600)
        }
        HorizontalDivider(color = SaferColors.Hairline)
    }
}
