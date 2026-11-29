package com.chronos.reminder.routines.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.chronos.reminder.R
import com.chronos.reminder.routines.data.RoutineSlotDto
import com.chronos.reminder.routines.domain.RoutineMoment
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

fun formatRoutineDay(day: String, locale: Locale): String =
    LocalDate.parse(day).format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
        .replaceFirstChar { it.titlecase(locale) }

fun weekdayName(isoDay: Int, locale: Locale, style: TextStyle = TextStyle.SHORT): String =
    DayOfWeek.of(isoDay).getDisplayName(style, locale)

// A snooze is a real instant, so it is shown on the phone's clock
fun formatInstantTime(value: String): String = runCatching {
    OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault("")

@Composable
fun momentLabel(moment: RoutineMoment): String = stringResource(
    when (moment) {
        RoutineMoment.MORNING -> R.string.routines_morning
        RoutineMoment.NOON -> R.string.routines_noon
        RoutineMoment.EVENING -> R.string.routines_evening
    },
)

// "Mon, Thu · Evening · 20:00"
@Composable
fun describeSlot(slot: RoutineSlotDto): String {
    val locale = currentLocale()
    val schedule = when (slot.frequency) {
        "weekly" -> slot.weekdays.joinToString(", ") { weekdayName(it, locale) }
        "monthly" -> stringResource(R.string.routines_monthly_on, slot.monthDay)
        else -> stringResource(R.string.routines_every_day)
    }
    return listOfNotNull(schedule, momentLabel(RoutineMoment.fromApi(slot.moment)), slot.time)
        .joinToString(" · ")
}

@Composable
fun errorText(error: RoutineError?): String? = when (error) {
    null -> null
    RoutineError.Network -> stringResource(R.string.error_network)
    is RoutineError.Server -> error.message
}
