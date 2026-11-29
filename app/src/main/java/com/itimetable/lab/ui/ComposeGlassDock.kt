package com.itimetable.lab.ui

import android.graphics.RectF
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Compose owns layout, semantics, input and spring animation; the backdrop stays on the GPU. */
internal open class GlassTabBar(private val owner: MainActivity) : GlassPanel(owner, owner.glassScene, 28) {
    private var selected by mutableIntStateOf(0)
    private var animate by mutableStateOf(false)
    private var selectionRequest by mutableIntStateOf(0)
    private var dark by mutableStateOf(owner.darkTheme())
    // Tab units keep the one source of position stable across density/width changes.
    private val position = Animatable(0f)
    private var userMotion = false
    private var lastTickAt = 0L
    val visualPosition get() = position.value
    val highlightedIndex get() = position.value.roundToInt().coerceIn(0, glassTabs.lastIndex)

    init {
        tag = "liquid_navigation"
        clipChildren = false
        clipsContentToShape = false
        pressFeedbackEnabled = false
        onToneChanged = { dark = it }
        addView(ComposeView(owner).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { Dock() }
        }, LayoutParams(-1, -1))
    }

    fun select(index: Int, animate: Boolean = true) {
        // Reattaching the dock while rendering a page must not restart its animation.
        if (selected == index && (animate || position.value == index.toFloat())) return
        userMotion = false
        this.animate = animate && !scene.reducedMotion
        selected = index
        selectionRequest++
    }

    private fun navigationTick(click: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTickAt < 60) return
        lastTickAt = now
        if (click) performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) else selectionTick()
    }

    private fun activate(index: Int, fromDrag: Boolean = false) {
        userMotion = fromDrag
        if (!fromDrag) navigationTick(click = true)
        animate = !scene.reducedMotion
        selected = index
        selectionRequest++ // Also snap back when a drag ends over the original tab.
        owner.openGlassTab(glassTabs[index].destination)
    }

    @Composable
    private fun Dock() {
        val scope = rememberCoroutineScope()
        var holding by remember { mutableStateOf(false) }
        var dragSpeed by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(selectionRequest, holding) {
            if (holding) return@LaunchedEffect
            dragSpeed = 0f
            val target = selected.toFloat()
            if (!animate || scene.reducedMotion) position.snapTo(target)
            else position.animateTo(target, spring(dampingRatio = .68f, stiffness = 380f))
        }
        LaunchedEffect(Unit) {
            snapshotFlow { highlightedIndex }.drop(1).collect {
                if (userMotion) navigationTick()
            }
        }
        // Capture the value here so both semantics modifiers and icon content recompose together.
        val current = remember { derivedStateOf { highlightedIndex } }.value
        val ink = if (dark) Color(0xfff8f9fc) else Color(0xff111318)
        val muted = if (dark) Color(0xffc4cad6) else Color(0xff4b5059)
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                holding = true
                userMotion = false
                // Freeze an in-flight spring as soon as the finger grabs the dock.
                var lastSnap: Job? = scope.launch(start = CoroutineStart.UNDISPATCHED) { position.stop() }
                val cell = size.width / glassTabs.size.toFloat()
                var localTarget = position.value
                var lastX = down.position.x
                var pointer = down.id
                val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                fun followFinger(change: PointerInputChange) {
                    userMotion = true
                    if (pointer != change.id) {
                        pointer = change.id
                        lastX = change.previousPosition.x
                        velocity.resetTracking()
                    }
                    localTarget = (localTarget + (change.position.x - lastX) / cell).coerceIn(0f, glassTabs.lastIndex.toFloat())
                    lastX = change.position.x
                    velocity.addPosition(change.uptimeMillis, change.position)
                    dragSpeed = velocity.calculateVelocity().x / cell
                    change.consume()
                    // Absolute accumulated pointer position: no queued reads, spring or lost deltas.
                    val target = localTarget
                    lastSnap?.cancel()
                    lastSnap = scope.launch(start = CoroutineStart.UNDISPATCHED) { position.snapTo(target) }
                }
                var handedOff = false
                try {
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> followFinger(change) }
                    val released = drag != null && horizontalDrag(drag.id) { followFinger(it) }
                    handedOff = true
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        lastSnap?.join()
                        holding = false
                        if (released) activate(localTarget.roundToInt().coerceIn(0, glassTabs.lastIndex), fromDrag = true)
                    }
                } finally {
                    if (!handedOff) holding = false
                }
            }
        }) {
            Canvas(Modifier.fillMaxSize()) {
                val cell = size.width / 4f
                val speed = if (holding) dragSpeed else position.velocity
                val stretch = if (scene.reducedMotion) 0f else (abs(speed) * .012f).coerceAtMost(.15f)
                val pillWidth = cell * (1f + stretch) - 2.dp.toPx()
                val pillHeight = size.height + 4.dp.toPx() - stretch * 12.dp.toPx()
                val x = (position.value + .5f) * cell - pillWidth / 2
                val y = (size.height - pillHeight) / 2
                val bounds = RectF(x, y, x + pillWidth, y + pillHeight)
                val optical = if (scene.effectsEnabled && !scene.reducedTransparency) {
                    var drawn = false
                    drawIntoCanvas { drawn = scene.drawDockLens(this@GlassTabBar, it.nativeCanvas, bounds, speed) }
                    drawn
                } else false
                if (!optical) drawRoundRect(
                    Brush.verticalGradient(listOf(if (dark) Color(0x70727d8d) else Color(0x302d3440), if (dark) Color(0x45606b7e) else Color(0x152d3440))),
                    Offset(x, y), Size(pillWidth, pillHeight), CornerRadius(pillHeight / 2),
                )
                val rim = Brush.linearGradient(
                    listOf(Color(0xbaffffff), Color(0x40aeefff), Color(0x12ffffff), Color(0x46c4a5ff), Color(0x70ffe6c3), Color(0xaaffffff)),
                    Offset(x + speed * .3f, y), Offset(x + pillWidth, y + pillHeight),
                )
                drawRoundRect(rim, Offset(x + .5.dp.toPx(), y + .5.dp.toPx()), Size(pillWidth - 1.dp.toPx(), pillHeight - 1.dp.toPx()), CornerRadius(pillHeight / 2), style = Stroke(.8.dp.toPx()))
            }
            Row(Modifier.fillMaxSize()) {
                glassTabs.forEachIndexed { index, tab ->
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {
                            contentDescription = owner.tr(tab.description)
                            role = Role.Tab
                            this.selected = current == index
                        }.clickable(interactionSource = interaction, indication = null) { activate(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        DockIcon(index, current == index, if (current == index) ink else muted)
                        Spacer(Modifier.height(2.dp))
                        BasicText(owner.tr(tab.label), style = TextStyle(color = if (current == index) ink else muted, fontSize = 10.sp, fontWeight = if (current == index) FontWeight.Bold else FontWeight.Normal))
                    }
                }
            }
        }
    }
}

@Composable
private fun DockIcon(index: Int, filled: Boolean, ink: Color) {
    Canvas(Modifier.size(22.dp)) {
        val scale = size.width / 24f
        with(drawContext.canvas) {
            save()
            scale(scale, scale)
            val stroke = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val knockout = if (ink.luminance() > .5f) Color(0xff303642) else Color(0xfff4f5f8)
            when (index) {
                3 -> {
                    val gear = Path().apply {
                        for (i in 0 until 32) {
                            val angle = (i * Math.PI / 16 - Math.PI / 2).toFloat()
                            val radius = if (i % 4 in 1..2) 10f else 8.2f
                            val x = 12 + cos(angle) * radius
                            val y = 12 + sin(angle) * radius
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                        if (filled) { fillType = PathFillType.EvenOdd; addOval(Rect(8.6f, 8.6f, 15.4f, 15.4f)) }
                    }
                    drawPath(gear, ink, style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else stroke)
                    if (!filled) drawCircle(ink, 3.4f, Offset(12f, 12f), style = stroke)
                }
                1 -> {
                    if (filled) drawRoundRect(ink, Offset(3f, 3f), Size(18f, 18f), CornerRadius(4f))
                    val color = if (filled) knockout else ink
                    drawLine(color, Offset(12f, 4.5f), Offset(12f, 15f), 1.7f, StrokeCap.Round)
                    drawPath(Path().apply { moveTo(7.5f, 11f); lineTo(12f, 15.5f); lineTo(16.5f, 11f) }, color, style = stroke)
                    drawPath(Path().apply { moveTo(4f, 16f); lineTo(4f, 20f); lineTo(20f, 20f); lineTo(20f, 16f) }, color, style = stroke)
                }
                else -> {
                    drawRoundRect(ink, Offset(3f, 4f), Size(18f, 17f), CornerRadius(3f), style = if (filled) androidx.compose.ui.graphics.drawscope.Fill else stroke)
                    val color = if (filled) knockout else ink
                    drawLine(ink, Offset(8f, 2f), Offset(8f, 6f), 1.5f, StrokeCap.Round)
                    drawLine(ink, Offset(16f, 2f), Offset(16f, 6f), 1.5f, StrokeCap.Round)
                    drawLine(color, Offset(4f, 9f), Offset(20f, 9f), 1.5f)
                    if (index == 0) {
                        for (row in 0..1) for (col in 0..2) drawRoundRect(color, Offset(6f + col * 4.5f, 12f + row * 4f), Size(2.2f, 2.2f), CornerRadius(.4f))
                    } else {
                        drawLine(color, Offset(7f, 13f), Offset(17f, 13f), 1.5f, StrokeCap.Round)
                        drawLine(color, Offset(7f, 17f), Offset(13f, 17f), 1.5f, StrokeCap.Round)
                    }
                }
            }
            restore()
        }
    }
}
