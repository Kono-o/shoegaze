package app.shoegaze.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.camera.Abilities
import app.shoegaze.camera.CameraRig
import app.shoegaze.camera.Flash
import app.shoegaze.camera.Pro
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

enum class Shape(val label: String, val aspect: Float) { Classic("3:4", 3f / 4), Square("1:1", 1f), Tall("9:16", 9f / 16) }

/** Taking two pictures on one frame: off, waiting for the first, or lining up the second over it. */
enum class Twice { Off, First, Second }

/** Something a QR code in view would do. */
data class Found(val label: String, val text: String)

data class CameraState(
    val recipe: Recipe = Recipe(look = "shoegaze"), val flash: Flash = Flash.Off, val timer: Int = 0, val shape: Shape = Shape.Classic,
    val brightness: Float = 0f, val counting: Int = 0, val shooting: Boolean = false,
    val permitted: Boolean = true, val last: Shot? = null, val developing: Boolean = false, val zoom: Float = 1f,
    val front: Boolean = false, val video: Boolean = false, val recording: Boolean = false, val night: Boolean = false, val twice: Twice = Twice.Off,
    val pro: Pro = Pro(), val can: Abilities = Abilities(), val settings: Settings = Settings(), val found: Found? = null,
    /** The screen itself is the flash, for the front camera. */
    val glow: Boolean = false,
) {
    /** Only flashes this camera has. The front one can use the screen. */
    val flashes get() = when { video -> if (can.light) listOf(Flash.Off, Flash.Torch) else listOf(Flash.Off); can.light -> Flash.entries; front -> listOf(Flash.Off, Flash.On); else -> listOf(Flash.Off) }
    fun nextFlash() = copy(flash = flashes[(flashes.indexOf(flash) + 1) % flashes.size])
}

/** Readings that change many times a second. Only the drawings that use them are redone. */
class Meters {
    var tones by mutableStateOf<FloatArray?>(null)
    /** How far the phone leans, in degrees. */
    var tilt by mutableFloatStateOf(0f)
    var seconds by mutableIntStateOf(0)
    var iso by mutableIntStateOf(100)
    var shutter by mutableLongStateOf(10_000_000L)
}

class CameraActions(
    val set: (CameraState) -> Unit = {}, val shoot: () -> Unit = {}, val burst: (Boolean) -> Unit = {}, val roll: () -> Unit = {},
    val focus: (Float, Float, Boolean) -> Unit = { _, _, _ -> }, val zoom: (Float) -> Unit = {}, val allow: () -> Unit = {},
    val settings: () -> Unit = {}, val code: (Found) -> Unit = {}, val star: (Look) -> Unit = {}, val surprise: () -> Unit = {},
)

private enum class Panel { Looks, Adjust, Pro, More }

@Composable
fun CameraScreen(data: EngineData, looks: List<Look>, s: CameraState, a: CameraActions, meters: Meters = remember { Meters() }, stars: Set<String> = emptySet(), viewfinder: @Composable (Modifier) -> Unit) {
    val b = LocalBody.current; val now by rememberUpdatedState(s)
    var panel by remember { mutableStateOf(Panel.Looks) }
    fun toggle(p: Panel) { panel = if (panel == p) Panel.Looks else p }
    val shelves = data.categories + ("mine" to "My looks")
    val order = remember(looks) { shelves.flatMap { (id, _) -> looks.filter { it.cat == id } } }
    Box(Modifier.fillMaxSize().background(b.shell)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).alpha(if (s.recording) 0f else 1f), verticalAlignment = Alignment.CenterVertically) {
                val quiet = s.recording
                Setting(when (s.flash) { Flash.Off -> Glyphs.BoltOff; Flash.Torch -> Glyphs.Light; else -> Glyphs.Bolt }, s.flash.label, if (s.flash == Flash.Auto) "Auto" else null, !quiet && s.flashes.size > 1) { a.set(s.nextFlash()) }
                Setting(Glyphs.Timer, if (s.timer == 0) "Timer off" else "Timer ${s.timer} seconds", if (s.timer == 0) null else "${s.timer}s", !quiet) { a.set(s.copy(timer = when (s.timer) { 0 -> 3; 3 -> 10; else -> 0 })) }
                Box(Modifier.height(48.dp).widthIn(min = 52.dp).clip(KeyShape).clickable(enabled = !quiet, role = Role.Button) { a.set(s.copy(shape = Shape.entries[(s.shape.ordinal + 1) % 3])) }.semantics { contentDescription = "Photo shape ${s.shape.label}" }, contentAlignment = Alignment.Center) {
                    Text(s.shape.label, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                GlyphKey(Glyphs.Tune, if (panel == Panel.Adjust) "Close adjustments" else "Adjust look", { toggle(Panel.Adjust) }, on = panel == Panel.Adjust, enabled = !quiet)
                if (s.can.iso != null || s.can.focus || s.can.whites.size > 1)
                    GlyphKey(Glyphs.Aperture, if (panel == Panel.Pro) "Close manual controls" else "Manual controls", { toggle(Panel.Pro) }, on = panel == Panel.Pro, enabled = !quiet, dot = s.pro.touched)
                GlyphKey(Glyphs.More, if (panel == Panel.More) "Close camera tools" else "Camera tools", { toggle(Panel.More) }, on = panel == Panel.More, enabled = !quiet)
            }
            // The LCD takes whatever height the controls leave, and never less than it can use.
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                Lcd(data, s, a, meters, { by ->
                    val i = order.indexOfFirst { it.id == now.recipe.look }
                    if (order.isNotEmpty()) a.set(now.copy(recipe = now.recipe.load(order[(i + by + order.size) % order.size])))
                }, viewfinder)
            }
            when (panel) {
                Panel.Looks -> LookShelf(shelves, looks, s.recipe.look, { a.set(s.copy(recipe = s.recipe.load(it))) }, Modifier.padding(top = 2.dp), stars = stars, onStar = a.star)
                Panel.Adjust -> Adjust(data, s, a)
                Panel.Pro -> ProPanel(s, a, meters)
                Panel.More -> MorePanel(s, a)
            }
            if (!s.recording) Row(Modifier.padding(top = 2.dp)) {
                for ((video, label) in listOf(false to "Photo", true to "Video")) Box(Modifier.height(40.dp).widthIn(min = 76.dp).clip(KeyShape).selectable(s.video == video, role = Role.Tab) { a.set(s.copy(video = video)) }, contentAlignment = Alignment.Center) {
                    Text(label, color = if (s.video == video) b.ink else b.soft, fontWeight = if (s.video == video) FontWeight.Bold else FontWeight.Normal)
                }
            } else Box(Modifier.padding(top = 2.dp).height(40.dp), contentAlignment = Alignment.Center) { Text(clock(meters.seconds), fontWeight = FontWeight.Bold, style = Text16.copy(fontFeatureSettings = "tnum")) }
            Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).alpha(if (s.recording) 0f else 1f).clip(BoxShape).background(b.groove).clickable(enabled = !s.recording, role = Role.Button, onClick = a.roll).semantics { contentDescription = "Open your photos" }) {
                    s.last?.let { FilePicture(it.thumb, it.thumbStamp, null, Modifier.fillMaxSize()) }
                    if (s.developing) Box(Modifier.fillMaxSize().background(b.ink.copy(alpha = 0.55f)))
                }
                Shutter(s, a)
                GlyphKey(Glyphs.Flip, "Switch camera", { a.set(s.copy(front = !s.front)) }, Modifier.size(56.dp).alpha(if (s.recording) 0f else 1f), enabled = !s.recording)
            }
        }
        if (s.glow) Box(Modifier.fillMaxSize().background(Color(0xFFFFF6EC)))
    }
}

fun clock(s: Int) = "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60)

@Composable
private fun Setting(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, note: String?, enabled: Boolean = true, onClick: () -> Unit) {
    val b = LocalBody.current
    Row(Modifier.height(48.dp).widthIn(min = 48.dp).clip(KeyShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }.padding(horizontal = 6.dp).alpha(if (enabled) 1f else 0.35f),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = b.ink)
        if (note != null) Text(note, Modifier.padding(start = 3.dp), fontWeight = FontWeight.Bold)
    }
}

/**
 * Tap to focus, hold to keep focus there, pinch to zoom, slide up or down for brightness,
 * swipe sideways to change the film.
 */
@Composable
private fun Lcd(data: EngineData, s: CameraState, a: CameraActions, meters: Meters, swap: (Int) -> Unit, viewfinder: @Composable (Modifier) -> Unit) {
    val now by rememberUpdatedState(s); val act by rememberUpdatedState(a); val swapNow by rememberUpdatedState(swap)
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var held by remember { mutableStateOf(false) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(focusAt, held) { if (focusAt != null) { ring.snapTo(1f); if (!held) ring.animateTo(0f, tween(900)) } }
    LaunchedEffect(s.front, s.video) { held = false; focusAt = null }
    // One line over the picture that says what just changed, then goes.
    var hint by remember { mutableStateOf<String?>(null) }; var seen by remember { mutableStateOf(s.recipe.look) }
    LaunchedEffect(s.recipe.look) { if (seen != s.recipe.look) { seen = s.recipe.look; hint = data.lookOf(s.recipe).name } }
    LaunchedEffect(hint) { if (hint != null) { kotlinx.coroutines.delay(1100); hint = null } }
    fun aim(p: Offset, w: Int, h: Int, hold: Boolean) {
        focusAt = p; held = hold
        // The LCD may show a cropped frame; the camera wants a spot in the whole one.
        val x = p.x / w; val y = p.y / h; val full = 3f / 4; val asp = now.shape.aspect
        if (asp > full) act.focus(x, 0.5f + (y - 0.5f) * full / asp, hold) else act.focus(0.5f + (x - 0.5f) * asp / full, y, hold)
    }
    Box(Modifier.aspectRatio(s.shape.aspect, matchHeightConstraintsFirst = true).clip(LcdShape).background(Color.Black).semantics { contentDescription = "Viewfinder" }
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
                        if (way == UPDOWN) { light = (light - d.y / size.height * 5f).coerceIn(-2f, 2f); act.set(now.copy(brightness = light)); hint = "Brightness ${stops(light)}" }
                        if (way != 0) down[0].consume()
                    }
                } while (e.changes.any { it.pressed })
                if (way == SIDEWAYS && abs(moved.x) > size.width * 0.16f) swapNow(if (moved.x < 0) 1 else -1)
            }
        }) {
        if (s.permitted) viewfinder(Modifier.fillMaxSize()) else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Shoegaze needs the camera to take photos. Pictures stay on your phone.", color = Color.White, style = Text16, textAlign = TextAlign.Center)
            Gap(16.dp); TextKey("Allow camera", a.allow)
        }
        Canvas(Modifier.fillMaxSize()) {
            val c = Color.White.copy(alpha = 0.45f); val thin = 1.dp.toPx()
            fun up(f: Float) = drawLine(c, Offset(size.width * f, 0f), Offset(size.width * f, size.height), thin)
            fun across(f: Float) = drawLine(c, Offset(0f, size.height * f), Offset(size.width, size.height * f), thin)
            when (s.settings.grid) {
                Grid.Off -> {}
                Grid.Thirds -> for (i in 1..2) { up(i / 3f); across(i / 3f) }
                Grid.Golden -> for (f in listOf(0.382f, 0.618f)) { up(f); across(f) }
                Grid.Square -> { val w = size.width / 4; for (i in 1..3) up(i / 4f); var y = size.height / 2 % w; while (y < size.height) { drawLine(c, Offset(0f, y), Offset(size.width, y), thin); y += w } }
                Grid.Middle -> { up(0.5f); across(0.5f) }
            }
            focusAt?.takeIf { ring.value > 0f }?.let { p ->
                val r = 30.dp.toPx() + 8.dp.toPx() * (if (held) 0f else ring.value)
                drawRect(Color.White.copy(alpha = minOf(1f, ring.value * 2)), p - Offset(r, r), Size(r * 2, r * 2), style = Stroke(if (held) 3.dp.toPx() else 1.5.dp.toPx()))
            }
        }
        if (s.settings.level) Level(meters)
        if (s.settings.tones) Tones(meters, Modifier.align(Alignment.TopStart).padding(10.dp))
        Column(Modifier.align(Alignment.TopCenter).padding(top = if (s.settings.tones) 66.dp else 12.dp, start = 12.dp, end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.recording) Plate { Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFF4D6D))); Text("REC", color = Color.White, fontWeight = FontWeight.Bold) }
            else if (s.twice != Twice.Off) Plate { Text(if (s.twice == Twice.First) "Take the first of two" else "Line up the second", color = Color.White, fontWeight = FontWeight.SemiBold) }
            s.found?.let { f -> Plate(Modifier.clickable(role = Role.Button) { a.code(f) }) { Text(f.label, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
        hint?.takeIf { s.counting == 0 }?.let { Plate(Modifier.align(Alignment.Center)) { Text(it, color = Color.White, fontFamily = BadgeFont, fontSize = 18.sp) } }
        if (s.permitted && s.can.zooms.size > 1) Row(Modifier.align(Alignment.BottomCenter).padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.38f)).padding(horizontal = 3.dp)) {
            val near = s.can.zooms.minBy { abs(log2(it / s.zoom)) }
            for (z in s.can.zooms) Box(Modifier.size(width = 44.dp, height = 44.dp).clip(CircleShape).selectable(z == near, role = Role.RadioButton) { a.zoom(z) }.semantics { contentDescription = "Zoom ${short(z)}x" }, contentAlignment = Alignment.Center) {
                Text(if (z == near) short(s.zoom) + "x" else short(z), color = Color.White, fontWeight = if (z == near) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp)
            }
        }
        if (s.counting > 0) Text("${s.counting}", Modifier.align(Alignment.Center), color = Color.White, fontFamily = BadgeFont, fontSize = 120.sp)
        if (s.shooting) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}
private const val SIDEWAYS = 1; private const val UPDOWN = 2; private const val PINCH = 3
private fun short(z: Float) = if (abs(z - z.roundToInt()) < 0.05f) "${z.roundToInt()}" else tenths(z)

@Composable
private fun Plate(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.clip(KeyShape).background(Color.Black.copy(alpha = 0.55f)).then(modifier).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
private fun BoxScope.Level(m: Meters) = Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Level" }) {
    val off = m.tilt - (m.tilt / 90f).roundToInt() * 90f; val flat = abs(off) < 0.8f
    val c = if (flat) Color(0xFFFFC8DA) else Color.White; val r = size.minDimension * 0.2f; val w = 2.dp.toPx()
    rotate(-m.tilt) { drawLine(c, center - Offset(r, 0f), center + Offset(r, 0f), w) }
    val gap = r + 8.dp.toPx(); val end = gap + 14.dp.toPx(); val turned = (m.tilt / 90f).roundToInt() % 2 != 0
    rotate(if (turned) 90f else 0f) { drawLine(c, center - Offset(end, 0f), center - Offset(gap, 0f), w); drawLine(c, center + Offset(gap, 0f), center + Offset(end, 0f), w) }
}

@Composable
private fun Tones(m: Meters, modifier: Modifier) = Canvas(modifier.size(width = 104.dp, height = 48.dp).clip(BoxShape).background(Color.Black.copy(alpha = 0.45f)).padding(4.dp).semantics { contentDescription = "Histogram" }) {
    val t = m.tones ?: return@Canvas; val w = size.width / t.size
    for ((i, v) in t.withIndex()) drawRect(if ((i < 1 || i > t.size - 2) && v > 0.45f) Color(0xFFFF6B8A) else Color.White.copy(alpha = 0.85f), Offset(i * w, size.height * (1 - v)), Size(w * 0.86f, size.height * v))
}

/** Strength and the four broad moods. Everything finer lives in the editor. */
@Composable
private fun Adjust(data: EngineData, s: CameraState, a: CameraActions) {
    val b = LocalBody.current; val r = s.recipe; val now by rememberUpdatedState(s)
    Column(Modifier.fillMaxWidth().height(PANEL).padding(horizontal = 20.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        Text(data.lookOf(r).name, fontFamily = BadgeFont, fontSize = 16.sp, color = b.ink)
        Pairing(
            { Dial("Brightness", s.brightness, -2f, 2f, 0f, { a.set(now.copy(brightness = it)) }, show = ::stops) },
            { Dial("Strength", r.strength, 0f, 1f, 1f, { a.set(now.copy(recipe = now.recipe.copy(strength = it))) }) })
        data.vibes.chunked(2).forEach { row ->
            Pairing(*row.map { v -> @Composable { Dial(v.label, r.vibes[v.id] ?: 0f, -1f, 1f, 0f, { a.set(now.copy(recipe = now.recipe.copy(vibes = now.recipe.vibes + (v.id to it)))) }) } }.toTypedArray())
        }
    }
}
private val PANEL = 188.dp

fun shutterText(ns: Long): String = if (ns >= 300_000_000L) tenths(ns / 1e9f) + " s" else "1/${(1e9 / ns).roundToInt().let { if (it > 100) (it / 5f).roundToInt() * 5 else it }}"

/** One setting at a time, each able to go back to automatic. */
@Composable
private fun ProPanel(s: CameraState, a: CameraActions, m: Meters) {
    val b = LocalBody.current; val p = s.pro; val can = s.can; val now by rememberUpdatedState(s)
    fun set(n: Pro) = a.set(now.copy(pro = n))
    val rows = buildList {
        if (can.iso != null) { add(Triple("iso", "ISO", "${p.iso ?: m.iso}" to (p.iso != null))); add(Triple("shutter", "Shutter", shutterText(p.shutter ?: m.shutter) to (p.shutter != null))) }
        if (can.whites.size > 1) add(Triple("white", "White", CameraRig.WHITES.getValue(p.white) to (p.white != android.hardware.camera2.CameraMetadata.CONTROL_AWB_MODE_AUTO)))
        if (can.focus) add(Triple("focus", "Focus", (p.focus?.let { "${(it * 100).roundToInt()}" } ?: "Auto") to (p.focus != null)))
    }
    var open by remember { mutableStateOf(rows.firstOrNull()?.first ?: "") }
    Column(Modifier.fillMaxWidth().height(PANEL).padding(horizontal = 16.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, label, state) in rows) Column(Modifier.weight(1f).height(64.dp).clip(KeyShape).background(if (id == open) b.ink else b.lift).selectable(id == open, role = Role.Tab) { open = id }.padding(horizontal = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                val ink = if (id == open) b.shell else b.ink
                Text(label, color = ink.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
                Text(state.first, color = ink, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(if (state.second) "Manual" else "Auto", color = ink.copy(alpha = 0.8f), fontSize = 12.sp, maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f)) {
                when (open) {
                    "iso" -> can.iso?.let { r -> val v = p.iso ?: m.iso; Dial("ISO", log2(v.toFloat()), log2(r.first.toFloat()), log2(r.last.toFloat()), log2(m.iso.coerceIn(r).toFloat()), { set(now.pro.copy(iso = 2f.pow(it).roundToInt().coerceIn(r))) }, show = { "${2f.pow(it).roundToInt()}" }) }
                    "shutter" -> can.shutter?.let { r ->
                        // Moving pictures need a new frame every thirtieth of a second.
                        val top = if (s.video) minOf(r.last, 33_000_000L) else r.last; val low = maxOf(r.first, 50_000L)
                        fun l(ns: Long) = log2(ns.coerceIn(low, top) / 1000f)
                        Dial("Shutter", l(p.shutter ?: m.shutter), l(low), l(top), l(m.shutter), { set(now.pro.copy(shutter = (2f.pow(it) * 1000).toLong().coerceIn(low, top))) }, show = { shutterText((2f.pow(it) * 1000).toLong()) })
                    }
                    "white" -> FlowRow { can.whites.forEach { w -> Pick(CameraRig.WHITES.getValue(w), p.white == w) { set(p.copy(white = w)) } } }
                    "focus" -> Dial("Focus", p.focus ?: 0f, 0f, 1f, 0f, { set(now.pro.copy(focus = it)) }, show = { if (it < 0.02f) "Far away" else if (it > 0.98f) "As close as it goes" else "${(it * 100).roundToInt()}" })
                }
            }
            if (open != "white") TextKey("Auto", { set(when (open) { "iso" -> p.copy(iso = null); "shutter" -> p.copy(shutter = null); else -> p.copy(focus = null) }) }, enabled = when (open) { "iso" -> p.iso != null; "shutter" -> p.shutter != null; else -> p.focus != null })
        }
    }
}

private class Tile(val label: String, val note: String?, val on: Boolean, val tap: () -> Unit)

@Composable
private fun MorePanel(s: CameraState, a: CameraActions) {
    val b = LocalBody.current; val g = s.settings
    fun keep(n: Settings) = a.set(s.copy(settings = n))
    fun word(on: Boolean) = if (on) "On" else "Off"
    val tiles = listOfNotNull(
        Tile("Grid", if (g.grid == Grid.Off) "Off" else g.grid.label, g.grid != Grid.Off) { keep(g.copy(grid = Grid.entries[(g.grid.ordinal + 1) % Grid.entries.size])) },
        Tile("Level", word(g.level), g.level) { keep(g.copy(level = !g.level)) },
        Tile("Histogram", word(g.tones), g.tones) { keep(g.copy(tones = !g.tones)) },
        Tile("Double exposure", word(s.twice != Twice.Off), s.twice != Twice.Off) { a.set(s.copy(twice = if (s.twice == Twice.Off) Twice.First else Twice.Off)) }.takeIf { !s.video },
        Tile("Night", word(s.night), s.night) { a.set(s.copy(night = !s.night)) }.takeIf { s.can.night && !s.video },
        Tile("RAW", word(g.raw), g.raw) { keep(g.copy(raw = !g.raw)) }.takeIf { s.can.raw && !s.video },
        Tile("Surprise me", null, false, a.surprise), Tile("Settings", null, false, a.settings),
    )
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().height(PANEL).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        items(tiles, key = { it.label }) { t ->
            Column(Modifier.height(56.dp).clip(KeyShape).background(if (t.on) b.ink else b.lift).clickable(role = if (t.note == null) Role.Button else Role.Switch, onClick = t.tap).padding(horizontal = 10.dp), Arrangement.Center) {
                Text(t.label, color = if (t.on) b.shell else b.ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (t.note != null) Text(t.note, color = if (t.on) b.shell else b.soft, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun Pairing(vararg cells: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
    cells.forEach { Box(Modifier.weight(1f)) { it() } }
}

/** Three rings that drift apart when pressed: the logo, and the only bright thing on the body. Hold it for a burst. */
@Composable
private fun Shutter(s: CameraState, a: CameraActions) {
    val b = LocalBody.current; val now by rememberUpdatedState(s); val act by rememberUpdatedState(a)
    var down by remember { mutableStateOf(false) }
    val drift by animateFloatAsState(if (down || s.shooting) 1f else 0f, tween(if (down) 90 else 420), label = "drift")
    val square by animateFloatAsState(if (s.recording) 1f else 0f, tween(180), label = "square")
    Box(Modifier.size(84.dp).clip(CircleShape).pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(); if (!now.permitted) return@awaitEachGesture
            down = true
            try {
                val up = try { withTimeout(380) { waitForUpOrCancellation() to true } } catch (_: PointerEventTimeoutCancellationException) { null }
                if (up != null) { if (up.first != null) act.shoot() }
                else if (now.video || now.twice != Twice.Off || now.counting > 0) { if (waitForUpOrCancellation() != null) act.shoot() }
                else { act.burst(true); try { waitForUpOrCancellation() } finally { act.burst(false) } }
            } finally { down = false }
        }
    }.semantics {
        role = Role.Button; contentDescription = when { s.counting > 0 -> "Cancel timer"; s.recording -> "Stop recording"; s.video -> "Start recording"; else -> "Take photo" }
        if (s.permitted) onClick { a.shoot(); true } else disabled()
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2; val w = 5.dp.toPx(); val d = 8.dp.toPx() * drift
            for (i in 2 downTo 1) drawCircle(b.bloom.copy(alpha = 0.32f * drift), r - w - 8.dp.toPx(), center + Offset(d * i * 0.9f, 0f), style = Stroke(w))
            drawCircle(b.ink, r - w / 2, style = Stroke(w))
            val inner = (r - w - 5.dp.toPx() - 3.dp.toPx() * drift) * (1 - 0.45f * square); val at = center - Offset(d * 0.3f, 0f)
            drawRoundRect(b.bloom, at - Offset(inner, inner), Size(inner * 2, inner * 2), CornerRadius(inner * (1 - 0.72f * square)))
            if (s.video && !s.recording) drawCircle(b.shell, inner * 0.22f, at)
        }
    }
}
