package com.chronos.reminder.routines.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.components.ChronosTextField
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.BackgroundCard
import com.chronos.reminder.core.ui.theme.CornerRadius
import com.chronos.reminder.core.ui.theme.ForegroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.ExceptionQuotaDto
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.domain.MAX_REASON_LENGTH
import com.chronos.reminder.routines.domain.MIN_REASON_LENGTH
import com.chronos.reminder.routines.domain.RoutineMoment
import com.chronos.reminder.routines.domain.addDays
import com.chronos.reminder.routines.domain.canExcuse
import com.chronos.reminder.routines.domain.canSnooze
import com.chronos.reminder.routines.domain.isOpen

data class DayActions(
    val onSelectDay: (String) -> Unit,
    val onAnswer: (OccurrenceDto, String) -> Unit,
    val onSnooze: (OccurrenceDto, String) -> Unit,
    val onAskException: () -> Unit,
)

fun LazyListScope.routineDayItems(
    data: RoutineDayDto,
    day: String,
    busy: Boolean,
    actions: DayActions,
) {
    val isToday = day == data.today

    item(key = "day-header") { DayHeader(day, data.today, actions.onSelectDay) }

    if (!isToday && data.occurrences.isNotEmpty() && data.occurrences.none { it.editable }) {
        item(key = "read-only") {
            Text(
                stringResource(if (day > data.today) R.string.routines_upcoming else R.string.routines_read_only),
                style = MaterialTheme.typography.labelSmall,
                color = ForegroundMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (isToday && data.catchUps.isNotEmpty()) {
        item(key = "catch-up-title") { SectionTitle(stringResource(R.string.routines_catch_up)) }
        items(data.catchUps, key = { "catch-${it.slotId}-${it.day}" }) {
            OccurrenceCard(it, data, busy, actions, showDay = true)
        }
    }

    if (data.occurrences.isEmpty()) {
        item(key = "empty") {
            Text(
                stringResource(
                    if (data.globalPause.paused && isToday) R.string.routines_paused_empty
                    else R.string.routines_empty_day,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = ForegroundMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
            )
        }
    } else {
        RoutineMoment.entries.forEach { moment ->
            val occurrences = data.occurrences.filter { it.moment == moment.api }
            if (occurrences.isNotEmpty()) {
                item(key = "moment-${moment.api}") { MomentTitle(moment) }
                items(occurrences, key = { "${it.slotId}-${it.day}" }) {
                    OccurrenceCard(it, data, busy, actions)
                }
            }
        }
    }

    if (data.occurrences.any(::canExcuse)) {
        item(key = "exception") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = actions.onAskException) {
                    Icon(Icons.Default.VerifiedUser, null, tint = ForegroundMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.routines_exception_open), color = ForegroundMuted)
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: String, today: String, onSelectDay: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onSelectDay(addDays(day, -1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.routines_previous_day))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val relative = when (day) {
                today -> stringResource(R.string.routines_today)
                addDays(today, -1) -> stringResource(R.string.routines_yesterday)
                else -> null
            }
            if (relative != null) {
                Text(relative, style = MaterialTheme.typography.titleMedium, color = AccentOrange)
            }
            Text(formatRoutineDay(day, currentLocale()), style = MaterialTheme.typography.bodyMedium)
            if (day != today) {
                TextButton(onClick = { onSelectDay(today) }) {
                    Text(stringResource(R.string.routines_back_to_today), color = AccentOrange)
                }
            }
        }
        IconButton(onClick = { onSelectDay(addDays(day, 1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.routines_next_day))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = ForegroundMuted)
}

@Composable
private fun MomentTitle(moment: RoutineMoment) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val icon = when (moment) {
            RoutineMoment.MORNING -> Icons.Default.LightMode
            RoutineMoment.NOON -> Icons.Default.Restaurant
            RoutineMoment.EVENING -> Icons.Default.DarkMode
        }
        Icon(icon, null, tint = AccentOrange, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        SectionTitle(momentLabel(moment))
    }
}

@Composable
private fun OccurrenceCard(
    occurrence: OccurrenceDto,
    data: RoutineDayDto,
    busy: Boolean,
    actions: DayActions,
    showDay: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val enabled = !busy && occurrence.editable
    val answer: (String) -> Unit = { status ->
        if (status == "done") haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        actions.onAnswer(occurrence, status)
    }

    val details = listOfNotNull(
        if (showDay) formatRoutineDay(occurrence.day, currentLocale()) else null,
        occurrence.time,
        if (occurrence.status == "skipped") stringResource(R.string.routines_status_skipped) else null,
        if (occurrence.status == "excused") {
            stringResource(R.string.routines_status_excused, occurrence.reason.orEmpty())
        } else null,
        if (occurrence.status == "snoozed" && occurrence.snoozedUntil != null) {
            stringResource(R.string.routines_status_snoozed, formatInstantTime(occurrence.snoozedUntil))
        } else null,
        if (occurrence.optional) stringResource(R.string.routines_optional) else null,
    ).joinToString(" · ")

    val isDone = occurrence.status == "done"
    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        // The routine takes the room; its buttons stay in a narrow column on
        // the right, so the list still reads as an overview
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Only tells how an answered occurrence was answered
            if (!occurrence.isOpen) {
                val (icon, tint) = when (occurrence.status) {
                    "done" -> Icons.Default.CheckCircle to AccentOrange
                    "excused" -> Icons.Default.VerifiedUser to ForegroundMuted
                    else -> Icons.Default.SkipNext to ForegroundMuted
                }
                Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "${occurrence.icon} ${occurrence.name}".trim(),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    color = if (isDone) ForegroundMuted else MaterialTheme.colorScheme.onBackground,
                )
                if (details.isNotEmpty()) {
                    Text(details, style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
                }
            }
            if (occurrence.editable) {
                Spacer(Modifier.width(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (occurrence.isOpen) {
                        AnswerButton(
                            label = stringResource(R.string.routines_done),
                            icon = Icons.Default.Check,
                            onClick = { answer("done") },
                            enabled = enabled,
                            primary = true,
                        )
                        AnswerButton(
                            label = stringResource(R.string.routines_skip),
                            icon = Icons.Default.SkipNext,
                            onClick = { answer("skipped") },
                            enabled = enabled,
                        )
                        if (canSnooze(occurrence, data.today, data.snoozeChoices.isNotEmpty())) {
                            var menuOpen by remember { mutableStateOf(false) }
                            Box {
                                AnswerButton(
                                    label = stringResource(R.string.routines_later),
                                    icon = Icons.Default.Schedule,
                                    onClick = { menuOpen = true },
                                    enabled = enabled,
                                )
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    data.snoozeChoices.forEach { choice ->
                                        DropdownMenuItem(
                                            text = { Text(snoozeLabel(choice.option)) },
                                            onClick = {
                                                menuOpen = false
                                                actions.onSnooze(occurrence, choice.option)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        AnswerButton(
                            label = stringResource(R.string.routines_undo),
                            icon = Icons.AutoMirrored.Filled.Undo,
                            onClick = { answer("pending") },
                            enabled = enabled,
                        )
                    }
                }
            }
        }
    }
}

private val ANSWER_BUTTON_WIDTH = 92.dp
private val ANSWER_BUTTON_HEIGHT = 28.dp

// An outlined button, filled with the accent for the main answer. All of them,
// "Undo" included, share one small size
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnswerButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean,
    primary: Boolean = false,
) {
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, null, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val shape = RoundedCornerShape(CornerRadius)
    val sized = Modifier.width(ANSWER_BUTTON_WIDTH).height(ANSWER_BUTTON_HEIGHT)
    val padding = PaddingValues(horizontal = 6.dp)
    // Without this each button reserves 48dp, spreading the stacked ones apart
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        if (primary) {
            Button(
                onClick = onClick,
                enabled = enabled,
                modifier = sized,
                shape = shape,
                contentPadding = padding,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange, contentColor = ForegroundMain),
                content = content,
            )
        } else {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                modifier = sized,
                shape = shape,
                contentPadding = padding,
                border = BorderStroke(1.dp, ForegroundMuted.copy(alpha = if (enabled) 0.7f else 0.3f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ForegroundMain),
                content = content,
            )
        }
    }
}

@Composable
private fun snoozeLabel(option: String): String = stringResource(
    when (option) {
        "15m" -> R.string.routines_snooze_15m
        "3h" -> R.string.routines_snooze_3h
        else -> R.string.routines_snooze_tonight
    },
)

// The "exceptional skip". Deliberately a separate step with nothing
// preselected and a mandatory reason, so it never becomes a one-tap shortcut.
@Composable
fun ExceptionDialog(
    day: String,
    today: String,
    occurrences: List<OccurrenceDto>,
    quota: ExceptionQuotaDto,
    busy: Boolean,
    errorMessage: String?,
    onConfirm: (List<String>, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var reason by rememberSaveable { mutableStateOf("") }
    val eligible = occurrences.filter(::canExcuse)
    // The quota shown is today's; for a past day the server has the last word
    val exhausted = day == today && quota.remaining == 0 && !quota.todayExcused

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BackgroundCard,
        title = { Text(stringResource(R.string.routines_exception_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.routines_exception_description), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.routines_exception_quota, quota.remaining, quota.limit, quota.windowDays),
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentOrange,
                )
                if (quota.todayExcused && day == today) {
                    Text(stringResource(R.string.routines_exception_today_used), style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
                }
                Spacer(Modifier.height(8.dp))
                Text(formatRoutineDay(day, currentLocale()), style = MaterialTheme.typography.labelLarge)
                eligible.forEach { occurrence ->
                    val checked = occurrence.slotId in selected
                    val toggle = {
                        selected = if (checked) selected - occurrence.slotId else selected + occurrence.slotId
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = toggle),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { toggle() },
                            colors = CheckboxDefaults.colors(checkedColor = AccentOrange),
                        )
                        Text(
                            "${occurrence.icon} ${occurrence.name}".trim(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                ChronosTextField(
                    value = reason,
                    onValueChange = { reason = it.take(MAX_REASON_LENGTH) },
                    placeholder = stringResource(R.string.routines_exception_reason),
                    singleLine = false,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                val message = errorMessage ?: if (exhausted) stringResource(R.string.routines_exception_exhausted) else null
                if (message != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(selected, reason) },
                enabled = !busy && !exhausted && selected.isNotEmpty() && reason.trim().length >= MIN_REASON_LENGTH,
            ) {
                Text(stringResource(R.string.routines_exception_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = ForegroundMuted) }
        },
    )
}
