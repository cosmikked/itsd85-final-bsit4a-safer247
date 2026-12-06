package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

data class BottomNavItem(val label: String, val route: String)

/**
 * The three top-level destinations as words (`FEED`, `BEACON`, `SETUP`), with a short bar above
 * the selected one. It knows nothing about the navigation library: the caller passes the current
 * route and handles selection.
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
        Row(Modifier.fillMaxWidth().height(SaferDimens.ActionHeight).selectableGroup()) {
            items.forEach { item ->
                val selected = item.route == selectedRoute
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(item.route) }),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .width(16.dp)
                            .height(3.dp)
                            .background(if (selected) SaferColors.Ink else Color.Transparent)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.label,
                        style = SaferType.Label.copy(
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.5.sp
                        ),
                        color = if (selected) SaferColors.Ink else SaferColors.Grey600
                    )
                }
            }
        }
    }
}
