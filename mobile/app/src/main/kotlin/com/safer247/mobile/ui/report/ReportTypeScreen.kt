package com.safer247.mobile.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.radio.ReportDraft
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.theme.IncidentColors
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType

/** Height of the "What kind of incident?" heading above the bands. */
private val HEADING_HEIGHT = 56.dp

/** The bands never get shorter than this (a gloved thumb); on a short screen the list scrolls instead. */
private val MIN_BAND_HEIGHT = 56.dp

/**
 * New report, step 1 of 2 (Design canvas option A, six bands): "What kind of incident?" as six
 * full-width bands that share the screen height equally, the five baseline types and `Other`. A band
 * is picked with one tap (no dropdown: gloved, one-handed). `Other` opens a name field above
 * `NEXT`, and the bands shrink equally to make room. `NEXT` waits until the choice is complete.
 *
 * [choice] and [otherName] are kept by the caller, so going back from step 2 keeps them.
 */
@Composable
fun ReportTypeScreen(
    choice: String,
    otherName: String,
    onChoice: (String) -> Unit,
    onOtherName: (String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit
) {
    var note by remember { mutableStateOf<String?>(null) }
    val complete = ReportDraft.resolveTypeName(choice, otherName) != null

    Column(
        Modifier
            .fillMaxSize()
            .background(SaferColors.Screen)
            .imePadding()
    ) {
        AppBar(title = "New report · 1 of 2", onBack = onBack)
        HorizontalDivider(color = SaferColors.Hairline)

        // The bands divide what is left equally. If the screen is too short (keyboard open), they stop at
        // MIN_BAND_HEIGHT and the list scrolls.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(SaferColors.White)) {
            val bandHeight = ((maxHeight - HEADING_HEIGHT) / ReportDraft.choices.size).coerceAtLeast(MIN_BAND_HEIGHT)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(
                    Modifier.fillMaxWidth().height(HEADING_HEIGHT).background(SaferColors.Screen).padding(horizontal = SaferDimens.PagePad),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("What kind of incident?", style = SaferType.Title.copy(fontSize = 20.sp, lineHeight = 26.sp), color = SaferColors.Ink)
                }
                Column(Modifier.selectableGroup()) {
                    ReportDraft.choices.forEach { name ->
                        TypeBand(name = name, selected = name == choice, height = bandHeight, onClick = { onChoice(name) })
                    }
                }
            }
        }

        if (choice == ReportDraft.OTHER) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SaferColors.Screen)
                    .padding(horizontal = SaferDimens.PagePad)
                    .padding(top = 14.dp, bottom = 6.dp)
            ) {
                Text("NAME THE INCIDENT", style = SaferType.Overline, color = SaferColors.Grey700)
                Spacer(Modifier.height(8.dp))
                OtherNameField(
                    value = otherName,
                    onValueChange = { typed ->
                        val cleaned = ReportDraft.cleanOtherName(typed)
                        onOtherName(cleaned.text)
                        note = when {
                            cleaned.droppedUnsupported -> "Letters, numbers and simple punctuation only. No | [ ]."
                            cleaned.cutToLimit -> "${ReportDraft.MAX_OTHER_NAME} characters is the most a name can have."
                            else -> null
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = note ?: "HQ sees this name as typed.",
                        style = SaferType.Caption,
                        color = if (note != null) SaferColors.AlertText else SaferColors.Grey900,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${otherName.length} / ${ReportDraft.MAX_OTHER_NAME}",
                        style = SaferType.Step.copy(fontSize = 13.sp),
                        color = SaferColors.Grey700,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SaferColors.Screen)
                .padding(horizontal = SaferDimens.PagePad)
                .padding(top = 12.dp, bottom = 20.dp)
        ) {
            PrimaryButton("NEXT — DESCRIBE IT", onClick = onNext, enabled = complete, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * One full-width band: a stripe in the type's colour down the left edge, the type's icon, the name, and
 * a radio circle. The chosen band is filled dark with white text and a white check, so the choice
 * never depends on colour alone.
 */
@Composable
private fun TypeBand(name: String, selected: Boolean, height: Dp, onClick: () -> Unit) {
    val colors = IncidentColors.forName(name)
    val ink = if (selected) SaferColors.White else SaferColors.Ink
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .background(if (selected) SaferColors.Ink else SaferColors.White)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(14.dp).fillMaxHeight().background(colors.fill))
            Row(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 18.dp, end = SaferDimens.PagePad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SaferIcon(SaferIcons.forIncidentType(name), ink, size = 30.dp)
                Text(
                    name,
                    style = SaferType.RowTitle.copy(fontSize = 22.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
                    color = ink,
                    modifier = Modifier.weight(1f)
                )
                if (selected) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(SaferColors.White), contentAlignment = Alignment.Center) {
                        SaferIcon(SaferIcons.Check, SaferColors.Ink, size = 18.dp)
                    }
                } else {
                    Box(Modifier.size(30.dp).border(2.dp, SaferColors.Grey600, CircleShape))
                }
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = SaferColors.Hairline)
    }
}

/** One-line field for the `Other` name; takes focus when it appears so the keyboard opens. */
@Composable
private fun OtherNameField(value: String, onValueChange: (String) -> Unit) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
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
            Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (value.isEmpty()) {
                    Text("e.g. Earthquake", style = SaferType.BodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp), color = SaferColors.Grey600)
                }
                inner()
            }
        }
    )
}
