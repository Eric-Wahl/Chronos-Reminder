package com.chronos.reminder.routines.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Days are "YYYY-MM-DD" routine days in the account timezone (they end at 4 AM)
// and slot times are "HH:mm" wall clock times: neither must be converted.

@Serializable
data class RoutineSlotDto(
    // null for a slot being added
    val id: String? = null,
    val frequency: String = "daily",
    // ISO weekdays, 1 = Monday ... 7 = Sunday
    val weekdays: List<Int> = emptyList(),
    @SerialName("month_day") val monthDay: Int = 0,
    val moment: String = "evening",
    val time: String? = null,
    val notify: Boolean = false,
)

@Serializable
data class RoutineDto(
    val id: String,
    val name: String = "",
    val icon: String = "",
    val paused: Boolean = false,
    @SerialName("archived_at") val archivedAt: String? = null,
    val slots: List<RoutineSlotDto> = emptyList(),
)

@Serializable
data class RoutinesResponse(val routines: List<RoutineDto> = emptyList())

@Serializable
data class RoutineRequest(
    val name: String,
    val icon: String,
    val slots: List<RoutineSlotDto>,
)

@Serializable
data class OccurrenceDto(
    @SerialName("routine_id") val routineId: String,
    @SerialName("slot_id") val slotId: String,
    val day: String,
    val name: String = "",
    val icon: String = "",
    val moment: String = "evening",
    val time: String? = null,
    val status: String = "pending",
    @SerialName("snoozed_until") val snoozedUntil: String? = null,
    val editable: Boolean = false,
    @SerialName("catch_up") val catchUp: Boolean = false,
    // Doesn't count while unanswered (routine added after its time)
    val optional: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class SnoozeChoiceDto(val option: String, val until: String = "")

@Serializable
data class ExceptionQuotaDto(
    val limit: Int = 0,
    @SerialName("window_days") val windowDays: Int = 0,
    val used: Int = 0,
    val remaining: Int = 0,
    @SerialName("today_excused") val todayExcused: Boolean = false,
)

@Serializable
data class GlobalPauseDto(
    val paused: Boolean = false,
    val since: String? = null,
    @SerialName("resume_day") val resumeDay: String? = null,
)

@Serializable
data class RoutineDayDto(
    val today: String,
    val occurrences: List<OccurrenceDto> = emptyList(),
    @SerialName("catch_ups") val catchUps: List<OccurrenceDto> = emptyList(),
    @SerialName("snooze_choices") val snoozeChoices: List<SnoozeChoiceDto> = emptyList(),
    val exceptions: ExceptionQuotaDto = ExceptionQuotaDto(),
    @SerialName("global_pause") val globalPause: GlobalPauseDto = GlobalPauseDto(),
    @SerialName("push_ready") val pushReady: Boolean = false,
    // Set by the app when this comes from its cache
    @kotlinx.serialization.Transient val offline: Boolean = false,
)

@Serializable
data class AnswerOccurrenceRequest(
    @SerialName("slot_id") val slotId: String,
    val day: String,
    val status: String,
    // When the user answered, which may be well before it could be sent
    @SerialName("answered_at") val answeredAt: String? = null,
)

@Serializable
data class SnoozeOccurrenceRequest(
    @SerialName("slot_id") val slotId: String,
    val day: String,
    val option: String,
)

@Serializable
data class ExcuseOccurrencesRequest(
    val day: String,
    @SerialName("slot_ids") val slotIds: List<String>,
    val reason: String,
)

// A null resume day (omitted from the JSON) means no end
@Serializable
data class GlobalPauseRequest(@SerialName("resume_day") val resumeDay: String? = null)

// The answer endpoints echo what they stored; the screen reloads the day anyway
@Serializable
data class RoutineAckDto(val day: String = "")

@Serializable
data class RoutineSettingsDto(
    @SerialName("summary_enabled") val summaryEnabled: Boolean = true,
    @SerialName("summary_time") val summaryTime: String = "21:30",
    @SerialName("summary_when_complete") val summaryWhenComplete: Boolean = true,
    @SerialName("gamification_enabled") val gamificationEnabled: Boolean = true,
)

@Serializable
data class RoutineCountDto(val total: Int = 0, val validated: Int = 0)

@Serializable
data class WeekProgressDto(
    val total: Int = 0,
    val validated: Int = 0,
    val needed: Int = 0,
    val secured: Boolean = false,
)

@Serializable
data class StreakDto(val current: Int = 0, val best: Int = 0)

// state: locked | active | greyed
@Serializable
data class BadgeDto(val weeks: Int, val state: String = "locked")

// Only "enabled" is sent when gamification is turned off
@Serializable
data class RoutineProgressDto(
    val enabled: Boolean = false,
    val today: RoutineCountDto = RoutineCountDto(),
    val week: WeekProgressDto = WeekProgressDto(),
    val streak: StreakDto = StreakDto(),
    val badges: List<BadgeDto> = emptyList(),
    @SerialName("better_than_last_week") val betterThanLastWeek: Boolean = false,
) {
    val dayComplete: Boolean get() = today.total > 0 && today.validated == today.total
}
