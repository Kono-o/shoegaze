package app.shoegaze.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.shoegaze.engine.Stroke
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One fixed blemish, on the level picture. [r] is in short-side units. */
data class Heal(val x: Float, val y: Float, val fromX: Float, val fromY: Float, val r: Float) {
    fun flat() = listOf(x, y, fromX, fromY, r)
}

/** A small copy of the photo, for finding a clean patch to borrow from and for picking colours. */
class Patch(private val light: FloatArray, private val w: Int, private val h: Int, private val px: IntArray? = null) {
    /** Average colour around a spot in the file, in linear light. */
    fun colour(x: Float, y: Float): List<Float>? {
        val p = px ?: return null; val cx = (x * w).toInt(); val cy = (y * h).toInt(); val sum = FloatArray(3); var n = 0
        for (yy in cy - 2..cy + 2) for (xx in cx - 2..cx + 2) if (xx in 0 until w && yy in 0 until h) { val c = p[yy * w + xx]; for (k in 0..2) { val v = (c shr (16 - 8 * k) and 255) / 255f; sum[k] += if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }; n++ }
        return if (n == 0) null else sum.map { it / n }
    }
    private fun at(x: Float, y: Float) = light[(y * h).toInt().coerceIn(0, h - 1) * w + (x * w).toInt().coerceIn(0, w - 1)]

    /** The calmest nearby place whose brightness matches. [aspect] is the level picture's, [map] goes from there to the file. */
    fun source(x: Float, y: Float, r: Float, aspect: Float, map: (Float, Float) -> Pair<Float, Float>): Pair<Float, Float> {
        val px = r / max(aspect, 1f); val py = r / max(1 / aspect, 1f)
        fun ring(cx: Float, cy: Float, k: Float) = List(12) { i -> val t = i * 0.5236f; map(cx + cos(t) * px * k, cy + sin(t) * py * k).let { (a, b) -> at(a, b) } }
        val around = ring(x, y, 1.15f).average()
        var best = x + px * 2.4f to y; var least = Double.MAX_VALUE
        for (d in listOf(2.3f, 3.4f, 5f)) for (i in 0 until 12) {
            val t = i * 0.5236f; val cx = x + cos(t) * px * d; val cy = y + sin(t) * py * d
            if (cx - px < 0 || cx + px > 1 || cy - py < 0 || cy + py > 1) continue
            val seen = ring(cx, cy, 1f) + ring(cx, cy, 0.55f) + map(cx, cy).let { (a, b) -> at(a, b) }; val mean = seen.average()
            val rough = sqrt(seen.sumOf { (it - mean) * (it - mean) } / seen.size)
            val cost = rough + abs(mean - around) * 0.6 + d * 0.002
            if (cost < least) { least = cost; best = cx to cy }
        }
        return best
    }

    companion object {
        fun of(b: Bitmap): Patch {
            val k = 384f / max(b.width, b.height); val w = max(8, (b.width * k).roundToInt()); val h = max(8, (b.height * k).roundToInt())
            val s = Bitmap.createScaledBitmap(b, w, h, true); val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h); if (s !== b) s.recycle()
            return Patch(FloatArray(px.size) { val c = px[it]; ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) / 255f }, w, h, px)
        }
    }
}

/** Where things on the whole, level picture land in the cropped view, and back. */
class Frame(private val crop: List<Float>, private val degrees: Float, private val aspect: Float, private val leanV: Float = 0f, private val leanH: Float = 0f) {
    fun toPicture(x: Float, y: Float) = Geometry.level(crop[0] + x * crop[2], crop[1] + y * crop[3], degrees, aspect, leanV, leanH)
    fun toView(x: Float, y: Float) = Geometry.tilt(x, y, degrees, aspect, leanV, leanH).let { (a, b) -> (a - crop[0]) / crop[2] to (b - crop[1]) / crop[3] }
    /** Pixels in the view per short-side unit of the picture. */
    fun unit(viewW: Float, viewH: Float) = min(viewW / crop[2], viewH / crop[3]) * Geometry.zoom(degrees, aspect)
}

/** Tap to fix a spot. The solid ring is the blemish, the thin one is where the clean patch comes from. */
@Composable
fun HealOverlay(spots: List<Heal>, picked: Int, frame: Frame, onAdd: (Float, Float) -> Unit, onPick: (Int) -> Unit, onChange: (Int, Heal) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(spots); val at by rememberUpdatedState(picked); val f by rememberUpdatedState(frame)
    val add by rememberUpdatedState(onAdd); val z by rememberUpdatedState(LocalZoom.current); val accent = LocalAccent.current.colour
    Canvas(modifier.semantics { contentDescription = "Tap a spot to fix it" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); val w = size.width.toFloat(); val h = size.height.toFloat()
            fun o(x: Float, y: Float) = f.toView(x, y).let { (a, b) -> Offset(a * w, b * h) }
            val reach = 26.dp.toPx() / z; val s = now
            var i = -1; var source = false; var near = Float.MAX_VALUE
            fun test(k: Int, src: Boolean) { val c = if (src) o(s[k].fromX, s[k].fromY) else o(s[k].x, s[k].y); val r = (c - d.position).getDistance(); if (r < max(reach, s[k].r * f.unit(w, h)) && r < near) { near = r; i = k; source = src } }
            if (at in s.indices) { test(at, false); test(at, true) }
            for (k in s.indices) if (k != at) test(k, false)
            if (i >= 0) onPick(i)
            var held = s.getOrNull(i); var last = d.position; var moved = false
            val up = drag(d.id) { c ->
                c.consume(); val spot = held ?: return@drag
                if (!moved && (c.position - d.position).getDistance() < viewConfiguration.touchSlop) return@drag
                moved = true
                val (ax, ay) = f.toPicture(last.x / w, last.y / h); val (bx, by) = f.toPicture(c.position.x / w, c.position.y / h); last = c.position
                val dx = bx - ax; val dy = by - ay
                fun g(v: Float) = v.coerceIn(0f, 1f)
                held = if (source) spot.copy(fromX = g(spot.fromX + dx), fromY = g(spot.fromY + dy)) else spot.copy(x = g(spot.x + dx), y = g(spot.y + dy), fromX = g(spot.fromX + dx), fromY = g(spot.fromY + dy))
                onChange(i, held!!)
            }
            if (moved) onDone() else if (i < 0 && up) add(d.position.x / w, d.position.y / h)
        }
    }) {
        val unit = frame.unit(size.width, size.height); fun dp(v: Float) = v.dp.toPx() / z
        fun o(x: Float, y: Float) = frame.toView(x, y).let { (a, b) -> Offset(a * size.width, b * size.height) }
        fun ring(c: Offset, r: Float, wide: Float, ink: Color = Color.White) { drawCircle(Color.Black.copy(alpha = 0.4f), r, c, style = Line(wide + dp(2f))); drawCircle(ink, r, c, style = Line(wide)) }
        spots.forEachIndexed { i, s ->
            val c = o(s.x, s.y); val r = max(s.r * unit, dp(5f))
            if (i == picked) {
                val e = o(s.fromX, s.fromY); val d = e - c; val n = d.getDistance()
                if (n > r * 2) drawLine(Color.White, c + d * (r / n), e - d * (r / n), dp(1.5f))
                ring(e, r, dp(1f))
            }
            if (i == picked) ring(c, r, dp(2.5f), accent) else ring(c, r, dp(1f))
        }
    }
}

// ---- Touching up

private const val KIND = 0; private const val AX = 1; private const val AY = 2; private const val FEATHER = 5; private const val INVERT = 6; private const val TOUCHED = 7
private const val FIRST = 8; private const val BRUSHED = 3f

/**
 * Brushes that each do one job. Underneath, a painted area with its settings filled in, so everything they do can be
 * undone, turned down or finished off in Areas. [set] says which numbers of the area it moves, at full strength.
 */
enum class Touch(val label: String, val hint: String, val set: Map<Int, Float>, val flow: Float) {
    Smooth("Smooth", "Paint over skin to smooth it.", mapOf(18 to 1f), 0.7f),
    Lighten("Lighten", "Paint light in. Go over it again for more.", mapOf(8 to 1.4f), 0.4f),
    Darken("Darken", "Paint shade in. Go over it again for more.", mapOf(8 to -1.4f), 0.4f),
    Teeth("Teeth", "Paint over teeth to whiten them.", mapOf(8 to 0.55f, 9 to -0.35f, 15 to -0.85f), 0.8f),
    Eyes("Eyes", "Paint over eyes to brighten them.", mapOf(8 to 0.8f, 15 to 0.25f, 16 to 0.6f, 17 to 0.5f), 0.8f),
    Shine("Shine", "Paint over shiny skin to take the glare off.", mapOf(13 to -1f, 19 to -0.6f), 0.7f),
    Drain("No colour", "Paint to turn that part black and white.", mapOf(15 to -1f), 1f);

    fun area(amount: Float) = List(Geometry.STRIDE) { i -> if (i == KIND) BRUSHED else (set[i] ?: 0f) * amount }
    companion object {
        /** Which of these made area [m], and how strongly, or null when it has been changed into something else. */
        fun of(m: List<Float>): Pair<Touch, Float>? {
            if (m[KIND].roundToInt() != 3 || m[INVERT] > 0.5f) return null
            for (t in entries) { val (at, full) = t.set.entries.first(); val k = m[at] / full
                if (k > 0.01f && (FIRST until Geometry.STRIDE).all { abs(m[it] - (t.set[it] ?: 0f) * k) < 0.004f }) return t to k }
            return null
        }
    }
}
private fun Edit.touch(t: Touch) = areas.firstOrNull { Touch.of(area(it))?.first == t }

/** Paints area strokes. [claim] is asked for the area as the finger lands, and may make it. */
@Composable
private fun BrushOverlay(edit: Edit, hand: Hand, flow: Float, over: Boolean, claim: () -> Int?, modifier: Modifier) {
    val z by rememberUpdatedState(LocalZoom.current); val ask by rememberUpdatedState(claim); val f by rememberUpdatedState(flow); val top by rememberUpdatedState(over); val accent = LocalAccent.current.colour
    var at by remember { mutableStateOf<Offset?>(null) }; var flash by remember { mutableStateOf(false) }; val first = remember { hand.size to hand.soft }
    LaunchedEffect(hand.size, hand.soft) { if (first != hand.size to hand.soft) { flash = true; kotlinx.coroutines.delay(800); flash = false } }
    Canvas(modifier.semantics { contentDescription = if (hand.rub) "Erase" else "Paint" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); val undo = edit.recipe; val area = ask() ?: return@awaitEachGesture; val before = edit.recipe.strokes; val c = edit.list("crop"); val r = hand.size / z
            fun pt(o: Offset) = listOf(round4(c[0] + o.x / size.width * c[2]), round4(c[1] + o.y / size.height * c[3]))
            val step = r * min(size.width / c[2], size.height / c[3]) * 0.22f
            var pts = pt(d.position); var last = d.position; at = d.position; hand.painting = true
            fun lay() = edit.set(edit.recipe.copy(strokes = before + Stroke(area, r, hand.rub, pts, f, top, hand.soft)))
            lay()
            val lifted = drag(d.id) { e -> e.consume(); at = e.position; if ((e.position - last).getDistance() >= step && pts.size < 1600) { last = e.position; pts = pts + pt(e.position); lay() } }
            at = null; hand.painting = false
            // A second finger landing early means it was a pinch all along.
            if (!lifted && pts.size < 16) edit.set(undo) else edit.keep()
        }
    }) {
        val c = edit.list("crop"); val o = at ?: if (flash) center else return@Canvas; val r = hand.size / z * min(size.width / c[2], size.height / c[3])
        drawCircle(Color.Black.copy(alpha = 0.35f), r, o, style = Line(3.dp.toPx() / z)); drawCircle(if (hand.rub) Panel.Red else accent, r, o, style = Line(1.5.dp.toPx() / z))
        if (flash) drawCircle(Color.White.copy(alpha = 0.6f), r * (1 - hand.soft * 0.8f), o, style = Line(1.dp.toPx() / z))
    }
}
private fun round4(v: Float) = (v * 1e4f).roundToInt() / 1e4f

@Composable
fun TouchOverlay(edit: Edit, hand: Hand, t: Touch, modifier: Modifier) = key(t) {
    BrushOverlay(edit, hand, t.flow, false, { edit.touch(t) ?: if (hand.rub) null else edit.freeArea?.also { edit.area(it, t.area(0.7f)) } }, modifier)
}

private fun brush(hand: Hand) = listOf(Gauge("size", "Size", hand.size, 0.01f, 0.3f, 0.06f, { "${(it * 100).roundToInt()}" }, changed = false) { hand.size = it },
    Gauge("edge", "Soft edge", hand.soft, 0.05f, 1f, 0.5f, { "${(it * 100).roundToInt()}" }, changed = false) { hand.soft = it })

@Composable
fun TouchPanel(edit: Edit, hand: Hand, t: Touch) {
    var open by remember { mutableStateOf<String?>(null) }; val at = edit.touch(t); val amount = at?.let { Touch.of(edit.area(it)) }?.second ?: 0.7f; val full = at == null && edit.freeArea == null
    Column {
        Gauges(listOf(Gauge("amount", "Strength", amount, 0.02f, 1f, 0.7f, { "${(it * 100).roundToInt()}" }, changed = at != null) { v -> at?.let { edit.area(it, t.area(v)) } }) + brush(hand) +
            if (t == Touch.Smooth) listOf(gauge(edit, edit.data.byId.getValue("skin_soft"), "All skin")) else emptyList(), open, { open = it }, edit::keep)
        Presses {
            if (at == null) Text(if (full) "All ${Geometry.MASKS} areas are in use. Remove one in Areas first." else t.hint, color = Panel.Dim)
            else { Press("Paint", Glyphs.Brush, on = !hand.rub) { hand.rub = false }; Press("Erase", Glyphs.Eraser, on = hand.rub) { hand.rub = true }; Press("Clear", Glyphs.Bin) { hand.rub = false; edit.removeArea(at) } }
        }
    }
}

@Composable
fun HealPanel(edit: Edit, hand: Hand) {
    val all = edit.heals; val at = hand.spot
    Column {
        Gauges(listOf(Gauge("size", "Size", hand.spotSize, 0.006f, 0.12f, 0.025f, { "${(it * 1000).roundToInt()}" }, changed = false) { s -> hand.spotSize = s; if (at in all.indices) edit.heals = edit.heals.mapIndexed { k, o -> if (k == at) o.copy(r = s) else o } }), "size", {}, edit::keep)
        Presses {
            if (all.isEmpty()) Text("Tap a blemish, speck or stray hair.", color = Panel.Dim)
            else {
                Text(if (all.size >= Geometry.HEALS) "All ${Geometry.HEALS} used" else "${all.size} of ${Geometry.HEALS}", Modifier.padding(end = 6.dp), color = Panel.Dim, style = Type.Small)
                Press("Remove", Glyphs.Bin, enabled = at in all.indices) { edit.heals = all.filterIndexed { i, _ -> i != at }; edit.keep(); hand.spot = all.size - 2 }
                Press("Remove all") { edit.heals = emptyList(); edit.keep(); hand.spot = -1 }
            }
        }
    }
}

// ---- Areas

/** Ways of saying which part of the photo. [start] is the area as it arrives, in the cropped view. */
private enum class Kind(val label: String, val icon: ImageVector, vararg val start: Float) {
    Gradient("Gradient", Glyphs.Slope, 1f, 0.5f, 0.15f, 0.5f, 0.55f, 0.5f), Spot("Spot", Glyphs.Spot, 2f, 0.5f, 0.45f, 0.25f, 0.22f, 0.6f), Brush("Brush", Glyphs.Brush, 3f),
    Person("People", Glyphs.Person, 6f), Colour("Colour", Glyphs.Dropper, 4f, 0.5f, 0.5f, 0.5f, 0f, 0.25f), Light("Brightness", Glyphs.Sun, 5f, 0.6f, 1f, 0f, 0f, 0.3f), Whole("Everything", Glyphs.Whole, 7f);
    val id get() = start[0].toInt()
    companion object { fun of(m: List<Float>) = entries.first { it.id == m[KIND].roundToInt().coerceIn(1, 7) } }
}
private val FIELDS = listOf(8 to "Exposure", 9 to "Warmth", 10 to "Tint", 11 to "Hue", 12 to "Contrast", 13 to "Highlights", 14 to "Shadows", 15 to "Saturation", 16 to "Clarity", 17 to "Texture", 18 to "Smooth", 19 to "Whites")

/** The areas in use, and a way to add one. */
@Composable
fun AreaHead(edit: Edit, hand: Hand) {
    val used = edit.areas; val accent = LocalAccent.current
    if (used.isEmpty()) { Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) { Text("Change just part of the photo", style = Type.Strong) }; return }
    Row(Modifier.fillMaxSize().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 10.dp)) {
            items(used) { i -> val on = i == hand.area && !hand.adding; val k = Kind.of(edit.area(i)); val t = Touch.of(edit.area(i))?.first
                Box(Modifier.size(44.dp).selectable(on, role = Role.Tab) { hand.area = i; hand.adding = false; hand.over = false }.semantics { contentDescription = "${t?.label ?: k.label} area ${used.indexOf(i) + 1}" }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) Panel.Ink else Panel.Raise), contentAlignment = Alignment.Center) { Icon(if (t != null) Glyphs.Retouch else k.icon, null, Modifier.size(20.dp), tint = if (on) Panel.Black else Panel.Ink) }
                } }
            if (edit.freeArea != null) item { Key(Glyphs.Add, "Add an area", { hand.adding = !hand.adding }, on = hand.adding) }
        }
        if (!hand.adding) { Key(Glyphs.Eye, if (hand.show) "Hide what's covered" else "Show what's covered", { hand.show = !hand.show }, tint = if (hand.show) accent.colour else Panel.Ink)
            Key(Glyphs.Bin, "Remove this area", { hand.over = false; val i = hand.area; edit.removeArea(i); edit.areas.lastOrNull()?.let { hand.area = it } }) }
    }
}

@Composable
fun AreasPanel(edit: Edit, hand: Hand) {
    val used = edit.areas; var open by remember { mutableStateOf<String?>(null) }
    if (used.isEmpty() || hand.adding || hand.area !in used) {
        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) { for (row in Kind.entries.chunked(4)) Row(Modifier.weight(1f)) {
            for (k in row) Column(Modifier.weight(1f).fillMaxHeight().clip(PrintShape).clickable(role = Role.Button) {
                val i = edit.freeArea ?: return@clickable; val m = k.start.toList() + List(Geometry.STRIDE - k.start.size) { 0f }
                hand.over = false; hand.rub = false; hand.show = false
                // The brush waits for its first stroke; the rest have something to show at once.
                edit.area(i, if (k == Kind.Colour) edit.colourAt(0.5f, 0.5f).let { c -> m.toMutableList().apply { c?.forEachIndexed { n, v -> this[1 + n] = v } } } else Geometry.fromView(m, edit.list("crop")))
                edit.keep(); hand.area = i; hand.adding = false; open = null
            }.semantics(true) { contentDescription = "Add ${k.label.lowercase()} area" }, Arrangement.Center, Alignment.CenterHorizontally) { Icon(k.icon, null, Modifier.size(26.dp)); Gap(7.dp); Text(k.label, style = Type.Small) }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        } }
        return
    }
    val i = hand.area; val m = edit.area(i); val k = Kind.of(m)
    fun put(at: Int, v: Float) = edit.area(i, edit.area(i).toMutableList().apply { this[at] = v })
    fun hundred(v: Float) = "${(v * 100).roundToInt()}"
    val own = when (k) {
        Kind.Spot -> listOf(Gauge("feather", "Soft edge", m[FEATHER], 0.02f, 1f, 0.6f, ::hundred) { put(FEATHER, it) })
        Kind.Colour -> listOf(Gauge("feather", "Range", m[FEATHER], 0.02f, 1f, 0.25f, ::hundred) { put(FEATHER, it) })
        Kind.Light -> listOf(Gauge("from", "From", m[AX], 0f, 1f, 0.6f, ::hundred) { put(AX, min(it, edit.area(i)[AY])) }, Gauge("to", "To", m[AY], 0f, 1f, 1f, ::hundred) { put(AY, max(it, edit.area(i)[AX])) }, Gauge("feather", "Soft edge", m[FEATHER], 0.02f, 1f, 0.3f, ::hundred) { put(FEATHER, it) })
        else -> emptyList()
    }
    val fields = FIELDS.map { (at, label) -> val top = if (at == 8) 3f else 1f; Gauge("f$at", label, m[at], if (at == 18) 0f else -top, top, 0f, { if (at == 8) stops(it) else percent(it, -top, top) }) { put(at, it) } }
    val brushing = k == Kind.Brush || hand.over
    Column {
        Gauges((if (brushing) brush(hand) else emptyList()) + (if (hand.over) emptyList() else fields + own), open ?: "f8".takeIf { !hand.over }, { open = it }, edit::keep)
        Presses {
            if (brushing) { Press(if (hand.over) "Add" else "Paint", Glyphs.Brush, on = !hand.rub) { hand.rub = false }; Press(if (hand.over) "Take away" else "Erase", Glyphs.Eraser, on = hand.rub) { hand.rub = true } }
            if (hand.over) Press("Done", Glyphs.Check) { hand.over = false; hand.rub = false; open = null }
            else {
                if (k == Kind.Colour) Text("Tap a colour in the photo.", Modifier.padding(end = 4.dp), color = Panel.Dim, style = Type.Small)
                if (k != Kind.Brush) Press("Touch up", Glyphs.Brush) { hand.over = true; hand.rub = false; open = null }
                Press("Swap sides", Glyphs.Invert, on = m[INVERT] > 0.5f) { put(INVERT, 1f - m[INVERT]); edit.keep() }
            }
        }
    }
}

/** What the photo answers to while an area is open: its handles, a brush, or a colour to pick. */
@Composable
fun AreaOverlay(edit: Edit, hand: Hand, modifier: Modifier) {
    val i = hand.area; val m = edit.area(i); val k = Kind.of(m); val crop = edit.list("crop")
    when {
        hand.over -> key(i, 1) { BrushOverlay(edit, hand, 0.8f, true, { i.also { if (edit.area(i)[TOUCHED] < 0.5f) edit.area(i, edit.area(i).toMutableList().apply { this[TOUCHED] = 1f }) } }, modifier) }
        k == Kind.Brush -> key(i, 0) { BrushOverlay(edit, hand, Touch.of(m)?.first?.flow ?: 1f, false, { i }, modifier) }
        k == Kind.Gradient || k == Kind.Spot -> key(i) { MaskOverlay(Geometry.toView(m, crop), { edit.area(i, Geometry.fromView(it, edit.list("crop"))) }, edit::keep, modifier) }
        k == Kind.Colour -> Box(modifier.semantics { contentDescription = "Tap a colour" }.pointerInput(i) { detectTapGestures { o -> edit.colourAt(o.x / size.width, o.y / size.height)?.let { c -> edit.area(i, edit.area(i).toMutableList().apply { c.forEachIndexed { n, v -> this[1 + n] = v } }); edit.keep() } } })
    }
}

/** Handles for one gradient or spot. [m] is that area as the cropped view sees it. */
@Composable
private fun MaskOverlay(m: List<Float>, onChange: (List<Float>) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(m); val z = LocalZoom.current
    Canvas(modifier.semantics { contentDescription = "Area handles" }.pointerInput(m[0]) {
        var grab = 0; var held = now
        detectDragGestures(onDragStart = { p ->
            held = now
            val w = size.width.toFloat(); val h = size.height.toFloat(); val a = Offset(now[1] * w, now[2] * h)
            val e = if (now[0] < 1.5f) Offset(now[3] * w, now[4] * h) else null
            grab = if (e != null) { val mid = (a + e) / 2f; val d = listOf(p - a, p - e, p - mid).map { it.getDistance() }; d.indexOf(d.min()).let { if (it == 2) 3 else it } }
                   else if ((p.x - a.x).let { it * it } / (now[3] * w).let { it * it } + (p.y - a.y).let { it * it } / (now[4] * h).let { it * it } < 0.45f) 0 else 2
        }, onDragEnd = onDone, onDragCancel = onDone) { c, d ->
            c.consume(); val dx = d.x / size.width; val dy = d.y / size.height
            val right = c.position.x > held[1] * size.width; val below = c.position.y > held[2] * size.height
            held = held.toMutableList().apply {
                when (grab) {
                    0 -> { this[1] += dx; this[2] += dy }
                    1 -> { this[3] += dx; this[4] += dy }
                    3 -> { this[1] += dx; this[2] += dy; this[3] += dx; this[4] += dy } // the middle carries both ends
                    else -> { // pull an edge of the spot
                        this[3] = (this[3] + if (right) dx else -dx).coerceIn(0.04f, 1.5f)
                        this[4] = (this[4] + if (below) dy else -dy).coerceIn(0.04f, 1.5f)
                    }
                }
            }
            onChange(held)
        }
    }) {
        fun dp(v: Float) = v.dp.toPx() / z
        val a = Offset(m[1] * size.width, m[2] * size.height)
        fun line(from: Offset, to: Offset, alpha: Float = 1f) { drawLine(Color.Black.copy(alpha = 0.35f * alpha), from, to, dp(3f)); drawLine(Color.White.copy(alpha = alpha), from, to, dp(1.2f)) }
        fun dot(o: Offset, r: Float = 8f) { drawCircle(Color.Black.copy(alpha = 0.4f), dp(r + 2), o); drawCircle(Color.White, dp(r), o) }
        if (m[0] < 1.5f) {
            val e = Offset(m[3] * size.width, m[4] * size.height); val d = e - a; val n = d.getDistance().coerceAtLeast(1f)
            val side = Offset(-d.y / n, d.x / n) * size.maxDimension
            line(a - side, a + side); line(e - side, e + side, 0.5f); line(a, e); dot(a); dot(e, 6f); dot((a + e) / 2f, 4f)
        } else {
            val rx = m[3] * size.width; val ry = m[4] * size.height
            drawOval(Color.Black.copy(alpha = 0.35f), a - Offset(rx, ry), Size(rx * 2, ry * 2), style = Line(dp(3f))); drawOval(Color.White, a - Offset(rx, ry), Size(rx * 2, ry * 2), style = Line(dp(1.2f))); dot(a)
            for (o in listOf(Offset(rx, 0f), Offset(-rx, 0f), Offset(0f, ry), Offset(0f, -ry))) dot(a + o, 4f)
        }
    }
}
