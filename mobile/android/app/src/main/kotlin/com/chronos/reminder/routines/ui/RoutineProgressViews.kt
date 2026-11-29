package com.chronos.reminder.routines.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.BackgroundCard
import com.chronos.reminder.core.ui.theme.BackgroundMuted
import com.chronos.reminder.core.ui.theme.ForegroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.BadgeDto
import com.chronos.reminder.routines.data.RoutineProgressDto
import com.chronos.reminder.routines.data.RoutineSettingsDto
import kotlinx.coroutines.delay

// Encouragement only: nothing here ever says something was missed
@Composable
fun ProgressCard(progress: RoutineProgressDto) {
    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (progress.today.total > 0) {
                    Ring(progress.today.validated, progress.today.total, stringResource(R.string.routines_today))
                }
                if (progress.week.total > 0) {
                    Ring(progress.week.validated, progress.week.total, stringResource(R.string.routines_progress_week))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.LocalFireDepartment,
                            null,
                            tint = if (progress.streak.current > 0) AccentOrange else ForegroundMuted,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.routines_progress_streak, progress.streak.current),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (progress.streak.best > progress.streak.current) {
                        Text(
                            stringResource(R.string.routines_progress_best, progress.streak.best),
                            style = MaterialTheme.typography.labelSmall,
                            color = ForegroundMuted,
                        )
                    } else if (progress.streak.current > 1) {
                        Text(
                            stringResource(R.string.routines_progress_record),
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentOrange,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (progress.dayComplete) {
                Line(stringResource(R.string.routines_progress_day_complete), AccentOrange)
            }
            if (progress.week.secured) {
                Line(stringResource(R.string.routines_progress_week_secured), ForegroundMain)
            } else if (progress.week.needed > 0) {
                Line(stringResource(R.string.routines_progress_needed, progress.week.needed), ForegroundMuted)
            }
            if (progress.betterThanLastWeek) {
                Line(stringResource(R.string.routines_progress_better), ForegroundMain)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                progress.badges.forEach { Badge(it) }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.routines_progress_rule),
                style = MaterialTheme.typography.labelSmall,
                color = ForegroundMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Line(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.Center)
}

@Composable
private fun Ring(validated: Int, total: Int, label: String) {
    val ratio by animateFloatAsState(
        targetValue = (validated.toFloat() / total).coerceIn(0f, 1f),
        animationSpec = tween(700),
        label = "ring",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clearAndSetSemantics { contentDescription = "$label: $validated/$total" },
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(64.dp)) {
                val width = 7.dp.toPx()
                val topLeft = Offset(width / 2, width / 2)
                val arc = Size(size.width - width, size.height - width)
                drawArc(BackgroundMuted, 0f, 360f, false, topLeft, arc, style = Stroke(width))
                if (ratio > 0f) {
                    drawArc(AccentOrange, -90f, 360f * ratio, false, topLeft, arc, style = Stroke(width, cap = StrokeCap.Round))
                }
            }
            if (validated >= total) {
                Icon(Icons.Default.Check, null, tint = AccentOrange)
            } else {
                Text("$validated/$total", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
    }
}

// locked: never earned. active: held. greyed: earned before, to earn again
@Composable
private fun Badge(badge: BadgeDto) {
    val state = stringResource(
        when (badge.state) {
            "active" -> R.string.routines_badge_active
            "greyed" -> R.string.routines_badge_greyed
            else -> R.string.routines_badge_locked
        },
    )
    val description = "${stringResource(R.string.routines_badge_description, badge.weeks)}, $state"
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        val circle = Modifier.size(40.dp)
        val styled = when (badge.state) {
            "active" -> circle.background(AccentOrange, CircleShape)
            "greyed" -> circle.background(BackgroundMuted, CircleShape).border(2.dp, ForegroundMuted, CircleShape)
            else -> circle.border(1.dp, ForegroundMuted.copy(alpha = 0.35f), CircleShape)
        }
        Box(styled, contentAlignment = Alignment.Center) {
            val locked = badge.state != "active" && badge.state != "greyed"
            Icon(
                if (locked) Icons.Default.Lock else Icons.Default.MilitaryTech,
                null,
                tint = when {
                    locked -> ForegroundMuted.copy(alpha = 0.5f)
                    badge.state == "active" -> ForegroundMain
                    else -> ForegroundMuted
                },
                modifier = Modifier.size(if (locked) 16.dp else 22.dp),
            )
        }
        Text(
            badge.weeks.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = if (badge.state == "active") ForegroundMain else ForegroundMuted,
        )
    }
}

@Composable
fun DayCompleteCelebration(show: Boolean, onShown: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    val done by rememberUpdatedState(onShown)
    LaunchedEffect(show) {
        if (!show) return@LaunchedEffect
        // Two short pulses, distinct from ticking a single routine
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(180)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(2_300)
        done()
    }
    AnimatedVisibility(
        visible = show,
        modifier = modifier,
        enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
        exit = fadeOut(),
    ) {
        Text(
            stringResource(R.string.routines_progress_day_complete),
            style = MaterialTheme.typography.titleMedium,
            color = ForegroundMain,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp).background(AccentOrange, RoundedCornerShape(24.dp))
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineSettingsDialog(
    settings: RoutineSettingsDto?,
    busy: Boolean,
    errorMessage: String?,
    onChange: ((RoutineSettingsDto) -> RoutineSettingsDto) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BackgroundCard,
        title = { Text(stringResource(R.string.routines_settings_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            if (settings == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentOrange)
                }
                return@AlertDialog
            }
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingSwitch(R.string.routines_settings_summary, R.string.routines_settings_summary_hint, settings.summaryEnabled) { on ->
                    onChange { it.copy(summaryEnabled = on) }
                }
                if (settings.summaryEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.routines_settings_summary_time),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showTimePicker = true }) {
                            Text(settings.summaryTime, color = AccentOrange)
                        }
                    }
                    SettingSwitch(R.string.routines_settings_when_complete, R.string.routines_settings_when_complete_hint, settings.summaryWhenComplete) { on ->
                        onChange { it.copy(summaryWhenComplete = on) }
                    }
                }
                SettingSwitch(R.string.routines_settings_gamification, R.string.routines_settings_gamification_hint, settings.gamificationEnabled) { on ->
                    onChange { it.copy(gamificationEnabled = on) }
                }
                if (errorMessage != null) {
                    Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = settings != null && !busy) {
                Text(stringResource(R.string.routines_form_save), color = AccentOrange)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = ForegroundMuted) }
        },
    )

    if (showTimePicker && settings != null) {
        val parts = remember(settings.summaryTime) { settings.summaryTime.split(":") }
        val timeState = rememberTimePickerState(
            initialHour = parts.getOrNull(0)?.toIntOrNull() ?: 21,
            initialMinute = parts.getOrNull(1)?.toIntOrNull() ?: 30,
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
                    onChange { it.copy(summaryTime = value) }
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

@Composable
private fun SettingSwitch(title: Int, hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = AccentOrange),
        )
    }
}
