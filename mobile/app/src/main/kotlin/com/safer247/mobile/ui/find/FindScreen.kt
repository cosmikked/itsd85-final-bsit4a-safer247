package com.safer247.mobile.ui.find

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.safer247.mobile.data.MessageStore
import com.safer247.mobile.ui.components.AppBar
import com.safer247.mobile.ui.components.PrimaryButton
import com.safer247.mobile.ui.components.SaferIcon
import com.safer247.mobile.ui.components.SaferIcons
import com.safer247.mobile.ui.formatDay
import com.safer247.mobile.ui.theme.SaferColors
import com.safer247.mobile.ui.theme.SaferDimens
import com.safer247.mobile.ui.theme.SaferType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Find (prototype S9): one screen with the search words, the report types and the day. The big button counts
 * the messages the choices match before you commit ("SHOW 3 MESSAGES"), so a filter that finds nothing is never a
 * surprise; it applies the filter and returns to the Feed, which shows only the matches.
 *
 * The choices are a draft: leaving with BACK changes nothing, and `CLEAR` empties the draft (not the Feed's
 * filter until you press the button).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FindScreen(store: MessageStore, current: FindFilter, onApply: (FindFilter) -> Unit, onBack: () -> Unit) {
    var draft by rememberSaveable(stateSaver = FindFilter.Saver) { mutableStateOf(current) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()

    // null until the database has answered, so the button never flashes "NO MATCHES".
    val rows: List<com.safer247.mobile.data.MessageEntity>? by store.all.collectAsState(initial = null)
    val count = rows?.let { draft.apply(it, System.currentTimeMillis(), zone).size }

    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }

    Column(Modifier.fillMaxSize().background(SaferColors.Screen).imePadding()) {
        AppBar(title = "Find", onBack = onBack, actionLabel = "CLEAR", onAction = { draft = FindFilter() })
        HorizontalDivider(color = SaferColors.Hairline)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SaferDimens.PagePad, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            SearchField(
                value = draft.query,
                onValueChange = { draft = draft.copy(query = it) },
                onDone = { focusManager.clearFocus() },
                modifier = Modifier.focusRequester(focus)
            )

            Column {
                Text("TYPE", style = SaferType.Overline, color = SaferColors.Grey700)
                Box(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    FindFilter.TYPE_CHIPS.forEach { type ->
                        val on = type in draft.types
                        TypeChip(
                            label = type,
                            selected = on,
                            onToggle = {
                                focusManager.clearFocus()
                                draft = draft.copy(types = if (on) draft.types - type else draft.types + type)
                            }
                        )
                    }
                }
            }

            Column {
                Text("WHEN", style = SaferType.Overline, color = SaferColors.Grey700)
                Box(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    WhenButton("Any time", draft.whenMode == FindWhen.Any, Modifier.weight(1f)) {
                        focusManager.clearFocus()
                        draft = draft.copy(whenMode = FindWhen.Any)
                    }
                    WhenButton("Today", draft.whenMode == FindWhen.Today, Modifier.weight(1f)) {
                        focusManager.clearFocus()
                        draft = draft.copy(whenMode = FindWhen.Today)
                    }
                    WhenButton("7 days", draft.whenMode == FindWhen.Week, Modifier.weight(1f)) {
                        focusManager.clearFocus()
                        draft = draft.copy(whenMode = FindWhen.Week)
                    }
                    val picked = draft.dayEpoch?.takeIf { draft.whenMode == FindWhen.Day }
                    WhenButton(
                        label = picked?.let { formatDay(LocalDate.ofEpochDay(it)) } ?: "Pick",
                        selected = draft.whenMode == FindWhen.Day && draft.dayEpoch != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        focusManager.clearFocus()
                        picking = true
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().background(SaferColors.Screen).padding(horizontal = SaferDimens.PagePad).padding(top = 8.dp, bottom = 20.dp)) {
            PrimaryButton(
                text = count?.let { FindFilter.showLabel(it, draft.isActive) } ?: "SHOW MESSAGES",
                onClick = { onApply(if (draft.isActive) draft else FindFilter()) },
                enabled = count != null && count > 0,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (picking) {
        val start = draft.dayEpoch?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now(zone)
        // The picker works in UTC midnights; a day is turned back into a date, not a moment, on the way out.
        val state = rememberDatePickerState(initialSelectedDateMillis = start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val day = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        draft = draft.copy(whenMode = FindWhen.Day, dayEpoch = day.toEpochDay())
                    }
                    picking = false
                }) { Text("OK", style = SaferType.Action, color = SaferColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text("CANCEL", style = SaferType.Action, color = SaferColors.Grey700) }
            }
        ) { DatePicker(state = state) }
    }
}

/** The one-line search box with a heavy ink outline (prototype S9). */
@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(SaferDimens.CardRadius)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(SaferColors.White)
            .border(1.5.dp, SaferColors.Ink, shape),
        singleLine = true,
        textStyle = SaferType.BodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, color = SaferColors.Ink),
        cursorBrush = SolidColor(SaferColors.Accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text("Search messages", style = SaferType.BodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp), color = SaferColors.Grey600)
                }
                inner()
            }
        }
    )
}

/** A report type you can switch on or off; a chosen one is dark with a check, so it never depends on colour alone. */
@Composable
private fun TypeChip(label: String, selected: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(23.dp)
    Row(
        modifier = Modifier
            .height(46.dp)
            .clip(shape)
            .background(if (selected) SaferColors.Ink else SaferColors.White)
            .border(1.dp, if (selected) SaferColors.Ink else SaferColors.Grey400, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) SaferIcon(SaferIcons.Check, SaferColors.White, size = 14.dp)
        Text(
            label,
            style = SaferType.RowTitle.copy(fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) SaferColors.White else SaferColors.Ink
        )
    }
}

/** One of the four day choices; the chosen one is filled dark. Only one can be chosen. */
@Composable
private fun WhenButton(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(if (selected) SaferColors.Ink else SaferColors.White)
            .border(BorderStroke(1.dp, if (selected) SaferColors.Ink else SaferColors.Grey400), shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = SaferType.RowTitle.copy(fontSize = 13.5.sp, lineHeight = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) SaferColors.White else SaferColors.Ink,
            textAlign = TextAlign.Center,
            maxLines = 2
        )
    }
}
