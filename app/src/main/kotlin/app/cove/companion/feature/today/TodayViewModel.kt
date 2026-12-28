package app.cove.companion.feature.today

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cove.companion.AppContainer
import app.cove.companion.ai.model.Capability
import app.cove.companion.ai.model.StepsItem
import app.cove.companion.ai.model.StepsRequest
import app.cove.companion.core.DayPhase
import app.cove.companion.core.dayPhase
import app.cove.companion.core.toLocalDate
import app.cove.companion.core.toLocalDateTime
import app.cove.companion.core.startOfDayMillis
import app.cove.companion.data.local.entity.EventEntity
import app.cove.companion.core.clockText
import app.cove.companion.feature.alarms.nextFireMillis
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** The evening "Wind down" card. */
data class WindDown(val minutes: Int, val detail: String?, val inMinutes: Long)

data class TodoRow(val id: String, val title: String, val time: LocalDateTime?, val done: Boolean, val isNew: Boolean = false)

data class TodayState(
    val name: String = "",
    val phase: DayPhase = DayPhase.Morning,
    val date: LocalDate = LocalDate.now(),
    /** Shown instead of the action card when bedtime is near or nothing is left to do. */
    val windDown: WindDown? = null,
    /** Today's action cards and progress. */
    val actions: DayActions = DayActions(),
    /** To-dos listed under the card; the one on the card is not repeated here. */
    val todos: List<TodoRow> = emptyList(),
    /** Open to-dos that are on neither the card nor the rows. */
    val moreCount: Int = 0,
    val lateNight: Boolean = false,
    val oneThingMode: Boolean = false,
    /** Whether "How was today?" is offered right now. */
    val askMood: Boolean = false,
    /** False until the database has answered; the screen shows nothing rather than placeholder text that then changes. */
    val loaded: Boolean = false,
)

private data class Aux(
    val newIds: Set<String>,
    val pinned: Map<String, Int>,
    val marks: ActionMarks,
    val hiddenUntil: Long,
    val answeredMood: LocalDate?,
)

/**
 * When the Wind down card comes back after "Later" or "Start now" (epoch millis; 0 = visible).
 * Kept in local preferences so it survives restarts; it is per device and never synced.
 */
class NextCardMemory(context: Context) {
    private val prefs = context.getSharedPreferences("today_card", Context.MODE_PRIVATE)
    private val _hiddenUntil = MutableStateFlow(prefs.getLong(KEY, 0L))
    val hiddenUntil: StateFlow<Long> = _hiddenUntil

    /** Hides the card until [millis]. */
    fun hideUntil(millis: Long) {
        prefs.edit().putLong(KEY, millis).apply()
        _hiddenUntil.value = millis
    }

    private companion object {
        const val KEY = "hidden_until"
    }
}

/**
 * The AI steps of the card on screen: [steps] is null until they were made and empty when the card is one action.
 * [offer] is true when "Break into steps" can be used.
 */
data class StepsUi(val steps: List<Step>? = null, val offer: Boolean = false, val busy: Boolean = false, val failed: Boolean = false)

/** Most cards broken into steps by one tap. */
const val STEPS_PER_TAP = 12

/** Something finished on Today that can still be undone: a to-do [id], or the event card [eventKey]. */
data class Completed(val id: String? = null, val eventKey: String? = null)

/** How long a ticked to-do stays listed with its Undo offer. */
const val UNDO_MILLIS = 5000L

/** Hours before this count as late night for the greeting. */
const val LATE_NIGHT_END_HOUR = 5

/** Builds [TodayState] from settings, events, alarms and to-dos. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel(private val c: AppContainer) : ViewModel() {
    private fun today(): LocalDate = c.clock.now().toLocalDate()

    /** The calendar day, moving on at midnight while the app stays open. */
    private val days = minuteTick().map { today() }.distinctUntilChanged()

    private val pinned = MutableStateFlow<Map<String, Int>>(emptyMap())
    private var pinJob: Job? = null

    /** What was just finished on Today, offered for Undo until it lapses. */
    val completed = MutableStateFlow<Completed?>(null)

    val state: StateFlow<TodayState> = days.flatMapLatest(::stateOn)
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayState())

    private val aiReady = c.credentialStore.credentials.map { StepsDebug.fake || c.ai.status().ready(Capability.Steps) }
    private val stepsBusy = MutableStateFlow(false)
    private val stepsFailed = MutableStateFlow(false)

    /** Steps of the current card. */
    val steps: StateFlow<StepsUi> = combine(state, c.stepStore.all, aiReady.onStart { emit(false) }, stepsBusy, stepsFailed) { s, all, ready, busy, failed ->
        val item = s.actions.current ?: return@combine StepsUi()
        val made = all[stepsKey(item, s.date)]?.takeIf { it.title == item.title }?.steps
        StepsUi(made, offer = ready && made == null, busy = busy, failed = failed)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StepsUi())

    /** "Break into steps": makes steps for every card of today that has none, the one on screen first. */
    fun makeSteps() {
        if (stepsBusy.value) return
        val day = state.value.date
        val known = c.stepStore.all.value
        val cards = state.value.actions.queue.filter { known[stepsKey(it, day)]?.title != it.title }.take(STEPS_PER_TAP)
        stepsBusy.value = true
        stepsFailed.value = false
        viewModelScope.launch {
            try {
                for (batch in cards.chunked(StepsRequest.MAX_BATCH)) {
                    val lists = askSteps(batch) ?: run { stepsFailed.value = true; return@launch }
                    c.stepStore.add(
                        batch.zip(lists).associate { (item, list) -> stepsKey(item, day) to CardSteps(item.title, day.toEpochDay(), list.map { Step(it) }) }, day,
                    )
                }
            } finally {
                stepsBusy.value = false
            }
        }
    }

    private suspend fun askSteps(batch: List<ActionItem>): List<List<String>>? {
        if (StepsDebug.fake) {
            delay(800)
            return batch.map { if (it.title == "Dish soap") emptyList() else listOf("Open ${it.title}", "Do the first part", "Check it is finished") }
        }
        return c.ai.makeSteps(batch.map { i -> StepsItem(i.title, i.minutes?.let { m -> clockText(m).let { it.digits + it.suffix } }) }).valueOrNull()
    }

    /** Ticks or unticks step [index] of [item]. */
    fun toggleStep(item: ActionItem, index: Int) = c.stepStore.toggle(stepsKey(item, state.value.date), index)

    private fun stateOn(today: LocalDate): Flow<TodayState> {
        val dayStart = today.startOfDayMillis()
        val dayEnd = today.plusDays(1).startOfDayMillis() - 1
        val events = combine(c.plan.eventsOn(today), c.plan.repeatingEvents(today)) { once, repeating -> (once + repeating).distinctBy { it.id } }
        return combine(
            c.settings.settings,
            events,
            c.plan.alarms,
            c.todos.todos,
            combine(
                c.voice.newTodos.ids, pinned, c.actionMemory.marks,
                combine(hiddenFlow(), c.moodMemory.answered) { hidden, mood -> hidden to mood }, minuteTick(),
            ) { newIds, pins, _, (hidden, mood), _ -> Aux(newIds, pins, c.actionMemory.on(today), hidden, mood) },
        ) { settings, todays, alarms, todos, (newIds, pinnedRows, marks, hiddenUntil, answeredMood) ->
            val at = c.clock.now()
            val now = at.toLocalDateTime()
            val phase = dayPhase(now.hour)
            val nowMin = now.hour * 60 + now.minute
            val actions = dayActions(today, at, todays, todos, marks, newIds)
            val bedtime = alarms.firstOrNull { it.kind == "bedtime" && it.enabled }
            val wake = alarms.firstOrNull { it.kind == "wake" && it.enabled }
            val windDown = bedtime?.takeIf { phase == DayPhase.Evening && !cardHidden(at, hiddenUntil) && (actions.current == null || it.minutes - nowMin <= SOON_MINUTES) }?.let { b ->
                WindDown(b.minutes, wake?.let { "Screen dims · alarm ${clockText(it.minutes).digits}" }, (b.minutes - nowMin).toLong())
            }
            val onCard = if (windDown == null) actions.current?.todoId else null
            val picked = todayRows(todos.filter { it.id != onCard }, newIds, pinnedRows, phase == DayPhase.Evening, dayStart, dayEnd)
            TodayState(
                name = settings.displayName,
                oneThingMode = oneThingActive(settings, at),
                phase = phase,
                date = today,
                windDown = windDown,
                actions = actions,
                todos = picked.rows.map { TodoRow(it.id, it.title, it.dueAt?.toLocalDateTime(), it.done, isNew = it.id in newIds) },
                moreCount = picked.more,
                lateNight = now.hour < LATE_NIGHT_END_HOUR,
                askMood = MoodPrompt.visible(now, answeredMood),
                loaded = true,
            )
        }
    }

    /** Emits the hide deadline, then 0 once it has passed so the card reappears without a refresh. */
    private fun hiddenFlow(): Flow<Long> = c.nextCard.hiddenUntil.flatMapLatest { until ->
        flow {
            emit(until)
            val wait = until - c.clock.now()
            if (wait > 0) {
                delay(wait)
                emit(0L)
            }
        }
    }

    init {
        viewModelScope.launch {
            c.settings.settings.collectLatest { s ->
                if (s.oneThingMode && s.oneThingUntil > 0) {
                    delay((s.oneThingUntil - c.clock.now()).coerceAtLeast(0))
                    c.settings.update { it.copy(oneThingMode = false, oneThingUntil = 0) }
                }
            }
        }
    }

    /** "Later": hides the Wind down card for [CARD_SNOOZE_MINUTES] minutes. */
    fun snoozeCard() {
        c.nextCard.hideUntil(snoozeUntil(c.clock.now()))
    }

    /**
     * Wind-down "Start now": hides the card for tonight and turns One-thing mode on until the wake alarm.
     * Returns the wake alarm's time text for the spoken line, or null when there is none.
     */
    suspend fun startWindDown(): String? {
        val now = c.clock.now()
        val wake = c.plan.alarms.first().firstOrNull { it.kind == "wake" && it.enabled && it.deletedAt == null }
        c.nextCard.hideUntil(tonightEnd(now))
        val until = wake?.let { nextFireMillis(it.minutes, it.daysMask, now) } ?: 0L
        c.settings.update { it.copy(oneThingMode = true, oneThingUntil = until) }
        return wake?.let { clockText(it.minutes).let { t -> t.digits + t.suffix } }
    }

    fun saveEvent(event: EventEntity) {
        viewModelScope.launch { c.plan.saveEvent(event) }
    }

    /** Soft-deletes [event]; [restoreEvent] brings it back (Undo). */
    fun deleteEvent(event: EventEntity) {
        viewModelScope.launch { c.plan.saveEvent(event.copy(deletedAt = c.clock.now())) }
    }

    fun restoreEvent(event: EventEntity) {
        viewModelScope.launch { c.plan.saveEvent(event.copy(deletedAt = null)) }
    }

    /**
     * Ticks or unticks a to-do. A ticked row stays in place at [index] with an Undo offer for [UNDO_MILLIS]
     * instead of vanishing and being replaced at once.
     */
    fun toggle(id: String, done: Boolean, index: Int = 0) {
        viewModelScope.launch { c.todos.setDone(id, done) }
        pinJob?.cancel()
        if (!done) {
            pinned.value = pinned.value - id
            completed.value = null
            return
        }
        pinned.value = pinned.value + (id to index)
        offerUndo(Completed(id = id))
    }

    /** "Done" on the action card: ticks its to-do, or marks its event done for today. */
    fun finish(item: ActionItem) {
        pinJob?.cancel()
        pinned.value = emptyMap()
        if (item.todoId != null) {
            viewModelScope.launch { c.todos.setDone(item.todoId, true) }
            offerUndo(Completed(id = item.todoId))
        } else {
            c.actionMemory.setDone(today(), item.key, true)
            offerUndo(Completed(eventKey = item.key))
        }
    }

    /** "Later" on the action card: the next card comes forward. */
    fun later(item: ActionItem) = c.actionMemory.later(today(), item.key, c.clock.now())

    private fun offerUndo(what: Completed) {
        completed.value = what
        pinJob = viewModelScope.launch {
            delay(UNDO_MILLIS)
            pinned.value = emptyMap()
            completed.value = null
        }
    }

    /** Takes back the last tick or "Done". */
    fun undoComplete() {
        val last = completed.value ?: return
        last.id?.let { toggle(it, false) }
        last.eventKey?.let {
            pinJob?.cancel()
            completed.value = null
            c.actionMemory.setDone(today(), it, false)
        }
    }

    /** The "New" tag fades once the user has seen it. */
    fun markNewSeen() {
        c.voice.newTodos.markSeen(state.value.todos.filter { it.isNew }.map { it.id })
    }

    /** Writes [mood] into the day's journal entry and hides the question for the rest of the day. */
    fun setMood(mood: String) {
        val day = MoodPrompt.dayKey(c.clock.now().toLocalDateTime())
        c.moodMemory.answer(day)
        viewModelScope.launch {
            val entry = c.journal.newEntry(day).copy(mood = mood)
            c.journal.save(entry)
        }
    }

    /** Ticks every minute so time-based bits (the night mood question) appear without other changes. */
    private fun minuteTick(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(60_000L)
        }
    }
}
