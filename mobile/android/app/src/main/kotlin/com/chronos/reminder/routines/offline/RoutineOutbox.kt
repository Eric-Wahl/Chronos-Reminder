package com.chronos.reminder.routines.offline

import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.core.network.safeApiCall
import com.chronos.reminder.routines.data.AnswerOccurrenceRequest
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutinesApi
import com.chronos.reminder.routines.data.SnoozeOccurrenceRequest
import com.chronos.reminder.routines.push.RoutineNotificationCenter
import com.chronos.reminder.routines.push.occurrenceKey
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

// "In 15 minutes" sent much later would no longer mean what the user chose
private const val SNOOZE_VALIDITY = 10 * 60_000L
private const val SUBMIT_TIMEOUT = 8_000L
private const val QUEUE_KEY = "outbox"

// Either status ("done", "skipped", "pending") or snooze is set
@Serializable
data class PendingAnswer(
    val slotId: String,
    val day: String,
    val status: String? = null,
    val snooze: String? = null,
    val answeredAt: Long,
) {
    val key: String get() = occurrenceKey(slotId, day)
}

sealed interface SubmitOutcome {
    data object Sent : SubmitOutcome
    data object Queued : SubmitOutcome
    data class Rejected(val message: String) : SubmitOutcome
}

fun interface SyncScheduler {
    fun schedule()
}

// Every answer is written to disk first, then sent. What can't be sent stays
// queued, in order, until the network is back.
@Singleton
class RoutineOutbox @Inject constructor(
    private val store: KeyValueStore,
    private val api: RoutinesApi,
    private val scheduler: SyncScheduler,
    private val notifications: RoutineNotificationCenter,
) {
    internal var now: () -> Long = System::currentTimeMillis

    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(PendingAnswer.serializer())
    private val flushing = Mutex()
    private val rejections = ConcurrentHashMap<String, String>()
    // Answers whose caller is still waiting and will report a refusal itself
    private val awaited = ConcurrentHashMap.newKeySet<String>()

    @Synchronized
    fun pending(): List<PendingAnswer> = store.get(QUEUE_KEY)
        ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
        .orEmpty()

    @Synchronized
    private fun save(queue: List<PendingAnswer>) {
        store.put(QUEUE_KEY, if (queue.isEmpty()) null else json.encodeToString(serializer, queue))
    }

    // Only the latest answer to an occurrence is worth sending
    @Synchronized
    private fun add(answer: PendingAnswer) = save(pending().filterNot { it.key == answer.key } + answer)

    // Removes it only if it wasn't replaced while being sent
    @Synchronized
    private fun remove(answer: PendingAnswer) = save(pending().filterNot { it == answer })

    fun clear() {
        save(emptyList())
        rejections.clear()
    }

    fun answer(slotId: String, day: String, status: String) =
        PendingAnswer(slotId, day, status = status, answeredAt = now())

    fun snooze(slotId: String, day: String, option: String) =
        PendingAnswer(slotId, day, snooze = option, answeredAt = now())

    suspend fun submit(answers: List<PendingAnswer>): List<SubmitOutcome> {
        answers.forEach {
            rejections.remove(it.key)
            awaited.add(it.key)
            add(it)
        }
        try {
            withTimeoutOrNull(SUBMIT_TIMEOUT) { flush() }
        } finally {
            answers.forEach { awaited.remove(it.key) }
        }
        val waiting = pending()
        if (waiting.isNotEmpty()) scheduler.schedule()
        return answers.map { answer ->
            val rejection = rejections.remove(answer.key)
            when {
                rejection != null -> SubmitOutcome.Rejected(rejection)
                answer in waiting -> SubmitOutcome.Queued
                else -> SubmitOutcome.Sent
            }
        }
    }

    // Returns true when nothing is left to send
    suspend fun flush(): Boolean = flushing.withLock {
        for (answer in pending()) {
            if (answer.snooze != null && now() - answer.answeredAt > SNOOZE_VALIDITY) {
                remove(answer)
                continue
            }
            when (val result = send(answer)) {
                is ApiResult.Success -> remove(answer)
                is ApiResult.NetworkError -> break
                is ApiResult.Error -> when {
                    // Stored by the server, only its reply was unreadable
                    result.code in 200..299 -> remove(answer)
                    // Refused for good: retrying would block the queue forever
                    result.code in 400..499 && result.code !in setOf(401, 408, 429) -> {
                        remove(answer)
                        if (answer.key in awaited) {
                            rejections[answer.key] = result.message
                        } else {
                            // Synced in the background: nobody else would say it
                            notifications.showRefused()
                        }
                    }
                    else -> break
                }
            }
        }
        pending().isEmpty()
    }

    private suspend fun send(answer: PendingAnswer): ApiResult<Any> = safeApiCall {
        if (answer.snooze != null) {
            api.snooze(SnoozeOccurrenceRequest(answer.slotId, answer.day, answer.snooze))
        } else {
            api.answer(
                AnswerOccurrenceRequest(
                    answer.slotId,
                    answer.day,
                    answer.status ?: "pending",
                    // Lets the server ignore this if something newer was said
                    Instant.ofEpochMilli(answer.answeredAt).toString(),
                ),
            )
        }
    }
}

// Shows queued answers as already given
fun applyPending(data: RoutineDayDto, pending: List<PendingAnswer>): RoutineDayDto {
    if (pending.isEmpty()) return data
    val byKey = pending.associateBy { it.key }
    fun OccurrenceDto.updated(): OccurrenceDto {
        val answer = byKey[occurrenceKey(slotId, day)] ?: return this
        return copy(
            status = if (answer.snooze != null) "snoozed" else answer.status ?: "pending",
            snoozedUntil = null,
            reason = null,
        )
    }
    return data.copy(
        occurrences = data.occurrences.map { it.updated() },
        catchUps = data.catchUps.map { it.updated() }.filter { it.status == "pending" || it.status == "snoozed" },
    )
}
