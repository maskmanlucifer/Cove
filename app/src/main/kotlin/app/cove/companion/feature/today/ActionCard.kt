package app.cove.companion.feature.today

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cove.companion.core.clockText
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveShapes
import app.cove.companion.design.CoveType
import app.cove.companion.design.HueName
import app.cove.companion.design.LocalReduceMotion
import app.cove.companion.design.ReducedMotionMillis
import app.cove.companion.design.components.ButtonKind
import app.cove.companion.design.components.CheckCircle
import app.cove.companion.design.components.CoveCard
import app.cove.companion.design.components.CoveText
import app.cove.companion.design.components.PillButton
import app.cove.companion.design.components.pressable
import app.cove.companion.design.hue

/** "2 of 6 done today" over a thin bar; [onUndo] adds a quiet "Undo" on the same line while the last "Done" can be taken back. */
@Composable
fun DayProgress(done: Int, total: Int, onUndo: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Cove.colors
    val part = if (total == 0) 0f else done.toFloat() / total
    val shown by animateFloatAsState(part, if (LocalReduceMotion.current) snap() else tween(400), label = "progress")
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            CoveText(
                "$done of $total done today",
                Modifier.weight(1f).semantics { progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f) },
                style = CoveType.Meta, color = c.muted,
            )
            if (onUndo != null) QuietAction("Undo", onUndo)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).background(c.wellStrong, CoveShapes.Pill)) {
            if (shown > 0f) Box(Modifier.fillMaxWidth(shown).fillMaxHeight().background(c.accent, CoveShapes.Pill))
        }
    }
}

/**
 * The one thing to do now, with Done and Later. The edge of a second card shows below while more are waiting; [Later][onLater]
 * is offered only then, because there is nothing else to bring forward otherwise.
 */
@Composable
fun ActionCard(
    actions: DayActions,
    steps: StepsUi,
    onSteps: () -> Unit,
    onStep: (ActionItem, Int) -> Unit,
    onDone: (ActionItem) -> Unit,
    onLater: (ActionItem) -> Unit,
    onEdit: (ActionItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = actions.current ?: return
    val more = actions.queue.size > 1
    val reduce = LocalReduceMotion.current
    Box(modifier.padding(bottom = if (more) 8.dp else 0.dp)) {
        if (more) Box(
            Modifier.matchParentSize().offset(y = 8.dp).padding(horizontal = 14.dp)
                .background(Cove.colors.wellStrong, CoveShapes.Card),
        )
        AnimatedContent(
            item, contentKey = { it.key }, label = "action",
            transitionSpec = {
                val ms = if (reduce) ReducedMotionMillis else 240
                val enter = fadeIn(tween(ms))
                (if (reduce) enter else enter + slideInVertically(tween(ms)) { it / 12 }) togetherWith fadeOut(tween(ms / 2))
            },
        ) { shown ->
            // The card that is fading out has no steps of its own any more.
            CardBody(shown, if (shown.key == item.key) steps else StepsUi(), onSteps, { onStep(shown, it) }, actions.upcomingEvent?.takeIf { it.key != shown.key }, more, onDone, onLater, onEdit)
        }
    }
}

@Composable
private fun CardBody(
    item: ActionItem,
    steps: StepsUi,
    onSteps: () -> Unit,
    onStep: (Int) -> Unit,
    upcoming: ActionItem?,
    more: Boolean,
    onDone: (ActionItem) -> Unit,
    onLater: (ActionItem) -> Unit,
    onEdit: (ActionItem) -> Unit,
) {
    val c = Cove.colors
    val context = LocalContext.current
    CoveCard(color = c.hue(if (item.event != null) HueName.Sun else HueName.Sky).tint) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (item.event == null) CoveText(item.label, style = CoveType.Meta, color = c.muted)
            else Row(Modifier.fillMaxWidth().offset(x = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CoveText(item.label, Modifier.weight(1f).offset(x = (-8).dp), style = CoveType.Meta, color = c.muted)
                QuietAction("Edit") { onEdit(item) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item.minutes?.let { m -> clockText(m).let { CoveText(it.digits, it.suffix, style = CoveType.Hero) } }
                CoveText(item.title, style = if (item.minutes != null) CoveType.Heading else CoveType.Section, maxLines = 4, overflow = TextOverflow.Ellipsis)
                item.detail?.let { CoveText(it, style = CoveType.Button.copy(fontWeight = FontWeight.Normal), color = c.muted) }
            }
            StepList(steps, onSteps, onStep)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Done", { onDone(item) }, horizontalPadding = 22.dp)
                if (more) PillButton("Later", { onLater(item) }, kind = ButtonKind.Secondary, container = c.card)
                item.event?.place?.takeIf { it.isNotBlank() }?.let { place -> QuietAction("Directions") { openDirections(context, place) } }
            }
            upcoming?.let { next ->
                CoveText("Coming up: ${clockText(next.minutes!!).let { it.digits + it.suffix }}, ${next.title}", style = CoveType.Meta, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The card's steps to tick, or the button that makes them. Draws nothing when no AI is set up. */
@Composable
private fun StepList(ui: StepsUi, onMake: () -> Unit, onStep: (Int) -> Unit) {
    val c = Cove.colors
    when {
        ui.steps != null && ui.steps.isEmpty() -> CoveText("Already one small step.", style = CoveType.Meta, color = c.muted)
        ui.steps != null -> Column {
            ui.steps.forEachIndexed { i, step ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(step.done, role = Role.Checkbox, onValueChange = { onStep(i) }),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CheckCircle(step.done, onToggle = null)
                    CoveText(step.text, Modifier.weight(1f), style = CoveType.Button.copy(fontWeight = FontWeight.Normal), color = if (step.done) c.muted else c.ink)
                }
            }
        }
        ui.busy -> StepsLine("Making steps…", null)
        ui.failed -> StepsLine("No steps this time. Try again", onMake)
        ui.offer -> StepsLine("Break into steps", onMake)
    }
}

@Composable
private fun StepsLine(text: String, onClick: (() -> Unit)?) = CoveText(
    text,
    Modifier.heightIn(min = 44.dp).let { if (onClick != null) it.pressable(onClick, role = Role.Button) else it }.wrapContentHeight(Alignment.CenterVertically),
    style = CoveType.Button,
    color = if (onClick != null) Cove.colors.accent else Cove.colors.muted,
)

@Composable
private fun QuietAction(text: String, onClick: () -> Unit) = CoveText(
    text,
    Modifier.heightIn(min = 44.dp).pressable(onClick, role = Role.Button).padding(horizontal = 8.dp).wrapContentHeight(Alignment.CenterVertically),
    style = CoveType.Button.copy(fontWeight = FontWeight.Normal),
    color = Cove.colors.muted,
    maxLines = 1,
)

/** Opens a maps app at [place]; says so calmly when the phone has none. */
private fun openDirections(context: Context, place: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No maps app found on this phone.", Toast.LENGTH_SHORT).show()
    }
}
