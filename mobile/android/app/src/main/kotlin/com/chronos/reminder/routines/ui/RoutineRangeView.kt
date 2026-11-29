package com.chronos.reminder.routines.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.BackgroundMuted
import com.chronos.reminder.core.ui.theme.BorderColor
import com.chronos.reminder.core.ui.theme.ForegroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.domain.CalendarMode
import com.chronos.reminder.routines.domain.CompletionSummary
import com.chronos.reminder.routines.domain.movePeriod
import com.chronos.reminder.routines.domain.periodDays
import com.chronos.reminder.routines.domain.sameMonth
import com.chronos.reminder.routines.domain.summarize
import com.chronos.reminder.routines.domain.weekRows
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@Composable
fun CalendarModeSelector(selected: CalendarMode, onSelect: (CalendarMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CalendarMode.entries.forEach { mode ->
            val label = when (mode) {
                CalendarMode.DAY -> R.string.routines_mode_day
                CalendarMode.WEEK -> R.string.routines_mode_week
                CalendarMode.MONTH -> R.string.routines_mode_month
            }
            FilterChip(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(label), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = AccentOrange,
                    selectedLabelColor = ForegroundMain,
                ),
            )
        }
    }
}

// The week and month views. Any day opens the day view, which does the editing
fun LazyListScope.routineRangeItems(
    mode: CalendarMode,
    anchor: String,
    today: String,
    calendar: CalendarRange?,
    loading: Boolean,
    onSelectDay: (String) -> Unit,
    onOpenDay: (String) -> Unit,
    onRetry: () -> Unit,
) {
    item(key = "period") { PeriodHeader(mode, anchor, today, onSelectDay) }

    if (calendar == null) {
        item(key = "range-state") {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                if (loading) {
                    CircularProgressIndicator(color = AccentOrange)
                } else {
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.routines_retry), color = AccentOrange)
                    }
                }
            }
        }
        return
    }

    if (calendar.offline) {
        item(key = "range-offline") { InfoBanner(stringResource(R.string.routines_offline_banner)) }
    }
    item(key = "summary") {
        // A month's total leaves out the neighbouring days of the grid
        val counted = calendar.occurrences.filter { mode != CalendarMode.MONTH || sameMonth(it.day, anchor) }
        CompletionCard(summarize(counted, today))
    }

    val days = periodDays(mode, anchor)
    if (mode == CalendarMode.WEEK) {
        item(key = "week") { WeekTable(days, today, calendar.occurrences, onOpenDay) }
    } else {
        item(key = "month") { MonthGrid(days, anchor, today, calendar.occurrences, onOpenDay) }
    }
}

@Composable
private fun PeriodHeader(mode: CalendarMode, anchor: String, today: String, onSelectDay: (String) -> Unit) {
    val locale = currentLocale()
    val days = periodDays(mode, anchor)
    val title = if (mode == CalendarMode.MONTH) {
        LocalDate.parse(anchor).format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
            .replaceFirstChar { it.titlecase(locale) }
    } else {
        val short = DateTimeFormatter.ofPattern("d MMM", locale)
        "${LocalDate.parse(days.first()).format(short)} – ${LocalDate.parse(days.last()).format(short)}"
    }
    val containsToday = if (mode == CalendarMode.MONTH) sameMonth(anchor, today) else today in days

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onSelectDay(movePeriod(mode, anchor, -1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.routines_previous_period))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!containsToday) {
                TextButton(onClick = { onSelectDay(today) }) {
                    Text(stringResource(R.string.routines_back_to_today), color = AccentOrange)
                }
            }
        }
        IconButton(onClick = { onSelectDay(movePeriod(mode, anchor, 1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.routines_next_period))
        }
    }
}

// The overview: says what was validated, never what was missed
@Composable
private fun CompletionCard(summary: CompletionSummary) {
    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                if (summary.total == 0) stringResource(R.string.routines_nothing_to_count)
                else stringResource(R.string.routines_summary, summary.validated, summary.total, summary.percent),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (summary.excused > 0) {
                Text(
                    stringResource(R.string.routines_summary_excused, summary.excused),
                    style = MaterialTheme.typography.labelSmall,
                    color = ForegroundMuted,
                )
            }
            if (summary.total > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { summary.percent / 100f },
                    color = AccentOrange,
                    trackColor = BackgroundMuted,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private val NAME_WEIGHT = 2.9f
private val CELL_MIN_HEIGHT = 44.dp

// Same layout as on the web: routines as rows, the days as columns
@Composable
private fun WeekTable(
    days: List<String>,
    today: String,
    occurrences: List<OccurrenceDto>,
    onOpenDay: (String) -> Unit,
) {
    val locale = currentLocale()
    val rows = weekRows(occurrences)
    // Tints today's column from the header down to the last row
    fun Modifier.todayColumn(day: String) =
        if (day == today) background(AccentOrange.copy(alpha = 0.12f)) else this

    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Spacer(Modifier.weight(NAME_WEIGHT))
                days.forEachIndexed { index, day ->
                    Column(
                        Modifier.weight(1f).todayColumn(day).clickable { onOpenDay(day) }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val color = if (day == today) AccentOrange else ForegroundMuted
                        Text(weekdayName(index + 1, locale, TextStyle.NARROW), style = MaterialTheme.typography.labelSmall, color = color)
                        Text(LocalDate.parse(day).dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium, color = color)
                    }
                }
            }
            rows.forEach { row ->
                HorizontalDivider(color = BorderColor)
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        Modifier.weight(NAME_WEIGHT).fillMaxHeight().padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            row.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = ForegroundMain,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    days.forEach { day ->
                        WeekCell(
                            row.label,
                            day,
                            row.byDay[day].orEmpty(),
                            today,
                            Modifier.weight(1f).fillMaxHeight().todayColumn(day),
                            onOpenDay,
                        )
                    }
                }
            }
            if (rows.isEmpty()) {
                HorizontalDivider(color = BorderColor)
                Text(
                    stringResource(R.string.routines_empty_week),
                    color = ForegroundMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }
    }
}

@Composable
private fun statusLabel(status: String): String = stringResource(
    when (status) {
        "done" -> R.string.routines_state_done
        "skipped" -> R.string.routines_status_skipped
        "snoozed" -> R.string.routines_state_snoozed
        "excused" -> R.string.routines_state_excused
        else -> R.string.routines_state_pending
    },
)

@Composable
private fun WeekCell(
    routine: String,
    day: String,
    occurrences: List<OccurrenceDto>,
    today: String,
    modifier: Modifier,
    onOpenDay: (String) -> Unit,
) {
    val description = (listOf(routine, formatRoutineDay(day, currentLocale())) +
        occurrences.map { statusLabel(it.status) }).joinToString(", ")
    Column(
        modifier
            .heightIn(min = CELL_MIN_HEIGHT)
            .clickable(enabled = occurrences.isNotEmpty()) { onOpenDay(day) }
            .then(if (occurrences.isEmpty()) Modifier else Modifier.semantics { contentDescription = description })
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        occurrences.forEach { OccurrenceMark(it, today) }
    }
}

@Composable
private fun OccurrenceMark(occurrence: OccurrenceDto, today: String) {
    val size = Modifier.size(22.dp)
    when (occurrence.status) {
        "done" -> Box(size.background(AccentOrange, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, null, tint = ForegroundMain, modifier = Modifier.size(15.dp))
        }
        "excused" -> Box(
            size.background(AccentOrange.copy(alpha = 0.35f), CircleShape).border(1.dp, AccentOrange, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.VerifiedUser, null, tint = ForegroundMain, modifier = Modifier.size(13.dp))
        }
        "skipped" -> Icon(Icons.Default.SkipNext, null, tint = ForegroundMain.copy(alpha = 0.7f), modifier = size)
        "snoozed" -> Icon(Icons.Default.Schedule, null, tint = AccentOrange, modifier = size)
        // Not answered: dashed, bright when it can be answered, dimmer when it
        // is still to come or doesn't count
        else -> DashedCircle(
            color = if (occurrence.optional || occurrence.day > today) {
                ForegroundMain.copy(alpha = 0.35f)
            } else {
                ForegroundMain.copy(alpha = 0.8f)
            },
            modifier = size,
        )
    }
}

@Composable
private fun DashedCircle(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val width = 2.dp.toPx()
        val radius = (size.minDimension - width) / 2
        // Eight dashes spread evenly, so none is cut where the circle closes
        val segment = (2 * Math.PI * radius / 8).toFloat()
        drawCircle(
            color = color,
            radius = radius,
            style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(segment * 0.6f, segment * 0.4f))),
        )
    }
}

// Only the accent colour gets stronger: there is no "bad" colour
private val levelColors: List<Color> =
    listOf(BackgroundMuted, AccentOrange.copy(alpha = 0.25f), AccentOrange.copy(alpha = 0.5f), AccentOrange.copy(alpha = 0.85f))

@Composable
private fun MonthGrid(
    days: List<String>,
    month: String,
    today: String,
    occurrences: List<OccurrenceDto>,
    onOpenDay: (String) -> Unit,
) {
    val locale = currentLocale()
    val byDay = occurrences.groupBy { it.day }
    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row {
                (1..7).forEach {
                    Text(
                        weekdayName(it, locale, TextStyle.NARROW),
                        style = MaterialTheme.typography.labelSmall,
                        color = ForegroundMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            days.chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    week.forEach { day ->
                        if (!sameMonth(day, month)) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            MonthCell(day, summarize(byDay[day].orEmpty(), today), day == today, Modifier.weight(1f), onOpenDay)
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.routines_less), style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
                levelColors.forEach { Box(Modifier.width(12.dp).height(12.dp).background(it, RoundedCornerShape(3.dp))) }
                Text(stringResource(R.string.routines_more), style = MaterialTheme.typography.labelSmall, color = ForegroundMuted)
            }
        }
    }
}

@Composable
private fun MonthCell(
    day: String,
    summary: CompletionSummary,
    isToday: Boolean,
    modifier: Modifier,
    onOpenDay: (String) -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val border = when {
        isToday -> BorderStroke(2.dp, AccentOrange)
        summary.planned > 0 -> BorderStroke(1.dp, ForegroundMuted.copy(alpha = 0.4f))
        else -> BorderStroke(0.dp, Color.Transparent)
    }
    val detail = when {
        summary.total > 0 -> "${summary.validated}/${summary.total}"
        summary.planned > 0 -> summary.planned.toString()
        else -> ""
    }
    val dayLabel = formatRoutineDay(day, currentLocale())
    val description = when {
        summary.planned > 0 -> "$dayLabel, ${stringResource(R.string.routines_planned_day, summary.planned)}"
        summary.total > 0 -> "$dayLabel, ${stringResource(R.string.routines_summary_day, summary.validated, summary.total)}"
        else -> dayLabel
    }
    Column(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(if (summary.total > 0) levelColors[summary.level] else Color.Transparent)
            .border(border, shape)
            .clickable { onOpenDay(day) }
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(LocalDate.parse(day).dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium)
        if (detail.isNotEmpty()) {
            Text(detail, fontSize = 9.sp, color = ForegroundMain.copy(alpha = 0.75f))
        }
    }
}
