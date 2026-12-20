package io.github.girafic.viewerforpenpot.ui.viewer.prototype

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.prototype.PrototypeInteractionsMode
import io.github.girafic.viewerforpenpot.model.CommentThread
import io.github.girafic.viewerforpenpot.model.PinMath
import io.github.girafic.viewerforpenpot.model.Point
import io.github.girafic.viewerforpenpot.model.PrototypeFlow
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.ui.comments.MovableCommentPin
import io.github.girafic.viewerforpenpot.ui.components.mouseWheel
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The stage on screen: the boards with their overlays, the comment pins in comments mode,
 * the laser pointer and Penpot's pagination (`viewer-pagination`).
 *
 * A tap runs the prototype; a drag scrolls a board larger than the screen, two fingers zoom
 * it; a sideways swipe pages like the side buttons where the board fits across. A touch and
 * hold points at the design with a red dot (Keynote's laser pointer, Penpot has none). Full
 * screen has no close button over the design: a two-finger hold of two seconds ends it, as
 * does the back gesture.
 */
@Composable
fun PrototypeStageView(
    stage: PrototypeStage,
    showsNavigation: Boolean,
    isFullScreen: Boolean,
    pins: List<CommentThread>,
    hint: String?,
    onSelectThread: (CommentThread) -> Unit,
    onMoveThread: (CommentThread, Point, String) -> Unit,
    onShowBoards: () -> Unit,
    onExitFullScreen: () -> Unit,
    modifier: Modifier = Modifier,
    /** False on the external display: it only shows what the phone's stage plays. */
    interactive: Boolean = true,
) {
    stage.isRightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fullScreen by rememberUpdatedState(isFullScreen)
    val exitFullScreen by rememberUpdatedState(onExitFullScreen)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val swipeVelocity = with(LocalDensity.current) { 400.dp.toPx() }
    val environment = remember(haptics, scope, swipeVelocity) {
        GestureEnvironment(haptics, scope, swipeVelocity, { fullScreen }, { exitFullScreen() })
    }
    Box(modifier.fillMaxSize().clipToBounds().onSizeChanged(stage::resize)) {
        Box(Modifier.fillMaxSize().then(if (interactive) Modifier.stageGestures(stage, environment).stageWheel(stage) else Modifier)) {
            for (viewport in stage.layers) {
                key(viewport) { Viewport(viewport, marked = stage.interactionsMode == PrototypeInteractionsMode.Show) }
            }
        }
        val current = stage.current
        if (current != null && stage.isCommenting && !stage.busy) {
            Pins(stage, current, pins, onSelectThread, onMoveThread)
        }
        if (current != null) stage.pointer?.let { LaserDot(current, it.x, it.y) }
        if (showsNavigation) Pagination(stage, onShowBoards)
        AnimatedVisibility(
            hint != null, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            Text(
                hint.orEmpty(),
                Modifier.widthIn(max = 340.dp).background(Penpot.colors.page.copy(alpha = 0.92f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                style = workSans(TextRole.Footnote), color = Penpot.colors.foreground, textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * A board, its fixed layer, its overlays and the hotspots a missed tap flashes, or, [marked]
 * ("Show interactions"), all of them all the time.
 */
@Composable
private fun Viewport(viewport: ViewportState, marked: Boolean) {
    val accent = Penpot.colors.accentTertiary
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = viewport.board.name }
            .graphicsLayer {
                translationX = viewport.shiftX.value * size.width
                translationY = viewport.shiftY.value * size.height
                alpha = viewport.alpha.value
            },
    ) {
        val scale = viewport.scale
        drawBoard(viewport.base, viewport.toScreen(0.0, 0.0), viewport.boardWidth * scale, viewport.boardHeight * scale)
        viewport.fixed?.let { fixed ->
            val offset = viewport.scrollOffset
            drawBoard(fixed, viewport.toScreen(offset.x, offset.y), viewport.boardWidth * scale, viewport.boardHeight * scale)
        }
        if (marked) {
            val offset = viewport.scrollOffset
            for (rect in viewport.hotspots.first) drawMark(viewport, rect, 0.0, 0.0, accent)
            for (rect in viewport.hotspots.second) drawMark(viewport, rect, offset.x, offset.y, accent)
        }
        for (overlay in viewport.overlays) {
            // Penpot's `viewer-overlay-background`: the whole screen, 20 % black.
            if (overlay.dimsBackground) drawRect(Color.Black.copy(alpha = 0.2f * overlay.alpha.value))
            val frame = viewport.displayFrame(overlay)
            val origin = viewport.toScreen(frame.x + overlay.dx.value, frame.y + overlay.dy.value)
            drawBoard(overlay.image, origin, frame.width.toFloat() * scale, frame.height.toFloat() * scale, overlay.alpha.value)
            if (marked) {
                for (rect in overlay.hotspots) {
                    drawMark(viewport, rect, frame.x + overlay.dx.value, frame.y + overlay.dy.value, accent, overlay.alpha.value)
                }
            }
        }
        val flash = viewport.flashAlpha.value
        if (flash > 0) {
            for (rect in viewport.flashRects) {
                val topLeft = viewport.toScreen(rect.x - 1, rect.y - 1)
                val size = Size((rect.width + 2).toFloat() * scale, (rect.height + 2).toFloat() * scale)
                drawRect(accent.copy(alpha = 0.2f * flash), topLeft, size)
                drawRect(accent.copy(alpha = flash), topLeft, size, style = Stroke(1.dp.toPx()))
            }
        }
    }
}

/**
 * Penpot's hotspot (`interaction` in `viewer/shapes.cljs`): the shape's box grown by 1,
 * `--color-accent-tertiary` at 20 % with a 1 px line, at ([dx], [dy]) on the board.
 */
private fun DrawScope.drawMark(viewport: ViewportState, rect: Rect, dx: Double, dy: Double, color: Color, alpha: Float = 1f) {
    val topLeft = viewport.toScreen(rect.x - 1 + dx, rect.y - 1 + dy)
    val size = Size((rect.width + 2).toFloat() * viewport.scale, (rect.height + 2).toFloat() * viewport.scale)
    drawRect(color.copy(alpha = 0.2f * alpha), topLeft, size)
    drawRect(color.copy(alpha = alpha), topLeft, size, style = Stroke(1.dp.toPx()))
}

private fun DrawScope.drawBoard(image: ImageBitmap, origin: Offset, width: Float, height: Float, alpha: Float = 1f) {
    if (width <= 0 || height <= 0) return
    drawImage(
        image,
        dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
        dstSize = IntSize(max(1, width.roundToInt()), max(1, height.roundToInt())),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

private enum class GestureMode { Pending, Pan, Transform, Pointing, Done }

/** What the gesture loop needs from the composition. */
private class GestureEnvironment(
    val haptics: HapticFeedback,
    val scope: CoroutineScope,
    val swipeVelocity: Float,
    val isFullScreen: () -> Boolean,
    val onExitFullScreen: () -> Unit,
) {
    var fling: Job? = null
}

/**
 * Taps, scrolling, pinching, swipes and the laser pointer on the board shown, in one
 * gesture loop, so they never fight each other.
 */
private fun Modifier.stageGestures(stage: PrototypeStage, environment: GestureEnvironment): Modifier {
    val haptics = environment.haptics
    val swipeVelocity = environment.swipeVelocity
    return pointerInput(stage) {
        val decay = androidx.compose.animation.splineBasedDecay<Offset>(this)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            environment.fling?.cancel()
            val viewport = stage.current
            if (viewport == null) {
                do {
                    val event = awaitPointerEvent()
                } while (event.changes.any { it.pressed })
                return@awaitEachGesture
            }
            val slop = viewConfiguration.touchSlop
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var mode = GestureMode.Pending
            var travel = Offset.Zero
            var position = down.position
            var time = down.uptimeMillis
            val longPressAt = down.uptimeMillis + 350
            var twoFingersSince = -1L
            var twoFingerTravel = 0f
            while (true) {
                val timeout = when {
                    mode == GestureMode.Pending && !stage.isCommenting -> longPressAt - time
                    twoFingersSince >= 0 && environment.isFullScreen() -> twoFingersSince + 2000 - time
                    else -> null
                }
                val event = if (timeout != null) withTimeoutOrNull(max(1L, timeout)) { awaitPointerEvent() } else awaitPointerEvent()
                if (event == null) {
                    if (mode == GestureMode.Pending) {
                        // A touch and hold: the finger points from now on, neither scrolling nor tapping.
                        mode = GestureMode.Pointing
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        stage.pointer = viewport.toBoard(position)
                        time = longPressAt
                    } else {
                        twoFingersSince = -1
                        mode = GestureMode.Done
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        environment.onExitFullScreen()
                    }
                    continue
                }
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                time = event.changes.maxOf { it.uptimeMillis }
                position = pressed.first().position
                tracker.addPosition(pressed.first().uptimeMillis, position)
                if (pressed.size >= 2) {
                    if (twoFingersSince < 0 && mode != GestureMode.Done) {
                        twoFingersSince = time
                        twoFingerTravel = 0f
                    }
                    if (mode == GestureMode.Pending || mode == GestureMode.Pan) mode = GestureMode.Transform
                } else {
                    twoFingersSince = -1
                }
                when (mode) {
                    GestureMode.Pending -> {
                        travel += event.calculatePan()
                        if (travel.getDistance() > slop) mode = GestureMode.Pan
                    }
                    GestureMode.Pan -> {
                        if (stage.current === viewport) viewport.scrollBy(-event.calculatePan())
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    GestureMode.Transform -> {
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val centroid = event.calculateCentroid()
                        if (stage.current === viewport && centroid != Offset.Unspecified) {
                            viewport.zoomBy(zoom, centroid)
                            viewport.scrollBy(-pan)
                        }
                        twoFingerTravel += pan.getDistance() + abs(zoom - 1) * 200
                        if (twoFingerTravel > slop * 2) twoFingersSince = -1
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    GestureMode.Pointing -> {
                        if (stage.current === viewport) stage.pointer = viewport.toBoard(position)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                    GestureMode.Done -> Unit
                }
            }
            when (mode) {
                GestureMode.Pending -> if (time - down.uptimeMillis < 500) stage.tap(viewport.toBoard(down.position), viewport)
                GestureMode.Pan -> {
                    val velocity = tracker.calculateVelocity()
                    val sideways = abs(velocity.x) > abs(velocity.y) * 1.5f && abs(velocity.x) > swipeVelocity
                    if (sideways && viewport.fitsAcross && stage.current === viewport) {
                        stage.swipe(towardsLeft = velocity.x < 0)
                    } else {
                        environment.fling = environment.scope.launch {
                            val animation = Animatable(Offset.Zero, Offset.VectorConverter)
                            var last = Offset.Zero
                            animation.animateDecay(Offset(-velocity.x, -velocity.y), decay) {
                                viewport.scrollBy(value - last)
                                last = value
                            }
                        }
                    }
                }
                GestureMode.Pointing -> stage.pointer = null
                else -> Unit
            }
        }
    }
}

/** A mouse's wheel scrolls the board on screen; with Ctrl it zooms. */
private fun Modifier.stageWheel(stage: PrototypeStage): Modifier = mouseWheel(stage, onPan = { distance ->
    stage.current?.scrollBy(-distance)
    true
}, onZoom = { factor, at -> stage.current?.zoomBy(factor, at) })

/** The board's threads as pins; touch and hold moves one, the drop point picks its board. */
@Composable
private fun Pins(
    stage: PrototypeStage,
    viewport: ViewportState,
    pins: List<CommentThread>,
    onSelectThread: (CommentThread) -> Unit,
    onMoveThread: (CommentThread, Point, String) -> Unit,
) {
    val model = stage.model ?: return
    val board = viewport.board
    for (thread in pins) {
        val position = thread.position ?: continue
        if (!PinMath.isOn(thread, board, model.rootBoardIDs)) continue
        key(thread.id) {
            MovableCommentPin(
                thread,
                center = { viewport.toScreen(position.x - board.selrect.x, position.y - board.selrect.y) },
                onTap = { onSelectThread(thread) },
                onDrop = { dropped ->
                    val point = viewport.toBoard(dropped)
                    if (Rect(0.0, 0.0, board.selrect.width, board.selrect.height).contains(point)) {
                        onMoveThread(thread, Point(point.x + board.selrect.x, point.y + board.selrect.y), board.id)
                    }
                },
            )
        }
    }
}

/** The laser pointer's dot: red with a glow and a white rim, plain on any design. */
@Composable
private fun LaserDot(viewport: ViewportState, x: Double, y: Double) {
    val minimum = with(LocalDensity.current) { 16.dp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        // About a 40th of the screen: under the finger on the phone, plain on a big screen.
        val radius = max(minimum, min(size.width, size.height) / 40) / 2
        val center = viewport.toScreen(x, y)
        val red = Color(0xFFFF2B21)
        drawCircle(red.copy(alpha = 0.25f), radius * 2.2f, center)
        drawCircle(red.copy(alpha = 0.4f), radius * 1.5f, center)
        drawCircle(red, radius, center)
        drawCircle(Color.White.copy(alpha = 0.9f), radius, center, style = Stroke(1.5.dp.toPx()))
    }
}

/**
 * Penpot's pagination: the previous and next board at the sides, and at the bottom a button
 * back to the first board beside the counter, which opens the page's boards. Penpot's sizes
 * (32×64 side buttons, 28×32 and 64×32 at the bottom, 8 from the edges) at 1.2× for touch.
 * No previous button on the first board, no next one on the last, none on a board that
 * isn't in the viewer's list (hidden in it, reached by a link).
 */
@Composable
private fun BoxScope.Pagination(stage: PrototypeStage, onShowBoards: () -> Unit) {
    val model = stage.model ?: return
    val current = stage.current ?: return
    val boards = model.viewerBoards
    if (boards.isEmpty()) return
    val index = boards.indexOf(current.board.id)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.matchParentSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(8.dp),
    ) {
        if (index > 0) {
            NavigationButton(if (rtl) AppIcon.ChevronRight else AppIcon.ChevronLeft, stringResource(R.string.previous),
                Modifier.align(Alignment.CenterStart).size(38.dp, 76.dp)) { stage.step(-1) }
        }
        if (index >= 0 && index + 1 < boards.size) {
            NavigationButton(if (rtl) AppIcon.ChevronLeft else AppIcon.ChevronRight, stringResource(R.string.next),
                Modifier.align(Alignment.CenterEnd).size(38.dp, 76.dp)) { stage.step(1) }
        }
        BottomBar(
            Modifier.align(Alignment.BottomStart),
            firstButton = {
                NavigationButton(AppIcon.Restore, stringResource(R.string.go_to_the_first_board),
                    Modifier.size(34.dp, 38.dp)) { stage.goToFirstBoard() }
            },
            flowMenu = { if (model.flows.isNotEmpty()) FlowMenu(stage, model.flows) else Spacer(Modifier) },
            counter = {
                if (index >= 0) {
                    val format = NumberFormat.getIntegerInstance()
                    Box(
                        Modifier.height(38.dp).widthIn(min = 76.dp)
                            .background(Penpot.colors.page, RoundedCornerShape(8.dp))
                            .clickable(onClick = onShowBoards)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${format.format(index + 1)} / ${format.format(boards.size)}",
                            style = workSans(TextRole.Footnote), color = Penpot.colors.foregroundSecondary)
                    }
                } else {
                    Spacer(Modifier)
                }
            },
        )
    }
}

/**
 * The bottom row: the first board's button at the start, the counter, the flow menu at the end
 * (the loading pencil then sits above it). The counter is centred, and moves towards the first
 * board's button where the flow's name needs the room; the name ends in an ellipsis only where
 * even that isn't enough. Where not even the menu's icons fit, the player's ⋮ menu has the flows.
 */
@Composable
private fun BottomBar(
    modifier: Modifier,
    firstButton: @Composable () -> Unit,
    flowMenu: @Composable () -> Unit,
    counter: @Composable () -> Unit,
) {
    Layout(contents = listOf(firstButton, flowMenu, counter), modifier = modifier.fillMaxWidth().height(38.dp)) {
            (first, flow, count), constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val loose = Constraints(maxWidth = width, maxHeight = constraints.maxHeight)
        val firstPlaceable = first.first().measure(loose)
        val counterPlaceable = count.first().measure(loose)
        val counterMinimum = firstPlaceable.width + gap
        val room = width - counterMinimum - counterPlaceable.width - gap
        val flowPlaceable = flow.first().takeIf { room >= FlowMenuMinimum.roundToPx() }
            ?.measure(Constraints(maxWidth = room, maxHeight = constraints.maxHeight))
            ?.takeIf { it.width > 0 }
        val centred = (width - counterPlaceable.width) / 2
        val counterStart = flowPlaceable?.let { min(centred, width - it.width - gap - counterPlaceable.width) } ?: centred
        layout(width, constraints.maxHeight) {
            firstPlaceable.placeRelative(0, 0)
            flowPlaceable?.placeRelative(width - flowPlaceable.width, 0)
            counterPlaceable.placeRelative(counterStart, 0)
        }
    }
}

/** The flow menu's two icons and the room around them. */
private val FlowMenuMinimum = 10.dp * 2 + 14.dp * 2 + 6.dp

/**
 * Penpot's flow menu (`flows-menu*` in the view mode's header): its play icon, the name of the
 * flow playing and the dropdown arrow, styled like the navigation buttons beside it. A tap lists
 * the page's flows, the one playing ticked.
 */
@Composable
private fun FlowMenu(stage: PrototypeStage, flows: List<PrototypeFlow>) {
    var open by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val current = flows.firstOrNull { it.id != null && it.id == stage.currentFlowID }
    val tint = if (pressed) Penpot.colors.accent else Penpot.colors.foregroundSecondary
    val label = stringResource(R.string.flow_starts)
    Box {
        Row(
            Modifier.height(38.dp)
                .background(Penpot.colors.page, RoundedCornerShape(8.dp))
                .border(1.dp, Penpot.colors.surface, RoundedCornerShape(8.dp))
                .clickable(interaction, indication = null) { open = true }
                .semantics {
                    contentDescription = label
                    current?.name?.let { stateDescription = it }
                }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PenpotIcon(AppIcon.Play, null, size = 14.dp, tint = tint)
            val name = current?.name
            if (!name.isNullOrEmpty()) {
                Text(name, Modifier.weight(1f, fill = false), style = workSans(TextRole.Footnote),
                    color = Penpot.colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PenpotIcon(AppIcon.ChevronDown, null, size = 14.dp, tint = tint)
        }
        DropdownMenu(open, { open = false }, containerColor = Penpot.colors.surface) {
            for (flow in flows) {
                MenuItem(flow.name.orEmpty(), null, { open = false; stage.start(flow) },
                    checked = flow.id != null && flow.id == current?.id)
            }
        }
    }
}

/** Penpot's secondary icon button: the page's color with a hairline, the accent while pressed. */
@Composable
private fun NavigationButton(icon: AppIcon, label: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .background(Penpot.colors.page, RoundedCornerShape(8.dp))
            .border(1.dp, Penpot.colors.surface, RoundedCornerShape(8.dp))
            .clickable(interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        PenpotIcon(icon, label, size = 18.dp, tint = if (pressed) Penpot.colors.accent else Penpot.colors.foregroundSecondary)
    }
}

/** Shows [hint] for three seconds whenever [trigger] becomes true. */
@Composable
fun rememberStageHint(trigger: Boolean, text: String): String? {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(trigger) {
        if (!trigger) {
            shown = null
            return@LaunchedEffect
        }
        shown = text
        delay(3_000)
        shown = null
    }
    return shown
}
