package com.chronos.reminder.routines

import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDto
import com.chronos.reminder.routines.data.RoutineSlotDto
import com.chronos.reminder.routines.domain.MAX_SLOTS_PER_ROUTINE
import com.chronos.reminder.routines.domain.RoutineDraft
import com.chronos.reminder.routines.domain.RoutineFrequency
import com.chronos.reminder.routines.domain.RoutineMoment
import com.chronos.reminder.routines.domain.SlotDraft
import com.chronos.reminder.routines.domain.addDays
import com.chronos.reminder.routines.domain.canExcuse
import com.chronos.reminder.routines.domain.canSnooze
import com.chronos.reminder.routines.domain.limitCodePoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutineRulesTest {

    private fun occurrence(
        status: String = "pending",
        day: String = "2026-06-10",
        catchUp: Boolean = false,
        editable: Boolean = true,
    ) = OccurrenceDto(
        routineId = "r", slotId = "s", day = day, status = status, catchUp = catchUp, editable = editable,
    )

    @Test
    fun `days are shifted as calendar days across months, years and DST`() {
        assertEquals("2026-05-31", addDays("2026-06-01", -1))
        assertEquals("2027-01-01", addDays("2026-12-31", 1))
        assertEquals("2026-03-29", addDays("2026-03-28", 1))
    }

    @Test
    fun `later is only offered for today and open catch-ups`() {
        val today = "2026-06-10"
        assertTrue(canSnooze(occurrence(), today, true))
        assertTrue(canSnooze(occurrence(status = "snoozed"), today, true))
        assertTrue(canSnooze(occurrence(day = "2026-06-08", catchUp = true), today, true))
        assertFalse(canSnooze(occurrence(day = "2026-06-08"), today, true))
        assertFalse(canSnooze(occurrence(status = "done"), today, true))
        assertFalse(canSnooze(occurrence(status = "excused"), today, true))
        assertFalse(canSnooze(occurrence(), today, false))
    }

    @Test
    fun `an exception is only possible on what is neither done nor already excused`() {
        assertTrue(canExcuse(occurrence()))
        assertTrue(canExcuse(occurrence(status = "skipped")))
        assertFalse(canExcuse(occurrence(status = "done")))
        assertFalse(canExcuse(occurrence(status = "excused")))
        assertFalse(canExcuse(occurrence(editable = false)))
    }

    @Test
    fun `slot validity depends on its frequency and notification`() {
        val base = SlotDraft(key = 0)
        assertTrue(base.isValid)
        assertFalse(base.copy(frequency = RoutineFrequency.WEEKLY).isValid)
        assertTrue(base.copy(frequency = RoutineFrequency.WEEKLY, weekdays = setOf(1)).isValid)
        listOf("", "0", "32").forEach {
            assertFalse(it, base.copy(frequency = RoutineFrequency.MONTHLY, monthDay = it).isValid)
        }
        assertTrue(base.copy(frequency = RoutineFrequency.MONTHLY, monthDay = "31").isValid)
        assertFalse(base.copy(notify = true).isValid)
    }

    @Test
    fun `the suggested time follows the moment but a chosen time is kept`() {
        val slot = SlotDraft(key = 0).withNotify(true)
        assertEquals("21:00", slot.time)
        assertEquals("08:00", slot.withMoment(RoutineMoment.MORNING).time)
        assertEquals("20:15", slot.copy(time = "20:15").withMoment(RoutineMoment.MORNING).time)
        // Turning notifications off and on again keeps the chosen time
        assertEquals("20:15", slot.copy(time = "20:15").withNotify(false).withNotify(true).time)
    }

    @Test
    fun `the request drops what does not apply to the frequency`() {
        val dto = SlotDraft(
            key = 0, frequency = RoutineFrequency.DAILY, weekdays = setOf(3), monthDay = "12",
            notify = false, time = "10:00",
        ).toDto()
        assertTrue(dto.weekdays.isEmpty())
        assertEquals(0, dto.monthDay)
        assertNull(dto.time)

        val weekly = SlotDraft(key = 0, frequency = RoutineFrequency.WEEKLY, weekdays = setOf(4, 1)).toDto()
        assertEquals(listOf(1, 4), weekly.weekdays)
    }

    @Test
    fun `editing keeps the server slot ids so history is preserved`() {
        val draft = RoutineDraft.from(
            RoutineDto(
                id = "r", name = "Watch", slots = listOf(
                    RoutineSlotDto(id = "a", frequency = "weekly", weekdays = listOf(7), time = "20:00", notify = true),
                    RoutineSlotDto(id = "b", frequency = "monthly", monthDay = 15, moment = "morning"),
                ),
            ),
        )
        assertEquals(listOf("a", "b"), draft.toRequest().slots.map { it.id })
        assertEquals("15", draft.slots[1].monthDay)
        val added = draft.addSlot()
        assertEquals(3, added.slots.map { it.key }.distinct().size)
        assertNull(added.toRequest().slots.last().id)
    }

    @Test
    fun `slots stay between one and the maximum`() {
        var draft = RoutineDraft(name = "x")
        assertEquals(1, draft.removeSlot(0).slots.size)
        repeat(20) { draft = draft.addSlot() }
        assertEquals(MAX_SLOTS_PER_ROUTINE, draft.slots.size)
        assertFalse(RoutineDraft(name = "   ").canSave)
        assertTrue(RoutineDraft(name = "x").canSave)
    }

    @Test
    fun `the icon limit never splits an emoji`() {
        assertEquals("⌚🦷", limitCodePoints("⌚🦷", 8))
        assertEquals("🦷🦷", limitCodePoints("🦷🦷🦷", 2))
    }
}
