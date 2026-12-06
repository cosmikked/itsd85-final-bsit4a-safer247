package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferType

data class BottomNavItem(val label: String, val route: String, val icon: ImageVector)

/**
 * The three top-level destinations (`FEED`, `BEACON`, `SETUP`): an icon above a word, with a blue
 * tint behind the selected one. The word is always shown, so the icon is a hint, not the label.
 * It knows nothing about the navigation library: the caller passes the current route and handles
 * selection.
 */
@Composable
fun BottomNav(
    items: List<BottomNavItem>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.background(SaferColors.White)) {
        HorizontalDivider(color = SaferColors.HairlineStrong)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(76.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items.forEach { item ->
                val selected = item.route == selectedRoute
                val ink = if (selected) SaferColors.AccentTintInk else SaferColors.Grey700
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) SaferColors.AccentTint else Color.Transparent)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item.route) }),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SaferIcon(item.icon, ink)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.label,
                        style = SaferType.Label.copy(
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            letterSpacing = 0.72.sp
                        ),
                        color = ink
                    )
                }
            }
        }
    }
}
