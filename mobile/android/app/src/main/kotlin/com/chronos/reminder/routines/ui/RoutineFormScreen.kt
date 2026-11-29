package com.chronos.reminder.routines.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosButton
import com.chronos.reminder.core.ui.components.ChronosButtonStyle
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.components.ChronosTextField
import com.chronos.reminder.core.ui.components.ChronosTopBar
import com.chronos.reminder.core.ui.components.ErrorBanner
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.BackgroundCard
import com.chronos.reminder.core.ui.theme.BackgroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.domain.MAX_ICON_LENGTH
import com.chronos.reminder.routines.domain.MAX_NAME_LENGTH
import com.chronos.reminder.routines.domain.MAX_SLOTS_PER_ROUTINE
import com.chronos.reminder.routines.domain.RoutineFrequency
import com.chronos.reminder.routines.domain.RoutineMoment
import com.chronos.reminder.routines.domain.SlotDraft
import com.chronos.reminder.routines.domain.limitCodePoints
import java.time.format.TextStyle

@Composable
fun RoutineFormScreen(
    onBack: () -> Unit,
    viewModel: RoutineFormViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val draft = state.draft

    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Scaffold(
        containerColor = BackgroundMain,
        topBar = {
            ChronosTopBar(
                title = stringResource(if (state.isEdit) R.string.routines_form_edit_title else R.string.routines_new),
                onBack = onBack,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when {
                state.loading -> CircularProgressIndicator(color = AccentOrange, modifier = Modifier.align(Alignment.Center))
                state.loadFailed -> ChronosButton(
                    text = stringResource(R.string.routines_retry),
                    onClick = viewModel::load,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChronosTextField(
                            value = draft.icon,
                            onValueChange = { value ->
                                viewModel.edit { it.copy(icon = limitCodePoints(value, MAX_ICON_LENGTH)) }
                            },
                            placeholder = "⌚",
                            modifier = Modifier.width(72.dp),
                        )
                        ChronosTextField(
                            value = draft.name,
                            onValueChange = { value -> viewModel.edit { it.copy(name = value.take(MAX_NAME_LENGTH)) } },
                            placeholder = stringResource(R.string.routines_form_name),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    draft.slots.forEachIndexed { index, slot ->
                        SlotEditor(
                            number = index + 1,
                            slot = slot,
                            removable = draft.slots.size > 1,
                            onChange = { change -> viewModel.edit { it.updateSlot(slot.key, change) } },
                            onRemove = { viewModel.edit { it.removeSlot(slot.key) } },
                        )
                    }

                    if (draft.slots.size < MAX_SLOTS_PER_ROUTINE) {
                        ChronosButton(
                            text = stringResource(R.string.routines_form_add_slot),
                            onClick = { viewModel.edit { it.addSlot() } },
                            style = ChronosButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                            leadingIcon = { Icon(Icons.Default.Add, null) },
                        )
                    }
                    if (draft.slots.any { it.notify }) {
                        Hint(stringResource(R.string.routines_form_notify_hint))
                    }
                    if (state.isEdit) {
                        Hint(stringResource(R.string.routines_form_history_hint))
                    }
                    ChronosButton(
                        text = stringResource(R.string.routines_form_save),
                        onClick = viewModel::save,
                        enabled = draft.canSave,
                        loading = state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            ErrorBanner(
                message = errorText(state.error),
                modifier = Modifier.align(Alignment.BottomCenter),
                onDismiss = viewModel::clearError,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
}

@Composable
private fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(label, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AccentOrange,
            selectedLabelColor = ForegroundMain,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotEditor(
    number: Int,
    slot: SlotDraft,
    removable: Boolean,
    onChange: ((SlotDraft) -> SlotDraft) -> Unit,
    onRemove: () -> Unit,
) {
    var showTimePicker by rememberSaveable(slot.key) { mutableStateOf(false) }
    val locale = currentLocale()

    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.routines_form_slot, number),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (removable) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Close, stringResource(R.string.routines_form_remove_slot), tint = ForegroundMuted)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoutineFrequency.entries.forEach { frequency ->
                    val label = when (frequency) {
                        RoutineFrequency.DAILY -> R.string.routines_frequency_daily
                        RoutineFrequency.WEEKLY -> R.string.routines_frequency_weekly
                        RoutineFrequency.MONTHLY -> R.string.routines_frequency_monthly
                    }
                    Chip(stringResource(label), slot.frequency == frequency, Modifier.weight(1f)) {
                        onChange { it.copy(frequency = frequency) }
                    }
                }
            }

            if (slot.frequency == RoutineFrequency.WEEKLY) {
                // Two rows so every day stays readable on narrow phones
                (1..7).chunked(4).forEach { rowDays ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowDays.forEach { day ->
                            Chip(weekdayName(day, locale, TextStyle.SHORT), day in slot.weekdays, Modifier.weight(1f)) {
                                onChange { it.copy(weekdays = if (day in it.weekdays) it.weekdays - day else it.weekdays + day) }
                            }
                        }
                        repeat(4 - rowDays.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            if (slot.frequency == RoutineFrequency.MONTHLY) {
                Hint(stringResource(R.string.routines_form_month_day))
                ChronosTextField(
                    value = slot.monthDay,
                    onValueChange = { value -> onChange { it.copy(monthDay = value.filter(Char::isDigit).take(2)) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = slot.monthDay.toIntOrNull() !in 1..31,
                    modifier = Modifier.width(96.dp),
                )
                if ((slot.monthDay.toIntOrNull() ?: 0) > 28) {
                    Hint(stringResource(R.string.routines_form_short_months))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RoutineMoment.entries.forEach { moment ->
                    Chip(momentLabel(moment), slot.moment == moment, Modifier.weight(1f)) {
                        onChange { it.withMoment(moment) }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.routines_notify),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (slot.notify) {
                    TextButton(onClick = { showTimePicker = true }) {
                        Icon(Icons.Default.Schedule, null, tint = AccentOrange)
                        Spacer(Modifier.width(4.dp))
                        Text(slot.time.orEmpty(), color = AccentOrange)
                    }
                }
                Switch(
                    checked = slot.notify,
                    onCheckedChange = { enabled -> onChange { it.withNotify(enabled) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = AccentOrange),
                )
            }
        }
    }

    if (showTimePicker) {
        val parts = slot.time?.split(":")
        val timeState = rememberTimePickerState(
            initialHour = parts?.getOrNull(0)?.toIntOrNull() ?: 12,
            initialMinute = parts?.getOrNull(1)?.toIntOrNull() ?: 0,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = BackgroundCard,
            title = { Text(stringResource(R.string.pick_time), style = MaterialTheme.typography.titleLarge) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    val value = "%02d:%02d".format(java.util.Locale.ROOT, timeState.hour, timeState.minute)
                    onChange { it.copy(time = value) }
                    showTimePicker = false
                }) { Text(stringResource(R.string.ok), color = AccentOrange) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.cancel), color = ForegroundMuted)
                }
            },
        )
    }
}
