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
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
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
import app.shoegaze.camera.VideoSize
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
    val recipe: Recipe = Recipe(look = "shoegaze"), val mode: Mode = Mode.Photo, val flash: Flash = Flash.Off, val timer: Int = 0, val shape: Shape = Shape.Classic,
    val brightness: Float = 0f, val counting: Int = 0, val shooting: Boolean = false, val bursting: Int = 0,
    val permitted: Boolean = true, val last: Shot? = null, val developing: Boolean = false, val zoom: Float = 1f,
    val front: Boolean = false, val recording: Boolean = false, val paused: Boolean = false, val sweeping: Boolean = false, val twice: Twice = Twice.Off,
    /** How much the background blurs in a portrait. */ val depth: Float = 0.5f,
    /** How many times faster a time-lapse runs. */ val lapse: Int = 30,
    /** Why there's nothing to see. */ val trouble: String? = null,
    val pro: Pro = Pro(), val can: Abilities = Abilities(), val settings: Settings = Settings(), val found: Found? = null,
    /** The screen itself is the flash, for the front camera. */ val glow: Boolean = false,
    /** Another app asked for one picture (or film) and is waiting for it. */ val asked: Boolean = false,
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
    val pause: () -> Unit = {}, val snap: () -> Unit = {},
)

private enum class Slot { Looks, Tune, Manual }
private enum class Drop { Flash, Timer, Shape, Tools }
private val CONTROLS get() = SLOT + MODES + SHUTTER
private val SLOT get() = 128.dp
private val MODES get() = 40.dp
private val SHUTTER get() = 96.dp
private val TOP = 48.dp

@Composable
fun CameraScreen(data: EngineData, looks: List<Look>, s: CameraState, a: CameraActions, meters: Meters = remember { Meters() }, stars: Set<String> = emptySet(), choosing: Boolean = false, onChoosing: (Boolean) -> Unit = {}, viewfinder: @Composable (Modifier) -> Unit) {
    val now by rememberUpdatedState(s)
    var slot by remember { mutableStateOf(Slot.Looks) }
    var drop by remember { mutableStateOf<Drop?>(null) }
    val shelf = rememberShelf(data.categories, looks, stars)
    val order = remember(looks) { (listOf("mine") + data.categories.map { it.first }).flatMap { id -> looks.filter { it.cat == id } } }
    LaunchedEffect(s.mode, s.busy) { drop = null; if (s.mode == Mode.Pano && slot == Slot.Manual) slot = Slot.Looks }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(meters.turn) { val by = ((meters.turn - turn.value) % 360 + 540) % 360 - 180; turn.animateTo(turn.value + by, spring(0.7f, 260f)) }
    CompositionLocalProvider(LocalTurn provides turn.value) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Panel.Black)) {
            val bars = WindowInsets.safeDrawing.asPaddingValues(); val top = bars.calculateTopPadding() + TOP; val foot = bars.calculateBottomPadding() + CONTROLS
            // Frames that fit sit between the controls. Taller ones run on underneath them, at full width.
            val room = maxHeight - top - foot; val ideal = maxWidth / s.framed.aspect; val tallest = maxHeight; val fits = ideal <= room + 24.dp
            val h by animateDpAsState(if (fits) minOf(ideal, room) else minOf(ideal, tallest), spring(0.85f, 420f), label = "frame")
            val y by animateDpAsState(if (fits) top + (room - minOf(ideal, room)) / 2 else if (ideal > tallest - top) 0.dp else top, spring(0.85f, 420f), label = "frame")
            val shown = if (choosing) Modifier.clearAndSetSemantics {} else Modifier // out of a screen reader's way while the picker covers it
            Box(shown.offset(y = y).fillMaxWidth().height(h), contentAlignment = Alignment.Center) {
                Finder(data, s, a, meters, if (fits) 0.dp else (y + h - (tallest - foot)).coerceAtLeast(0.dp), if (y < top) top - y else 0.dp, { by ->
                    val i = order.indexOfFirst { it.id == now.recipe.look }
                    if (order.isNotEmpty()) a.set(now.copy(recipe = now.recipe.load(order[(i + by + order.size) % order.size])))
                }, { drop = null }, viewfinder)
            }
            val veil = if (fits) Panel.Black else Panel.Black.copy(alpha = 0.5f)
            TopKeys(s, meters, drop, slot, { d -> drop = if (drop == d) null else d }, { slot = if (slot == Slot.Manual) Slot.Looks else Slot.Manual }, a,
                shown.align(Alignment.TopCenter).background(if (y < top) Panel.Black.copy(alpha = 0.4f) else Color.Transparent).padding(top = bars.calculateTopPadding()))
            Drops(s, drop, a, { drop = null }, Modifier.align(Alignment.TopCenter).padding(top = top))

            Column(shown.align(Alignment.BottomCenter).fillMaxWidth().background(veil).padding(bottom = bars.calculateBottomPadding())) {
                Box(Modifier.height(SLOT).fillMaxWidth()) {
                    if (!s.busy) AnimatedContent(slot, transitionSpec = { (fadeIn(tween(160)) + slideInVertically(spring(0.9f, 700f)) { it / 6 }) togetherWith fadeOut(tween(90)) }, label = "slot") { at ->
                        when (at) {
                            Slot.Looks -> Column {
                                LookLine(data, s, { slot = Slot.Tune }, { onChoosing(true) })
                                LookStrip(shelf, s.recipe.look, stars, { a.set(now.copy(recipe = now.recipe.load(it))) }, a.star)
                            }
                            Slot.Tune -> Tune(data, s, a) { slot = Slot.Looks }
                            Slot.Manual -> Manual(s, a, meters)
                        }
                    } else Riding(s, meters)
                }
                ModeStrip(s, a)
                ShutterRow(s, a, meters)
            }
            AnimatedVisibility(choosing, enter = slideInVertically(spring(0.9f, 380f)) { it } + fadeIn(), exit = slideOutVertically(tween(240)) { it } + fadeOut()) {
                LookPicker(data, looks, s.recipe.look, stars, { a.set(now.copy(recipe = now.recipe.load(it))) }, a.star, a.surprise) { onChoosing(false) }
            }
            if (s.glow) Box(Modifier.fillMaxSize().background(Color(0xFFFFF6EC)))
        }
    }
}

fun clock(s: Float) = "%d:%02d".format(java.util.Locale.ROOT, s.toInt() / 60, s.toInt() % 60)

private fun flashIcon(f: Flash) = when (f) { Flash.Off -> Glyphs.BoltOff; Flash.Torch -> Glyphs.Light; else -> Glyphs.Bolt }

@Composable
private fun TopKeys(s: CameraState, m: Meters, drop: Drop?, slot: Slot, onDrop: (Drop) -> Unit, onManual: () -> Unit, a: CameraActions, modifier: Modifier) {
    val accent = LocalAccent.current
    Box(modifier.fillMaxWidth().height(TOP), contentAlignment = Alignment.Center) {
        if (s.recording) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val beat by rememberInfiniteTransition("rec").animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), androidx.compose.animation.core.RepeatMode.Reverse), "rec")
            Box(Modifier.size(9.dp).alpha(if (s.paused) 1f else beat).clip(CircleShape).background(if (s.paused) Panel.Dim else Panel.Red))
            Text(clock(m.seconds), style = Type.Reading, modifier = Modifier.semantics { contentDescription = "Recorded ${clock(m.seconds)}" }); if (s.paused) Text("Paused", color = Panel.Dim, style = Type.Small)
        } else if (!s.sweeping) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Key(flashIcon(s.flash), s.flash.label, { onDrop(Drop.Flash) }, enabled = s.flashes.size > 1, on = drop == Drop.Flash, note = if (s.flash == Flash.Auto) "A" else null, tint = if (s.flash == Flash.Off) Panel.Ink else accent.colour)
            Key(Glyphs.Timer, if (s.timer == 0) "Timer off" else "Timer ${s.timer} seconds", { onDrop(Drop.Timer) }, on = drop == Drop.Timer, note = if (s.timer == 0) null else "${s.timer}", tint = if (s.timer == 0) Panel.Ink else accent.colour)
            ShapeKey(s.framed, drop == Drop.Shape, s.mode != Mode.Pano) { onDrop(Drop.Shape) }
            if (!s.mode.films && s.mode != Mode.Pano && !s.asked) s.settings.motion.let { on -> Key(Glyphs.Motion, if (on) "Motion photo on" else "Motion photo off", { a.set(s.copy(settings = s.settings.copy(motion = !on))) }, tint = if (on) accent.colour else Panel.Ink) }
            if (s.can.iso != null || s.can.focus || s.can.whites.size > 1) Key(Glyphs.Dial, if (slot == Slot.Manual) "Close manual controls" else "Manual controls", onManual, on = slot == Slot.Manual, tint = if (s.pro.touched) accent.colour else Panel.Ink)
            Key(Glyphs.Tools, if (drop == Drop.Tools) "Close camera tools" else "Camera tools", { onDrop(Drop.Tools) }, on = drop == Drop.Tools)
        }
    }
}

@Composable
private fun ShapeKey(shape: Shape, open: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = if (open) LocalAccent.current.colour else Panel.Ink
    Row(Modifier.height(48.dp).widthIn(min = 48.dp).clip(PillShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.32f).padding(horizontal = 6.dp).semantics { contentDescription = "Photo shape ${shape.label}" },
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Box(Modifier.rotate(LocalTurn.current)) { Outline(shape.aspect, ink) }; Text(shape.label, Modifier.rotate(LocalTurn.current), color = ink, style = Type.Small) }
}

/** A little frame in the right proportions. Quicker to read than the numbers. */
@Composable
private fun Outline(aspect: Float, ink: Color) = Canvas(Modifier.size(18.dp)) {
    val h = size.height; val w = maxOf(h * aspect, 6.dp.toPx()); drawRoundRect(ink, Offset((size.width - w) / 2, 0f), Size(w, h), CornerRadius(2.dp.toPx()), Stroke(1.5.dp.toPx()))
}

@Composable
private fun Drops(s: CameraState, drop: Drop?, a: CameraActions, close: () -> Unit, modifier: Modifier) {
    var last by remember { mutableStateOf(Drop.Flash) }; if (drop != null) last = drop
    AnimatedVisibility(drop != null, modifier, expandVertically(spring(0.9f, 600f)) + fadeIn(tween(120)), shrinkVertically(tween(160)) + fadeOut(tween(120))) {
        Column(Modifier.fillMaxWidth().background(Panel.Black.copy(alpha = 0.94f)).ruled()) {
            if (last == Drop.Tools) Tools(s, a, close) else Box(Modifier.padding(vertical = 10.dp)) { when (last) {
                Drop.Flash -> Picks(s.flashes.map { it to it.label.removePrefix("Flash ").replaceFirstChar(Char::uppercase) }, s.flash, { a.set(s.copy(flash = it)); close() })
                Drop.Timer -> Picks(listOf(0 to "Off", 2 to "2 s", 3 to "3 s", 5 to "5 s", 10 to "10 s"), s.timer, { a.set(s.copy(timer = it)); close() })
                else -> LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) { itemsIndexed(Shape.entries) { _, k ->
                    val on = k == s.shape; val ink = if (on) LocalAccent.current.colour else Panel.Ink
                    Column(Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).selectable(on, role = Role.RadioButton) { a.set(s.copy(shape = k)); close() }.padding(vertical = 6.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                        Outline(k.aspect, ink); Text(k.label, color = ink, style = Type.Small); Text(k.name_, color = Panel.Dim, style = Type.Label.copy(letterSpacing = 0.sp, fontWeight = null), textAlign = TextAlign.Center, maxLines = 2)
                    } } }
            } }
        }
    }
}

private class Tile(val label: String, val value: String, val on: Boolean, val tap: () -> Unit)

/** Everything that is set once in a while, three to a row, in the same cells as the readings. */
@Composable
private fun Tools(s: CameraState, a: CameraActions, close: () -> Unit) {
    val g = s.settings; val view = LocalView.current
    fun keep(n: Settings) = a.set(s.copy(settings = n))
    fun word(on: Boolean) = if (on) "On" else "Off"
    val film = s.mode.films
    val tiles = listOfNotNull(
        Tile("Video size", g.size.label, false) { val l = s.can.sizes; keep(g.copy(size = l[(l.indexOf(g.size) + 1) % l.size])) }.takeIf { film },
        Tile("Frames a second", "${g.fps}", false) { val l = s.can.rates; keep(g.copy(fps = l[(l.indexOf(g.fps) + 1) % l.size])) }.takeIf { s.mode == Mode.Video && s.can.rates.size > 1 },
        Tile("Steady", word(g.steady), g.steady) { keep(g.copy(steady = !g.steady)) }.takeIf { s.mode == Mode.Video && s.can.steady },
        Tile("Grid", g.grid.label, g.grid != Grid.Off) { keep(g.copy(grid = Grid.entries[(g.grid.ordinal + 1) % Grid.entries.size])) },
        Tile("Level", word(g.level), g.level) { keep(g.copy(level = !g.level)) },
        Tile("Histogram", word(g.tones), g.tones) { keep(g.copy(tones = !g.tones)) },
        Tile("Bright stripes", word(g.zebra), g.zebra) { keep(g.copy(zebra = !g.zebra)) },
        Tile("Focus outline", word(g.peak), g.peak) { keep(g.copy(peak = !g.peak)) },
        Tile("Double exp.", word(s.twice != Twice.Off), s.twice != Twice.Off) { a.set(s.copy(twice = if (s.twice == Twice.Off) Twice.First else Twice.Off)); close() }.takeIf { s.mode == Mode.Photo && !s.asked },
        Tile("RAW file", word(g.raw), g.raw) { keep(g.copy(raw = !g.raw)) }.takeIf { s.can.raw && s.mode == Mode.Photo && !s.asked },
        Tile("Processing", if (g.phone) "Phone's" else "Plain", g.phone) { keep(g.copy(phone = !g.phone)) }.takeIf { s.can.phone && !film && s.mode != Mode.Pano },
    )
    Column {
        for (row in tiles.chunked(3)) Row(Modifier.fillMaxWidth().ruled(top = false)) {
            for (t in row) Cell(t.label, t.value, false, t.on, { view.tick(); t.tap() }, Modifier.weight(1f)); repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), Arrangement.SpaceBetween) {
            Pill("Surprise me", { a.surprise(); close() }, Modifier.padding(vertical = 8.dp), icon = Glyphs.Dice); Pill("Settings", a.settings, Modifier.padding(vertical = 8.dp), icon = Glyphs.Gear)
        }
    }
}

/**
 * Tap to focus, hold to keep focus there, pinch to zoom, slide up or down for brightness, swipe sideways to change the look.
 * [under] is how much of the bottom is behind the controls, [over] how much of the top.
 */
@Composable
private fun Finder(data: EngineData, s: CameraState, a: CameraActions, meters: Meters, under: androidx.compose.ui.unit.Dp, over: androidx.compose.ui.unit.Dp, swap: (Int) -> Unit, touched: () -> Unit, viewfinder: @Composable (Modifier) -> Unit) {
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
    Box(Modifier.aspectRatio(s.framed.aspect, matchHeightConstraintsFirst = true).background(Color.Black).semantics { contentDescription = "Viewfinder" }
        .pointerInput(Unit) { detectTapGestures(onLongPress = { aim(it, size.width, size.height, true); hint = "Focus and exposure held" }) { aim(it, size.width, size.height, false) } }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var way = 0; var moved = Offset.Zero; var light = now.brightness; var zoom = now.zoom
                do {
                    val e = awaitPointerEvent(); val down = e.changes.filter { it.pressed }
                    if (down.size > 1) { way = PINCH; zoom = (zoom * e.calculateZoom()).coerceIn(0.1f, 100f); act.zoom(zoom); hint = tenths(now.zoom) + "x"; e.changes.forEach { it.consume() } }
                    else if (down.size == 1 && way != PINCH) {
                        val d = down[0].positionChange(); moved += d
                        if (way == 0 && moved.getDistance() > viewConfiguration.touchSlop) way = if (abs(moved.x) > abs(moved.y)) SIDEWAYS else UPDOWN
                        if (way == UPDOWN) {
                            sliding = true; val was = light; val r = now.can.bright
                            light = (light - d.y / size.height * 5f).coerceIn(r.start, r.endInclusive); if ((was * 3).toInt() != (light * 3).toInt()) view.tick(); act.set(now.copy(brightness = light))
                        }
                        if (way != 0) down[0].consume()
                    }
                } while (e.changes.any { it.pressed })
                sliding = false
                if (way == SIDEWAYS && abs(moved.x) > size.width * 0.16f && !now.busy) { view.tick(); swapNow(if (moved.x < 0) 1 else -1) }
            }
        }) {
        if (s.permitted) viewfinder(Modifier.fillMaxSize()) else Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Shoegaze needs the camera to take photos. Pictures stay on your phone.", textAlign = TextAlign.Center)
            Gap(18.dp); Pill("Allow camera", a.allow, strong = true)
        }
        if (s.trouble != null && s.permitted) Text(s.trouble, Modifier.align(Alignment.Center).padding(28.dp).clip(CardShape).background(Color.Black.copy(alpha = 0.62f)).padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, textAlign = TextAlign.Center)
        Canvas(Modifier.fillMaxSize().then(if (s.permitted && under == 0.dp) Modifier.registration() else Modifier)) {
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
        if (s.settings.tones) Tones(meters, Modifier.align(Alignment.TopStart).padding(12.dp).padding(top = over))
        Column(Modifier.align(Alignment.TopCenter).padding(top = over + if (s.settings.tones) 68.dp else 14.dp, start = 14.dp, end = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.twice != Twice.Off) Plate { Text(if (s.twice == Twice.First) "Take the first of two" else "Line up the second") }
            if (s.mode == Mode.Night && !s.shooting) Plate { Text("Hold still while it takes the photo", style = Type.Small) }
            s.found?.let { f -> Plate(Modifier.clickable(role = Role.Button) { a.code(f) }) { Text(f.label, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
        AnimatedVisibility(hint != null && s.counting == 0, Modifier.align(Alignment.Center), fadeIn(tween(90)), fadeOut(tween(260))) { Plate { Text(words, style = Type.Title) } }
        if (s.mode == Mode.Pano) SweepGuide(s, meters)
        if (s.permitted && s.can.zooms.size > 1 && !s.sweeping) ZoomRow(s, a, Modifier.align(Alignment.BottomCenter).padding(bottom = under + 8.dp)) { hint = tenths(now.zoom) + "x" }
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
    Row(modifier.clip(PillShape).background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 4.dp).draggable(rememberDraggableState { d ->
        val to = now.zoom * 2f.pow(-d / 260f); if ((log2(to) * 8).toInt() != (log2(now.zoom) * 8).toInt()) view.tick(); a.zoom(to); moved()
    }, Orientation.Horizontal)) {
        for (z in s.can.zooms) { val on = z == near
            Box(Modifier.height(44.dp).widthIn(min = 44.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { view.tick(); a.zoom(z) }.semantics { contentDescription = "Zoom ${short(z)}x" }.rotate(LocalTurn.current), contentAlignment = Alignment.Center) {
                Text(if (on) short(s.zoom) + "x" else short(z), color = if (on) Color.White else Color.White.copy(alpha = 0.62f), style = Type.Small.copy(fontSize = if (on) 16.sp else 13.sp))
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

/** The name of what's loaded, a way to turn it up or down, and a way to see all of them. */
@Composable
private fun LookLine(data: EngineData, s: CameraState, onTune: () -> Unit, onAll: () -> Unit) {
    val look = data.lookOf(s.recipe); val r = s.recipe; val tuned = r.strength != 1f || r.vibes.any { it.value != 0f }
    Row(Modifier.fillMaxWidth().height(46.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(PrintShape).clickable(role = Role.Button, onClickLabel = "See all looks", onClick = onAll).height(46.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Box(Modifier.size(width = 3.dp, height = 18.dp).clip(PillShape).background(Tab.of(look.cat)))
            AnimatedContent(look.name, Modifier.weight(1f, false), transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut(tween(90))) }, label = "name") { Text(it, style = Type.Title.copy(fontSize = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Icon(Glyphs.Up, null, Modifier.size(16.dp), tint = Panel.Dim)
        }
        Key(Glyphs.Adjust, "Adjust look", onTune, tint = if (tuned) LocalAccent.current.colour else Panel.Ink)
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
private fun Manual(s: CameraState, a: CameraActions, m: Meters) {
    val p = s.pro; val can = s.can; val now by rememberUpdatedState(s); var open by remember { mutableStateOf("ev") }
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
        Row(Modifier.fillMaxWidth().ruled()) { cells.forEach { (c, _) -> Cell(c.label, if (c.options.isEmpty()) c.show(c.value) else c.options[c.value.roundToInt()], c.id == g.first.id, c.changed, { open = c.id }, Modifier.weight(1f), tight = true) } }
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

@Composable
private fun ModeStrip(s: CameraState, a: CameraActions) {
    val a11y = LocalAccent.current; val now by rememberUpdatedState(s); val view = LocalView.current; val state = rememberLazyListState(); val modes = s.modes; val at = modes.indexOf(s.mode)
    if (s.busy || s.asked) { Spacer(Modifier.height(MODES)); return }
    BoxWithConstraints(Modifier.fillMaxWidth().height(MODES)) {
        val half = maxWidth / 2
        LaunchedEffect(at, modes.size) { // the chosen one comes to the middle
            val i = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
            if (i == null) state.animateScrollToItem(maxOf(0, at)) else Unit
            state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }?.let { v -> state.animateScrollBy((v.offset + v.size / 2f) - (state.layoutInfo.viewportStartOffset + state.layoutInfo.viewportEndOffset) / 2f) }
        }
        LazyRow(Modifier.fillMaxSize(), state, PaddingValues(horizontal = half - 34.dp)) {
            itemsIndexed(modes, key = { _, m -> m }) { _, m -> val on = m == s.mode; val ink by animateColorAsState(if (on) Panel.Ink else Panel.Dim, label = "mode")
                Column(Modifier.height(MODES).selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { if (!on) { view.tick(); a.set(now.copy(mode = m)) } }.padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(m.label, color = ink, style = Type.Body.copy(fontSize = 14.5.sp), maxLines = 1)
                    Box(Modifier.padding(top = 2.dp).size(4.dp).clip(CircleShape).background(if (on) a11y.colour else Color.Transparent))
                } }
        }
    }
}
private suspend fun androidx.compose.foundation.lazy.LazyListState.animateScrollBy(by: Float) { scroll { var last = 0f; androidx.compose.animation.core.animate(0f, by, animationSpec = spring(0.9f, 420f)) { v, _ -> last += scrollBy(v - last) } } }

@Composable
private fun ShutterRow(s: CameraState, a: CameraActions, m: Meters) {
    val now by rememberUpdatedState(s); var pull by remember { mutableFloatStateOf(0f) }; val view = LocalView.current
    Row(Modifier.fillMaxWidth().height(SHUTTER).padding(horizontal = 26.dp).draggable(rememberDraggableState { pull += it }, Orientation.Horizontal, onDragStarted = { pull = 0f }, onDragStopped = { // flick along the bottom to change mode
        val i = now.modes.indexOf(now.mode) + if (pull < -60) 1 else if (pull > 60) -1 else 0
        if (!now.busy && !now.asked && i in now.modes.indices && now.modes[i] != now.mode) { view.tick(); a.set(now.copy(mode = now.modes[i])) }
    }), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (s.recording) Key(if (s.paused) Glyphs.Play else Glyphs.Pause, if (s.paused) "Carry on recording" else "Pause recording", a.pause, Modifier.size(56.dp).clip(CircleShape).background(Panel.Raise))
            else if (!s.sweeping) LastPhoto(s, a)
        }
        Shutter(s, a)
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            if (s.recording && s.mode == Mode.Video) Box(Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = a.snap).semantics { contentDescription = "Take a photo while recording" }, contentAlignment = Alignment.Center) { Box(Modifier.size(38.dp).clip(CircleShape).background(Panel.Ink)) }
            else if (!s.busy && s.can.front) { val spin by animateFloatAsState(if (s.front) 180f else 0f, spring(0.7f, 200f), label = "flip"); Key(Glyphs.Flip, "Switch camera", { a.set(s.copy(front = !s.front)) }, Modifier.size(56.dp).clip(CircleShape).background(Panel.Raise).rotate(spin)) }
        }
    }
}

@Composable
private fun LastPhoto(s: CameraState, a: CameraActions) {
    val accent = LocalAccent.current; val source = remember { MutableInteractionSource() }
    val img = s.last?.let { l -> rememberPicture(l.thumb to l.thumbStamp) { android.graphics.BitmapFactory.decodeFile(l.thumb.path) } }
    val pop = remember { Animatable(1f) }; LaunchedEffect(s.last?.id) { if (s.last != null) { pop.snapTo(0.7f); pop.animateTo(1f, spring(0.5f, 400f)) } }
    Box(Modifier.size(56.dp).gives(source).scale(pop.value).clip(RoundedCornerShape(14.dp)).background(Panel.Raise).clickable(source, null, role = Role.Button, onClick = a.roll).semantics { contentDescription = "Open your photos" }, contentAlignment = Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Glyphs.Picture, null, tint = Panel.Dim)
        if (s.last?.film != null) Icon(Glyphs.Play, null, Modifier.size(20.dp), tint = Color.White)
        if (s.developing) { val t by rememberInfiniteTransition("dev").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), "dev")
            Canvas(Modifier.size(24.dp)) { drawCircle(Color.Black.copy(alpha = 0.5f), 17.dp.toPx()); drawArc(accent.colour, t, 100f, false, style = Stroke(2.dp.toPx())) } }
    }
}

/** A flat bright disc with a fine cross on it, like the release on an old press camera. Red when it films. Hold it for a burst. */
@Composable
private fun Shutter(s: CameraState, a: CameraActions) {
    val accent = LocalAccent.current; val now by rememberUpdatedState(s); val act by rememberUpdatedState(a)
    var down by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (down || s.shooting) 1f else 0f, if (down) spring(1f, 1800f) else spring(0.42f, 480f), label = "press")
    val square by animateFloatAsState(if (s.busy) 1f else 0f, spring(0.7f, 500f), label = "square")
    val face by animateColorAsState(if (s.mode.films) Panel.Red else accent.colour, label = "face"); val mark = if (s.mode.films) Color(0xFF2A0705) else accent.on
    Box(Modifier.size(84.dp).clip(CircleShape).pointerInput(Unit) {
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
            val r = size.minDimension / 2 - 1.dp.toPx(); val line = 1.5.dp.toPx() + 2.dp.toPx() * press
            drawCircle(Panel.Ink.copy(alpha = 0.9f), r - line / 2, style = Stroke(line))
            if (s.mode == Mode.Lapse || s.mode == Mode.Slow) for (i in 0 until 48) rotate(i * 7.5f) { drawLine(Panel.Black, Offset(center.x, 0f), Offset(center.x, 5.dp.toPx()), (if (s.mode == Mode.Lapse) 3f else 1.2f).dp.toPx()) }
            val inner = (r - 6.dp.toPx()) * (1 - 0.10f * press) * (1 - 0.5f * square)
            drawRoundRect(face, center - Offset(inner, inner), Size(inner * 2, inner * 2), CornerRadius(inner * (1 - 0.72f * square)))
            val k = 6.dp.toPx() * (1 - square); if (k > 0.5f) { val w = 1.2.dp.toPx(); drawLine(mark, center - Offset(k, 0f), center + Offset(k, 0f), w); drawLine(mark, center - Offset(0f, k), center + Offset(0f, k), w) }
        }
    }
}
