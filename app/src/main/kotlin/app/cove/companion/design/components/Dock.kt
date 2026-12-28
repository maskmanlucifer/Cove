package app.cove.companion.design.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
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

    /** How far from the middle of the dots a finger must be to pick a page: nearer than this its direction is too shaky. */
    val DEAD_ZONE = 28.dp

    /** How far a press on the dots must move before it counts as a slide, so a wobble during a tap changes nothing. */
    val DRAG_START = 12.dp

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
     * direction counts, not the distance. Past either end of the dial its first or last page stays picked, so sliding
     * left or right always does something; only down, towards the orb, picks nothing.
     */
    fun pageToward(left: Float, up: Float, count: Int = pageCount): Int? {
        var degrees = Math.toDegrees(atan2(up, left).toDouble()).toFloat()
        if (degrees < -90f) degrees += 360f // now -90 (down) through 0 (left), 90 (up) and 180 (right) to 270 (down)
        if (degrees < -DOWN_EDGE || degrees > 180f + DOWN_EDGE) return null
        return ((90f - degrees) / (90f / (count - 1))).roundToInt().coerceIn(0, count - 1)
    }

    /** Degrees below level, on either side, where "down" starts. */
    private const val DOWN_EDGE = 45f
}

/**
 * The page dots: the [active] page is a longer green bar, the others small muted dots. Stacked while the dial is closed;
 * as it opens they spread into a small arc, each on the line to its page, so the bar points at the chosen page.
 */
@Composable
private fun PageDots(active: Int, open: Boolean) {
    val c = Cove.colors
    val reduce = LocalReduceMotion.current
    val spread by animateFloatAsState(if (open) 1f else 0f, if (reduce) snap() else tween(200), label = "dotSpread")
    val lengths = List(DockSwitcher.pageCount) { i ->
        animateDpAsState(if (i == active) 14.dp else 6.dp, if (reduce) snap() else tween(180), label = "dotLength")
    }
    Canvas(Modifier.size(48.dp, DotsHeight)) {
        val width = 6.dp.toPx()
        val gap = 4.dp.toPx()
        var top = center.y - (lengths.sumOf { it.value.toPx().toDouble() }.toFloat() + gap * (lengths.size - 1)) / 2
        lengths.forEachIndexed { i, state ->
            val length = state.value.toPx()
            val stacked = Offset(center.x, top + length / 2)
            top += length + gap
            val angle = DockSwitcher.angleOf(i)
            val fanned = center - polar(angle, DotsRadius.toPx())
            val at = stacked + (fanned - stacked) * spread
            rotate((angle - 90f) * spread, at) {
                drawRoundRect(
                    if (i == active) c.accent else c.dockInactive.copy(alpha = 0.5f),
                    at - Offset(width / 2, length / 2), Size(width, length), CornerRadius(width / 2),
                )
            }
        }
    }
}

/** How far left (x) and up (y) of the middle a point is that lies [radius] away at [degrees]; see [DockSwitcher.angleOf]. */
private fun polar(degrees: Float, radius: Float): Offset {
    val angle = Math.toRadians(degrees.toDouble())
    return Offset(radius * cos(angle).toFloat(), radius * sin(angle).toFloat())
}

/**
 * Floating dock at the bottom right: the page dots above the voice orb. Tapping the dots opens [PageDial], a fan of pages
 * that grows out of the dock, and a tap on a page goes there. Sliding moves through the pages as the finger turns around
 * the dots, with a light tick, and letting go keeps the page; the slide may start on the dots or, while the dial is
 * open, anywhere on the screen. A tap elsewhere, Back, or four seconds of nothing closes the dial. Place it in a
 * full-size box.
 *
 * @param onPreview called as a slide points at each page, so the page behind can follow the finger. Leave it null
 * where switching pages means leaving the screen; [onSelect] then fires once, on release.
 * @param onOpenChange tells whether the dial is open, for a screen that would otherwise hide the dock in the meantime.
 */
@Composable
fun CoveDock(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onVoice: () -> Unit,
    modifier: Modifier = Modifier,
    onPreview: ((Tab) -> Unit)? = null,
    onOpenChange: (Boolean) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    var hovered by remember { mutableStateOf<Tab?>(null) }
    // A finger is down on the dots or sliding: the dial must not close under it.
    var held by remember { mutableStateOf(false) }
    val timeout = LocalAccessibilityManager.current
    LaunchedEffect(expanded) { onOpenChange(expanded) }
    LaunchedEffect(expanded, held) {
        if (!expanded || held) return@LaunchedEffect
        val ms = timeout?.calculateRecommendedTimeoutMillis(DockSwitcher.AUTO_COLLAPSE_MS, containsIcons = false, containsText = true, containsControls = true)
            ?: DockSwitcher.AUTO_COLLAPSE_MS
        kotlinx.coroutines.delay(ms)
        expanded = false
    }
    BackHandler(enabled = expanded) { expanded = false }
    val reduce = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val select by rememberUpdatedState(onSelect)
    val preview by rememberUpdatedState(onPreview)
    val pick: (Tab) -> Unit = { tab -> expanded = false; select(tab) }
    /** Points the dial at a finger [out] to the left of and above the middle of the dots. */
    fun Density.turn(out: Offset) {
        if (out.getDistance() < DockSwitcher.DEAD_ZONE.toPx()) return
        val tab = DockSwitcher.pageToward(out.x, out.y)?.let { SwipePages[it] } ?: return
        if (tab == hovered) return
        hovered = tab
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        preview?.invoke(tab)
    }
    /** Ends a touch; goes to the page the dial points at, if any. */
    fun land(): Boolean {
        val landed = hovered
        hovered = null
        held = false
        landed?.let(pick)
        return landed != null
    }
    val c = Cove.colors
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(DOCK_MAX_FONT_SCALE))) {
        Box(modifier.fillMaxSize()) {
            val fade = if (reduce) ReducedMotionMillis else 160
            AnimatedVisibility(expanded, Modifier.fillMaxSize(), enter = fadeIn(tween(fade)), exit = fadeOut(tween(fade))) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        // Watches before the pages and the backdrop do, so a slide wins and a plain tap still reaches them.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val middle = Offset(size.width - DialRight.toPx(), size.height - DialBottom.toPx())
                            try {
                                while (true) {
                                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                    if (held) change.consume()
                                    if (!change.pressed) break
                                    if (!held && (change.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                                    held = true
                                    change.consume()
                                    turn(middle - change.position)
                                }
                            } finally {
                                land()
                            }
                        }
                    },
                ) {
                    // Light enough that the page behind stays readable while a drag moves through the pages.
                    Box(
                        Modifier.fillMaxSize().background(c.canvas.copy(alpha = 0.6f))
                            .clickable(remember { MutableInteractionSource() }, indication = null) { expanded = false },
                    )
                    val pop = if (reduce) Modifier else Modifier.animateEnterExit(
                        enter = scaleIn(tween(200), initialScale = 0.5f, transformOrigin = DialOrigin),
                        exit = scaleOut(tween(160), targetScale = 0.5f, transformOrigin = DialOrigin),
                    )
                    PageDial(highlighted = hovered ?: selected, onPick = pick, modifier = Modifier.align(Alignment.BottomEnd).then(pop))
                }
            }
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = DockEnd, bottom = DockBottom)
                    // Open, the dock and the dial are one shape: same colour, no shadow between them.
                    .shadow(if (expanded) 0.dp else 4.dp, CoveShapes.Pill, ambientColor = shadowColor(), spotColor = shadowColor())
                    .background(if (expanded) dialColor() else c.card, CoveShapes.Pill).padding(4.dp),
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
                                held = true
                                var sliding = false
                                var landed = false
                                try {
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        if ((change.position - down.position).getDistance() > DockSwitcher.DRAG_START.toPx()) sliding = true
                                        if (!sliding) continue
                                        change.consume()
                                        turn(Offset(size.width / 2f, size.height / 2f) - change.position)
                                    }
                                } finally {
                                    landed = land()
                                }
                                if (!landed && (sliding || wasOpen)) expanded = false
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { PageDots(DockSwitcher.pageIndex(hovered ?: selected), expanded) }
                VoiceOrb(Modifier.semantics { contentDescription = "Speak"; role = Role.Button }, size = 48.dp, onClick = onVoice)
            }
        }
    }
}

/** The fan of pages around the dots; [highlighted] is the current page, or the one a sliding finger points at. */
@Composable
private fun PageDial(highlighted: Tab, onPick: (Tab) -> Unit, modifier: Modifier) {
    val c = Cove.colors
    val fan = dialColor()
    val reduce = LocalReduceMotion.current
    val marker by animateFloatAsState(DockSwitcher.angleOf(DockSwitcher.pageIndex(highlighted)), if (reduce) snap() else tween(140), label = "dialMarker")
    val density = LocalDensity.current
    // The names must fit side by side on the fan; screen readers get the full description.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(DIAL_MAX_FONT_SCALE))) {
        Box(modifier.size(DialWidth, DialHeight)) {
            Canvas(Modifier.matchParentSize()) {
                val middle = Offset(size.width - DialRight.toPx(), size.height - DialBottom.toPx())
                val radius = DialRadius.toPx()
                val edge = DockHalf.toPx()
                val outer = radius + edge
                drawArc(fan, 180f, 90f, useCenter = true, topLeft = middle - Offset(outer, outer), size = Size(outer * 2, outer * 2))
                // Two arms as wide as the dock round off the ends of the fan and join it to the dock.
                drawLine(fan, middle, middle - Offset(0f, radius), edge * 2, StrokeCap.Round)
                drawLine(fan, middle, middle - Offset(radius, 0f), edge * 2, StrokeCap.Round)
                drawCircle(c.ink, DialMarker.toPx() / 2, middle - polar(marker, radius))
            }
            SwipePages.forEachIndexed { i, tab ->
                val on = tab == highlighted
                val at = polar(DockSwitcher.angleOf(i), DialRadius.value)
                Column(
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = DialRight + at.x.dp - DialItem / 2, bottom = DialBottom + at.y.dp - DialItem / 2)
                        .size(DialItem)
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            selected = on
                            contentDescription = DockSwitcher.tabDescription(tab)
                        }
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onPick(tab) },
                    verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CoveIcon(if (on) tab.selectedIcon else tab.icon, if (on) c.onInk else c.ink, size = 20.dp)
                    CoveText(tab.label, style = CoveType.Label, color = if (on) c.onInk else c.ink, maxLines = 1)
                }
            }
        }
    }
}

/** The dial's surface. In dark mode the card colour would disappear over the tinted cards behind it. */
@Composable
private fun dialColor(): Color = if (Cove.colors.isDark) Cove.colors.wellStrong else Cove.colors.card

@Composable
private fun shadowColor(): Color = Cove.colors.shadow.copy(alpha = if (Cove.colors.isDark) 0.3f else 0.1f)

private val DockEnd = 20.dp
private val DotsHeight = 64.dp

/** Half the dock's width: capsule padding plus half the orb. */
private val DockHalf = 28.dp

/** The middle of the dots, measured from the right and bottom edges: capsule padding, orb, gap, then half the dots. */
private val DialRight = DockEnd + DockHalf
private val DialBottom = DockBottom + 4.dp + 48.dp + 4.dp + DotsHeight / 2

/** From the middle of the dots to the middle of each page; the smallest that leaves every page a 48 dp target. */
private val DialRadius = 124.dp
private val DialWidth = DialRight + DialRadius + DockHalf
private val DialHeight = DialBottom + DialRadius + DockHalf
private val DialItem = 48.dp
private val DialMarker = 52.dp

/** Where the dots sit while the dial is open. */
private val DotsRadius = 56.dp

/** The dial grows from the middle of the dots. */
private val DialOrigin = TransformOrigin(1f - DialRight / DialWidth, 1f - DialBottom / DialHeight)
private const val DOCK_MAX_FONT_SCALE = 1.3f
private const val DIAL_MAX_FONT_SCALE = 1.15f
