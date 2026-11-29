package com.chronos.reminder.routines

import com.chronos.reminder.MainDispatcherRule
import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineCountDto
import com.chronos.reminder.routines.data.RoutineProgressDto
import com.chronos.reminder.routines.data.RoutineSettingsDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutinesRepository
import com.chronos.reminder.routines.ui.RoutineError
import com.chronos.reminder.routines.ui.RoutinesViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class RoutinesViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val repository = mockk<RoutinesRepository>()
    private val today = "2026-06-10"
    private val occurrence = OccurrenceDto(routineId = "r", slotId = "s", day = today, editable = true)

    private fun dayData() = RoutineDayDto(today = today, occurrences = listOf(occurrence))

    @Before
    fun setUp() {
        coEvery { repository.getDay(any()) } returns ApiResult.Success(dayData())
        coEvery { repository.list(any()) } returns ApiResult.Success(emptyList())
        coEvery { repository.getProgress() } returns ApiResult.Success(progress(0))
    }

    private fun progress(validated: Int, enabled: Boolean = true) =
        RoutineProgressDto(enabled = enabled, today = RoutineCountDto(total = 1, validated = validated))

    @Test
    fun `completing the day here celebrates once, loading a complete day doesn't`() = runTest {
        coEvery { repository.answer(any(), any(), any()) } returns ApiResult.Success(Unit)
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        coEvery { repository.getProgress() } returns ApiResult.Success(progress(1))
        viewModel.load()
        assertFalse("already complete when loaded", viewModel.state.value.celebrate)

        coEvery { repository.getProgress() } returns ApiResult.Success(progress(0))
        viewModel.load()
        coEvery { repository.getProgress() } returns ApiResult.Success(progress(1))
        viewModel.answer(occurrence, "done")
        assertTrue(viewModel.state.value.celebrate)

        viewModel.celebrationShown()
        viewModel.answer(occurrence, "done")
        assertFalse(viewModel.state.value.celebrate)
    }

    @Test
    fun `gamification turned off or unreachable hides progress but not the day`() = runTest {
        coEvery { repository.getProgress() } returns ApiResult.Success(progress(0, enabled = false))
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        assertNull(viewModel.state.value.progress)

        coEvery { repository.getProgress() } returns ApiResult.NetworkError
        viewModel.load()
        assertNull(viewModel.state.value.progress)
        assertNull(viewModel.state.value.error)
        assertEquals(listOf(occurrence), viewModel.state.value.dayData?.occurrences)
    }

    @Test
    fun `settings that can't be saved stay open`() = runTest {
        coEvery { repository.getSettings() } returns ApiResult.Success(RoutineSettingsDto())
        coEvery { repository.saveSettings(any()) } returns ApiResult.NetworkError
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()

        viewModel.openSettings()
        viewModel.editSettings { it.copy(summaryEnabled = false) }
        viewModel.saveSettings()

        assertTrue(viewModel.state.value.settingsOpen)
        assertEquals(false, viewModel.state.value.settings?.summaryEnabled)
        coVerify { repository.saveSettings(RoutineSettingsDto(summaryEnabled = false)) }
    }

    @Test
    fun `a slow older day never overwrites a newer one`() = runTest {
        val slow = CompletableDeferred<ApiResult<RoutineDayDto>>()
        coEvery { repository.getDay("2026-06-09") } coAnswers { slow.await() }
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()

        viewModel.selectDay("2026-06-09")
        viewModel.selectDay("2026-06-08")
        slow.complete(ApiResult.Success(dayData()))

        assertEquals("2026-06-08", viewModel.state.value.selectedDay)
        assertEquals("2026-06-08", viewModel.state.value.shownDay)
    }

    @Test
    fun `going back to today follows the server day again`() = runTest {
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        viewModel.selectDay("2026-06-09")
        viewModel.selectDay(today)

        assertNull(viewModel.state.value.selectedDay)
        assertEquals(today, viewModel.state.value.shownDay)
    }

    @Test
    fun `a second tap is ignored while the first answer is on its way`() = runTest {
        val pending = CompletableDeferred<ApiResult<Unit>>()
        coEvery { repository.answer(any(), any(), any()) } coAnswers { pending.await() }
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()

        viewModel.answer(occurrence, "done")
        viewModel.answer(occurrence, "done")
        assertTrue(viewModel.state.value.busy)
        pending.complete(ApiResult.Success(Unit))

        assertFalse(viewModel.state.value.busy)
        coVerify(exactly = 1) { repository.answer("s", today, "done") }
    }

    @Test
    fun `a refused answer is reported and the day is reloaded`() = runTest {
        coEvery { repository.answer(any(), any(), any()) } returns ApiResult.Error(404, "Occurrence not found")
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()

        viewModel.answer(occurrence, "done")

        assertEquals(RoutineError.Server("Occurrence not found"), viewModel.state.value.error)
        coVerify(exactly = 2) { repository.getDay(null) }
    }

    @Test
    fun `a refused exception keeps the dialog open`() = runTest {
        coEvery { repository.excuse(any(), any(), any()) } returns ApiResult.Error(400, "Quota reached")
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        var closed = false

        viewModel.excuse(today, listOf("s"), " Travel ") { closed = true }

        assertFalse(closed)
        coVerify { repository.excuse(today, listOf("s"), "Travel") }
    }

    @Test
    fun `losing the network keeps what was on screen`() = runTest {
        val viewModel = RoutinesViewModel(repository)
        viewModel.load()
        coEvery { repository.getDay(any()) } returns ApiResult.NetworkError

        viewModel.load()

        assertEquals(RoutineError.Network, viewModel.state.value.error)
        assertEquals(listOf(occurrence), viewModel.state.value.dayData?.occurrences)
    }
}
