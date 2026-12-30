package app.shoegaze.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.DragInteraction
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.camera.Abilities
import app.shoegaze.camera.CameraRig
import app.shoegaze.camera.Flash
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Pro
import app.shoegaze.camera.Shape
import app.shoegaze.camera.Sweep
import app.shoegaze.data.Grid
import app.shoegaze.data.Settings
import app.shoegaze.data.Shot
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.Look
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.lookOf
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Taking two pictures on one frame: off, waiting for the first, or lining up the second over it. */
enum class Twice { Off, First, Second }

/** Something a QR code in view would do. */
data class Found(val label: String, val text: String)

data class CameraState(
    val lens: app.shoegaze.camera.Lens? = null,
    val recipe: Recipe = Recipe(look = "shoegaze"), val mode: Mode = Mode.Photo, val flash: Flash = Flash.Off, val timer: Int = 0, val shape: Shape = Shape.Classic,
    val brightness: Float = 0f, val counting: Int = 0, val shooting: Boolean = false, val bursting: Int = 0,
    val permitted: Boolean = true, val last: Shot? = null, val developing: Boolean = false, val zoom: Float = 1f,
    val front: Boolean = false, val recording: Boolean = false, val paused: Boolean = false, val sweeping: Boolean = false, val twice: Twice = Twice.Off,
    /** How much the background blurs in a portrait. */ val depth: Float = 0.5f,
    /** How many times faster a time-lapse runs. */ val lapse: Int = 30,
    /** Why there's nothing to see. */ val trouble: String? = null,
    val pro: Pro = Pro(), val can: Abilities = Abilities(), val settings: Settings = Settings(), val found: Found? = null,
    /** The screen itself is the flash, for the front camera. */ val glow: Boolean = false,
    /** Another app asked for one picture (or film) and is waiting for it. */ val asked: Boolean = false, val smallVideo: Boolean = false,
) {
    val busy get() = recording || sweeping
    val modes get() = Mode.entries.filter { can.allows(it, front) }
    /** Only flashes this camera has. The front one can use the screen. */
    val flashes get() = when { mode == Mode.Pano -> listOf(Flash.Off); mode.films -> if (can.light) listOf(Flash.Off, Flash.Torch) else listOf(Flash.Off); can.light -> Flash.entries; front -> listOf(Flash.Off, Flash.On); else -> listOf(Flash.Off) }
    /** Panoramas are as tall as the picture gets. */
    val framed get() = if (mode == Mode.Pano) Shape.Classic else shape
}

/** Readings that change many times a second. Only the drawings that use them are redone. */
class Meters {
    var activeId by mutableStateOf<String?>(null)
    var aperture by mutableStateOf<Float?>(null)
    var tones by mutableStateOf<FloatArray?>(null)
    /** How far the phone leans, in degrees. */
    var tilt by mutableFloatStateOf(0f)
    /** Which way up it's being held, as degrees an icon has to turn to stay upright. */
    var turn by mutableIntStateOf(0)
    var seconds by mutableFloatStateOf(0f)
    var iso by mutableIntStateOf(100)
    var shutter by mutableLongStateOf(10_000_000L)
    var swept by mutableFloatStateOf(0f)
    var hint by mutableStateOf(Sweep.Hint.Start)
}

class CameraActions(
    val set: (CameraState) -> Unit = {}, val shoot: () -> Unit = {}, val burst: (Boolean) -> Unit = {}, val roll: () -> Unit = {},
    val focus: (Float, Float, Boolean) -> Unit = { _, _, _ -> }, val zoom: (Float) -> Unit = {}, val allow: () -> Unit = {},
    val settings: () -> Unit = {}, val code: (Found) -> Unit = {}, val star: (Look) -> Unit = {}, val surprise: () -> Unit = {},
    val pause: () -> Unit = {}, val snap: () -> Unit = {}, val preview: (Recipe?) -> Unit = {}, val previewShape: (Shape?) -> Unit = {}, val design: () -> Unit = {},
)

private enum class Slot { Looks, Tune, Manual }
private enum class Drop { Flash, Timer, Shape, Output, Tools }
private val DECK = 76.dp
private val SLOT get() = 128.dp
private val MODES get() = 50.dp
private val SHUTTER get() = 106.dp
private val TOP = 56.dp

@Composable
fun CameraScreen(data: EngineData, looks: List<Look>, s: CameraState, a: CameraActions, meters: Meters = remember { Meters() }, stars: Set<String> = emptySet(), choosing: Boolean = false, onChoosing: (Boolean) -> Unit = {}, viewfinder: @Composable (Modifier) -> Unit) {
    val now by rememberUpdatedState(s)
    var slot by remember { mutableStateOf(Slot.Looks) }
    var meter by remember { mutableStateOf("ev") }
    var drop by remember { mutableStateOf<Drop?>(null) }
    val drag = remember { QuickDrag() }
    val proposed = if (drop == Drop.Shape) Shape.entries.getOrNull(drag.over) else null
    val frame = proposed?.let { s.copy(shape = it) } ?: s
    LaunchedEffect(proposed) { a.previewShape(proposed) }
    DisposableEffect(Unit) { onDispose { a.previewShape(null) } }
    val tools = drop == Drop.Tools
    val setTools: (Boolean) -> Unit = { open -> drop = if (open) Drop.Tools else null }
    val trayOpacity by animateFloatAsState(if (tools) 0f else 1f, tween(105), label = "covered controls")
    androidx.activity.compose.BackHandler(!choosing && !s.busy && (drop != null || slot != Slot.Looks)) {
        if (drop != null) drop = null else slot = Slot.Looks
    }
    val order = remember(looks) { (listOf("mine") + data.categories.map { it.first }).flatMap { id -> looks.filter { it.cat == id } } }
    LaunchedEffect(s.mode, s.busy, s.counting > 0, s.shooting) {
        drop = null
        if (s.mode == Mode.Pano && slot == Slot.Manual) slot = Slot.Looks
    }
    val turn = remember { Animatable(meters.turn.toFloat()) }
    LaunchedEffect(meters.turn) { val by = ((meters.turn - turn.value) % 360 + 540) % 360 - 180; turn.animateTo(turn.value + by, spring(0.7f, 260f)) }
    CompositionLocalProvider(LocalTurn provides turn.value) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Panel.Black)) {
            val sideways = abs(meters.turn) == 90
            val sideZoom = sideways && (!s.settings.readings || s.can.iso == null || s.can.shutter == null || s.mode == Mode.Pano) &&
                slot == Slot.Looks && !s.busy
            val bars = WindowInsets.safeDrawing.asPaddingValues(); val top = bars.calculateTopPadding() + TOP; val foot = bars.calculateBottomPadding() + DECK + MODES + SHUTTER
            // Slide the meter over the frame without changing the camera crop.
            val tray by animateDpAsState(if (slot == Slot.Looks || s.busy || sideways) DECK else SLOT,
                spring(0.9f, 520f), label = "control height")
            val covered = (tray - DECK).coerceAtLeast(0.dp)
            // Frames that fit sit between the controls. Taller ones run on underneath them, at full width.
            val room = (maxHeight - top - foot).coerceAtLeast(0.dp); val ideal = maxWidth / frame.framed.aspect; val tallest = maxHeight; val fits = ideal <= room + 24.dp
            val h by animateDpAsState(if (fits) minOf(ideal, room) else minOf(ideal, tallest), spring(0.85f, 420f), label = "frame")
            val y by animateDpAsState(if (fits) top + (room - minOf(ideal, room)) / 2 else if (ideal > tallest - top) 0.dp else top, spring(0.85f, 420f), label = "frame")
            val shown = if (choosing) Modifier.clearAndSetSemantics {} else Modifier // out of a screen reader's way while the picker covers it
            Box((if (tools) Modifier.clearAndSetSemantics {} else shown).offset(y = y).fillMaxWidth().height(h), contentAlignment = Alignment.Center) {
                Finder(data, frame, a, meters, choosing, !sideways && slot == Slot.Looks && drop == null, { id -> meter = id; slot = Slot.Manual }, tools || sideZoom || drop == Drop.Output, (y + h - (tallest - foot - covered)).coerceAtLeast(0.dp), if (y < top) top - y else 0.dp, { by ->
                    val i = order.indexOfFirst { it.id == now.recipe.look }
                    if (order.isNotEmpty()) a.set(now.copy(recipe = now.recipe.load(order[(i + by + order.size) % order.size])))
                }, { drop = null }, viewfinder)
                if (!choosing && drop == null && !s.busy && s.counting == 0 && s.permitted) {
                    Box(Modifier.fillMaxSize().padding(top = (top - y).coerceAtLeast(0.dp),
                        bottom = (y + h - (tallest - foot - covered)).coerceAtLeast(0.dp))
                        .then(if (sideways) Modifier.turned(meters.turn) else Modifier)) {
                        CaptureBadge(s, meters, Modifier.align(Alignment.TopEnd).padding(end = 8.dp)) {
                            drop = Drop.Output
                        }
                    }
                }
            }
            if (!choosing) {
                val veil = if (fits || slot != Slot.Looks || sideways) {
                    Brush.verticalGradient(listOf(Panel.Black, Panel.Black))
                } else Brush.verticalGradient(0f to Color.Black.copy(alpha = .52f),
                    .42f to Color.Black.copy(alpha = .71f), 1f to Color.Black.copy(alpha = .9f))
                TopKeys(frame, meters, drop, slot, drag, { drop = it }, { drop = null; meter = "ev"; slot = if (slot == Slot.Manual) Slot.Looks else Slot.Manual }, a,
                    shown.align(Alignment.TopCenter).background(if (y < top) Panel.Black.copy(alpha = 0.4f) else Color.Transparent).padding(top = bars.calculateTopPadding()))
                Drops(s, drop?.takeUnless { it == Drop.Tools }, drag, a, { drop = null }, meters.turn,
                    Modifier.align(Alignment.TopCenter).padding(top = top).heightIn(max = (room - covered).coerceAtLeast(0.dp)))

                val deck = shown.align(Alignment.BottomCenter).fillMaxWidth().background(veil).padding(bottom = bars.calculateBottomPadding())
                val browse = { drop = null; slot = Slot.Looks; onChoosing(true) }
                val tune = { drop = null; slot = if (slot == Slot.Tune) Slot.Looks else Slot.Tune }
                val manual: (String) -> Unit = { id -> meter = id; drop = null; slot = Slot.Manual }
                if (sideways) {
                    CompositionLocalProvider(LocalTurn provides 0f) {
                        LandscapeDeck(data, s, a, meters, slot, meter, browse, tune, manual, { slot = Slot.Looks }, tools, setTools,
                            deck.height(DECK + MODES + SHUTTER).turned(meters.turn))
                    }
                } else Column(deck) {
                    Box(Modifier.height(tray).fillMaxWidth().clipToBounds()
                        .graphicsLayer { alpha = trayOpacity }
                        .then(if (tools) Modifier.clearAndSetSemantics {} else Modifier)) {
                        if (!s.busy) AnimatedContent(slot, transitionSpec = {
                            (fadeIn(tween(160)) + slideInVertically(spring(0.9f, 700f)) { it / 6 }) togetherWith fadeOut(tween(90))
                        }, label = "slot") { at ->
                            when (at) {
                                Slot.Looks -> LookLine(data, s, s.recipe.look in stars, tune, browse, a.star)
                                Slot.Tune -> Tune(data, s, a) { slot = Slot.Looks }
                                Slot.Manual -> Manual(s, a, meters, meter)
                            }
                        } else Riding(s, meters)
                    }
                    ModeStrip(s, a, tools, setTools)
                    ShutterRow(s, a)
                }
                // Leave the shutter and mode strip available while the tools are open.
                AnimatedVisibility(tools, Modifier.align(Alignment.BottomCenter)
                    .padding(top = top, bottom = if (sideways) foot else foot - DECK)
                    .fillMaxSize(), enter = fadeIn(tween(140)) + slideInVertically(spring(.84f, 520f)) { it / 5 },
                    exit = fadeOut(tween(110)) + slideOutVertically(tween(140)) { it / 6 }) {
                    CompositionLocalProvider(LocalTurn provides 0f) {
                        ToolWheel(s, a, { drop = null }, Modifier.fillMaxSize()
                            .then(if (sideways) Modifier.turned(meters.turn) else Modifier))
                    }
                }
            }
            AnimatedVisibility(choosing, enter = fadeIn(tween(170)), exit = fadeOut(tween(130))) {
                LookPicker(data, looks, s.recipe, stars, a.star, a.preview, turn = meters.turn) { chosen ->
                    if (chosen != null) a.set(now.copy(recipe = chosen))
                    onChoosing(false)
                }
            }
            if (s.glow) Box(Modifier.fillMaxSize().background(Color(0xFFFFF6EC)))
        }
    }
}

fun clock(s: Float) = "%d:%02d".format(java.util.Locale.ROOT, s.toInt() / 60, s.toInt() % 60)

private fun flashIcon(f: Flash) = when (f) { Flash.Off -> Glyphs.BoltOff; Flash.Torch -> Glyphs.Light; else -> Glyphs.Bolt }

@Composable
private fun TopKeys(s: CameraState, m: Meters, drop: Drop?, slot: Slot, drag: QuickDrag, show: (Drop?) -> Unit, onManual: () -> Unit, a: CameraActions, modifier: Modifier) {
    val accent = LocalAccent.current
    fun onDrop(which: Drop) = show(if (drop == which) null else which)
    Box(modifier.fillMaxWidth().height(TOP).onGloballyPositioned { drag.bar = it }, contentAlignment = Alignment.Center) {
        if (s.recording) {
            val beat by rememberInfiniteTransition("rec").animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), androidx.compose.animation.core.RepeatMode.Reverse), "rec")
            val time = clock(m.seconds)
            val sideways = abs(m.turn) == 90
            @Composable fun timer() {
                Box(Modifier.size(9.dp).alpha(if (s.paused) 1f else beat).clip(CircleShape).background(if (s.paused) Panel.Dim else Panel.Red))
                Text(time, style = if (sideways) Type.Label else Type.Reading, maxLines = 1,
                    modifier = Modifier.semantics { contentDescription = "Recorded $time" })
                if (s.paused) Text("Paused", color = Panel.Dim, style = Type.Small, maxLines = 1)
            }
            if (sideways) Column(Modifier.turned(m.turn), Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally) { timer() }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { timer() }
        } else if (!s.sweeping) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            PullKey(Drop.Flash, drag, s, a, show, s.flashes.size > 1) {
                Key(flashIcon(s.flash), s.flash.label, { onDrop(Drop.Flash) }, enabled = s.flashes.size > 1, on = drop == Drop.Flash, note = if (s.flash == Flash.Auto) "A" else null, tint = if (s.flash == Flash.Off) toolInk(Glyphs.BoltOff) else accent.colour)
            }
            PullKey(Drop.Timer, drag, s, a, show, true) {
                Key(Glyphs.Timer, if (s.timer == 0) "Timer off" else "Timer ${s.timer} seconds", { onDrop(Drop.Timer) }, on = drop == Drop.Timer, note = if (s.timer == 0) null else "${s.timer}", tint = if (s.timer == 0) Tab.Teal else accent.colour)
            }
            PullKey(Drop.Shape, drag, s, a, show, s.mode != Mode.Pano) {
                ShapeKey(s.framed, abs(m.turn) == 90, drop == Drop.Shape, s.mode != Mode.Pano) { onDrop(Drop.Shape) }
            }
            if (s.mode == Mode.Photo && s.twice == Twice.Off && !s.asked) s.settings.motion.let { on -> Key(Glyphs.Motion, if (on) "Motion photo on" else "Motion photo off", { a.set(s.copy(settings = s.settings.copy(motion = !on))) }, tint = if (on) accent.colour else toolInk(Glyphs.Motion)) }
            if (slot == Slot.Manual || s.can.iso != null || s.can.focus || s.can.whites.size > 1) Key(Glyphs.Dial, if (slot == Slot.Manual) "Close manual controls" else "Manual controls", onManual, on = slot == Slot.Manual, tint = if (s.pro.touched) accent.colour else Panel.Ice)
            ToolsKey(drop == Drop.Tools, a.design) { onDrop(Drop.Tools) }
        }
    }
}

@Composable
private fun ShapeKey(shape: Shape, sideways: Boolean, open: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (open) LocalAccent.current.colour else Panel.Ink
    Row(Modifier.height(48.dp).widthIn(min = 48.dp).clip(PillShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.32f).padding(horizontal = 6.dp).semantics { contentDescription = "Photo shape ${shape.labelFor(sideways)}" },
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Box(Modifier.rotate(if (sideways) 0f else LocalTurn.current)) { Outline(shape.aspect, ink) }; Text(shape.labelFor(sideways), Modifier.rotate(LocalTurn.current), color = ink, style = Type.Small) }
}

/** A little frame in the right proportions. Quicker to read than the numbers. */
@Composable
private fun Outline(aspect: Float, ink: Color) = Canvas(Modifier.size(18.dp)) {
    val h = size.height; val w = maxOf(h * aspect, 6.dp.toPx()); drawRoundRect(ink, Offset((size.width - w) / 2, 0f), Size(w, h), CornerRadius(2.dp.toPx()), Stroke(1.5.dp.toPx()))
}

/** The same choices back a tap menu and a single pull from the camera's top edge. */
private class QuickChoice(val name: String, val detail: String, val active: Boolean, val apply: () -> Unit)

private val TIMER_STOPS = listOf(0, 2, 3, 5, 10)

private fun choices(kind: Drop, s: CameraState, a: CameraActions): List<QuickChoice> = when (kind) {
    Drop.Flash -> s.flashes.map { f ->
        QuickChoice(if (f == Flash.Torch) "Torch" else f.name, f.label, f == s.flash) { a.set(s.copy(flash = f)) }
    }
    Drop.Timer -> TIMER_STOPS.map { n ->
        QuickChoice(if (n == 0) "Off" else "$n s", if (n == 0) "No delay" else "$n second timer", n == s.timer) {
            a.set(s.copy(timer = n))
        }
    }
    Drop.Shape -> Shape.entries.map { k -> QuickChoice(k.label, k.name_, k == s.shape) { a.set(s.copy(shape = k)) } }
    Drop.Tools, Drop.Output -> emptyList()
}

private class QuickDrag {
    var bar: LayoutCoordinates? = null
    var over by mutableIntStateOf(-1)
}

@Composable
private fun PullKey(kind: Drop, drag: QuickDrag, s: CameraState, a: CameraActions, show: (Drop?) -> Unit,
                    enabled: Boolean = true, content: @Composable () -> Unit) {
    val view = LocalView.current
    var anchor by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val latest by rememberUpdatedState(s)
    val actions by rememberUpdatedState(a)
    val open by rememberUpdatedState(show)
    Box(Modifier.onGloballyPositioned { anchor = it }.pointerInput(kind, enabled) {
        if (!enabled) return@pointerInput
        var active = false
        fun update(p: Offset) {
            val ref = drag.bar?.takeIf { it.isAttached } ?: return
            val child = anchor?.takeIf { it.isAttached } ?: return
            val pos = ref.localPositionOf(child, p)
            val n = when (kind) {
                Drop.Shape -> Shape.entries.size
                Drop.Timer -> TIMER_STOPS.size
                Drop.Flash -> latest.flashes.size
                Drop.Tools, Drop.Output -> return
            }
            val edge = 6.dp.toPx()
            val x = (pos.x - edge) / (ref.size.width - edge * 2)
            val next = if (x >= 0 && x < 1 && pos.y - ref.size.height in 0f..116.dp.toPx()) (x * n).toInt() else -1
            if (next >= 0 && next != drag.over) view.tick()
            drag.over = next
        }
        fun finish(accept: Boolean) {
            if (active) {
                if (accept) choices(kind, latest, actions).getOrNull(drag.over)?.apply?.invoke()
                drag.over = -1
                open(null)
            }
            active = false
        }
        detectDragGestures(onDragCancel = { finish(false) }, onDragEnd = { finish(true) }) { change, _ ->
            change.consume()
            if (!active) { active = true; open(kind) }
            update(change.position)
        }
    }) { content() }
}

@Composable
private fun Drops(s: CameraState, drop: Drop?, drag: QuickDrag, a: CameraActions, close: () -> Unit, turn: Int, modifier: Modifier) {
    val view = LocalView.current
    val accent = LocalAccent.current
    AnimatedContent(drop, modifier, transitionSpec = {
        (fadeIn(tween(110)) + slideInVertically(spring(.85f, 620f)) { -it / 3 }) togetherWith fadeOut(tween(90))
    }, label = "shortcuts") { kind ->
        if (kind == Drop.Output) {
            if (abs(turn) == 90) {
                CompositionLocalProvider(LocalTurn provides 0f) {
                    Box(Modifier.fillMaxSize().turned(turn)) { CapturePanel(s, a, close, sideways = true) }
                }
            } else CapturePanel(s, a, close)
        } else if (kind != null) {
            val slots = choices(kind, s, a)
            val index = if (drag.over >= 0) drag.over else slots.indexOfFirst { it.active }
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(0.dp, 0.dp, 20.dp, 20.dp))
                .background(Color(0xF40E0F13)).pointerInput(Unit) { detectTapGestures { close() } }) {
                Row(Modifier.fillMaxWidth()) {
                    slots.forEachIndexed { i, item ->
                        val scale by animateFloatAsState(if (i == index) 1f else 0f, spring(.74f, 730f), label = "lift")
                        val ink = if (i == index) accent.on else Panel.Ink
                        Box(Modifier.weight(1f).height(66.dp).selectable(item.active, role = Role.RadioButton) {
                            view.tick()
                            item.apply()
                            close()
                        }, contentAlignment = Alignment.Center) {
                            Column(Modifier.fillMaxWidth().padding(2.dp).graphicsLayer {
                                rotationX = -21f * (1 - scale)
                                translationY = (scale - 1f) * 4.dp.toPx()
                            }.height(58.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (i == index) accent.colour else Panel.Raise),
                                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                when (kind) {
                                    Drop.Shape -> Outline(Shape.entries[i].aspect, ink)
                                    Drop.Flash -> Icon(flashIcon(s.flashes[i]), null, Modifier.size(18.dp), tint = ink)
                                    else -> Canvas(Modifier.size(18.dp)) {
                                        drawCircle(ink.copy(.32f), style = Stroke(1.4.dp.toPx()))
                                        drawArc(ink, -90f, 360f * TIMER_STOPS[i] / TIMER_STOPS.last(), false,
                                            style = Stroke(2.dp.toPx()))
                                    }
                                }
                                Text(if (kind == Drop.Shape) Shape.entries[i].labelFor(abs(turn) == 90) else item.name, Modifier.rotate(turn.toFloat()), color = ink, style = Type.Label, maxLines = 1)
                            }
                        }
                    }
                }
                Text(slots.getOrNull(index)?.detail.orEmpty(), Modifier.align(Alignment.CenterHorizontally)
                    .padding(bottom = 9.dp), color = Panel.Dim, style = Type.Small)
            }
        }
    }
}

/**
 * Tap to focus, hold to keep focus there, pinch to zoom, slide up or down for brightness, swipe sideways to change the look.
 * [under] is how much of the bottom is behind the controls, [over] how much of the top.
 */
@Composable
private fun Finder(data: EngineData, s: CameraState, a: CameraActions, meters: Meters, choosing: Boolean, showReadings: Boolean, manual: (String) -> Unit, hideZoom: Boolean, under: androidx.compose.ui.unit.Dp, over: androidx.compose.ui.unit.Dp, swap: (Int) -> Unit, touched: () -> Unit, viewfinder: @Composable (Modifier) -> Unit) {
    val now by rememberUpdatedState(s); val act by rememberUpdatedState(a); val swapNow by rememberUpdatedState(swap); val touch by rememberUpdatedState(touched)
    val accent = LocalAccent.current; val view = LocalView.current
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var held by remember { mutableStateOf(false) }
    val ring = remember { Animatable(0f) }; val lit = remember { Animatable(0f) }; var sliding by remember { mutableStateOf(false) }
    LaunchedEffect(focusAt, held) { if (focusAt != null) { ring.snapTo(1f); ring.animateTo(0.55f, spring(0.5f, 500f)); if (!held) { kotlinx.coroutines.delay(900); ring.animateTo(0f, tween(300)) } } }
    LaunchedEffect(sliding) { if (sliding) lit.snapTo(1f) else { kotlinx.coroutines.delay(700); lit.animateTo(0f, tween(300)) } }
    LaunchedEffect(s.front, s.mode) { held = false; focusAt = null }
    // One line over the picture that says what just changed, then goes.
    var hint by remember { mutableStateOf<String?>(null) }; var seen by remember { mutableStateOf(s.recipe.look) }; var words by remember { mutableStateOf("") }; if (hint != null) words = hint!!
    LaunchedEffect(s.recipe.look) { if (seen != s.recipe.look) { seen = s.recipe.look; hint = data.lookOf(s.recipe).name } }
    LaunchedEffect(hint) { if (hint != null) { kotlinx.coroutines.delay(1100); hint = null } }
    fun aim(p: Offset, w: Int, h: Int, hold: Boolean) {
        focusAt = p; held = hold; touch(); if (hold) view.land() else view.tick()
        // The frame may be a cropped part; the camera wants a spot in the whole one.
        val x = p.x / w; val y = p.y / h; val full = if (now.mode.films && now.shape.aspect < 0.7f) 9f / 16 else 3f / 4; val asp = now.framed.aspect
        if (asp > full) act.focus(x, 0.5f + (y - 0.5f) * full / asp, hold) else act.focus(0.5f + (x - 0.5f) * asp / full, y, hold)
    }
    Box(Modifier.aspectRatio(s.framed.aspect, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(16.dp)).background(Color.Black).semantics { contentDescription = "Viewfinder" }
        .pointerInput(Unit) { detectTapGestures(onLongPress = { aim(it, size.width, size.height, true); hint = "Focus and exposure held" }) { aim(it, size.width, size.height, false) } }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val turn = meters.turn
                val across = if (abs(turn) == 90) size.height else size.width
                val downSize = if (abs(turn) == 90) size.width else size.height
                var way = 0; var moved = Offset.Zero; var light = now.brightness; var zoom = now.zoom
                do {
                    val e = awaitPointerEvent(); val down = e.changes.filter { it.pressed }
                    if (down.size > 1) { way = PINCH; zoom = (zoom * e.calculateZoom()).coerceIn(0.1f, 100f); act.zoom(zoom); hint = tenths(now.zoom) + "x"; e.changes.forEach { it.consume() } }
                    else if (down.size == 1 && way != PINCH) {
                        val delta = down[0].positionChange()
                        // Gestures follow the photographer. Tap coordinates stay in sensor space.
                        val d = when (turn) {
                            90 -> Offset(delta.y, -delta.x)
                            -90 -> Offset(-delta.y, delta.x)
                            180 -> -delta
                            else -> delta
                        }
                        moved += d
                        if (way == 0 && moved.getDistance() > viewConfiguration.touchSlop) way = if (abs(moved.x) > abs(moved.y)) SIDEWAYS else UPDOWN
                        if (way == UPDOWN) {
                            sliding = true; val was = light; val r = now.can.bright
                            light = (light - d.y / downSize * 5f).coerceIn(r.start, r.endInclusive); if ((was * 3).toInt() != (light * 3).toInt()) view.tick(); act.set(now.copy(brightness = light))
                        }
                        if (way != 0) down[0].consume()
                    }
                } while (e.changes.any { it.pressed })
                sliding = false
                if (way == SIDEWAYS && abs(moved.x) > across * 0.16f && !now.busy) { view.tick(); swapNow(if (moved.x < 0) 1 else -1) }
            }
        }) {
        if (s.permitted) viewfinder(Modifier.fillMaxSize()) else Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Shoegaze needs the camera to take photos. Pictures stay on your phone.", textAlign = TextAlign.Center)
            Gap(18.dp); Pill("Allow camera", a.allow, strong = true)
        }
        if (choosing) return@Box
        if (s.trouble != null && s.permitted) Text(s.trouble, Modifier.align(Alignment.Center).padding(28.dp).clip(CardShape).background(Color.Black.copy(alpha = 0.62f)).padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, textAlign = TextAlign.Center)
        Canvas(Modifier.fillMaxSize()) {
            val c = Color.White.copy(alpha = 0.4f); val thin = 1.dp.toPx()
            fun up(f: Float) = drawLine(c, Offset(size.width * f, 0f), Offset(size.width * f, size.height), thin)
            fun across(f: Float) = drawLine(c, Offset(0f, size.height * f), Offset(size.width, size.height * f), thin)
            when (s.settings.grid) {
                Grid.Off -> {}
                Grid.Thirds -> for (i in 1..2) { up(i / 3f); across(i / 3f) }
                Grid.Golden -> for (f in listOf(0.382f, 0.618f)) { up(f); across(f) }
                Grid.Square -> { val w = size.width / 4; for (i in 1..3) up(i / 4f); var y = size.height / 2 % w; while (y < size.height) { drawLine(c, Offset(0f, y), Offset(size.width, y), thin); y += w } }
                Grid.Middle -> { up(0.5f); across(0.5f) }
            }
            focusAt?.takeIf { ring.value > 0f }?.let { p -> // a crosshair in four corners, closing in
                val r = 22.dp.toPx() + 26.dp.toPx() * (ring.value - 0.55f).coerceAtLeast(0f); val k = 9.dp.toPx(); val w = 1.5.dp.toPx(); val ink = accent.colour.copy(alpha = minOf(1f, ring.value * 2.4f))
                for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) { val q = p + Offset(r * sx, r * sy); drawLine(ink, q, q - Offset(k * sx, 0f), w); drawLine(ink, q, q - Offset(0f, k * sy), w) }
                val m = 4.dp.toPx(); drawLine(ink, p - Offset(m, 0f), p + Offset(m, 0f), w); drawLine(ink, p - Offset(0f, m), p + Offset(0f, m), w)
                if (held) drawCircle(ink, 3.dp.toPx(), p + Offset(0f, r + 9.dp.toPx()))
            }
            if (lit.value > 0f || s.brightness != 0f && !s.busy) { // the light scale, down the right side
                val x = size.width - 26.dp.toPx(); val r = s.can.bright; val half = size.height * 0.17f; val span = (r.endInclusive - r.start).coerceAtLeast(1f); val vis = maxOf(lit.value, 0.45f)
                val n = (span * 3).roundToInt(); for (i in 0..n) { val yy = center.y + half - 2 * half * i / n; val whole = i % 3 == 0; drawLine(Color.White.copy(alpha = 0.7f * vis), Offset(x, yy), Offset(x + (if (whole) 10 else 6).dp.toPx(), yy), thin) }
                val at = center.y + half - 2 * half * (s.brightness - r.start) / span; drawLine(accent.colour.copy(alpha = vis), Offset(x - 5.dp.toPx(), at), Offset(x + 12.dp.toPx(), at), 2.dp.toPx())
            }
        }
        if (lit.value > 0.05f) Text(stops(s.brightness), Modifier.align(Alignment.CenterEnd).padding(end = 44.dp).alpha(lit.value), color = Color.White, style = Type.Big)
        if (s.settings.level && s.mode != Mode.Pano) Level(meters)
        if (showReadings && s.settings.readings && !s.busy && !s.settings.tones && s.permitted && s.trouble == null &&
            s.counting == 0 && s.mode != Mode.Pano && s.mode != Mode.Night && s.twice == Twice.Off && s.found == null) {
            MeterLine(s, meters, manual, Modifier.align(Alignment.TopCenter).padding(top = over))
        }
        if (s.settings.tones) Tones(meters, Modifier.align(Alignment.TopStart).padding(12.dp).padding(top = over))
        Column(Modifier.align(Alignment.TopCenter).padding(top = over + if (s.settings.tones) 68.dp else 50.dp, start = 14.dp, end = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.twice != Twice.Off) Plate { Text(if (s.twice == Twice.First) "Take the first of two" else "Line up the second") }
            if (s.mode == Mode.Night && !s.shooting) Plate { Text("Hold still while it takes the photo", style = Type.Small) }
            s.found?.let { f -> Plate(Modifier.clickable(role = Role.Button) { a.code(f) }) { Text(f.label, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
        AnimatedVisibility(hint != null && s.counting == 0, Modifier.align(Alignment.Center), fadeIn(tween(90)), fadeOut(tween(260))) { Plate { Text(words, style = Type.Title) } }
        if (s.mode == Mode.Pano) SweepGuide(s, meters)
        if (!hideZoom && s.permitted && s.can.zooms.size > 1 && !s.sweeping) ZoomRow(s, a, Modifier.align(Alignment.BottomCenter).padding(bottom = under + 8.dp)) { hint = tenths(now.zoom) + "x" }
        if (s.bursting > 1) Text("${s.bursting}", Modifier.align(Alignment.Center), color = Color.White, style = Type.Count.copy(fontSize = 84.sp))
        AnimatedContent(s.counting, Modifier.align(Alignment.Center), transitionSpec = { (fadeIn(tween(120)) + slideInVertically { it / 3 }) togetherWith (fadeOut(tween(120)) + slideOutVertically { -it / 3 }) }, label = "count") { n ->
            if (n > 0) Text("$n", Modifier.rotate(LocalTurn.current).semantics { liveRegion = LiveRegionMode.Assertive }, color = Color.White, style = Type.Count)
        }
        if (s.shooting) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}
private const val SIDEWAYS = 1; private const val UPDOWN = 2; private const val PINCH = 3
private fun short(z: Float) = if (abs(z - z.roundToInt()) < 0.05f) "${z.roundToInt()}" else tenths(z)

/** Tap a lens, or slide along the row for anything in between. */
@Composable
private fun ZoomRow(s: CameraState, a: CameraActions, modifier: Modifier, moved: () -> Unit) {
    val now by rememberUpdatedState(s); val near = s.can.zooms.minBy { abs(log2(it / s.zoom)) }; val view = LocalView.current
    val stops = s.can.zooms
    val slot = 48.dp
    val glass = remember { Brush.verticalGradient(listOf(Color(0x920B0C10), Color(0xBA09090D))) }
    val rim = remember { Brush.verticalGradient(listOf(Color(0x80FFFFFF), Color(0x14FFFFFF), Color(0x40FFFFFF))) }
    val index by animateFloatAsState(stops.indexOf(near).toFloat(), spring(.81f, 610f), label = "lens position")
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Box(modifier.draggable(rememberDraggableState { d ->
        val to = now.zoom * 2f.pow(-d / (104f * density))
        if ((log2(to) * 8).toInt() != (log2(now.zoom) * 8).toInt()) view.tick()
        a.zoom(to)
        moved()
    }, Orientation.Horizontal), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.width(slot * stops.size).height(36.dp).clip(PillShape).background(glass).border(.65.dp, rim, PillShape))
        Box(Modifier.graphicsLayer { translationX = slot.toPx() * index }
            .padding(horizontal = 2.dp).size(44.dp, 32.dp).clip(PillShape)
            .background(Color.White.copy(.12f)).border(1.4.dp, Panel.Ink, PillShape))
        Row {
            for (z in stops) {
                val on = z == near
                Box(Modifier.size(slot).selectable(on, role = Role.RadioButton) { view.tick(); a.zoom(z) }
                    .semantics { contentDescription = "Zoom ${short(z)}x" }.rotate(LocalTurn.current),
                    contentAlignment = Alignment.Center) {
                    Text(if (on) short(s.zoom) + "×" else short(z), color = Color.White, maxLines = 1,
                        style = Type.Strong.copy(fontSize = if (on && s.zoom < 10) 15.sp else 13.sp, fontFeatureSettings = "tnum"))
                }
            }
        }
    }
}

@Composable
private fun Plate(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.clip(PillShape).background(Color.Black.copy(alpha = 0.6f)).then(modifier).heightIn(min = 36.dp).padding(horizontal = 16.dp, vertical = 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

@Composable
private fun BoxScope.Level(m: Meters) { val a = LocalAccent.current; Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Level" }) {
    val off = m.tilt - (m.tilt / 90f).roundToInt() * 90f; val flat = abs(off) < 0.8f
    val c = if (flat) a.colour else Color.White; val r = size.minDimension * 0.2f; val w = 1.5.dp.toPx()
    rotate(-m.tilt) { drawLine(c, center - Offset(r, 0f), center + Offset(r, 0f), w) }
    val gap = r + 8.dp.toPx(); val end = gap + 14.dp.toPx(); val turned = (m.tilt / 90f).roundToInt() % 2 != 0
    rotate(if (turned) 90f else 0f) { drawLine(c, center - Offset(end, 0f), center - Offset(gap, 0f), w); drawLine(c, center + Offset(gap, 0f), center + Offset(end, 0f), w) }
} }

@Composable
private fun Tones(m: Meters, modifier: Modifier) = Canvas(modifier.size(width = 104.dp, height = 48.dp).background(Color.Black.copy(alpha = 0.45f)).padding(4.dp).semantics { contentDescription = "Histogram" }) {
    val t = m.tones ?: return@Canvas; val w = size.width / t.size
    for ((i, v) in t.withIndex()) drawRect(if ((i < 1 || i > t.size - 2) && v > 0.45f) Panel.Red else Color.White.copy(alpha = 0.85f), Offset(i * w, size.height * (1 - v)), Size(w * 0.8f, size.height * v))
}

/** A track to follow, how far along it you are, and what to do differently. */
@Composable
private fun BoxScope.SweepGuide(s: CameraState, m: Meters) {
    val a = LocalAccent.current
    Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Plate { Text(if (!s.sweeping) "Press the shutter, then turn slowly" else when (m.hint) { Sweep.Hint.Start -> "Turn slowly to one side"; Sweep.Hint.Good -> "Keep going. Press to finish"; Sweep.Hint.Slower -> "Slower"; Sweep.Hint.Level -> "Keep it level"; Sweep.Hint.Full -> "Done" }) }
        if (s.sweeping) Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val y = size.height / 2; drawLine(Color.White.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            for (i in 0..12) drawLine(Color.White.copy(alpha = 0.5f), Offset(size.width * i / 12, y - 4.dp.toPx()), Offset(size.width * i / 12, y + 4.dp.toPx()), 1.dp.toPx())
            drawLine(a.colour, Offset(0f, y), Offset(size.width * m.swept, y), 3.dp.toPx()); drawLine(a.colour, Offset(size.width * m.swept, 0f), Offset(size.width * m.swept, size.height), 2.dp.toPx())
        }
    }
}

/** Meter changes recompose this small strip independently of the camera surface. */
@Composable
private fun MeterLine(s: CameraState, m: Meters, manual: (String) -> Unit, modifier: Modifier) {
    val view = LocalView.current
    val tint = LocalAccent.current.colour
    @Composable fun reading(id: String, label: String, value: String, locked: Boolean) {
        Row(Modifier.height(48.dp).clickable(role = Role.Button, onClickLabel = "Adjust $label") {
            view.tick()
            manual(id)
        }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, style = Type.Meter, color = if (locked) tint else Panel.Ink.copy(alpha = 0.83f))
            Text(value, style = Type.Label, color = if (locked) tint else Color.White)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = (maxWidth - (if (s.settings.raw && s.can.raw) 148.dp else 110.dp)) / androidx.compose.ui.platform.LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
            .padding(start = 5.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.can.iso != null) reading("iso", "ISO", (s.pro.iso ?: m.iso).toString(), s.pro.iso != null)
            if (s.can.shutter != null && (s.can.iso == null || available >= 180.dp)) reading("speed", "S", shutterText(s.pro.shutter ?: m.shutter), s.pro.shutter != null)
            if (s.can.bright.start < s.can.bright.endInclusive && (s.can.iso == null && s.can.shutter == null || available >= 258.dp)) reading("ev", "EV", stops(s.brightness), s.brightness != 0f)
        }
    }
}

@Composable
private fun LookLine(data: EngineData, s: CameraState, starred: Boolean, onTune: () -> Unit,
                     onAll: () -> Unit, onStar: (Look) -> Unit) {
    val look = data.lookOf(s.recipe)
    val tuned = s.recipe.strength != 1f || s.recipe.vibes.any { it.value != 0f }
    Row(Modifier.fillMaxWidth().height(DECK).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        val source = remember { MutableInteractionSource() }
        Row(Modifier.weight(1f).fillMaxHeight().gives(source, 0.97f)
            .clickable(source, null, role = Role.Button, onClickLabel = "Browse looks", onClick = onAll),
            verticalAlignment = Alignment.CenterVertically) {
            val tilt = remember { Animatable(0f) }
            var previous by remember { mutableStateOf(look.id) }
            LaunchedEffect(look.id) {
                if (previous != look.id) {
                    previous = look.id
                    tilt.snapTo(1f)
                    tilt.animateTo(0f, spring(.52f, 360f))
                }
            }
            CameraBody(cameraArt(look), Modifier.size(63.dp, 52.dp).graphicsLayer {
                rotationY = -54f * tilt.value
                rotationZ = -6f + 16f * tilt.value
                translationY = -6.dp.toPx() * tilt.value
            })
            Column(Modifier.weight(1f, false).padding(start = 12.dp, end = 8.dp)) {
                val family = data.categories.firstOrNull { it.first == look.cat }?.second ?: "My looks"
                Text(family.uppercase(), style = Type.Meter, color = Tab.of(look.cat), maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(look.name, transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut(tween(100)))
                }, label = "loaded look") { name ->
                    Text(name, style = Type.Reading, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(Glyphs.Up, null, Modifier.size(14.dp), tint = Panel.Dim)
        }
        FavouriteKey(starred, "Unstar current look", "Star current look", Panel.Ink, LocalAccent.current.colour) { onStar(look) }
        Key(Glyphs.Adjust, "Adjust look", onTune, Modifier.dialKey(), on = tuned)
    }
}

@Composable
private fun ReadingKey(label: String, value: String, changed: Boolean, modifier: Modifier, click: () -> Unit) {
    Column(modifier.fillMaxHeight().clickable(role = Role.Button, onClick = click)
        .padding(horizontal = 4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(label, style = Type.Meter, color = if (changed) LocalAccent.current.colour else Panel.Dim, maxLines = 1)
        Text(value, style = Type.Reading.copy(fontSize = (if (value.length > 5) 15 else 19).sp),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** Strength and the broad moods. Everything finer lives in the editor. */
@Composable
private fun Tune(data: EngineData, s: CameraState, a: CameraActions, close: () -> Unit) {
    val r = s.recipe; val now by rememberUpdatedState(s); var open by remember { mutableStateOf<String?>(null) }
    fun set(n: Recipe) = a.set(now.copy(recipe = n))
    Box {
        Gauges(buildList {
            if (s.mode == Mode.Portrait) add(Gauge("depth", "Blur", s.depth, 0f, 1f, 0.5f) { a.set(now.copy(depth = it)) })
            if (s.mode == Mode.Lapse) add(Gauge("lapse", "Speed-up", LAPSES.indexOf(s.lapse).toFloat(), 0f, 4f, 2f, options = LAPSES.map { "${it}x" }) { a.set(now.copy(lapse = LAPSES[it.roundToInt()])) })
            add(Gauge("strength", "Strength", r.strength, 0f, 1f, 1f) { set(now.recipe.copy(strength = it)) })
            for (v in data.vibes) add(Gauge(v.id, v.label, r.vibes[v.id] ?: 0f) { set(now.recipe.copy(vibes = now.recipe.vibes + (v.id to it))) })
        }, open, { open = it }, {})
        Key(Glyphs.Down, "Back to looks", close, Modifier.align(Alignment.BottomEnd).padding(bottom = 4.dp))
    }
}
val LAPSES = listOf(5, 10, 30, 60, 120)

fun shutterText(ns: Long): String = if (ns >= 300_000_000L) tenths(ns / 1e9f) + "s" else "1/${(1e9 / ns).roundToInt().let { if (it > 100) (it / 5f).roundToInt() * 5 else it }}"
private val ISOS = listOf(25, 50, 100, 200, 400, 800, 1600, 3200, 6400, 12800); private val TIMES = listOf(8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2, 1)

/** One setting at a time, each able to go back to automatic. A bright label means you are in charge of it. */
@Composable
private fun Manual(s: CameraState, a: CameraActions, m: Meters, first: String) {
    val p = s.pro; val can = s.can; val now by rememberUpdatedState(s); var open by remember(first) { mutableStateOf(first) }
    fun set(n: Pro) = a.set(now.copy(pro = n))
    val cells = buildList<Pair<Gauge, (() -> Unit)?>> {
        add(Gauge("ev", "EV", s.brightness, can.bright.start, maxOf(can.bright.endInclusive, can.bright.start + 0.1f), 0f, ::stops) { a.set(now.copy(brightness = it)) } to null)
        can.iso?.let { r -> val v = p.iso ?: m.iso.coerceIn(r); fun l(x: Int) = log2(x.toFloat())
            add(Gauge("iso", "ISO", l(v), l(r.first), l(r.last), l(m.iso.coerceIn(r)), { "${2f.pow(it).roundToInt()}" }, changed = p.iso != null) { set(now.pro.copy(iso = 2f.pow(it).roundToInt().coerceIn(r))) } to { set(now.pro.copy(iso = null)) }) }
        can.shutter?.let { r ->
            // Moving pictures need a new frame every thirtieth of a second.
            val top = if (s.mode.films) minOf(r.last, 33_000_000L) else r.last; val low = maxOf(r.first, 50_000L)
            fun l(ns: Long) = log2(ns.coerceIn(low, top) / 1000f)
            add(Gauge("speed", "Speed", l(p.shutter ?: m.shutter), l(low), l(top), l(m.shutter), { shutterText((2f.pow(it) * 1000).toLong()) }, changed = p.shutter != null) { set(now.pro.copy(shutter = (2f.pow(it) * 1000).toLong().coerceIn(low, top))) } to { set(now.pro.copy(shutter = null)) })
        }
        if (can.whites.size > 1) add(Gauge("white", "White", can.whites.indexOf(p.white).coerceAtLeast(0).toFloat(), 0f, can.whites.lastIndex.toFloat(), 0f, options = can.whites.map(CameraRig.WHITES::getValue)) { set(now.pro.copy(white = can.whites[it.roundToInt()])) } to null)
        if (can.focus) add(Gauge("focus", "Focus", p.focus ?: 0f, 0f, 1f, 0f, { if (p.focus == null) "Auto" else if (it < 0.02f) "Far" else if (it > 0.98f) "Near" else "${(it * 100).roundToInt()}" }, changed = p.focus != null) { set(now.pro.copy(focus = it)) } to { set(now.pro.copy(focus = null)) })
    }
    val g = cells.firstOrNull { it.first.id == open } ?: cells.first()
    Column {
        val state = rememberLazyListState()
        LaunchedEffect(g.first.id) { state.reveal(cells.indexOf(g)) }
        BoxWithConstraints {
            val width = maxOf(74.dp, maxWidth / cells.size)
            LazyRow(Modifier.fillMaxWidth().ruled(), state) {
                itemsIndexed(cells) { _, (c, _) ->
                    Cell(c.label, if (c.options.isEmpty()) c.show(c.value) else c.options[c.value.roundToInt()],
                        c.id == g.first.id, c.changed, { open = c.id }, Modifier.width(width).quickAdjust(c, { open = c.id }, {}), tight = true, symbol = gaugeSymbol(c.id).takeIf { width >= 90.dp })
                }
            }
        }
        Box { key(g.first.id) { val c = g.first
            if (c.options.isNotEmpty()) Box(Modifier.height(RULER), contentAlignment = Alignment.Center) { Picks(c.options.mapIndexed { i, o -> i to o }, c.value.roundToInt(), { c.set(it.toFloat()) }) }
            else Ruler(c.label, c.value, c.min, c.max, c.rest, c.set, show = c.show, stops = when (c.id) { "iso" -> ISOS.map { log2(it.toFloat()) }; "speed" -> TIMES.map { log2(1e6f / it) }; else -> null }?.filter { it in c.min..c.max })
            g.second?.takeIf { c.changed }?.let { Key(Glyphs.Undo, "${c.label} back to automatic", it, Modifier.align(Alignment.BottomEnd).background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, 0.35f to Panel.Black)).padding(start = 30.dp, end = 6.dp), note = "Auto") }
        } }
    }
}

/** While filming there is nothing to choose, only something to know. */
@Composable
private fun Riding(s: CameraState, m: Meters) = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    if (s.recording) Text(when (s.mode) { Mode.Slow -> "Everything will play ${s.can.slow / 30} times slower"; Mode.Lapse -> "${clock(m.seconds)} of film at ${s.lapse}x"; else -> "" }, color = Panel.Dim)
}

/** Rotate only the controls. CameraX still owns the original, upright preview surface. */
internal fun Modifier.turned(degrees: Int) = layout { measurable, bounds ->
    val child = measurable.measure(Constraints.fixed(bounds.maxHeight, bounds.maxWidth))
    layout(bounds.maxWidth, bounds.maxHeight) {
        child.placeWithLayer((bounds.maxWidth - child.width) / 2, (bounds.maxHeight - child.height) / 2) {
            rotationZ = degrees.toFloat()
        }
    }
}

@Composable
private fun LandscapeDeck(data: EngineData, s: CameraState, a: CameraActions, m: Meters, slot: Slot,
                          meter: String, browse: () -> Unit, tune: () -> Unit, manual: (String) -> Unit,
                          close: () -> Unit, tools: Boolean, setTools: (Boolean) -> Unit, modifier: Modifier) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(SLOT)) {
            when {
                s.busy -> Riding(s, m)
                slot == Slot.Tune -> Tune(data, s, a, close)
                slot == Slot.Manual -> Manual(s, a, m, meter)
                else -> ExposureSteps(s, a, m)
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (!s.busy) LastPhoto(s, a)
                else if (s.recording && s.mode == Mode.Video) Key(Glyphs.Camera, "Take a photo while recording", a.snap)
            }
            Box(Modifier.weight(1.65f).fillMaxHeight(), contentAlignment = Alignment.Center) { Shutter(s, a) }
            if (s.busy) {
                Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.Center) {
                    if (s.recording) Key(if (s.paused) Glyphs.Play else Glyphs.Pause,
                        if (s.paused) "Carry on recording" else "Pause recording", a.pause)
                }
            } else if (slot != Slot.Looks) {
                Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.Center) {
                    Key(Glyphs.Back, "Close adjustments", close)
                }
            } else if (s.mode != Mode.Pano && s.can.bright.start < s.can.bright.endInclusive) {
                ReadingKey("EV", stops(s.brightness), s.brightness != 0f, Modifier.weight(1f)) { manual("ev") }
            } else Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Key(Glyphs.Adjust, "Tune", tune) }
        }
        Row(Modifier.fillMaxWidth().height(56.dp).ruled(top = false), verticalAlignment = Alignment.CenterVertically) {
            if (!s.busy) {
                CameraBody(cameraArt(data.lookOf(s.recipe)), Modifier.padding(start = 6.dp).size(43.dp).rotate(-6f))
                ReadingKey("LOOK", data.lookOf(s.recipe).name, false, Modifier.weight(1f), browse)
                Key(Glyphs.Adjust, "Adjust look", tune, on = slot == Slot.Tune)
                if (s.can.front) Key(Glyphs.Flip, "Switch camera", { a.set(s.copy(front = !s.front)) })
            }
        }
        ModeStrip(s, a, tools, setTools)
    }
}

@Composable
private fun ExposureSteps(s: CameraState, a: CameraActions, m: Meters) {
    val iso = s.can.iso
    val speed = s.can.shutter
    val view = LocalView.current
    Column(Modifier.fillMaxSize()) {
        if (s.settings.readings && s.mode != Mode.Pano && iso != null && speed != null && (!s.mode.films || speed.first <= 33_000_000L)) {
            val sensitivities = remember(iso) { (ISOS.filter { it in iso } + iso.first + iso.last).distinct().sorted() }
            val times = remember(speed, s.mode.films) {
                val max = if (s.mode.films) minOf(speed.last, 33_000_000L) else speed.last
                (TIMES.map { 1_000_000_000L / it }.filter { it in speed.first..max } + speed.first + max).distinct().sorted()
            }
            StepRow("ISO", sensitivities, s.pro.iso ?: m.iso, s.pro.iso != null, { it.toString() }) {
                a.set(s.copy(pro = s.pro.copy(iso = it)))
            }
            StepRow("SPEED", times, s.pro.shutter ?: m.shutter, s.pro.shutter != null, ::shutterText) {
                a.set(s.copy(pro = s.pro.copy(shutter = it)))
            }
        } else {
            Row(Modifier.fillMaxWidth().height(64.dp).ruled()) {
                ReadingKey("GRID", s.settings.grid.label, s.settings.grid != Grid.Off, Modifier.weight(1f)) {
                    view.tick()
                    a.set(s.copy(settings = s.settings.copy(grid = Grid.entries[(s.settings.grid.ordinal + 1) % Grid.entries.size])))
                }
                ReadingKey("LEVEL", if (s.settings.level) "On" else "Off", s.settings.level, Modifier.weight(1f)) {
                    view.tick()
                    a.set(s.copy(settings = s.settings.copy(level = !s.settings.level)))
                }
            }
            ZoomRow(s, a, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) {}
        }
    }
}

@Composable
private fun <T : Comparable<T>> StepRow(label: String, stops: List<T>, value: T, locked: Boolean,
                                        format: (T) -> String, set: (T?) -> Unit) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp, vertical = 4.dp)
        .clip(CardShape).background(Panel.Raise)) {
        for (side in -1..1) {
            val item = when (side) {
                -1 -> stops.lastOrNull { it < value }
                1 -> stops.firstOrNull { it > value }
                else -> value
            }
            val center = side == 0
            val text = item?.let(format) ?: "–"
            Box(Modifier.weight(1f).fillMaxHeight().background(if (center) Panel.Lift else Color.Transparent).clickable(enabled = item != null, role = Role.Button,
                onClickLabel = if (center && locked) "Automatic $label" else "Set $label to $text") {
                view.tick()
                set(if (center && locked) null else item)
            }, contentAlignment = Alignment.Center) {
                if (center) Text(label, Modifier.align(Alignment.TopStart).padding(start = 5.dp, top = 3.dp),
                    color = LocalAccent.current.colour, style = Type.Meter)
                if (center && locked) Icon(Glyphs.Lock, null, Modifier.align(Alignment.TopEnd).padding(4.dp).size(12.dp),
                    tint = LocalAccent.current.colour)
                Text(text, Modifier.padding(top = 6.dp), color = if (center) Panel.Ink else Panel.Dim,
                    style = Type.Reading.copy(fontSize = if (text.length > 5) 15.sp else 21.sp), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ModeStrip(s: CameraState, a: CameraActions, tools: Boolean, setTools: (Boolean) -> Unit) {
    if (s.busy || s.asked) { Spacer(Modifier.height(MODES)); return }
    val modes = s.modes
    val at = modes.indexOf(s.mode).coerceAtLeast(0)
    val state = rememberLazyListState(at)
    val view = LocalView.current
    // The active mode doubles as a thumb-height handle for the dial.
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 21.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val angle by animateFloatAsState(if (tools) 180f else 0f, spring(.8f, 620f), label = "handle")
    BoxWithConstraints(Modifier.fillMaxWidth().height(MODES)
        .draggable(rememberDraggableState { pull += it }, Orientation.Vertical, onDragStarted = { pull = 0f },
            onDragStopped = {
                if ((!tools && pull < -threshold) || (tools && pull > threshold)) {
                    view.tick()
                    setTools(!tools)
                }
            })) {
        val width = maxWidth / 3
        val narrow = width < 90.dp
        val inset = (maxWidth - width) / 2
        LaunchedEffect(at, modes) { state.animateScrollToItem(at) }
        val current by rememberUpdatedState(s)
        val actions by rememberUpdatedState(a)
        LaunchedEffect(state, modes) {
            state.interactionSource.interactions.collect { event ->
                if (event is DragInteraction.Stop) {
                    withFrameNanos { }
                    snapshotFlow { state.isScrollInProgress }.first { !it }
                    val layout = state.layoutInfo
                    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
                    val nearest = layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }
                    val next = nearest?.let { modes.getOrNull(it.index) }
                    if (next != null && next != current.mode && !current.busy) {
                        view.tick()
                        actions.set(current.copy(mode = next))
                    }
                }
            }
        }
        LazyRow(Modifier.fillMaxSize(), state, PaddingValues(horizontal = inset),
            flingBehavior = rememberSnapFlingBehavior(state)) {
            itemsIndexed(modes, key = { _, mode -> mode }) { index, mode ->
                val on = mode == s.mode
                val ink by animateColorAsState(if (on) LocalAccent.current.colour else Panel.Dim, label = "mode")
                val scale by animateFloatAsState(if (on) 1f else 0.91f, spring(0.78f, 560f), label = "mode zoom")
                Column(Modifier.width(width).height(MODES).graphicsLayer {
                    val pages = index - state.firstVisibleItemIndex - state.firstVisibleItemScrollOffset / size.width
                    rotationY = -14f * pages.coerceIn(-2f, 2f)
                    alpha = ((1.91f - abs(pages)) * 1.25f).coerceIn(0f, 1f)
                    scaleX = scale
                    scaleY = scale
                }
                    .selectable(on, role = Role.Tab) {
                        view.tick()
                        if (on) setTools(!tools) else a.set(s.copy(mode = mode))
                    }.semantics {
                        if (on) stateDescription = if (tools) "Tools open" else "Tap for tools"
                    }, Arrangement.Center, Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(4.dp))
                    Text(mode.label, color = ink,
                        style = Type.Strong.copy(letterSpacing = .45.sp, fontSize = when {
                            narrow && mode.label.length > 8 -> 12.sp
                            narrow -> if (on) 16.sp else 14.sp
                            mode.label.length > 8 -> 15.sp
                            on -> 17.sp
                            else -> 16.sp
                        }),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Canvas(Modifier.padding(top = 2.dp).size(13.dp, 6.dp).graphicsLayer { rotationX = angle }) {
                        if (on) {
                            val peak = Offset(center.x, 1.dp.toPx())
                            val y = size.height - 1.dp.toPx()
                            val width = 1.7.dp.toPx()
                            drawLine(ink, Offset(0f, y), peak, width, androidx.compose.ui.graphics.StrokeCap.Round)
                            drawLine(ink, peak, Offset(size.width, y), width, androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.dialKey() = clip(CircleShape).background(Panel.Raise)

@Composable
private fun ShutterRow(s: CameraState, a: CameraActions) {
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    val now by rememberUpdatedState(s); var pull by remember { mutableFloatStateOf(0f) }; val view = LocalView.current
    Row(Modifier.fillMaxWidth().height(SHUTTER).padding(horizontal = 10.dp).draggable(rememberDraggableState { pull += it }, Orientation.Horizontal, onDragStarted = { pull = 0f }, onDragStopped = { // flick along the bottom to change mode
        val i = now.modes.indexOf(now.mode) + if (pull < -threshold) 1 else if (pull > threshold) -1 else 0
        if (!now.busy && !now.asked && i in now.modes.indices && now.modes[i] != now.mode) { view.tick(); a.set(now.copy(mode = now.modes[i])) }
    }), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (s.recording) Key(if (s.paused) Glyphs.Play else Glyphs.Pause, if (s.paused) "Carry on recording" else "Pause recording", a.pause, Modifier.size(56.dp).clip(CircleShape).background(Panel.Raise))
            else if (!s.sweeping) LastPhoto(s, a)
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Shutter(s, a) }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (s.recording && s.mode == Mode.Video) Box(Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = a.snap).semantics { contentDescription = "Take a photo while recording" }, contentAlignment = Alignment.Center) { Box(Modifier.size(38.dp).clip(CircleShape).background(Panel.Ink)) }
            else if (!s.busy && s.can.front) { val spin by animateFloatAsState(if (s.front) 180f else 0f, spring(0.7f, 200f), label = "flip"); Key(Glyphs.Flip, "Switch camera", { a.set(s.copy(front = !s.front)) }, Modifier.size(52.dp).dialKey().graphicsLayer { rotationZ = spin; rotationY = 26f * kotlin.math.sin(spin * 0.0174533f) }) }
        }
    }
}

@Composable
private fun LastPhoto(s: CameraState, a: CameraActions) {
    val accent = LocalAccent.current; val source = remember { MutableInteractionSource() }
    val img = s.last?.let { l -> rememberPicture(l.thumb to l.thumbStamp) { android.graphics.BitmapFactory.decodeFile(l.thumb.path) } }
    val pop = remember { Animatable(1f) }; LaunchedEffect(s.last?.id) { if (s.last != null) { pop.snapTo(0.7f); pop.animateTo(1f, spring(0.5f, 400f)) } }
    Box(Modifier.size(52.dp).gives(source).scale(pop.value).border(1.dp, Panel.Faint, CardShape).clip(CardShape).background(Panel.Raise).clickable(source, null, role = Role.Button, onClick = a.roll).semantics { contentDescription = "Open your photos" }, contentAlignment = Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Glyphs.Picture, null, tint = Panel.Dim)
        if (s.last?.film != null) Icon(Glyphs.Play, null, Modifier.size(20.dp), tint = Color.White)
        if (s.developing) { val t by rememberInfiniteTransition("dev").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), "dev")
            Canvas(Modifier.size(24.dp)) { drawCircle(Color.Black.copy(alpha = 0.5f), 17.dp.toPx()); drawArc(accent.colour, t, 100f, false, style = Stroke(2.dp.toPx())) } }
    }
}

/** The white shutter compresses on touch. Only an active recording or panorama shows Stop. */
@Composable
private fun Shutter(s: CameraState, a: CameraActions) {
    val now by rememberUpdatedState(s); val act by rememberUpdatedState(a)
    var down by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (down || s.shooting) 1f else 0f, if (down) spring(1f, 1700f) else spring(.72f, 620f), label = "press")
    val square by animateFloatAsState(if (s.busy) 1f else 0f, spring(0.7f, 500f), label = "square")
    Box(Modifier.size(88.dp).clip(CircleShape).pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(); if (!now.permitted) return@awaitEachGesture
            down = true
            try {
                val up = try { withTimeout(380) { waitForUpOrCancellation() to true } } catch (_: PointerEventTimeoutCancellationException) { null }
                if (up != null) { if (up.first != null) act.shoot() }
                else if (now.mode != Mode.Photo || now.twice != Twice.Off || now.counting > 0 || now.asked || now.timer > 0) { if (waitForUpOrCancellation() != null) act.shoot() }
                else { act.burst(true); try { waitForUpOrCancellation() } finally { act.burst(false) } }
            } finally { down = false }
        }
    }.semantics {
        role = Role.Button; contentDescription = when { s.counting > 0 -> "Cancel timer"; s.recording -> "Stop recording"; s.sweeping -> "Finish panorama"; s.mode.films -> "Start recording"; s.mode == Mode.Pano -> "Start panorama"; else -> "Take photo" }
        if (s.permitted) onClick { a.shoot(); true } else disabled()
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val stop = square.coerceIn(0f, 1f)
            val half = size.minDimension * (.43f - .055f * press - .22f * stop)
            drawRoundRect(Color.White, center - Offset(half, half), Size(2 * half, 2 * half),
                CornerRadius(half * (1f - .73f * stop)))
        }
    }
}
