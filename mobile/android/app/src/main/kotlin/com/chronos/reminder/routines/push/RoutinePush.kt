package com.chronos.reminder.routines.push

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val FIFTEEN_MINUTES = 15 * 60_000L
private const val THREE_HOURS = 3 * 60 * 60_000L

fun occurrenceKey(slotId: String, day: String) = "$slotId|$day"

@Serializable
data class RoutinePushItem(
    @SerialName("slot_id") val slotId: String,
    val day: String,
    val name: String = "",
    val icon: String = "",
) {
    val key: String get() = occurrenceKey(slotId, day)
    val label: String get() = "$icon $name".trim()
}

// What one routine notification announces. The limits come from the server so
// that "later" can be offered correctly even offline.
@Serializable
data class RoutinePush(
    val items: List<RoutinePushItem>,
    val dueAt: Long,
    val tonightBefore: Long,
    val dayEnd: Long,
    // The daily recap lists what is still open, which may be nothing
    val isSummary: Boolean = false,
    // 0 once lines were answered elsewhere: the counts are then outdated
    val total: Int = 0,
    val validated: Int = 0,
    // Open ones that didn't fit in the push
    val more: Int = 0,
) {
    // Fixed when first shown: it must not change as items get removed
    val defaultNotificationId: Int
        get() = if (isSummary) "summary:$dueAt".hashCode()
        else "routine:$dueAt:${items.firstOrNull()?.slotId}".hashCode()

    // The "later" options that still make sense at that instant
    fun laterChoices(now: Long): List<String> = buildList {
        if (now + FIFTEEN_MINUTES < dayEnd) add("15m")
        if (now + THREE_HOURS < dayEnd) add("3h")
        if (now < tonightBefore) add("tonight")
    }

    fun without(keys: Set<String>): RoutinePush {
        val remaining = items.filterNot { it.key in keys }
        return if (remaining.size == items.size) this else copy(items = remaining, total = 0)
    }

    companion object {
        const val TYPE = "routine"
        const val DISMISS_TYPE = "routine_dismiss"
        const val SUMMARY_TYPE = "routine_summary"

        private val json = Json { ignoreUnknownKeys = true }

        // Returns null for a malformed push rather than showing a broken one
        fun fromData(data: Map<String, String>): RoutinePush? = runCatching {
            RoutinePush(
                items = json.decodeFromString<List<RoutinePushItem>>(data.getValue("items")),
                dueAt = data.getValue("due_at").toLong(),
                tonightBefore = data.getValue("tonight_before").toLong(),
                dayEnd = data.getValue("day_end").toLong(),
                isSummary = data["type"] == SUMMARY_TYPE,
                total = data["total"]?.toInt() ?: 0,
                validated = data["validated"]?.toInt() ?: 0,
                more = data["more"]?.toInt() ?: 0,
            )
        }.getOrNull()?.takeIf { it.items.isNotEmpty() || it.isSummary }

        fun dismissKeys(data: Map<String, String>): Set<String> =
            data["keys"].orEmpty().split(",").filter { it.isNotBlank() }.toSet()

        fun encode(push: RoutinePush): String = json.encodeToString(serializer(), push)

        fun decode(value: String?): RoutinePush? =
            value?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

// What the data layer needs from the phone's notifications
interface RoutineNotificationCenter {
    fun areEnabled(): Boolean
    fun dismiss(keys: Set<String>)
    fun cancelAll()
    // An answer must never be lost without a word
    fun showRefused()
}
