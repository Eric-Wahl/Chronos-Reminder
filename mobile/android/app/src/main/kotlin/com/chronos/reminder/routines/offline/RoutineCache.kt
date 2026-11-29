package com.chronos.reminder.routines.offline

import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutineDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private const val DAYS_KEY = "cached_days"
private const val CURRENT = "current"
private const val KEPT_DAYS = 8L

private const val RANGES_KEY = "cached_ranges"
private const val KEPT_RANGES = 6

@Serializable
private data class CachedRange(val from: String, val to: String, val occurrences: List<OccurrenceDto>)

@Serializable
private data class CachedDays(val days: Map<String, RoutineDayDto> = emptyMap())

// The last data seen, for consultation without a network
@Singleton
class RoutineCache @Inject constructor(
    private val store: KeyValueStore,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private inline fun <reified T> read(key: String, decode: (String) -> T): T? =
        store.get(key)?.let { runCatching { decode(it) }.getOrNull() }

    private fun cachedDays(): Map<String, RoutineDayDto> =
        read(DAYS_KEY) { json.decodeFromString(CachedDays.serializer(), it) }?.days.orEmpty()

    // A null selection is "the current day"
    fun saveDay(selected: String?, data: RoutineDayDto) {
        val shown = selected ?: data.today
        val oldest = LocalDate.parse(data.today).minusDays(KEPT_DAYS).toString()
        var days = cachedDays() + (shown to data)
        if (selected == null) days = days + (CURRENT to data)
        days = days.filterKeys { it == CURRENT || it >= oldest }
        store.put(DAYS_KEY, json.encodeToString(CachedDays.serializer(), CachedDays(days)))
    }

    fun day(selected: String?): RoutineDayDto? = cachedDays()[selected ?: CURRENT]

    private fun cachedRanges(): List<CachedRange> =
        read(RANGES_KEY) { json.decodeFromString(ListSerializer(CachedRange.serializer()), it) }.orEmpty()

    // Keeps the last few weeks or months looked at, most recent last
    fun saveRange(from: String, to: String, occurrences: List<OccurrenceDto>) {
        val ranges = cachedRanges().filterNot { it.from == from && it.to == to } +
            CachedRange(from, to, occurrences)
        store.put(RANGES_KEY, json.encodeToString(ListSerializer(CachedRange.serializer()), ranges.takeLast(KEPT_RANGES)))
    }

    fun range(from: String, to: String): List<OccurrenceDto>? =
        cachedRanges().firstOrNull { it.from == from && it.to == to }?.occurrences

    fun saveRoutines(archived: Boolean, routines: List<RoutineDto>) =
        store.put("routines_$archived", json.encodeToString(ListSerializer(RoutineDto.serializer()), routines))

    fun routines(archived: Boolean): List<RoutineDto>? =
        read("routines_$archived") { json.decodeFromString(ListSerializer(RoutineDto.serializer()), it) }

    fun clear() {
        store.put(DAYS_KEY, null)
        store.put(RANGES_KEY, null)
        store.put("routines_false", null)
        store.put("routines_true", null)
    }
}
