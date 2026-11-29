package com.chronos.reminder.routines.data

import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.core.network.safeApiCall
import com.chronos.reminder.routines.offline.PendingAnswer
import com.chronos.reminder.routines.offline.RoutineCache
import com.chronos.reminder.routines.offline.RoutineOutbox
import com.chronos.reminder.routines.offline.SubmitOutcome
import com.chronos.reminder.routines.offline.applyPending
import com.chronos.reminder.routines.push.RoutineNotificationCenter
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

private const val FLUSH_TIMEOUT = 8_000L

data class RangeSnapshot(val occurrences: List<OccurrenceDto>, val offline: Boolean)

// Consultation and answers work offline. Everything else (editing, pauses,
// exceptions and their quota) needs the server.
@Singleton
class RoutinesRepository @Inject constructor(
    private val api: RoutinesApi,
    private val outbox: RoutineOutbox,
    private val cache: RoutineCache,
    private val notifications: RoutineNotificationCenter,
) {
    suspend fun getDay(day: String?): ApiResult<RoutineDayDto> {
        // So that what the server returns already includes queued answers
        flushPending()
        return when (val result = safeApiCall { api.getDay(day) }) {
            is ApiResult.Success -> {
                cache.saveDay(day, result.data)
                ApiResult.Success(applyPending(result.data, outbox.pending()))
            }
            is ApiResult.NetworkError -> cache.day(day)
                ?.let { ApiResult.Success(applyPending(it, outbox.pending()).copy(offline = true)) }
                ?: result
            is ApiResult.Error -> result
        }
    }

    // The occurrences of a week or a month
    suspend fun getRange(from: String, to: String): ApiResult<RangeSnapshot> {
        flushPending()
        return when (val result = safeApiCall { api.getRange(from, to) }) {
            is ApiResult.Success -> {
                cache.saveRange(from, to, result.data.occurrences)
                ApiResult.Success(RangeSnapshot(withPending(result.data.occurrences), offline = false))
            }
            is ApiResult.NetworkError -> cache.range(from, to)
                ?.let { ApiResult.Success(RangeSnapshot(withPending(it), offline = true)) }
                ?: result
            is ApiResult.Error -> result
        }
    }

    private fun withPending(occurrences: List<OccurrenceDto>): List<OccurrenceDto> =
        applyPending(RoutineDayDto(today = "", occurrences = occurrences), outbox.pending()).occurrences

    suspend fun flushPending() {
        if (outbox.pending().isNotEmpty()) withTimeoutOrNull(FLUSH_TIMEOUT) { outbox.flush() }
    }

    suspend fun list(archived: Boolean = false): ApiResult<List<RoutineDto>> =
        when (val result = safeApiCall { api.list(archived) }.map { it.routines }) {
            is ApiResult.Success -> result.also { cache.saveRoutines(archived, it.data) }
            is ApiResult.NetworkError -> cache.routines(archived)?.let { ApiResult.Success(it) } ?: result
            is ApiResult.Error -> result
        }

    suspend fun getProgress(): ApiResult<RoutineProgressDto> = safeApiCall { api.getProgress() }

    suspend fun getSettings(): ApiResult<RoutineSettingsDto> = safeApiCall { api.getSettings() }

    suspend fun saveSettings(settings: RoutineSettingsDto): ApiResult<Unit> =
        safeApiCall { api.saveSettings(settings) }.map { }

    suspend fun get(id: String): ApiResult<RoutineDto> = safeApiCall { api.get(id) }

    // Creates when id is null, otherwise updates
    suspend fun save(id: String?, request: RoutineRequest): ApiResult<RoutineDto> =
        safeApiCall { if (id == null) api.create(request) else api.update(id, request) }

    suspend fun delete(id: String): ApiResult<Unit> = safeApiCall { api.delete(id) }.map { }

    suspend fun setState(id: String, action: String): ApiResult<Unit> =
        safeApiCall { api.setState(id, action) }.map { }

    // "pending" undoes a previous answer
    suspend fun answer(slotId: String, day: String, status: String): ApiResult<Unit> =
        submit(outbox.answer(slotId, day, status))

    suspend fun snooze(slotId: String, day: String, option: String): ApiResult<Unit> =
        submit(outbox.snooze(slotId, day, option))

    // A queued answer counts as given: it will be sent when possible
    private suspend fun submit(answer: PendingAnswer): ApiResult<Unit> {
        val outcome = outbox.submit(listOf(answer)).single()
        if (outcome is SubmitOutcome.Rejected) return ApiResult.Error(400, outcome.message)
        if (answer.status != "pending") notifications.dismiss(setOf(answer.key))
        return ApiResult.Success(Unit)
    }

    suspend fun excuse(day: String, slotIds: List<String>, reason: String): ApiResult<Unit> =
        safeApiCall { api.excuse(ExcuseOccurrencesRequest(day, slotIds, reason)) }.map { }

    suspend fun setGlobalPause(resumeDay: String?): ApiResult<Unit> =
        safeApiCall { api.setGlobalPause(GlobalPauseRequest(resumeDay)) }.map { }

    suspend fun resumeGlobalPause(): ApiResult<Unit> =
        safeApiCall { api.resumeGlobalPause() }.map { }

    // Signing out must leave nothing behind for the next account
    fun clearLocalData() {
        outbox.clear()
        cache.clear()
        notifications.cancelAll()
    }
}
