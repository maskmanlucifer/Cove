package app.cove.companion.feature.today

import android.content.Context
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Remembers what was done with today's action cards that no other table records: events marked done and cards put off.
 * To-dos keep their own done state. Only one day is kept. Per device, never synced.
 */
class ActionMemory(context: Context) {
    private val prefs = context.getSharedPreferences("today_actions", Context.MODE_PRIVATE)
    private val _marks = MutableStateFlow(load())

    /** The stored marks; they belong to [ActionMarks.day], which may be over. */
    val marks: StateFlow<ActionMarks> = _marks

    /** Marks the event card [key] done (or not done) on [day]. */
    fun setDone(day: LocalDate, key: String, done: Boolean) =
        save(on(day).let { it.copy(doneEvents = if (done) it.doneEvents + key else it.doneEvents - key) })

    /** Puts the card [key] behind the others on [day]; [now] orders the cards put off. */
    fun later(day: LocalDate, key: String, now: Long) = save(on(day).let { it.copy(later = it.later + (key to now)) })

    /** The marks of [day]; empty when the stored ones are from another day. */
    fun on(day: LocalDate): ActionMarks = _marks.value.takeIf { it.day == day } ?: ActionMarks(day)

    private fun load(): ActionMarks {
        val day = prefs.getString(DAY, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return ActionMarks(LocalDate.MIN)
        val later = prefs.getStringSet(LATER, emptySet()).orEmpty().mapNotNull { row ->
            row.substringBefore('|').toLongOrNull()?.let { row.substringAfter('|') to it }
        }
        return ActionMarks(day, prefs.getStringSet(DONE, emptySet()).orEmpty().toSet(), later.toMap())
    }

    private fun save(marks: ActionMarks) {
        prefs.edit().putString(DAY, marks.day.toString()).putStringSet(DONE, marks.doneEvents)
            .putStringSet(LATER, marks.later.map { "${it.value}|${it.key}" }.toSet()).apply()
        _marks.value = marks
    }

    private companion object {
        const val DAY = "day"
        const val DONE = "done_events"
        const val LATER = "later"
    }
}
