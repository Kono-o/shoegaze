package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.data.LutInfo
import app.shoegaze.engine.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The bottom of the drawer: things to press, on a row of their own. */
@Composable
fun Presses(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().height(44.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)
/** A small button for that row. */
@Composable
fun Press(label: String, icon: ImageVector? = null, enabled: Boolean = true, on: Boolean = false, onClick: () -> Unit) = Pick(label, on, icon = icon, enabled = enabled, onClick = onClick)

// ---- Looks

@Composable
fun LookHead(edit: Edit, looks: List<Look>, a: EditActions, stars: Set<String>, mix: () -> Unit, onAll: () -> Unit) {
    val look = edit.data.lookOf(edit.recipe); var more by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var dropping by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().clip(PrintShape).clickable(role = Role.Button, onClickLabel = "See all looks", onClick = onAll), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Box(Modifier.size(width = 3.dp, height = 18.dp).clip(PillShape).background(Tab.of(look.cat)))
            Text(look.name, Modifier.weight(1f, false), style = Type.Title.copy(fontSize = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Glyphs.Up, null, Modifier.size(16.dp), tint = Panel.Dim)
        }
        Key(Glyphs.Shuffle, "Mix looks", mix, tint = toolInk(Glyphs.Looks))
        Key(if (look.id in stars) Glyphs.StarOn else Glyphs.Star, if (look.id in stars) "Remove star" else "Star this look", { a.star(look) }, tint = if (look.id in stars) LocalAccent.current.colour else Panel.Ink)
        Key(Glyphs.More, "More for this look", { more = true })
    }
    if (more) Card(look.name, { more = false }, { CardKey("Close") { more = false } }) {
        @Composable fun line(icon: ImageVector, label: String, note: String, danger: Boolean = false, go: () -> Unit) = Row(Modifier.fillMaxWidth().clip(PrintShape).clickable(role = Role.Button) { more = false; go() }.heightIn(min = 58.dp).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Icon(icon, null, tint = if (danger) Panel.Red else toolInk(icon)); Column { Text(label, color = if (danger) Panel.Red else Panel.Ink); Text(note, color = Panel.Dim, style = Type.Small) }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        if (look.mine && looks.any { it.id == look.id }) line(Glyphs.Check, "Update my look", "Keep these edits for future photos.", go = a.updateLook)
        line(Glyphs.Shuffle, "Mix looks", "Borrow grain, colour or other settings from a second look.", go = mix)
        line(Glyphs.Add, "Remix & save", "Save a separate copy with your adjustments.") { naming = true }
        line(Glyphs.Whole, "Start from scratch", "Clear the look and colour edits. Keep crop and masks.") {
            edit.step(app.shoegaze.engine.Recipe(photo = edit.recipe.photo, strokes = edit.recipe.strokes))
        }
        line(Glyphs.Film, "Import preset", "Open a Shoegaze JSON file or saved code.", go = a.importLook)
        line(Glyphs.Picture, "Export preset", "Save these settings as JSON. LUT files stay local.", go = a.exportLook)
        line(Glyphs.Share, "Share look", "As a QR code or a line of text.", go = a.shareLook)
        line(Glyphs.Check, "Paste look", "Adds a look someone sent you.", go = a.pasteLook)
        if (look.mine && looks.any { it.id == look.id }) line(Glyphs.Bin, "Delete look", "Photos already using it keep it.", danger = true) { dropping = true }
        }
    }
    if (naming) {
        var name by remember { mutableStateOf(if (look.id == "clean") "" else (look.name.take(23) + " copy")) }
        Card("Name this look", { naming = false }, { CardKey("Cancel") { naming = false }; Pill("Save look", { a.saveLook(name.trim()); naming = false }, strong = true, enabled = name.isNotBlank()) }) {
            BasicTextField(name, { name = it.take(28) }, Modifier.fillMaxWidth().clip(PillShape).background(Panel.Black).padding(horizontal = 18.dp, vertical = 14.dp).semantics { contentDescription = "Look name" }, textStyle = Type.Body.copy(color = Panel.Ink), singleLine = true,
                cursorBrush = SolidColor(LocalAccent.current.colour))
        }
    }
    if (dropping) Ask("Delete ${look.name}?", "Photos already using it keep their look.", "Delete", { a.deleteLook(look); dropping = false }) { dropping = false }
}

/** Strength and moods along the top. Whichever is open takes the ruler; press it again and the looks come back. */
@Composable
fun LooksPanel(edit: Edit, looks: List<Look>, a: EditActions, stars: Set<String>) {
    val data = edit.data; val r = edit.recipe; val look = data.lookOf(r); var open by remember { mutableStateOf<String?>(null) }; val shelf = rememberShelf(data.categories, looks, stars)
    val all = listOf(Gauge("strength", "Strength", r.strength, 0f, 1f, 1f) { edit.set(edit.recipe.copy(strength = it)) }) +
        data.vibes.map { v -> Gauge(v.id, v.label, r.vibes[v.id] ?: 0f) { edit.set(edit.recipe.copy(vibes = edit.recipe.vibes + (v.id to it))) } }
    Column {
        LazyRow(Modifier.fillMaxWidth().ruled()) { itemsIndexed(all, key = { _, g -> g.id }) { _, g -> Cell(g.label, g.show(g.value), g.id == open, g.changed, { open = if (open == g.id) null else g.id }, Modifier.widthIn(min = 76.dp).quickAdjust(g, { open = g.id }, edit::keep), symbol = gaugeSymbol(g.id)) } }
        val g = all.firstOrNull { it.id == open }
        if (g != null) key(g.id) { Ruler(g.label, g.value, g.min, g.max, g.rest, g.set, onDone = edit::keep) }
        else { Gap(8.dp); LookStrip(shelf, r.look, stars, { edit.step(edit.recipe.load(it)) }, a.star) }
        Row(Modifier.fillMaxWidth().height(if (g != null) 44.dp else 30.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(data.vibes.firstOrNull { it.id == open }?.let { "Left for ${it.lo.lowercase()}, right for ${it.hi.lowercase()}." } ?: look.blurb, Modifier.weight(1f), color = Panel.Dim, style = Type.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (g != null) Key(Glyphs.Down, "Back to looks", { open = null })
        }
    }
}

// ---- Sliders

/** Any group in params.json, as cells. */
@Composable
fun SliderPanel(edit: Edit, group: String) {
    val data = edit.data; val mode = edit.list("f_mode")[0]; val digi = edit.list("s_on")[0] > 0.5f; var open by remember { mutableStateOf<String?>(null) }
    val shown = data.params.filter { p -> p.group == group && p.id !in listOf("blur_x", "blur_y", "skin_soft") && !(p.filmOnly && mode < 0.5f) && !(p.digicamOnly && !digi) }
    Column {
        Gauges(shown.map { p -> gauge(edit, p) } + if (group == "effects" && edit.recipe.photo["double"] != null) listOf(Gauge("double", "Second photo", edit.list("double")[0], 0f, 1f, 1f) { edit.put("double", listOf(it)) }) else emptyList(), open, { open = it }, edit::keep)
        val mine = data.params.filter { it.group == group && it.id in edit.recipe.params }
        Presses {
            if (group == "light") Press("Auto", Glyphs.Effects) { edit.autoCorrect() }
            if (group == "film" && mode > 0.5f) for (g in data.gauges) Press(g.label, Glyphs.Reel, on = g.set.all { (id, x) -> abs(edit.list(id)[0] - x) < 1e-3f }) { edit.step(g.set.entries.fold(edit.recipe) { r, (id, x) -> r.with(data.byId.getValue(id), listOf(x)) }) }
            if (group == "film" && mode < 0.5f) Text("Load a film look for the rest of the film controls.", color = Panel.Dim, style = Type.Small)
            if (group == "focus" && edit.list("blur")[0] > 0.02f && edit.list("blur_shape")[0] < 1.5f) Text("Drag the photo to move the sharp part.", color = Panel.Dim, style = Type.Small)
            if (group == "filters" && edit.list("duotone")[0] > 0.01f) Duos(edit)
            if (mine.isNotEmpty()) Press("Reset", Glyphs.Undo) { edit.step(edit.recipe.copy(params = edit.recipe.params - mine.map { it.id }.toSet())) }
        }
    }
}

fun gauge(edit: Edit, p: Param, label: String = p.label): Gauge {
    val v = edit.number(p); val put = { x: Float -> edit.put(p.id, listOf(x)) }
    return when (p.type) {
        "switch" -> Gauge(p.id, label, v, 0f, 1f, edit.rest(p), options = listOf("Off", "On"), set = put)
        "choice" -> Gauge(p.id, label, v, 0f, p.options.lastIndex.toFloat(), edit.rest(p), options = p.options, set = put)
        else -> Gauge(p.id, label, v, p.min, p.max, edit.rest(p), { n ->
            when (p.unit) { "°" -> if (p.max <= 45f) "${tenths(n)}°" else "${n.roundToInt()}°"
                null -> if (p.id == "exposure") stops(n) else if (p.min <= 0f) percent(n, p.min, p.max) else ((n - p.min) / (p.max - p.min) * 100).roundToInt().toString()
                else -> "${if (p.min < 0) stops(n) else tenths(n)} ${p.unit}" }
        }, set = put)
    }
}

/** Ink pairs for the two-colour effect: shadows, then highlights. */
private val DUOS = listOf(0xFF290D5C to 0xFFFFB88C, 0xFF05215C to 0xFFEDF5F7, 0xFF1B1035 to 0xFFFF6FA8, 0xFF0B3D2E to 0xFFF4E9B8, 0xFF4A0D12 to 0xFFFFD9C7, 0xFF005BAD to 0xFFFFCCE0, 0xFF101010 to 0xFFFFD400, 0xFF123B48 to 0xFFFF8A5B)

@Composable
private fun Duos(edit: Edit) {
    fun rgb(c: Long) = listOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
    fun same(a: List<Float>, b: List<Float>) = a.zip(b).all { (x, y) -> abs(x - y) < 0.01f }
    val dark = edit.list("duo_dark"); val light = edit.list("duo_light")
    DUOS.forEachIndexed { i, (d, l) -> val on = same(rgb(d), dark) && same(rgb(l), light)
        Row(Modifier.size(44.dp).clip(CircleShape).background(if (on) Panel.Ink else Panel.Black).selectable(on, role = Role.RadioButton) { edit.put("duo_dark", rgb(d)); edit.put("duo_light", rgb(l)); edit.keep() }.padding(if (on) 3.dp else 5.dp).clip(CircleShape).semantics { contentDescription = "Colour pair ${i + 1}" }) {
            Box(Modifier.weight(1f).fillMaxHeight().background(Color(d))); Box(Modifier.weight(1f).fillMaxHeight().background(Color(l)))
        }
    }
}

private val LUT_INPUTS = listOf("Normal photo", "ARRI LogC3", "Sony S-Log3")

@Composable
fun LutPanel(edit: Edit, luts: List<LutInfo>, a: EditActions) {
    val r = edit.recipe; var dropping by remember { mutableStateOf<LutInfo?>(null) }; var open by remember { mutableStateOf<String?>(null) }; val on = luts.firstOrNull { it.id == r.lut }
    Column {
        if (on != null) { val p = edit.data.byId.getValue("lut_amount")
            Gauges(listOf(Gauge(p.id, "LUT strength", edit.number(p), 0f, 1f, 1f) { edit.put(p.id, listOf(it)) }, Gauge("lut_input", "Made for", edit.list("lut_input")[0], 0f, 2f, 0f, options = LUT_INPUTS) { edit.put("lut_input", listOf(it)) }), open, { open = it }, edit::keep)
        } else Box(Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 24.dp), contentAlignment = Alignment.CenterStart) {
            Text(if (luts.isEmpty()) "Bring in .cube LUTs from other apps, cameras or creators. They go on after the look." else "Pick a LUT to put on after the look. Looks you share as a code leave it out.", color = Panel.Dim)
        }
        Presses {
            Press("Add LUT", Glyphs.Add, onClick = a.addLut)
            if (luts.isNotEmpty()) Press("None", on = r.lut == null) { edit.step(edit.recipe.copy(lut = null)) }
            luts.forEach { l -> Press(l.name, Glyphs.Cube, on = r.lut == l.id) { edit.step(edit.recipe.copy(lut = l.id)) } }
            if (on != null) Press("Delete LUT", Glyphs.Bin) { dropping = on }
        }
    }
    dropping?.let { l -> Ask("Delete ${l.name}?", "Photos using it will show without it.", "Delete", { a.deleteLut(l.id); edit.step(edit.recipe.copy(lut = null)); dropping = null }) { dropping = null } }
}

// ---- Curve, colour mix, grading

/** Tap the line to add a point, drag to bend, drag a point off the top or bottom to remove it. */
@Composable
fun CurvePanel(curves: Curves, onChange: (Curves) -> Unit, onDone: () -> Unit) {
    var ch by remember { mutableIntStateOf(0) }
    val colours = listOf(Panel.Ink, Color(0xFFFF6257), Color(0xFF62D17F), Color(0xFF6C9BFF)); val names = listOf("All", "Red", "Green", "Blue")
    val now by rememberUpdatedState(curves); val done by rememberUpdatedState(onDone); val change by rememberUpdatedState(onChange)
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(60.dp)) {
            names.forEachIndexed { i, n -> val on = i == ch
                Row(Modifier.weight(1f).fillMaxWidth().selectable(on, role = Role.RadioButton) { ch = i }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (on) colours[i] else colours[i].copy(alpha = 0.35f))); Text(n, color = if (on) Panel.Ink else Panel.Dim, style = Type.Small) } }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp).clip(PrintShape).background(Panel.Raise).semantics { contentDescription = "Tone curve" }.pointerInput(ch) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                val pad = 12.dp.toPx(); val w = size.width - pad * 2; val h = size.height - pad * 2
                fun pt(o: Offset) = Pt((o.x - pad) / w, 1 - (o.y - pad) / h)
                var pts = now[ch]; val p = pt(down.position)
                var i = pts.indices.minBy { hypot((pts[it].x - p.x) * w, (pts[it].y - p.y) * h) }
                if (hypot((pts[i].x - p.x) * w, (pts[i].y - p.y) * h) > 26.dp.toPx()) {
                    if (pts.size >= 10 || p.x <= pts.first().x + 0.03f || p.x >= pts.last().x - 0.03f) return@awaitEachGesture
                    val y = CurveSampler(pts)(p.x)
                    i = pts.count { it.x < p.x }
                    pts = pts.toMutableList().apply { add(i, Pt(p.x, y)) }
                    change(now.mapIndexed { k, c -> if (k == ch) pts else c })
                }
                var gone = false
                drag(down.id) { c ->
                    c.consume(); if (gone) return@drag
                    val q = pt(c.position); val end = i == 0 || i == pts.lastIndex
                    if (!end && (q.y < -0.12f || q.y > 1.12f)) { gone = true; pts = pts.toMutableList().apply { removeAt(i) } }
                    else {
                        val lo = if (i == 0) 0f else pts[i - 1].x + 0.02f; val hi = if (i == pts.lastIndex) 1f else pts[i + 1].x - 0.02f
                        pts = pts.toMutableList().apply { this[i] = Pt(q.x.coerceIn(lo, maxOf(lo, hi)), q.y.coerceIn(0f, 1f)) }
                    }
                    change(now.mapIndexed { k, cv -> if (k == ch) pts else cv })
                }
                done()
            }
        }) {
            val pad = 12.dp.toPx(); val w = size.width - pad * 2; val h = size.height - pad * 2
            for (i in 0..4) { val t = i / 4f; drawLine(Panel.Line, Offset(pad + w * t, pad), Offset(pad + w * t, pad + h)); drawLine(Panel.Line, Offset(pad, pad + h * t), Offset(pad + w, pad + h * t)) }
            for (k in (0..3).sortedBy { it == ch }) {
                if (k != ch && curves[k] == FLAT_CURVES[0]) continue
                val f = CurveSampler(curves[k]); val path = Path()
                for (i in 0..80) { val x = i / 80f; val o = Offset(pad + x * w, pad + (1 - f(x).coerceIn(0f, 1f)) * h); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                drawPath(path, colours[k].copy(alpha = if (k == ch) 1f else 0.4f), style = Stroke(if (k == ch) 2.dp.toPx() else 1.dp.toPx()))
            }
            curves[ch].forEach { p -> val o = Offset(pad + p.x * w, pad + (1 - p.y) * h); drawCircle(Panel.Raise, 8.dp.toPx(), o); drawCircle(colours[ch], 5.5.dp.toPx(), o) }
        }
        Key(Glyphs.Undo, "Reset this curve", { onChange(now.mapIndexed { i, c -> if (i == ch) FLAT_CURVES[0] else c }); onDone() }, enabled = curves[ch] != FLAT_CURVES[0])
    }
}

private val BANDS = listOf("Red" to 0f, "Orange" to 30f, "Yellow" to 56f, "Green" to 120f, "Aqua" to 180f, "Blue" to 220f, "Purple" to 270f, "Pink" to 310f)

/** Pick a colour, then move, strengthen or lighten just that one. The channel mixer is behind the last button. */
@Composable
fun MixPanel(edit: Edit) {
    var band by remember { mutableIntStateOf(0) }; var out by remember { mutableIntStateOf(-1) }; var open by remember { mutableStateOf<String?>(null) }
    val hsl = edit.list("hsl"); val names = listOf("Red", "Green", "Blue"); val ids = listOf("mix_r", "mix_g", "mix_b")
    Column {
        if (out < 0) Gauges(listOf("Hue", "Saturation", "Lightness").mapIndexed { k, l -> Gauge("$band/$k", l, hsl[band * 3 + k]) { v -> edit.put("hsl", edit.list("hsl").toMutableList().apply { this[band * 3 + k] = v }) } }, open?.let { "$band/$it" }, { open = it.substringAfter('/') }, edit::keep)
        else Gauges(names.mapIndexed { k, n -> Gauge("$out-$k", "From ${n.lowercase()}", edit.list(ids[out])[k], -1f, 2f, if (k == out) 1f else 0f, { "${(it * 100).roundToInt()}%" }) { v -> edit.put(ids[out], edit.list(ids[out]).toMutableList().apply { this[k] = v }) } }, open?.let { "$out-$it" }, { open = it.substringAfter('-') }, edit::keep)
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (out < 0) BANDS.forEachIndexed { i, (name, h) -> val on = i == band; val used = (0..2).any { hsl[i * 3 + it] != 0f }
                Box(Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.RadioButton) { band = i }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(if (on) 32.dp else 24.dp).clip(CircleShape).background(if (on || used) Panel.Ink else Color.Transparent).padding(if (on) 3.dp else 2.dp).clip(CircleShape).background(Color.hsv(h, 0.66f, 0.9f)))
                } }
            else names.forEachIndexed { i, n -> Pick(n, i == out) { out = i } }
            Pick(if (out < 0) "Channels" else "Colours", false) { out = if (out < 0) 0 else -1; open = null }
        }
    }
}

/** A colour wheel for shadows, middle and highlights: direction is the colour, distance is how much. */
@Composable
fun GradePanel(edit: Edit) {
    var i by remember { mutableIntStateOf(0) }; var open by remember { mutableStateOf<String?>(null) }; val g = edit.list("grade"); val names = listOf("Shadows", "Midtones", "Highlights")
    fun put(k: Int, v: Float) = edit.put("grade", edit.list("grade").toMutableList().apply { this[k] = v })
    Column {
        Row(Modifier.height(128.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.padding(start = 10.dp).size(124.dp).semantics { contentDescription = "${names[i]} colour wheel" }.pointerInput(i) {
                awaitEachGesture {
                    val d = awaitFirstDown(); d.consume(); val r = min(size.width, size.height) / 2f - 6.dp.toPx()
                    fun set(o: Offset) {
                        val x = o.x - size.width / 2f; val y = o.y - size.height / 2f; val s = (hypot(x, y) / r).coerceAtMost(1f)
                        put(i * 3, ((atan2(-y, x) / (2 * PI) + 1) % 1).toFloat()); put(i * 3 + 1, if (s < 0.08f) 0f else s)
                    }
                    set(d.position); drag(d.id) { it.consume(); set(it.position) }; edit.keep()
                }
            }) {
                val r = size.minDimension / 2 - 6.dp.toPx()
                drawCircle(Brush.sweepGradient((0..12).map { Color.hsv((360f - it * 30f) % 360f, 0.7f, 0.9f) }), r); drawCircle(Brush.radialGradient(listOf(Panel.Raise, Panel.Raise.copy(alpha = 0f)), radius = r * 0.98f), r)
                val a = g[i * 3] * 2 * PI.toFloat(); val o = center + Offset(cos(a), -sin(a)) * (r * g[i * 3 + 1]); drawCircle(Panel.Black, 9.dp.toPx(), o); drawCircle(Panel.Ink, 6.5.dp.toPx(), o)
            }
            key(i) { Gauges(listOf(Gauge("light", "Brightness", g[i * 3 + 2]) { put(i * 3 + 2, it) }, Gauge("much", "Colour", g[i * 3 + 1], 0f, 1f) { put(i * 3 + 1, it) }, Gauge("hue", "Hue", g[i * 3] * 360, 0f, 360f, show = { "${it.roundToInt()}°" }, changed = g[i * 3 + 1] > 0f) { put(i * 3, it / 360) }), open, { open = it }, edit::keep, Modifier.weight(1f).padding(start = 10.dp)) }
        }
        Presses { names.forEachIndexed { k, n -> Press(n, listOf(Glyphs.Moon, Glyphs.Contrast, Glyphs.Sun)[k], on = k == i) { i = k } }; if (g.any { it != 0f }) Press("Reset", Glyphs.Undo) { edit.put("grade", List(9) { 0f }); edit.keep() } }
    }
}

// ---- Crop

private val SHAPES = listOf("Free" to null, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "2:3" to 2f / 3, "9:16" to 9f / 16, "4:3" to 4f / 3, "3:2" to 1.5f, "16:9" to 16f / 9, "65:24" to 65f / 24, "2.39:1" to 2.39f)

@Composable
fun CropShapes(edit: Edit, hand: Hand) = Picks(SHAPES.map { it.second to it.first }, hand.lock, { s -> hand.lock = s; if (s != null) edit.step(edit.recipe.with(edit.data.byId.getValue("crop"), Geometry.preset(s, edit.pictureAspect))) }, pad = 12.dp)

@Composable
fun CropPanel(edit: Edit, hand: Hand) {
    var open by remember { mutableStateOf<String?>(null) }
    Column {
        Gauges(edit.data.params.filter { it.group == "crop" }.map { gauge(edit, it) }, open, { open = it }, edit::keep)
        Presses {
            Press("Turn", Glyphs.Turn) { hand.lock = null; edit.step(Geometry.turn(edit.recipe)) }; Press("Mirror", Glyphs.Mirror) { edit.step(Geometry.mirror(edit.recipe)) }
            Press("Reset", Glyphs.Undo) { hand.lock = null; edit.step(edit.recipe.copy(photo = edit.recipe.photo - setOf("crop", "straighten", "rot90", "flip", "lean_v", "lean_h"))) }
        }
    }
}

/** Dims what the crop throws away. Drag corners to resize, the middle to move. */
@Composable
fun CropOverlay(crop: List<Float>, lock: Float?, onChange: (List<Float>) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(crop); val lk by rememberUpdatedState(lock); var held by remember { mutableStateOf(false) }
    val lines by androidx.compose.animation.core.animateFloatAsState(if (held) 0.75f else 0.3f, label = "lines"); val accent = LocalAccent.current.colour
    Canvas(modifier.semantics { contentDescription = "Crop" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); held = true
            var box = now // several moves can land before the next redraw, so don't read them back from state
            val (l, t, w, h) = box; val px = d.position.x / size.width; val py = d.position.y / size.height
            val corners = listOf(l to t, l + w to t, l + w to t + h, l to t + h)
            val near = corners.indices.minBy { hypot((corners[it].first - px) * size.width, (corners[it].second - py) * size.height) }
            val grab = if (hypot((corners[near].first - px) * size.width, (corners[near].second - py) * size.height) < 40.dp.toPx()) near else -1
            drag(d.id) { c -> val m = c.positionChange(); c.consume(); box = Geometry.drag(box, grab, m.x / size.width, m.y / size.height, lk); onChange(box) }
            held = false; onDone()
        }
    }) {
        val r = Rect(crop[0] * size.width, crop[1] * size.height, (crop[0] + crop[2]) * size.width, (crop[1] + crop[3]) * size.height)
        val dim = Color.Black.copy(alpha = 0.6f)
        drawRect(dim, size = Size(size.width, r.top)); drawRect(dim, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
        drawRect(dim, Offset(0f, r.top), Size(r.left, r.height)); drawRect(dim, Offset(r.right, r.top), Size(size.width - r.right, r.height))
        val thin = Color.White.copy(alpha = lines)
        for (i in 1..2) { drawLine(thin, Offset(r.left + r.width * i / 3, r.top), Offset(r.left + r.width * i / 3, r.bottom)); drawLine(thin, Offset(r.left, r.top + r.height * i / 3), Offset(r.right, r.top + r.height * i / 3)) }
        drawRect(Color.White.copy(alpha = 0.8f), r.topLeft, r.size, style = Stroke(1.dp.toPx()))
        val k = 20.dp.toPx(); val sw = 3.dp.toPx(); val ink = if (held) accent else Color.White
        for ((x, y, sx, sy) in listOf(listOf(r.left, r.top, 1f, 1f), listOf(r.right, r.top, -1f, 1f), listOf(r.right, r.bottom, -1f, -1f), listOf(r.left, r.bottom, 1f, -1f))) { drawLine(ink, Offset(x, y), Offset(x + k * sx, y), sw); drawLine(ink, Offset(x, y), Offset(x, y + k * sy), sw) }
    }
}

/** Drag anywhere to move the sharp area of the blur. */
@Composable
fun FocusOverlay(x: Float, y: Float, onChange: (Float, Float) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val at by rememberUpdatedState(Offset(x, y)); val z = LocalZoom.current; val accent = LocalAccent.current.colour
    Canvas(modifier.semantics { contentDescription = "Move the sharp area" }.pointerInput(Unit) {
        var held = at
        detectDragGestures(onDragStart = { held = at }, onDragEnd = onDone, onDragCancel = onDone) { c, d ->
            c.consume(); held = Offset((held.x + d.x / size.width).coerceIn(0f, 1f), (held.y + d.y / size.height).coerceIn(0f, 1f)); onChange(held.x, held.y)
        }
    }) {
        val o = Offset(x * size.width, y * size.height); fun dp(v: Float) = v.dp.toPx() / z
        drawCircle(Color.Black.copy(alpha = 0.4f), dp(17f), o, style = Stroke(dp(4f))); drawCircle(accent, dp(17f), o, style = Stroke(dp(2f))); drawCircle(accent, dp(2.5f), o)
    }
}
