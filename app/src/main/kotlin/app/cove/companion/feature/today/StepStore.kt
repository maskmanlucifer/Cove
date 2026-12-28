package app.cove.companion.feature.today

import android.content.Context
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One small action of a card. */
@Serializable
data class Step(val text: String, val done: Boolean = false)

/** The [steps] made for a card when it was called [title]; empty when the card is already a single action. [day] is an epoch day. */
@Serializable
data class CardSteps(val title: String, val day: Long, val steps: List<Step>)

/** The name a card's steps are kept under: a to-do keeps its steps on later days, an event starts again each day it repeats. */
fun stepsKey(item: ActionItem, day: LocalDate): String = if (item.event != null) "${item.key}@$day" else item.key

/** [all] with [new] added and everything older than [STEPS_KEEP_DAYS] dropped. */
fun mergeSteps(all: Map<String, CardSteps>, new: Map<String, CardSteps>, today: LocalDate): Map<String, CardSteps> =
    all.filterValues { it.day >= today.toEpochDay() - STEPS_KEEP_DAYS } + new

/** How long steps are kept after they were made. */
const val STEPS_KEEP_DAYS = 30

/** Keeps the steps of action cards. Per device, never synced. */
class StepStore(context: Context) {
    private val prefs = context.getSharedPreferences("today_steps", Context.MODE_PRIVATE)
    private val _all = MutableStateFlow(
        prefs.getString(KEY, null)?.let { runCatching { Json.decodeFromString<Map<String, CardSteps>>(it) }.getOrNull() }.orEmpty(),
    )
    val all: StateFlow<Map<String, CardSteps>> = _all

    /** Adds [new] steps, by [stepsKey]. */
    fun add(new: Map<String, CardSteps>, today: LocalDate) = save(mergeSteps(_all.value, new, today))

    /** Ticks or unticks step [index] of [key]. */
    fun toggle(key: String, index: Int) {
        val card = _all.value[key] ?: return
        save(_all.value + (key to card.copy(steps = card.steps.mapIndexed { i, s -> if (i == index) s.copy(done = !s.done) else s })))
    }

    private fun save(all: Map<String, CardSteps>) {
        prefs.edit().putString(KEY, Json.encodeToString(all)).apply()
        _all.value = all
    }

    private companion object {
        const val KEY = "steps"
    }
}

/** Debug-only: made-up steps instead of the AI (`--ez fakeSteps true`), so the card can be tested without a key. */
object StepsDebug {
    @Volatile
    var fake = false
}
