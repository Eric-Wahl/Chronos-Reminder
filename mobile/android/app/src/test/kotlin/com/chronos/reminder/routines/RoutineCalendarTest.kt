package com.chronos.reminder.routines

import com.chronos.reminder.MainDispatcherRule
import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RangeSnapshot
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutinesRepository
import com.chronos.reminder.routines.domain.CalendarMode
import com.chronos.reminder.routines.domain.CompletionSummary
import com.chronos.reminder.routines.domain.monthGridDays
import com.chronos.reminder.routines.domain.movePeriod
import com.chronos.reminder.routines.domain.summarize
import com.chronos.reminder.routines.domain.weekDays
import com.chronos.reminder.routines.domain.weekRows
import com.chronos.reminder.routines.ui.RoutinesViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class RoutineCalendarTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private fun occurrence(
        day: String,
        status: String = "pending",
        routine: String = "r",
        name: String = "B",
        optional: Boolean = false,
    ) = OccurrenceDto(routineId = routine, slotId = "s", day = day, status = status, name = name, optional = optional)

    @Test
    fun `weeks start on monday, across years and DST`() {
        assertEquals("2026-06-01", weekDays("2026-06-07").first())
        assertEquals("2026-12-28" to "2027-01-03", weekDays("2027-01-01").let { it.first() to it.last() })
        assertEquals(7, weekDays("2026-03-29").distinct().size)
    }

    @Test
    fun `the month grid covers whole weeks and fits the server range`() {
        mapOf(
            "2026-06-15" to Triple(35, "2026-06-01", "2026-07-05"),
            "2027-02-10" to Triple(28, "2027-02-01", "2027-02-28"),
            "2026-08-10" to Triple(42, "2026-07-27", "2026-09-06"),
            "2026-10-10" to Triple(35, "2026-09-28", "2026-11-01"),
        ).forEach { (day, expected) ->
            val grid = monthGridDays(day)
            assertEquals(day, expected, Triple(grid.size, grid.first(), grid.last()))
        }
    }

    @Test
    fun `moving by a month clamps to its length`() {
        assertEquals("2026-02-28", movePeriod(CalendarMode.MONTH, "2026-01-31", 1))
        assertEquals("2025-12-15", movePeriod(CalendarMode.MONTH, "2026-01-15", -1))
        assertEquals("2026-06-08", movePeriod(CalendarMode.WEEK, "2026-06-01", 1))
    }

    @Test
    fun `exceptions are validated, skips are not, unanswered optional days and the future don't count`() {
        val summary = summarize(
            listOf(
                occurrence("2026-06-01", "done"), occurrence("2026-06-01", "excused"),
                occurrence("2026-06-02", "skipped"), occurrence("2026-06-02"),
                occurrence("2026-06-02", "snoozed"), occurrence("2026-06-02", optional = true),
                occurrence("2026-06-03"),
            ),
            today = "2026-06-02",
        )
        assertEquals(CompletionSummary(total = 5, validated = 2, excused = 1, planned = 1), summary)
        assertEquals(40, summary.percent)
        assertEquals(66, CompletionSummary(total = 3, validated = 2).percent)
        assertEquals(
            listOf(0, 0, 1, 2, 2, 3),
            listOf(0 to 0, 4 to 0, 4 to 1, 4 to 2, 4 to 3, 4 to 4).map { (t, v) -> CompletionSummary(t, v).level },
        )
    }

    @Test
    fun `week rows are sorted by name and two slots share a cell`() {
        val rows = weekRows(
            listOf(occurrence("d1"), occurrence("d1"), occurrence("d2", routine = "z", name = "a")),
        )
        assertEquals(listOf("a", "B"), rows.map { it.label })
        assertEquals(2, rows[1].byDay.getValue("d1").size)
    }

    private fun repository(): RoutinesRepository {
        val repository = mockk<RoutinesRepository>()
        coEvery { repository.getDay(any()) } returns ApiResult.Success(RoutineDayDto(today = "2026-06-10"))
        coEvery { repository.list(any()) } returns ApiResult.Success(emptyList())
        coEvery { repository.getProgress() } returns ApiResult.NetworkError
        coEvery { repository.getRange(any(), any()) } returns
            ApiResult.Success(RangeSnapshot(listOf(occurrence("2026-06-10")), offline = false))
        return repository
    }

    @Test
    fun `the week is loaded around the selected day, and only then shown`() = runTest {
        val repository = repository()
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        coVerify(exactly = 0) { repository.getRange(any(), any()) }

        viewModel.setMode(CalendarMode.WEEK)
        assertEquals("2026-06-08", viewModel.state.value.visibleCalendar?.from)

        // While the next week is on its way, the previous one is not shown as it
        val pending = CompletableDeferred<ApiResult<RangeSnapshot>>()
        coEvery { repository.getRange("2026-06-15", any()) } coAnswers { pending.await() }
        viewModel.selectDay("2026-06-17")
        assertNull(viewModel.state.value.visibleCalendar)
        pending.complete(ApiResult.Success(RangeSnapshot(emptyList(), offline = true)))
        assertEquals("2026-06-15", viewModel.state.value.visibleCalendar?.from)
    }

    @Test
    fun `a cached week shows offline even if its selected day never was`() = runTest {
        val repository = repository()
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        coEvery { repository.getDay(any()) } returns ApiResult.NetworkError

        viewModel.setMode(CalendarMode.MONTH)

        assertEquals("2026-06-01", viewModel.state.value.visibleCalendar?.from)
    }

    @Test
    fun `tapping a cell opens that day`() = runTest {
        val repository = repository()
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        viewModel.setMode(CalendarMode.MONTH)

        viewModel.openDay("2026-06-03")

        assertEquals(CalendarMode.DAY, viewModel.state.value.mode)
        assertEquals("2026-06-03", viewModel.state.value.shownDay)
    }
}
