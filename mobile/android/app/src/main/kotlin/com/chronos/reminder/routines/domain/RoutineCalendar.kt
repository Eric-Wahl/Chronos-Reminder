package com.chronos.reminder.routines.domain

import com.chronos.reminder.routines.data.OccurrenceDto
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

enum class CalendarMode { DAY, WEEK, MONTH }

private fun monday(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

private fun daysBetween(first: LocalDate, last: LocalDate): List<String> =
    generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map { it.toString() }.toList()

fun weekDays(day: String): List<String> =
    monday(LocalDate.parse(day)).let { daysBetween(it, it.plusDays(6)) }

// Whole weeks covering the month of the day, so 28, 35 or 42 days
fun monthGridDays(day: String): List<String> {
    val month = YearMonth.from(LocalDate.parse(day))
    return daysBetween(monday(month.atDay(1)), monday(month.atEndOfMonth()).plusDays(6))
}

fun periodDays(mode: CalendarMode, day: String): List<String> = when (mode) {
    CalendarMode.DAY -> listOf(day)
    CalendarMode.WEEK -> weekDays(day)
    CalendarMode.MONTH -> monthGridDays(day)
}

// The same day in the neighbouring period; months are clamped to their length
fun movePeriod(mode: CalendarMode, day: String, direction: Int): String {
    val date = LocalDate.parse(day)
    return when (mode) {
        CalendarMode.DAY -> date.plusDays(direction.toLong())
        CalendarMode.WEEK -> date.plusWeeks(direction.toLong())
        CalendarMode.MONTH -> date.plusMonths(direction.toLong())
    }.toString()
}

fun sameMonth(a: String, b: String): Boolean = a.take(7) == b.take(7)

data class CompletionSummary(
    // Occurrences up to today that count
    val total: Int = 0,
    // Done or excused
    val validated: Int = 0,
    val excused: Int = 0,
    // Occurrences after today
    val planned: Int = 0,
) {
    // Rounded down: 100% only when everything is validated
    val percent: Int get() = if (total == 0) 0 else validated * 100 / total

    // 0: nothing validated, 1: under half, 2: half or more, 3: everything
    val level: Int
        get() = when {
            total == 0 || validated == 0 -> 0
            validated == total -> 3
            validated * 2 < total -> 1
            else -> 2
        }
}

fun summarize(occurrences: List<OccurrenceDto>, today: String): CompletionSummary {
    val (future, past) = occurrences.partition { it.day > today }
    // An optional occurrence stops being optional once answered
    val counted = past.filterNot { it.optional }
    return CompletionSummary(
        total = counted.size,
        validated = counted.count { it.status == "done" || it.status == "excused" },
        excused = counted.count { it.status == "excused" },
        planned = future.size,
    )
}

data class WeekRow(
    val routineId: String,
    val label: String,
    // A cell may hold several slots of the routine
    val byDay: Map<String, List<OccurrenceDto>>,
)

fun weekRows(occurrences: List<OccurrenceDto>): List<WeekRow> =
    occurrences.groupBy { it.routineId }
        .map { (id, own) -> Triple(id, own.first(), own.groupBy { it.day }) }
        .sortedBy { (_, first, _) -> first.name.lowercase() }
        .map { (id, first, byDay) -> WeekRow(id, "${first.icon} ${first.name}".trim(), byDay) }
