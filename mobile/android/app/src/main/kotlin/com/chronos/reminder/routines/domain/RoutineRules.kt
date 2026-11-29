package com.chronos.reminder.routines.domain

import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDto
import com.chronos.reminder.routines.data.RoutineRequest
import com.chronos.reminder.routines.data.RoutineSlotDto
import java.time.LocalDate

const val MAX_ROUTINES = 50
const val MAX_SLOTS_PER_ROUTINE = 10
const val MAX_NAME_LENGTH = 100
const val MAX_ICON_LENGTH = 8
const val MIN_REASON_LENGTH = 3
const val MAX_REASON_LENGTH = 200

enum class RoutineFrequency(val api: String) { DAILY("daily"), WEEKLY("weekly"), MONTHLY("monthly") }

enum class RoutineMoment(val api: String, val suggestedTime: String) {
    MORNING("morning", "08:00"),
    NOON("noon", "12:30"),
    EVENING("evening", "21:00");

    companion object {
        fun fromApi(value: String) = entries.firstOrNull { it.api == value } ?: EVENING
    }
}

fun addDays(day: String, amount: Long): String = LocalDate.parse(day).plusDays(amount).toString()

val OccurrenceDto.isOpen: Boolean
    get() = status == "pending" || status == "snoozed"

// "Later" only makes sense for today and for what is still being caught up
fun canSnooze(occurrence: OccurrenceDto, today: String, hasChoices: Boolean): Boolean =
    hasChoices && occurrence.isOpen && (occurrence.day == today || occurrence.catchUp)

fun canExcuse(occurrence: OccurrenceDto): Boolean =
    occurrence.editable && occurrence.status != "done" && occurrence.status != "excused"

data class SlotDraft(
    // Stable UI key, independent from the server id
    val key: Int,
    val id: String? = null,
    val frequency: RoutineFrequency = RoutineFrequency.DAILY,
    val weekdays: Set<Int> = emptySet(),
    val monthDay: String = "1",
    val moment: RoutineMoment = RoutineMoment.EVENING,
    val notify: Boolean = false,
    val time: String? = null,
) {
    val isValid: Boolean
        get() = (frequency != RoutineFrequency.WEEKLY || weekdays.isNotEmpty()) &&
            (frequency != RoutineFrequency.MONTHLY || monthDay.toIntOrNull() in 1..31) &&
            (!notify || time != null)

    fun withNotify(enabled: Boolean): SlotDraft =
        copy(notify = enabled, time = if (enabled) time ?: moment.suggestedTime else time)

    // The time follows the moment as long as it is still the suggested one
    fun withMoment(newMoment: RoutineMoment): SlotDraft =
        copy(moment = newMoment, time = if (time == moment.suggestedTime) newMoment.suggestedTime else time)

    fun toDto() = RoutineSlotDto(
        id = id,
        frequency = frequency.api,
        weekdays = if (frequency == RoutineFrequency.WEEKLY) weekdays.sorted() else emptyList(),
        monthDay = if (frequency == RoutineFrequency.MONTHLY) monthDay.toIntOrNull() ?: 0 else 0,
        moment = moment.api,
        time = if (notify) time else null,
        notify = notify,
    )

    companion object {
        fun from(key: Int, dto: RoutineSlotDto) = SlotDraft(
            key = key,
            id = dto.id,
            frequency = RoutineFrequency.entries.firstOrNull { it.api == dto.frequency } ?: RoutineFrequency.DAILY,
            weekdays = dto.weekdays.toSet(),
            monthDay = dto.monthDay.takeIf { it > 0 }?.toString() ?: "1",
            moment = RoutineMoment.fromApi(dto.moment),
            notify = dto.notify,
            time = dto.time,
        )
    }
}

data class RoutineDraft(
    val name: String = "",
    val icon: String = "",
    val slots: List<SlotDraft> = listOf(SlotDraft(key = 0)),
) {
    val canSave: Boolean
        get() = name.isNotBlank() && slots.isNotEmpty() && slots.all { it.isValid }

    fun addSlot(): RoutineDraft =
        if (slots.size >= MAX_SLOTS_PER_ROUTINE) this
        else copy(slots = slots + SlotDraft(key = (slots.maxOfOrNull { it.key } ?: -1) + 1))

    fun updateSlot(key: Int, change: (SlotDraft) -> SlotDraft): RoutineDraft =
        copy(slots = slots.map { if (it.key == key) change(it) else it })

    fun removeSlot(key: Int): RoutineDraft =
        if (slots.size <= 1) this else copy(slots = slots.filterNot { it.key == key })

    fun toRequest() = RoutineRequest(name.trim(), icon.trim(), slots.map { it.toDto() })

    companion object {
        fun from(dto: RoutineDto) = RoutineDraft(
            name = dto.name,
            icon = dto.icon,
            slots = dto.slots.mapIndexed { index, slot -> SlotDraft.from(index, slot) },
        )
    }
}

// Emojis take several UTF-16 chars: the server limit is in code points
fun limitCodePoints(value: String, max: Int): String =
    if (value.codePointCount(0, value.length) <= max) value
    else value.substring(0, value.offsetByCodePoints(0, max))
