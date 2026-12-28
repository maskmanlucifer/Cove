package app.cove.companion.feature.today

import app.cove.companion.core.clockText
import app.cove.companion.core.inText
import app.cove.companion.core.startOfDayMillis
import app.cove.companion.core.toEpochMillis
import app.cove.companion.core.toLocalDate
import app.cove.companion.core.toLocalDateTime
import app.cove.companion.data.local.entity.EventEntity
import app.cove.companion.data.local.entity.TodoEntity
import app.cove.companion.feature.plan.eventOccursOn
import java.time.LocalDate

/** How long before its start an item moves to the front of the cards. */
const val SOON_MINUTES = 60

/** How long an event without an end time counts as going on. */
const val OPEN_EVENT_MINUTES = 30

/** To-dos with no date, and to-dos left from earlier days, each add at most this many cards a day, so a long list stays calm. */
const val BACKLOG_PER_DAY = 3

/** Why a card is where it is; cards are shown in this order. */
enum class ActionGroup { Soon, Missed, Today, Anytime, LaterToday }

/** One action card: a to-do, or one of today's events ([event] is the stored event, whose start may be on an earlier day when it repeats). */
data class ActionItem(
    val key: String,
    val title: String,
    val group: ActionGroup,
    /** Small line above the title, e.g. "Next · in 25 min". */
    val label: String,
    /** Minutes since midnight today, when the item has a time today that has not been missed. */
    val minutes: Int? = null,
    val detail: String? = null,
    val todoId: String? = null,
    val event: EventEntity? = null,
    val startAt: Long? = null,
)

/** What the user did with today's cards: events marked done, and cards put off with "Later" (key to the time it was tapped). */
data class ActionMarks(val day: LocalDate, val doneEvents: Set<String> = emptySet(), val later: Map<String, Long> = emptyMap())

/** The day as cards: [queue] is what is left, first card first; [done] of [total] is the progress. */
data class DayActions(val queue: List<ActionItem> = emptyList(), val done: Int = 0) {
    val total: Int get() = done + queue.size
    val current: ActionItem? get() = queue.firstOrNull()

    /** The next event after the current card, so an appointment is never hidden behind to-dos. */
    val upcomingEvent: ActionItem? get() = queue.drop(1).filter { it.event != null && it.minutes != null }.minByOrNull { it.minutes!! }
}

/**
 * Builds the cards for [day] from its [events] (repeating ones included) and [todos].
 *
 * An event counts as done when it is marked done or is over. A card put off with "Later" goes behind the others, but
 * comes back to the front once its own time is near.
 */
fun dayActions(day: LocalDate, now: Long, events: List<EventEntity>, todos: List<TodoEntity>, marks: ActionMarks, newIds: Set<String> = emptySet()): DayActions {
    val dayStart = day.startOfDayMillis()
    val dayEnd = day.plusDays(1).startOfDayMillis()
    fun soonFrom(startAt: Long) = startAt - SOON_MINUTES * 60_000L

    val todays = events.filter { eventOccursOn(it, day) }
    val eventCards = todays.mapNotNull { e ->
        val start = day.atTime(e.startAt.toLocalDateTime().toLocalTime()).toEpochMillis()
        val end = start + (e.endAt?.let { it - e.startAt } ?: (OPEN_EVENT_MINUTES * 60_000L))
        val key = "event:${e.id}"
        if (key in marks.doneEvents || now >= end) return@mapNotNull null
        val soon = now >= soonFrom(start)
        ActionItem(
            key, e.title, if (soon) ActionGroup.Soon else ActionGroup.LaterToday, timeLabel(start, now), minutesOfDay(start),
            e.place?.takeIf { it.isNotBlank() } ?: e.notes?.takeIf { it.isNotBlank() }, event = e, startAt = start,
        )
    }

    val live = todos.filter { it.deletedAt == null }
    val doneToday = live.filter { t -> t.done && t.doneAt?.let { it in dayStart until dayEnd } == true }
    val open = live.filter { !it.done }
    val earlier = open.filter { it.dueAt != null && it.dueAt < dayStart }.sortedByDescending { it.dueAt }
        .take((BACKLOG_PER_DAY - doneToday.count { it.dueAt != null && it.dueAt < dayStart }).coerceAtLeast(0))
    val anytime = open.filter { it.dueAt == null }.sortedBy { it.id !in newIds }
        .take((BACKLOG_PER_DAY - doneToday.count { it.dueAt == null }).coerceAtLeast(0))
    val dueToday = open.filter { it.dueAt != null && it.dueAt in dayStart until dayEnd }
    val todoCards = dueToday.map { t ->
        val due = t.dueAt!!
        val key = "todo:${t.id}"
        when {
            due == dayStart -> ActionItem(key, t.title, ActionGroup.Today, "Today", todoId = t.id)
            due < now -> ActionItem(key, t.title, ActionGroup.Missed, "Was due at ${clock(due)}", todoId = t.id, startAt = due)
            else -> ActionItem(key, t.title, if (now >= soonFrom(due)) ActionGroup.Soon else ActionGroup.LaterToday, timeLabel(due, now), minutesOfDay(due), todoId = t.id, startAt = due)
        }
    } + earlier.map { t ->
        val days = day.toEpochDay() - t.dueAt!!.toLocalDate().toEpochDay()
        ActionItem("todo:${t.id}", t.title, ActionGroup.Missed, if (days == 1L) "From yesterday" else "From $days days ago", todoId = t.id, startAt = t.dueAt)
    } + anytime.map { ActionItem("todo:${it.id}", it.title, ActionGroup.Anytime, "Any time today", todoId = it.id) }

    val (postponed, ready) = (eventCards + todoCards).partition { item ->
        val at = marks.later[item.key]
        at != null && !(item.group == ActionGroup.Soon && at < soonFrom(item.startAt!!))
    }
    // Stable sort: cards without a time keep the order of the list they came from.
    val queue = ready.sortedWith(compareBy({ it.group }, { it.startAt ?: 0L })) + postponed.sortedBy { marks.later.getValue(it.key) }
    return DayActions(queue, doneToday.size + todays.size - eventCards.size)
}

private fun minutesOfDay(at: Long): Int = at.toLocalDateTime().let { it.hour * 60 + it.minute }

private fun clock(at: Long): String = clockText(minutesOfDay(at)).let { it.digits + it.suffix }

private fun timeLabel(start: Long, now: Long): String = if (start <= now) "Now" else "Next · ${inText((start - now + 59_999) / 60_000)}"
