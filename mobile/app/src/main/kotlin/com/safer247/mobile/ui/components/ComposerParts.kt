package com.safer247.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.location.PositionFix
import com.safer247.mobile.ui.PositionState
import com.safer247.mobile.ui.formatCoordinates
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/*
 * The parts Quick Message and New Report (step 2) have in common: the big text field, the "sent with
 * your message" facts card, and the SEND button with the busy-channel warning. Kept in one place so
 * the two screens look and behave the same.
 */

/** The large multi-line text field with a heavy ink outline. [placeholder] shows while empty. */
@Composable
fun MessageField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp)
            .clip(shape)
            .background(SaferColors.White)
            .border(2.dp, SaferColors.Ink, shape),
        textStyle = SaferType.BodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp, color = SaferColors.Ink),
        cursorBrush = SolidColor(SaferColors.Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            keyboardType = KeyboardType.Ascii
        ),
        decorationBox = { inner ->
            Box(Modifier.padding(16.dp)) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = SaferType.BodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
                        color = SaferColors.Grey600
                    )
                }
                inner()
            }
        }
    )
}

/** The white rounded card that holds [FactRow]s. */
@Composable
fun FactsCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SaferColors.White)
            .border(1.dp, SaferColors.HairlineStrong, shape)
    ) { content() }
}

/** A thin line between two [FactRow]s. */
@Composable
fun FactDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = SaferColors.Hairline)
}

/** One label and its value, with the label in a fixed-width column so values line up. */
@Composable
fun FactRow(label: String, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, style = SaferType.SectionLabel, color = SaferColors.Grey600, modifier = Modifier.width(88.dp).padding(top = 3.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/**
 * Where this message says you are: the coordinates and how old they are (an `OLD` tag after
 * 15 minutes), a short wait note while the GPS looks, or [noPositionText] with a way to turn
 * location on.
 */
@Composable
fun PositionFact(position: PositionState, noPositionText: String) {
    val fix: PositionFix? = position.fix
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            fix != null -> {
                Text(
                    formatCoordinates(fix.latitude, fix.longitude),
                    style = SaferType.CallSign.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    color = SaferColors.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(fix.ageLabel(position.now), style = SaferType.Caption, color = SaferColors.Grey900)
                    if (fix.isStale(position.now)) {
                        val chip = RoundedCornerShape(6.dp)
                        Text(
                            "OLD",
                            style = SaferType.SectionLabel,
                            color = SaferColors.Ink,
                            modifier = Modifier
                                .clip(chip)
                                .background(SaferColors.WarningTint)
                                .border(1.dp, SaferColors.WarningBorder, chip)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            position.finding -> Text("Finding your position…", style = SaferType.Caption, color = SaferColors.Grey900)
            else -> Text(noPositionText, style = SaferType.Caption, color = SaferColors.Grey900)
        }
        if (!position.granted) {
            Text(
                "Location is off. Turn it on to send where you are.",
                style = SaferType.Caption,
                color = SaferColors.AlertText
            )
            Text(
                "Turn on location",
                style = SaferType.RowTitle.copy(fontSize = 15.sp),
                color = SaferColors.White,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SaferColors.Accent)
                    .clickable(role = Role.Button, onClick = position.request)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

/**
 * The bottom bar of a composer: one big send button, or, when the channel looks busy after it was
 * tapped ([showBusy]), the warning with `WAIT` and `SEND ANYWAY`. The warning never blocks: "busy" is
 * only a tone heard by the microphone and noise can cause it.
 */
@Composable
fun SendBar(
    label: String,
    enabled: Boolean,
    showBusy: Boolean,
    onSend: () -> Unit,
    onWait: () -> Unit,
    onSendAnyway: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SaferColors.Screen)
            .padding(horizontal = SaferDimens.PagePad)
            .padding(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (showBusy) {
            Callout(
                kind = CalloutKind.Warning,
                title = "Channel busy",
                body = "Someone may be on the air. Wait for a pause, or send anyway."
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("WAIT", onClick = onWait, modifier = Modifier.weight(1f))
                PrimaryButton("SEND ANYWAY", onClick = onSendAnyway, modifier = Modifier.weight(2f))
            }
        } else {
            PrimaryButton(label, onClick = onSend, enabled = enabled, modifier = Modifier.fillMaxWidth())
        }
    }
}
