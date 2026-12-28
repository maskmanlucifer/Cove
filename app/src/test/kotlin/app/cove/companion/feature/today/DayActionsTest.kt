package app.cove.companion.feature.today

import app.cove.companion.core.startOfDayMillis
import app.cove.companion.core.toEpochMillis
import app.cove.companion.data.local.entity.EventEntity
import app.cove.companion.data.local.entity.TodoEntity
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayActionsTest {
    private val day = LocalDate.of(2026, 10, 6)
    private fun at(h: Int, m: Int = 0, d: LocalDate = day) = d.atTime(h, m).toEpochMillis()
    private fun todo(id: String, due: Long? = null, doneAt: Long? = null) = TodoEntity(id, null, id, due, done = doneAt != null, doneAt = doneAt)
    private fun event(id: String, start: Long, end: Long? = null, repeat: String = "none") = EventEntity(id, id, start, end, repeat = repeat)
    private fun plan(now: Long, events: List<EventEntity> = emptyList(), todos: List<TodoEntity> = emptyList(), marks: ActionMarks = ActionMarks(day)) =
        dayActions(day, now, events, todos, marks)
    private fun DayActions.titles() = queue.map { it.title }

    @Test fun `soon first, then missed, today, any time and later today`() {
        val p = plan(
            at(12),
            listOf(event("dinner", at(20)), event("call", at(12, 40))),
            listOf(todo("any"), todo("evening", at(18)), todo("today", day.startOfDayMillis()), todo("missed", at(9)), todo("old", at(9, d = day.minusDays(1)))),
        )
        assertEquals(listOf("call", "old", "missed", "today", "any", "evening", "dinner"), p.titles())
        assertEquals(listOf("Next · in 40 min", "From yesterday", "Was due at 9:00 am"), p.queue.take(3).map { it.label })
        assertEquals("dinner", p.upcomingEvent?.title)
    }

    @Test fun `progress counts to-dos done today and events that are over or marked done`() {
        val events = listOf(event("over", at(8), at(9)), event("marked", at(15)), event("open", at(16)))
        val todos = listOf(todo("a", doneAt = at(10)), todo("yesterday", doneAt = at(10, d = day.minusDays(1))), todo("b"))
        val p = plan(at(12), events, todos, ActionMarks(day, setOf("event:marked")))
        assertEquals(3, p.done)
        assertEquals(5, p.total)
        assertEquals(listOf("b", "open"), p.titles())
    }

    @Test fun `finishing an undated to-do does not pull in another one`() {
        val list = listOf("a", "b", "c", "d", "e")
        assertEquals(3, plan(at(9), todos = list.map { todo(it) }).total)
        val after = plan(at(9), todos = list.map { todo(it, doneAt = if (it == "a") at(8) else null) })
        assertEquals(1, after.done)
        assertEquals(3, after.total)
        val all = plan(at(9), todos = list.map { todo(it, doneAt = if (it < "d") at(8) else null) })
        assertNull(all.current)
        assertEquals(3, all.done)
    }

    @Test fun `old to-dos are limited, newest first`() {
        val p = plan(at(9), todos = (1..6).map { todo("d$it", at(9, d = day.minusDays(it.toLong()))) })
        assertEquals(setOf("d1", "d2", "d3"), p.titles().toSet())
    }

    @Test fun `later goes behind the others in the order it was tapped`() {
        val todos = listOf(todo("a"), todo("b"), todo("c"))
        val p = plan(at(9), todos = todos, marks = ActionMarks(day, later = mapOf("todo:b" to 2L, "todo:a" to 3L)))
        assertEquals(listOf("c", "b", "a"), p.titles())
    }

    @Test fun `an event put off in the morning comes back when it is near, and stays off when put off again`() {
        val events = listOf(event("call", at(12)))
        val todos = listOf(todo("a"))
        val morning = ActionMarks(day, later = mapOf("event:call" to at(9)))
        assertEquals("a", plan(at(9, 1), events, todos, morning).current?.title)
        assertEquals("call", plan(at(11, 10), events, todos, morning).current?.title)
        assertEquals("a", plan(at(11, 12), events, todos, ActionMarks(day, later = mapOf("event:call" to at(11, 11)))).current?.title)
    }

    @Test fun `repeating event uses today's time and keeps the stored event`() {
        val stored = event("vitamins", at(8, d = day.minusDays(10)), repeat = "daily")
        val card = plan(at(8, 10), listOf(stored)).current!!
        assertEquals(8 * 60, card.minutes)
        assertEquals("Now", card.label)
        assertEquals(stored, card.event)
        assertEquals(1, plan(at(8, 30), listOf(stored)).done)
    }

    @Test fun `an empty day has no cards`() = assertEquals(0, plan(at(9)).total)
}
