package com.chronos.reminder.routines.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosButton
import com.chronos.reminder.core.ui.components.ChronosButtonStyle
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.GlobalPauseDto
import com.chronos.reminder.routines.domain.addDays
import java.time.LocalDate
import java.time.ZoneOffset

private fun utcMillis(day: String): Long =
    LocalDate.parse(day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

// Shown while all routines are on hold, with its optional resume date
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalPauseBanner(
    pause: GlobalPauseDto,
    today: String,
    busy: Boolean,
    onSetResumeDay: (String?) -> Unit,
    onResumeNow: () -> Unit,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val locale = currentLocale()

    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Pause, null, tint = AccentOrange)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.routines_pause_active), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                pause.resumeDay?.let { stringResource(R.string.routines_pause_resumes_on, formatRoutineDay(it, locale)) }
                    ?: stringResource(R.string.routines_pause_no_date_hint),
                style = MaterialTheme.typography.bodySmall,
                color = ForegroundMuted,
            )
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.routines_pause_resume_date), style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showPicker = true }, enabled = !busy) {
                    Icon(Icons.Default.DateRange, null, tint = AccentOrange)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        pause.resumeDay?.let { formatRoutineDay(it, locale) }
                            ?: stringResource(R.string.routines_pause_no_date),
                        color = AccentOrange,
                    )
                }
                if (pause.resumeDay != null) {
                    IconButton(onClick = { onSetResumeDay(null) }, enabled = !busy) {
                        Icon(Icons.Default.Close, stringResource(R.string.routines_pause_remove_date), tint = ForegroundMuted)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            ChronosButton(
                text = stringResource(R.string.routines_pause_resume_now),
                onClick = onResumeNow,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                style = ChronosButtonStyle.Primary,
                leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
            )
        }
    }

    if (showPicker) {
        val tomorrow = addDays(today, 1)
        val firstSelectable = utcMillis(tomorrow)
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = utcMillis(pause.resumeDay ?: tomorrow),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= firstSelectable
            },
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        onSetResumeDay(java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    showPicker = false
                }) { Text(stringResource(R.string.ok), color = AccentOrange) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cancel), color = ForegroundMuted)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}
