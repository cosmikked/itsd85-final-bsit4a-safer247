package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.safer247.mobile.identity.Identity
import com.safer247.mobile.ui.theme.IncidentColors
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/**
 * Who this phone is: the call sign large, a tag saying where it came from, then either the name and
 * team from the ID card or, for a hand-typed call sign, the "Unregistered at HQ" explanation.
 * Used by Setup and by the "You're set up" screen so both always agree.
 */
@Composable
fun IdentityCard(identity: Identity, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(SaferDimens.PanelRadius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("YOUR CALL SIGN", style = SaferType.Overline, color = SaferColors.Grey700)
            SourceTag(enteredByHand = identity.enteredByHand)
        }
        Text(identity.callSign, style = SaferType.CallSignHero, color = SaferColors.Ink)
        HorizontalDivider(color = SaferColors.HairlineStrong)
        if (identity.enteredByHand) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                SaferIcon(SaferIcons.Warning, SaferColors.Ink, Modifier.padding(top = 1.dp), 22.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("HQ sees you as Unregistered", style = SaferType.RowTitle, color = SaferColors.Ink)
                    Text(
                        "Scan your ID card to add your name and team, or ask an admin to approve this call sign.",
                        style = SaferType.Detail,
                        color = SaferColors.Grey900
                    )
                }
            }
        } else {
            identity.displayName?.let { InfoRow("Name", it) }
            identity.teamType?.let { InfoRow("Team", it, dot = IncidentColors.forName(it).fill) }
        }
    }
}

/** "From ID card" (blue, with a check) or "Entered by hand" (amber). The words carry the meaning. */
@Composable
private fun SourceTag(enteredByHand: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(shape)
            .background(if (enteredByHand) SaferColors.WarningTint else SaferColors.AccentTint)
            .then(if (enteredByHand) Modifier.border(1.dp, SaferColors.WarningBorder, shape) else Modifier)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ink = if (enteredByHand) SaferColors.Ink else SaferColors.AccentTintInk
        if (!enteredByHand) SaferIcon(SaferIcons.Check, ink, size = 14.dp)
        Text(if (enteredByHand) "Entered by hand" else "From ID card", style = SaferType.Chip, color = ink)
    }
}

@Composable
private fun InfoRow(label: String, value: String, dot: androidx.compose.ui.graphics.Color? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = SaferType.Detail, color = SaferColors.Grey700)
        Row(
            modifier = Modifier.padding(start = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dot != null) Box(Modifier.size(10.dp).background(dot, CircleShape))
            Text(value, style = SaferType.RowValue, color = SaferColors.Ink, textAlign = TextAlign.End)
        }
    }
}
