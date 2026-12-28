package app.cove.companion.design.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveIcon
import app.cove.companion.design.CoveIcons
import app.cove.companion.design.CoveShapes
import app.cove.companion.design.CoveType
import app.cove.companion.design.LocalReduceMotion
import app.cove.companion.design.ReducedMotionMillis
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Top-level destinations, in swipe order: Me sits left of Today, and the pages used most sit closest to Today. */
enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Me("Me", CoveIcons.Me, CoveIcons.MeBold),
    Today("Today", CoveIcons.Today, CoveIcons.TodayBold),
    Plan("Plan", CoveIcons.Plan, CoveIcons.PlanBold),
    Money("Money", CoveIcons.Money, CoveIcons.MoneyBold),
    Journal("Journal", CoveIcons.Journal, CoveIcons.JournalBold),
}

/** The pages you swipe between, in order. The app opens on [Tab.Today]. */
val SwipePages: List<Tab> = Tab.entries

/** Pure pieces of the dock, kept apart from the composable so they can be unit tested. */
object DockSwitcher {
    /** How long the dial stays up after a tap before it settles away on its own. */
    const val AUTO_COLLAPSE_MS = 4000L

    /** How far from the middle of the dots a finger must be to pick a page, so a wobble during a tap changes nothing. */
    val DRAG_START = 40.dp

    val pageCount: Int get() = SwipePages.size

    /** Which page dot is lit for [tab]. */
    fun pageIndex(tab: Tab): Int = SwipePages.indexOf(tab)

    /** Spoken description of a page on the dial, e.g. "Plan, page 3 of 5". */
    fun tabDescription(tab: Tab): String = "${tab.label}, page ${pageIndex(tab) + 1} of $pageCount"

    /** Open the dial unless it is already open; the same tap closes it. */
    fun toggle(expanded: Boolean): Boolean = !expanded

    /** Spoken description of the page dots, e.g. "Page 3 of 5, Plan. Tap to choose a page". */
    fun pillDescription(tab: Tab): String = "Page ${pageIndex(tab) + 1} of $pageCount, ${tab.label}. Tap to choose a page"

    /** Where page [index] sits on the quarter circle, in degrees: 90 is straight up (the first page), 0 is straight left (the last). */
    fun angleOf(index: Int, count: Int = pageCount): Float = 90f - index * 90f / (count - 1)

    /**
     * The page in the direction of a finger [left] px to the left of and [up] px above the middle of the dots. Only the
     * direction counts, not the distance. A finger that points well away from the dial, such as down to the orb, picks nothing.
     */
    fun pageToward(left: Float, up: Float, count: Int = pageCount): Int? {
        val degrees = Math.toDegrees(atan2(up, left).toDouble()).toFloat()
        if (degrees < -DIAL_SLACK || degrees > 90f + DIAL_SLACK) return null
        return ((90f - degrees) / (90f / (count - 1))).roundToInt().coerceIn(0, count - 1)
    }

    /** Degrees past either end of the dial that still count as its first or last page. */
    private const val DIAL_SLACK = 25f
}

/** The page dots, stacked: the current page is a tall green bar, the others small muted dots. */
@Composable
private fun PageDots(active: Int) {
    val c = Cove.colors
    val reduce = LocalReduceMotion.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        repeat(DockSwitcher.pageCount) { i ->
            val on = i == active
            val height by animateDpAsState(if (on) 14.dp else 6.dp, if (reduce) snap() else tween(180), label = "dotHeight")
            Box(Modifier.size(6.dp, height).background(if (on) c.accent else c.dockInactive.copy(alpha = 0.5f), CoveShapes.Pill))
        }
    }
}

/**
 * Floating dock at the bottom right: the page dots above the voice orb. Tapping the dots opens [PageDial], a quarter
 * circle of pages around them, and a tap on a page goes there. Pressing the dots and sliding towards a page moves through
 * the pages as the finger turns, with a light tick, and letting go keeps the page. A tap elsewhere, Back, or four
 * seconds of nothing closes the dial. Place it in a full-size box.
 *
 * @param onPreview called as a drag points at each page, so the page behind can follow the finger. Leave it null
 * where switching pages means leaving the screen; [onSelect] then fires once, on release.
 */
@Composable
fun CoveDock(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier,
    onPreview: ((Tab) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf<Tab?>(null) }
    val timeout = LocalAccessibilityManager.current
    LaunchedEffect(expanded, hovered) {
        if (!expanded || hovered != null) return@LaunchedEffect
        val ms = timeout?.calculateRecommendedTimeoutMillis(DockSwitcher.AUTO_COLLAPSE_MS, containsIcons = false, containsText = true, containsControls = true)
            ?: DockSwitcher.AUTO_COLLAPSE_MS
        kotlinx.coroutines.delay(ms)
        expanded = false
    }
    BackHandler(enabled = expanded) { expanded = false }
    val reduce = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val preview by rememberUpdatedState(onPreview)
    val dragStartPx = with(LocalDensity.current) { DockSwitcher.DRAG_START.toPx() }
    val pick: (Tab) -> Unit = { tab -> expanded = false; if (tab != current) select(tab) }
    val c = Cove.colors
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(DOCK_MAX_FONT_SCALE))) {
        Box(modifier.fillMaxSize()) {
            val fade = if (reduce) ReducedMotionMillis else 160
            AnimatedVisibility(expanded, Modifier.fillMaxSize(), enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
                Box(Modifier.fillMaxSize()) {
                    // Light enough that the page behind stays readable while a drag moves through the pages.
                    Box(
                        Modifier.fillMaxSize().background(c.canvas.copy(alpha = 0.6f))
                            .clickable(remember { MutableInteractionSource() }, indication = null) { expanded = false },
                    )
                    val pop = if (reduce) Modifier else Modifier.animateEnterExit(
                        enter = scaleIn(tween(200), initialScale = 0.8f, transformOrigin = TransformOrigin(1f, 1f)),
                        exit = scaleOut(tween(160), targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f)),
                    )
                    PageDial(highlighted = hovered ?: selected, onPick = pick, modifier = Modifier.align(Alignment.BottomEnd).then(pop))
                }
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = DockEnd, bottom = DockBottom)
                    .shadow(4.dp, CoveShapes.Pill, ambientColor = shadowColor(), spotColor = shadowColor())
                    .background(c.card, CoveShapes.Pill).padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(48.dp, DotsHeight)
                        .semantics(mergeDescendants = true) {
                            contentDescription = DockSwitcher.pillDescription(selected)
                            stateDescription = if (expanded) "Expanded" else "Collapsed"
                            role = Role.Button
                            onClick("Choose a page") { expanded = DockSwitcher.toggle(expanded); true }
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val wasOpen = expanded
                                expanded = true
                                var dragging = false
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val left = size.width / 2f - change.position.x
                                    val up = size.height / 2f - change.position.y
                                    val out = hypot(left, up) > dragStartPx
                                    if (out) dragging = true
                                    if (!dragging) continue
                                    change.consume()
                                    if (!out) continue
                                    val tab = DockSwitcher.pageToward(left, up)?.let { SwipePages[it] }
                                    if (tab != null && tab != hovered) {
                                        hovered = tab
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        preview?.invoke(tab)
                                    }
                                }
                                val landed = hovered
                                hovered = null
                                when {
                                    dragging && landed != null -> pick(landed)
                                    dragging -> expanded = false
                                    wasOpen -> expanded = false
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { PageDots(DockSwitcher.pageIndex(selected)) }
                VoiceOrb(Modifier.semantics { contentDescription = "Speak"; role = Role.Button }, size = 48.dp, onClick = onVoice)
            }
        }
    }
}

/** The pages on a quarter ring around the dots; [highlighted] is the current page, or the one a dragging finger points at. */
@Composable
private fun PageDial(highlighted: Tab, onPick: (Tab) -> Unit, modifier: Modifier) {
    val c = Cove.colors
    // In dark mode the card colour disappears over the tinted cards behind the dial.
    val band = if (c.isDark) c.wellStrong else c.card
    Box(modifier.size(DialRight + DialRadius + DialBand / 2, DialBottom + DialRadius + DialBand / 2)) {
        Canvas(Modifier.matchParentSize()) {
            val radius = DialRadius.toPx()
            val middle = Offset(size.width - DialRight.toPx(), size.height - DialBottom.toPx())
            drawArc(
                band, startAngle = 180f, sweepAngle = 90f, useCenter = false,
                topLeft = middle - Offset(radius, radius), size = Size(radius * 2, radius * 2),
                style = Stroke(DialBand.toPx(), cap = StrokeCap.Round),
            )
        }
        SwipePages.forEachIndexed { i, tab ->
            val on = tab == highlighted
            val angle = Math.toRadians(DockSwitcher.angleOf(i).toDouble())
            Column(
                Modifier.align(Alignment.BottomEnd)
                    .padding(
                        end = DialRight + DialRadius * cos(angle).toFloat() - DialItem / 2,
                        bottom = DialBottom + DialRadius * sin(angle).toFloat() - DialItem / 2,
                    )
                    .size(DialItem)
                    .background(if (on) c.ink else Color.Transparent, CircleShape)
                    .semantics(mergeDescendants = true) {
                        role = Role.Tab
                        selected = on
                        contentDescription = DockSwitcher.tabDescription(tab)
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) { onPick(tab) },
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CoveIcon(if (on) tab.selectedIcon else tab.icon, if (on) c.onInk else c.ink, size = 22.dp)
                CoveText(tab.label, style = CoveType.Label, color = if (on) c.onInk else c.ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun shadowColor(): Color = Cove.colors.shadow.copy(alpha = if (Cove.colors.isDark) 0.3f else 0.1f)

private val DockEnd = 20.dp

private val DotsHeight = 64.dp

/** The middle of the dots, measured from the right and bottom edges: capsule padding, orb, gap, then half the dots. */
private val DialRight = DockEnd + 4.dp + 24.dp
private val DialBottom = DockBottom + 4.dp + 48.dp + 4.dp + DotsHeight / 2
private val DialRadius = 164.dp
private val DialItem = 62.dp
private val DialBand = 74.dp
private const val DOCK_MAX_FONT_SCALE = 1.3f
