package app.cove.companion.feature.today

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import app.cove.companion.feature.me.rememberProfilePhoto
import app.cove.companion.feature.me.Avatar
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import app.cove.companion.container
import app.cove.companion.data.local.entity.EventEntity
import app.cove.companion.feature.plan.EventEditSheet
import app.cove.companion.feature.plan.PlanUndoBar
import app.cove.companion.feature.voice.TtsSpeaker
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cove.companion.core.DayPhase
import app.cove.companion.core.appViewModel
import app.cove.companion.core.clockText
import app.cove.companion.core.inText
import app.cove.companion.core.longLabel
import app.cove.companion.core.shortTime
import app.cove.companion.core.toLocalDateTime
import app.cove.companion.design.components.EmptyAction
import app.cove.companion.design.components.EmptyState
import app.cove.companion.design.illustrations.BannerMode
import app.cove.companion.design.illustrations.Illustration
import app.cove.companion.design.illustrations.Scene
import androidx.compose.foundation.layout.height
import app.cove.companion.design.illustrations.SceneBanner
import app.cove.companion.design.illustrations.sceneForHour
import app.cove.companion.design.illustrations.todayBannerMode
import app.cove.companion.navigation.Routes
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveType
import app.cove.companion.design.components.BalancedText
import app.cove.companion.design.components.ButtonKind
import app.cove.companion.design.components.CheckCircle
import app.cove.companion.design.components.Chip
import app.cove.companion.design.HueName
import app.cove.companion.design.hue
import app.cove.companion.design.moodHue
import app.cove.companion.design.components.CoveCard
import app.cove.companion.design.components.easeIn
import app.cove.companion.design.components.CoveText
import app.cove.companion.design.components.DockClearance
import app.cove.companion.design.components.PillButton
import app.cove.companion.design.components.coveTopInset
import app.cove.companion.design.components.OfflineNotice
import app.cove.companion.design.components.rememberIsOffline
import app.cove.companion.feature.suggest.SuggestionCard
import app.cove.companion.feature.suggest.SuggestionViewModel
import app.cove.companion.feature.suggest.WhySheet
import androidx.compose.ui.unit.sp
import app.cove.companion.feature.nudges.ReminderPlanner
import app.cove.companion.feature.permissions.PermissionGuides
import app.cove.companion.feature.permissions.PermissionIssue
import app.cove.companion.feature.permissions.PermissionNeeds
import app.cove.companion.feature.permissions.rememberPermissionIssues
import app.cove.companion.navigation.Nav
import androidx.compose.runtime.produceState
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine

private fun clockHour(context: Context) = context.container.clock.now().toLocalDateTime().hour

private val numberWords = listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten")

/** Today tab: greeting with the day's progress, one action card, and a few to-dos. */
@Composable
fun TodayScreen(nav: Nav, onOpenMe: () -> Unit = {}) {
    val vm = appViewModel { TodayViewModel(it) }
    val state by vm.state.collectAsState()
    val done by vm.completed.collectAsState()
    val steps by vm.steps.collectAsState()
    val evening = state.phase == DayPhase.Evening
    val c = Cove.colors
    val context = LocalContext.current
    val suggest = appViewModel { SuggestionViewModel(it) }
    val sug by suggest.state.collectAsState()
    val offline = rememberIsOffline()
    val suggestion = sug.decision?.takeIf { !offline }
    val remindersExist by produceState(false) {
        val c = context.container
        combine(c.todos.todos, c.plan.upcomingEvents(30)) { todos, events -> ReminderPlanner.plan(todos, events, c.clock.now()).isNotEmpty() }
            .catch { emit(false) }.collect { value = it }
    }
    val permissionIssues = rememberPermissionIssues(PermissionNeeds(reminders = remindersExist))
        .filter { it == PermissionIssue.Notifications }
    DisposableEffect(Unit) { onDispose { vm.markNewSeen() } }
    if (!state.loaded) return
    if (state.oneThingMode) {
        OneThingContent(nav)
        return
    }

    val scope = rememberCoroutineScope()
    val container = context.container
    val speaker = remember { TtsSpeaker(context) { container.settings.settings.first().spokenReplies } }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    var editing by remember { mutableStateOf<EventEntity?>(null) }
    var undo by remember { mutableStateOf<EventEntity?>(null) }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .coveTopInset()
            .padding(start = 24.dp, end = 24.dp, top = if (evening || suggestion != null) 20.dp else 12.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(if (suggestion != null || offline) 24.dp else if (evening) 28.dp else 20.dp),
    ) {
        if (offline) OfflineNotice()
        PermissionGuides(permissionIssues, alarmsInUse = false)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (!offline) CoveText(state.date.longLabel(), style = CoveType.Heading, color = c.ink) else Spacer(Modifier)
                Avatar(state.name, rememberProfilePhoto(), size = 44.dp, description = "Me and settings", onClick = onOpenMe)
            }
            BalancedText(greeting(state), suggestion?.let { " ${it.title}" } ?: headline(state), CoveType.Title)
            if (state.actions.total > 0) DayProgress(state.actions.done, state.actions.total, onUndo = if (done != null) vm::undoComplete else null)
        }
        if (suggestion != null) SuggestionCard(suggestion, sug.detail, suggest)
        else state.windDown.let { wind ->
            if (wind != null) WindDownCard(wind, onStart = { scope.launch { vm.startWindDown().let { speaker.speak(windDownLine(it)) } } }, onLater = vm::snoozeCard)
            else ActionCard(state.actions, steps, onSteps = vm::makeSteps, onStep = vm::toggleStep, onDone = vm::finish, onLater = vm::later, onEdit = { editing = it.event })
        }
        if (!offline) WorkoutCard(nav)
        if (offline) OfflineTodos(state.todos, sug.pendingTodoIds) { id, d -> vm.toggle(id, d) }
        else Column(Modifier.padding(top = 4.dp)) {
            state.todos.forEachIndexed { index, row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .easeIn(index * 40)
                        .heightIn(min = 52.dp)
                        .toggleable(row.done, role = Role.Checkbox, onValueChange = { vm.toggle(row.id, it, index) })
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CheckCircle(row.done, onToggle = null)
                    CoveText(
                        row.title,
                        Modifier.weight(1f),
                        color = if (row.done) c.muted else c.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.isNew) CoveText("New", style = CoveType.MetaMedium, color = c.saved)
                    else if (!row.done) row.time?.let { CoveText(shortTime(it), style = CoveType.Meta, color = c.muted) }
                }
            }
            if (state.moreCount > 0) CoveText("+ ${state.moreCount} more in Plan", style = CoveType.Meta, color = c.muted, modifier = Modifier.padding(top = 4.dp))
        }
        if (offline) {
            CoveText(
                "Voice, alarms and your journal work offline. Only weather and the brief’s one thing to read wait for a connection.",
                style = CoveType.Meta.copy(lineHeight = 21.sp), color = c.muted,
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Illustration(Scene.Offline, Modifier.height(150.dp)) }
        } else if (state.askMood) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CoveText("How was today?", style = CoveType.Meta, color = c.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Calm", "Good", "Tired", "Low").forEach { mood ->
                        Chip(mood, onClick = { vm.setMood(mood.lowercase()) }, container = c.moodHue(mood).tint)
                    }
                }
            }
        }
        val workoutRows = appViewModel { WorkoutCardViewModel(it) }.state.collectAsState().value?.rows?.size ?: 0
        val hour by produceState(clockHour(context)) {
            while (true) { delay(60_000); value = clockHour(context) }
        }
        val card = suggestion != null || state.windDown != null || state.actions.current != null
        val nothingPlanned = !card && state.actions.total == 0 && state.todos.isEmpty() && workoutRows == 0
        val blocks = (if (card) 4 else 0) + (if (workoutRows > 0) 3 else 0) +
            state.todos.size + (if (state.moreCount > 0) 1 else 0) + (if (state.askMood && !offline) 2 else 0) + (if (permissionIssues.isNotEmpty()) 2 else 0)
        val scene = sceneForHour(hour)
        when (val mode = todayBannerMode(blocks, nothingPlanned, offline)) {
            BannerMode.Empty -> EmptyState(
                scene, "A quiet day", "Add something in Plan, or just say it.",
                Modifier.padding(top = 8.dp), primary = EmptyAction("Say it") { nav.go(Routes.Voice) },
            )
            BannerMode.Hidden -> Unit
            else -> SceneBanner(scene, mode.heightDp.dp, Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
    undo?.let { gone ->
        LaunchedEffect(gone.id) {
            delay(6000)
            undo = null
        }
        PlanUndoBar("Deleted “${gone.title}”", { vm.restoreEvent(gone); undo = null }, Modifier.align(Alignment.TopCenter))
    }
    }
    editing?.let { event ->
        EventEditSheet(
            event, container.clock.now(),
            onSave = vm::saveEvent,
            onDelete = { vm.deleteEvent(it); undo = it },
            onDismiss = { editing = null },
        )
    }
    if (suggestion != null && sug.whyOpen) WhySheet(sug.detail, suggest)
}

@Composable
private fun WindDownCard(card: WindDown, onStart: () -> Unit, onLater: () -> Unit) {
    val c = Cove.colors
    val time = clockText(card.minutes)
    CoveCard(color = c.hue(HueName.Lilac).tint) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CoveText("Next · ${inText(card.inMinutes)}", style = CoveType.Meta, color = c.muted)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CoveText(time.digits, time.suffix, style = CoveType.Hero)
                CoveText("Wind down", style = CoveType.Heading)
                card.detail?.let { CoveText(it, style = CoveType.Button.copy(fontWeight = FontWeight.Normal), color = c.muted) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Start now", onStart)
                PillButton("Later", onLater, kind = ButtonKind.Secondary, horizontalPadding = 16.dp)
            }
        }
    }
}

private fun greeting(s: TodayState): String {
    val word = when (s.phase) {
        DayPhase.Morning -> if (s.lateNight) "Late night" else "Morning"
        DayPhase.Afternoon -> "Afternoon"
        DayPhase.Evening -> "Evening"
    }
    return if (s.name.isBlank()) "$word." else "$word, ${s.name}."
}

private fun headline(s: TodayState): String {
    val left = s.actions.queue.size
    val done = s.actions.done
    fun word(n: Int) = numberWords.getOrElse(n) { n.toString() }
    if (s.phase == DayPhase.Evening && done > 0 && (left == 0 || s.windDown != null)) return " ${word(done)} done. That’s enough."
    val first = s.actions.current ?: return if (done > 0) " All done for today." else " A quiet stretch ahead."
    if (first.group == ActionGroup.LaterToday && first.event != null) return " Nothing before ${hourWord(first.minutes!! / 60)}."
    return if (done > 0) " ${word(left)} to go." else " ${word(left)} ${if (left == 1) "thing" else "things"} today."
}

private fun hourWord(h24: Int): String {
    val words = listOf("twelve", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven")
    return words[h24 % 12]
}
