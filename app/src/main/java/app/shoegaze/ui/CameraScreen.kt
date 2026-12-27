package app.shoegaze.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.camera.Flash
import app.shoegaze.data.Shot
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.Look
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.lookOf

enum class Shape(val label: String, val aspect: Float) { Classic("3:4", 3f / 4), Square("1:1", 1f), Tall("9:16", 9f / 16) }

data class CameraState(
    val recipe: Recipe = Recipe(look = "shoegaze"), val flash: Flash = Flash.Off, val timer: Int = 0, val shape: Shape = Shape.Classic,
    val grid: Boolean = false, val brightness: Float = 0f, val counting: Int = 0, val shooting: Boolean = false,
    val permitted: Boolean = true, val last: Shot? = null, val developing: Boolean = false, val zoom: Float = 1f,
)

class CameraActions(
    val recipe: (Recipe) -> Unit = {}, val flash: () -> Unit = {}, val timer: () -> Unit = {}, val shape: () -> Unit = {}, val grid: () -> Unit = {},
    val flip: () -> Unit = {}, val shoot: () -> Unit = {}, val roll: () -> Unit = {}, val focus: (Float, Float) -> Unit = { _, _ -> },
    val zoom: (Float) -> Unit = {}, val brightness: (Float) -> Unit = {}, val allow: () -> Unit = {},
)

@Composable
fun CameraScreen(data: EngineData, looks: List<Look>, s: CameraState, a: CameraActions, viewfinder: @Composable (Modifier) -> Unit) {
    val b = LocalBody.current
    var tuning by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(b.shell).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Setting(if (s.flash == Flash.Off) Glyphs.BoltOff else Glyphs.Bolt, s.flash.label, if (s.flash == Flash.Auto) "Auto" else null, a.flash)
            Setting(Glyphs.Timer, if (s.timer == 0) "Timer off" else "Timer ${s.timer} seconds", if (s.timer == 0) null else "${s.timer}s", a.timer)
            Box(Modifier.height(48.dp).widthIn(min = 56.dp).clip(KeyShape).clickable(role = Role.Button, onClick = a.shape).semantics { contentDescription = "Photo shape ${s.shape.label}" }, contentAlignment = Alignment.Center) {
                Text(s.shape.label, fontWeight = FontWeight.Bold)
            }
            GlyphKey(Glyphs.Grid, if (s.grid) "Hide grid" else "Show grid", a.grid, on = s.grid)
            GlyphKey(Glyphs.Tune, if (tuning) "Close adjustments" else "Adjust look", { tuning = !tuning }, on = tuning)
        }
        // The LCD takes whatever height the controls leave, and never less than it can use.
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Lcd(s, a, viewfinder)
        }
        if (tuning) Adjust(data, s, a) else LookShelf(data.categories + ("mine" to "My looks"), looks, s.recipe.look, { a.recipe(s.recipe.load(it)) }, Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(BoxShape).background(b.groove).clickable(role = Role.Button, onClick = a.roll).semantics { contentDescription = "Open your photos" }) {
                s.last?.let { FilePicture(it.thumb, it.thumbStamp, null, Modifier.fillMaxSize()) }
                if (s.developing) Box(Modifier.fillMaxSize().background(b.ink.copy(alpha = 0.55f)))
            }
            Shutter(s, a.shoot)
            GlyphKey(Glyphs.Flip, "Switch camera", a.flip, Modifier.size(56.dp))
        }
    }
}

@Composable
private fun Setting(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, note: String?, onClick: () -> Unit) {
    val b = LocalBody.current
    Row(Modifier.height(48.dp).widthIn(min = 48.dp).clip(KeyShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        androidx.compose.material3.Icon(icon, null, tint = b.ink)
        if (note != null) Text(note, Modifier.padding(start = 4.dp), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Lcd(s: CameraState, a: CameraActions, viewfinder: @Composable (Modifier) -> Unit) {
    val b = LocalBody.current
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(focusAt) { if (focusAt != null) { ring.snapTo(1f); ring.animateTo(0f, tween(900)) } }
    Box(Modifier.aspectRatio(s.shape.aspect, matchHeightConstraintsFirst = true).clip(LcdShape).background(Color.Black)
        .pointerInput(s.shape) {
            detectTapGestures { p ->
                focusAt = p
                // The LCD may show a cropped frame; the camera wants a spot in the whole one.
                val x = p.x / size.width; val y = p.y / size.height
                val full = 3f / 4; val asp = s.shape.aspect
                if (asp > full) a.focus(x, 0.5f + (y - 0.5f) * full / asp) else a.focus(0.5f + (x - 0.5f) * asp / full, y)
            }
        }
        .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> if (z != 1f) a.zoom(z) } }) {
        if (s.permitted) viewfinder(Modifier.fillMaxSize()) else Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Shoegaze needs the camera to take photos. Pictures stay on your phone.", color = Color.White, style = Text16, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Gap(16.dp); TextKey("Allow camera", a.allow)
        }
        Canvas(Modifier.fillMaxSize()) {
            if (s.grid) for (i in 1..2) {
                val x = size.width * i / 3; val y = size.height * i / 3; val c = Color.White.copy(alpha = 0.45f)
                drawLine(c, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()); drawLine(c, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            focusAt?.takeIf { ring.value > 0f }?.let { p ->
                val r = 30.dp.toPx() + 8.dp.toPx() * ring.value
                drawRect(Color.White.copy(alpha = minOf(1f, ring.value * 2)), p - Offset(r, r), Size(r * 2, r * 2), style = Stroke(1.5.dp.toPx()))
            }
        }
        if (s.zoom > 1.05f) Text(tenths(s.zoom) + "x", Modifier.align(Alignment.TopCenter).padding(10.dp), color = Color.White, fontWeight = FontWeight.Bold)
        if (s.counting > 0) Text("${s.counting}", Modifier.align(Alignment.Center), color = Color.White, fontFamily = BadgeFont, fontSize = 120.sp)
        if (s.shooting) Box(Modifier.fillMaxSize().background(Color.Black))
    }
}

/** Strength and the four broad moods. Everything finer lives in the editor. */
@Composable
private fun Adjust(data: EngineData, s: CameraState, a: CameraActions) {
    val b = LocalBody.current; val r = s.recipe
    Column(Modifier.fillMaxWidth().height(186.dp).padding(horizontal = 20.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        Text(data.lookOf(r).name, fontFamily = BadgeFont, fontSize = 16.sp, color = b.ink)
        Pairing(
            { Dial("Brightness", s.brightness, -2f, 2f, 0f, a.brightness, show = ::stops) },
            { Dial("Strength", r.strength, 0f, 1f, 1f, { a.recipe(r.copy(strength = it)) }) })
        data.vibes.chunked(2).forEach { row ->
            Pairing(*row.map { v -> @Composable { Dial(v.label, r.vibes[v.id] ?: 0f, -1f, 1f, 0f, { a.recipe(r.copy(vibes = r.vibes + (v.id to it))) }) } }.toTypedArray())
        }
    }
}

@Composable
fun Pairing(vararg cells: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
    cells.forEach { Box(Modifier.weight(1f)) { it() } }
}

/** Three rings that drift apart when pressed: the logo, and the only bright thing on the body. */
@Composable
private fun Shutter(s: CameraState, onClick: () -> Unit) {
    val b = LocalBody.current
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val drift by androidx.compose.animation.core.animateFloatAsState(if (down || s.shooting) 1f else 0f, tween(if (down) 90 else 420), label = "drift")
    Box(Modifier.size(84.dp).clip(CircleShape).clickable(touch, null, enabled = s.permitted, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = if (s.counting > 0) "Cancel timer" else "Take photo" }) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2; val w = 5.dp.toPx(); val d = 8.dp.toPx() * drift
            for (i in 2 downTo 1) drawCircle(b.bloom.copy(alpha = 0.32f * drift), r - w - 8.dp.toPx(), center + Offset(d * i * 0.9f, 0f), style = Stroke(w))
            drawCircle(b.ink, r - w / 2, style = Stroke(w))
            drawCircle(b.bloom, r - w - 5.dp.toPx() - 3.dp.toPx() * drift, center - Offset(d * 0.3f, 0f))
        }
    }
}
