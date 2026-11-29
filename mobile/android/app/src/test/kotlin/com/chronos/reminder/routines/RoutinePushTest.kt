package com.chronos.reminder.routines

import com.chronos.reminder.routines.push.RoutinePush
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutinePushTest {

    private val minute = 60_000L
    private val hour = 60 * minute

    // The routine day ends at hour 28 (4 AM), "tonight" closes at hour 19
    private fun data(items: String = """[{"slot_id":"a","day":"2026-06-10","name":"Teeth","icon":"🦷"},{"slot_id":"b","day":"2026-06-10","name":"Shower"}]""") =
        mapOf(
            "type" to "routine",
            "due_at" to (21 * hour).toString(),
            "items" to items,
            "tonight_before" to (19 * hour).toString(),
            "day_end" to (28 * hour).toString(),
        )

    @Test
    fun `reads the server payload`() {
        val push = RoutinePush.fromData(data())!!
        assertEquals(listOf("🦷 Teeth", "Shower"), push.items.map { it.label })
        assertEquals("a|2026-06-10", push.items.first().key)
        assertEquals(push, RoutinePush.decode(RoutinePush.encode(push)))
    }

    @Test
    fun `reads the daily recap, which may have nothing left open`() {
        val recap = RoutinePush.fromData(
            data() + mapOf("type" to "routine_summary", "total" to "5", "validated" to "3", "more" to "0"),
        )!!
        assertEquals(listOf(true, 5, 3), listOf(recap.isSummary, recap.total, recap.validated))
        // Lines answered elsewhere make the counts stale; nothing removed keeps them
        assertEquals(5, recap.without(setOf("zzz|d")).total)
        assertEquals(0, recap.without(setOf("a|2026-06-10")).total)

        val complete = RoutinePush.fromData(data(items = "[]") + mapOf("type" to "routine_summary", "total" to "2", "validated" to "2"))!!
        assertEquals(emptyList<Any>(), complete.items)
    }

    @Test
    fun `a malformed push shows nothing`() {
        assertNull(RoutinePush.fromData(data(items = "[]")))
        assertNull(RoutinePush.fromData(data(items = "oops")))
        assertNull(RoutinePush.fromData(data() - "day_end"))
    }

    @Test
    fun `later only offers delays that end within the routine day`() {
        val push = RoutinePush.fromData(data())!!
        assertEquals(listOf("15m", "3h", "tonight"), push.laterChoices(8 * hour))
        assertEquals(listOf("15m", "3h"), push.laterChoices(19 * hour))
        assertEquals(listOf("15m"), push.laterChoices(25 * hour + 30 * minute))
        assertEquals(emptyList<String>(), push.laterChoices(27 * hour + 50 * minute))
    }

    @Test
    fun `answered lines are removed without changing the notification id`() {
        val push = RoutinePush.fromData(data())!!
        val keys = RoutinePush.dismissKeys(mapOf("keys" to "a|2026-06-10,zzz|2026-06-10"))
        val remaining = push.without(keys)
        assertEquals(listOf("b"), remaining.items.map { it.slotId })
        assertEquals(emptySet<String>(), RoutinePush.dismissKeys(emptyMap()))
        assertEquals(push.defaultNotificationId, RoutinePush.fromData(data())!!.defaultNotificationId)
    }
}
