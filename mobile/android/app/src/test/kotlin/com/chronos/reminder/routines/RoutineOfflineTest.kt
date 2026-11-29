package com.chronos.reminder.routines

import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.routines.data.AnswerOccurrenceRequest
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineAckDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutinesApi
import com.chronos.reminder.routines.data.RoutinesRepository
import com.chronos.reminder.routines.offline.KeyValueStore
import com.chronos.reminder.routines.offline.PendingAnswer
import com.chronos.reminder.routines.offline.RoutineCache
import com.chronos.reminder.routines.offline.RoutineOutbox
import com.chronos.reminder.routines.offline.SubmitOutcome
import com.chronos.reminder.routines.offline.applyPending
import com.chronos.reminder.routines.push.RoutineNotificationCenter
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

private class MemoryStore : KeyValueStore {
    val values = mutableMapOf<String, String>()
    override fun get(key: String) = values[key]
    override fun put(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}

class RoutineOfflineTest {

    private val store = MemoryStore()
    private val api = mockk<RoutinesApi>()
    private var scheduled = 0
    private var clock = 1_000_000L

    private val notifications = mockk<RoutineNotificationCenter>(relaxed = true)

    private fun outbox() =
        RoutineOutbox(store, api, { scheduled++ }, notifications).also { it.now = { clock } }

    private val ok: Response<RoutineAckDto> = Response.success(RoutineAckDto())
    private fun refused(code: Int): Response<RoutineAckDto> =
        Response.error(code, """{"error":"nope"}""".toResponseBody("application/json".toMediaType()))

    private fun offline() {
        coEvery { api.answer(any()) } throws IOException()
        coEvery { api.snooze(any()) } throws IOException()
    }

    @Test
    fun `an offline answer is kept on disk and sent later with its original time`() = runTest {
        offline()
        val first = outbox()
        assertEquals(listOf(SubmitOutcome.Queued), first.submit(listOf(first.answer("a", "2026-06-10", "done"))))
        assertEquals(1, scheduled)

        // A new process reads the same disk
        val sent = mutableListOf<AnswerOccurrenceRequest>()
        coEvery { api.answer(capture(sent)) } returns ok
        clock += 3_600_000
        assertTrue(outbox().flush())
        assertEquals("1970-01-01T00:16:40Z", sent.single().answeredAt)
        assertTrue(outbox().pending().isEmpty())
    }

    @Test
    fun `only the latest answer to an occurrence is sent, in order`() = runTest {
        offline()
        val box = outbox()
        box.submit(listOf(box.answer("a", "2026-06-10", "done")))
        box.submit(listOf(box.answer("b", "2026-06-10", "done")))
        box.submit(listOf(box.answer("a", "2026-06-10", "skipped")))

        val sent = mutableListOf<AnswerOccurrenceRequest>()
        coEvery { api.answer(capture(sent)) } returns ok
        box.flush()
        assertEquals(listOf("b" to "done", "a" to "skipped"), sent.map { it.slotId to it.status })
    }

    @Test
    fun `a server error or an expired session keeps the queue, a refusal does not`() = runTest {
        for (code in listOf(500, 503, 401, 408, 429)) {
            coEvery { api.answer(any()) } returns refused(code)
            val box = outbox().also { it.clear() }
            assertEquals("$code", listOf(SubmitOutcome.Queued), box.submit(listOf(box.answer("a", "d", "done"))))
        }
        coEvery { api.answer(any()) } returnsMany listOf(refused(404), ok)
        val box = outbox().also { it.clear() }
        val outcomes = box.submit(listOf(box.answer("a", "d", "done"), box.answer("b", "d", "done")))
        assertEquals(listOf(SubmitOutcome.Rejected("nope"), SubmitOutcome.Sent), outcomes)
        assertTrue("a refusal must not block the queue", box.pending().isEmpty())
    }

    @Test
    fun `a refusal during a background sync is never silent`() = runTest {
        offline()
        val box = outbox()
        box.submit(listOf(box.answer("a", "d", "done")))
        verify(exactly = 0) { notifications.showRefused() }

        coEvery { api.answer(any()) } returns refused(404)
        box.flush()

        verify(exactly = 1) { notifications.showRefused() }
    }

    @Test
    fun `an immediate refusal is reported by the caller only`() = runTest {
        coEvery { api.answer(any()) } returns refused(404)
        val box = outbox()
        box.submit(listOf(box.answer("a", "d", "done")))
        verify(exactly = 0) { notifications.showRefused() }
    }

    @Test
    fun `a later answered offline expires instead of firing much later`() = runTest {
        offline()
        val box = outbox()
        box.submit(listOf(box.snooze("a", "d", "15m")))
        assertEquals(1, box.pending().size)

        clock += 11 * 60_000
        assertTrue(box.flush())
        coVerify(exactly = 1) { api.snooze(any()) }
    }

    @Test
    fun `an answer changed while being sent is not lost`() = runTest {
        val box = outbox()
        coEvery { api.answer(match { it.status == "done" }) } coAnswers {
            // the user changes their mind during the request
            store.put("outbox", """[{"slotId":"a","day":"d","status":"skipped","answeredAt":2}]""")
            ok
        }
        coEvery { api.answer(match { it.status == "skipped" }) } throws IOException()

        box.submit(listOf(box.answer("a", "d", "done")))

        assertEquals(listOf("skipped"), box.pending().map { it.status })
    }

    private fun occurrence(slot: String, day: String, status: String = "pending") =
        OccurrenceDto(routineId = "r", slotId = slot, day = day, status = status)

    @Test
    fun `queued answers show as given and leave the catch-up list`() {
        val data = RoutineDayDto(
            today = "2026-06-10",
            occurrences = listOf(occurrence("a", "2026-06-10"), occurrence("b", "2026-06-10", "done")),
            catchUps = listOf(occurrence("c", "2026-06-08"), occurrence("d", "2026-06-08")),
        )
        val result = applyPending(
            data,
            listOf(
                PendingAnswer("a", "2026-06-10", snooze = "3h", answeredAt = 1),
                PendingAnswer("b", "2026-06-10", status = "pending", answeredAt = 1),
                PendingAnswer("c", "2026-06-08", status = "done", answeredAt = 1),
                // same slot on another day must not be touched
                PendingAnswer("d", "2026-06-01", status = "done", answeredAt = 1),
            ),
        )
        assertEquals(listOf("snoozed", "pending"), result.occurrences.map { it.status })
        assertEquals(listOf("d"), result.catchUps.map { it.slotId })
    }

    private fun repository() = RoutinesRepository(api, outbox(), RoutineCache(store), notifications)

    @Test
    fun `without a network the last day is shown, with offline answers applied`() = runTest {
        val data = RoutineDayDto(today = "2026-06-10", occurrences = listOf(occurrence("a", "2026-06-10")))
        coEvery { api.getDay(null) } returns Response.success(data)
        val repository = repository()
        repository.getDay(null)

        coEvery { api.getDay(any()) } throws IOException()
        offline()
        assertTrue(repository.answer("a", "2026-06-10", "done") is ApiResult.Success)
        verify { notifications.dismiss(setOf("a|2026-06-10")) }

        val cached = (repository.getDay(null) as ApiResult.Success).data
        assertTrue(cached.offline)
        assertEquals("done", cached.occurrences.single().status)
        // The current day is also reachable by its date, an unseen day is not
        assertTrue(repository.getDay("2026-06-10") is ApiResult.Success)
        assertEquals(ApiResult.NetworkError, repository.getDay("2026-06-05"))
    }

    @Test
    fun `a week already seen stays readable offline, with offline answers applied`() = runTest {
        coEvery { api.getRange("2026-06-08", "2026-06-14") } returns Response.success(
            RoutineDayDto(today = "2026-06-10", occurrences = listOf(occurrence("a", "2026-06-10"))),
        )
        val repository = repository()
        repository.getRange("2026-06-08", "2026-06-14")

        coEvery { api.getRange(any(), any()) } throws IOException()
        offline()
        repository.answer("a", "2026-06-10", "done")

        val week = (repository.getRange("2026-06-08", "2026-06-14") as ApiResult.Success).data
        assertTrue(week.offline)
        assertEquals("done", week.occurrences.single().status)
        assertEquals(ApiResult.NetworkError, repository.getRange("2026-06-15", "2026-06-21"))

        repository.clearLocalData()
        assertEquals(ApiResult.NetworkError, repository.getRange("2026-06-08", "2026-06-14"))
    }

    @Test
    fun `signing out leaves nothing behind`() = runTest {
        coEvery { api.getDay(null) } returns Response.success(RoutineDayDto(today = "2026-06-10"))
        offline()
        val repository = repository()
        repository.getDay(null)
        repository.answer("a", "2026-06-10", "done")

        repository.clearLocalData()

        assertTrue(store.values.isEmpty())
        assertNull(RoutineCache(store).day(null))
        verify { notifications.cancelAll() }
    }
}
