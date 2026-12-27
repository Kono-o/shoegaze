package app.shoegaze.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.data.LutInfo
import app.shoegaze.engine.*
import kotlin.math.roundToInt

/** The open photo, its edits so far, and the way back through them. */
class Edit(val data: EngineData, start: Recipe, val sourceAspect: Float, private val auto: Map<String, Float> = emptyMap(), private val patch: Patch? = null) {
    var recipe by mutableStateOf(start); private set
    private var past by mutableStateOf(listOf(start))
    private var at by mutableIntStateOf(0)
    val canUndo get() = at > 0
    val canRedo get() = at < past.lastIndex
    val started = start

    fun set(r: Recipe) { recipe = r }
    /** Call when a gesture ends: one drag is one undo step. */
    fun keep() { if (recipe != past[at]) { past = (past.take(at + 1) + recipe).takeLast(80); at = past.lastIndex } }
    fun step(r: Recipe) { set(r); keep() }
    fun undo() { if (canUndo) recipe = past[--at] }
    fun redo() { if (canRedo) recipe = past[++at] }

    fun number(p: Param): Float = (recipe.photo[p.id] ?: recipe.params[p.id] ?: data.lookOf(recipe).params[p.id] ?: p.def)[0]
    fun list(id: String): List<Float> = data.byId.getValue(id).let { recipe.photo[id] ?: recipe.params[id] ?: data.lookOf(recipe).params[id] ?: it.def }
    fun rest(p: Param): Float = (data.lookOf(recipe).params[p.id] ?: p.def)[0]
    /** Corrects the photo itself. The offsets land on top of whatever the look already does. */
    fun autoCorrect() = step(auto.entries.fold(recipe) { r, (id, by) -> data.byId.getValue(id).let { p -> r.with(p, listOf((rest(p) + by).coerceIn(p.min, p.max))) } })
    fun put(id: String, v: List<Float>) = set(recipe.with(data.byId.getValue(id), v))
    /** Fixed blemishes, on the level picture. */
    var heals: List<Heal>
        get() = list("heal").chunked(Geometry.HEAL).take(list("heal_n")[0].roundToInt()).map { Heal(it[0], it[1], it[2], it[3], it[4]) }
        set(l) { val all = l.take(Geometry.HEALS).flatMap { it.flat() }; set(recipe.copy(photo = recipe.photo + mapOf("heal" to all + List(Geometry.HEAL * Geometry.HEALS - all.size) { 0f }, "heal_n" to listOf(l.size.coerceAtMost(Geometry.HEALS).toFloat())))) }
    /** Fixes the place under a tap in the cropped view, borrowing from the best patch nearby. */
    fun heal(x: Float, y: Float, r: Float): Boolean {
        val now = heals; if (now.size >= Geometry.HEALS) return false
        val (px, py) = frame.toPicture(x, y)
        val (fx, fy) = patch?.source(px, py, r, pictureAspect) { a, b -> Geometry.taken(recipe, a, b) } ?: ((if (px < 0.8f) px + r * 2.4f else px - r * 2.4f) to py)
        heals = now + Heal(px, py, fx, fy, r); keep(); return true
    }
    val frame get() = Frame(list("crop"), list("straighten")[0], pictureAspect)
    /** Width over height of the whole picture as it stands on screen, before cropping. */
    val pictureAspect get() = if (list("rot90")[0].roundToInt() % 2 == 1) 1 / sourceAspect else sourceAspect
}

class EditActions(
    val back: () -> Unit = {}, val save: () -> Unit = {}, val share: () -> Unit = {}, val saveLook: (String) -> Unit = {}, val shareLook: () -> Unit = {},
    val pasteLook: () -> Unit = {}, val deleteLook: (Look) -> Unit = {}, val showing: (Values) -> Unit = {},
    val addLut: () -> Unit = {}, val deleteLut: (String) -> Unit = {}, val star: (Look) -> Unit = {},
)

private enum class Tool { Looks, Panel, Curve, Mix, Grade, Crop, Areas, Focus, Luts, Heal }

@Composable
fun EditScreen(edit: Edit, looks: List<Look>, saving: Boolean, a: EditActions, picture: @Composable (Modifier) -> Unit, firstTab: String = "looks", luts: List<LutInfo> = emptyList(), stars: Set<String> = emptySet()) {
    val b = LocalBody.current; val data = edit.data; val r = edit.recipe
    var tab by remember { mutableStateOf(firstTab) }
    var comparing by remember { mutableStateOf(false) }
    var area by remember { mutableIntStateOf(0) }
    var lock by remember { mutableStateOf<Float?>(null) }
    var spot by remember { mutableIntStateOf(-1) }; var spotSize by remember { mutableFloatStateOf(0.025f) }
    var brush by remember { mutableFloatStateOf(0.08f) }; var rub by remember { mutableStateOf(false) }
    val tool = when (tab) { "looks" -> Tool.Looks; "curve" -> Tool.Curve; "mix" -> Tool.Mix; "grade" -> Tool.Grade; "crop" -> Tool.Crop; "areas" -> Tool.Areas; "focus" -> Tool.Focus; "luts" -> Tool.Luts; "heal" -> Tool.Heal; else -> Tool.Panel }

    // What the engine should be drawing right now. Cropping shows the whole picture; handles need the frame out of the way.
    LaunchedEffect(r, comparing, tool) {
        var v = data.resolve(if (comparing) Recipe(photo = r.photo.filterKeys { it !in RETOUCH }) else r)
        if (tool == Tool.Crop) v = v.with("crop", 0f, 0f, 1f, 1f).with("frame", 0f)
        if (tool == Tool.Areas || tool == Tool.Focus || tool == Tool.Heal) v = v.with("frame", 0f)
        a.showing(v)
    }

    Column(Modifier.fillMaxSize().background(b.shell).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphKey(Glyphs.Back, "Back to your photos", a.back)
            Spacer(Modifier.weight(1f))
            GlyphKey(Glyphs.Undo, "Undo", edit::undo, enabled = edit.canUndo)
            GlyphKey(Glyphs.Redo, "Redo", edit::redo, enabled = edit.canRedo)
            Box(Modifier.size(48.dp).clip(KeyShape).background(if (comparing) b.ink else b.shell).pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(); comparing = true; waitForUpOrCancellation(); comparing = false }
            }.semantics { contentDescription = "Hold to see the original" }, contentAlignment = Alignment.Center) { Icon(Glyphs.Compare, null, tint = if (comparing) b.shell else b.ink) }
            GlyphKey(Glyphs.Share, "Share photo", a.share, enabled = !saving)
            TextKey(if (saving) "Saving" else "Save", a.save, Modifier.padding(start = 6.dp, end = 8.dp), strong = true, enabled = !saving)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            val crop = edit.list("crop")
            val shown = if (tool == Tool.Crop) edit.pictureAspect else edit.pictureAspect * crop[2] / crop[3]
            val whole = if (tool == Tool.Crop || tool == Tool.Areas || tool == Tool.Focus || tool == Tool.Heal || comparing) shown else framed(data, r, shown)
            val fit = if (maxWidth / maxHeight > whole) Modifier.height(maxHeight).width(maxHeight * whole) else Modifier.width(maxWidth).height(maxWidth / whole)
            picture(Modifier.fillMaxSize())
            if (tool == Tool.Crop) CropOverlay(crop, lock?.let { it / edit.pictureAspect }, { edit.put("crop", it) }, edit::keep, fit)
            if (tool == Tool.Focus && edit.list("blur")[0] > 0.02f && edit.list("blur_shape")[0] < 1.5f)
                FocusOverlay(edit.list("blur_x")[0], edit.list("blur_y")[0], { x, y -> edit.put("blur_x", listOf(x)); edit.put("blur_y", listOf(y)) }, edit::keep, fit)
            if (tool == Tool.Areas) {
                val m = edit.list("mask").subList(area * Geometry.STRIDE, (area + 1) * Geometry.STRIDE)
                if (m[0] > 2.5f) BrushOverlay(r.strokes, area, crop, brush, rub, (7..13).all { m[it] == 0f }, { edit.set(edit.recipe.copy(strokes = it)) }, edit::keep, fit)
                else if (m[0] > 0.5f) MaskOverlay(Geometry.toView(m, crop), { edit.put("mask", splice(edit.list("mask"), area, Geometry.fromView(it, edit.list("crop")))) }, edit::keep, fit)
            }
            if (tool == Tool.Heal) HealOverlay(edit.heals, spot, edit.frame, { x, y -> if (edit.heal(x, y, spotSize)) spot = edit.heals.lastIndex }, { spot = it; spotSize = edit.heals[it].r },
                { i, h -> edit.heals = edit.heals.mapIndexed { k, o -> if (k == i) h else o } }, edit::keep, fit)
        }
        val touched = remember(r) { touched(data, r) }
        Tabs(listOf("looks" to "Looks", "light" to "Light", "colour" to "Colour", "curve" to "Curve", "mix" to "Colour mix", "grade" to "Grading", "luts" to "LUTs", "detail" to "Detail",
            "heal" to "Heal", "areas" to "Areas", "focus" to "Focus", "film" to "Film", "darkroom" to "Darkroom", "glow" to "Glow", "digicam" to "Digicam", "lens" to "Lens", "filters" to "Filters", "effects" to "Effects", "crop" to "Crop"), tab, { tab = it }, marked = touched)
        Box(Modifier.fillMaxWidth().height(276.dp)) {
            when (tool) {
                Tool.Looks -> LooksPanel(edit, looks, a, stars)
                Tool.Heal -> Scroll { HealPanel(edit, spot, spotSize, { s -> spotSize = s; if (spot in edit.heals.indices) edit.heals = edit.heals.mapIndexed { k, o -> if (k == spot) o.copy(r = s) else o } }) { spot = it } }
                Tool.Curve -> Scroll { CurvePanel(r.curves ?: data.lookOf(r).curves ?: FLAT_CURVES, { edit.set(edit.recipe.copy(curves = it)) }, edit::keep) }
                Tool.Mix -> Scroll { MixPanel(edit.list("hsl"), { edit.put("hsl", it) }, listOf("mix_r", "mix_g", "mix_b").map(edit::list), { i, v -> edit.put(listOf("mix_r", "mix_g", "mix_b")[i], v) }, edit::keep) }
                Tool.Grade -> Scroll { GradePanel(edit.list("grade"), { edit.put("grade", it) }, edit::keep) }
                Tool.Crop -> Scroll { CropPanel(edit, lock) { lock = it } }
                Tool.Areas -> Scroll { AreasPanel(edit, area, brush, rub, { brush = it }, { rub = it }) { area = it; rub = false } }
                Tool.Luts -> Scroll { LutPanel(edit, luts, a) }
                Tool.Focus -> Scroll { SliderPanel(edit, "focus") }
                Tool.Panel -> key(tab) { Scroll { SliderPanel(edit, tab) } }
            }
        }
    }
}

private val RETOUCH = setOf("mask", "heal", "heal_n", "double")

private fun framed(data: EngineData, r: Recipe, aspect: Float): Float {
    val (l, t, rt, bt) = data.frames[data.resolve(r).f("frame").roundToInt()]
    val w = if (aspect < 1) 1f else aspect; val h = if (aspect < 1) 1 / aspect else 1f
    return (w + l + rt) / (h + t + bt)
}
private fun splice(all: List<Float>, i: Int, m: List<Float>) = all.toMutableList().apply { m.forEachIndexed { k, v -> this[i * Geometry.STRIDE + k] = v } }
private fun touched(data: EngineData, r: Recipe): Set<String> = buildSet {
    for (id in r.params.keys) when (id) { "hsl" -> add("mix"); "grade" -> add("grade"); "mix_r", "mix_g", "mix_b" -> add("mix"); else -> data.byId[id]?.group?.let(::add) }
    if (r.curves != null) add("curve")
    if (r.lut != null) add("luts")
    if (r.photo["mask"]?.any { it != 0f } == true) add("areas")
    if ((r.photo["heal_n"]?.get(0) ?: 0f) > 0f) add("heal")
    if (listOf("crop" to Geometry.FULL, "straighten" to listOf(0f), "rot90" to listOf(0f), "flip" to listOf(0f)).any { (k, d) -> r.photo[k] != null && r.photo[k] != d }) add("crop")
}

@Composable private fun Scroll(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)

@Composable
private fun LooksPanel(edit: Edit, looks: List<Look>, a: EditActions, stars: Set<String>) {
    val data = edit.data; val r = edit.recipe; val look = data.lookOf(r); val b = LocalBody.current
    var naming by remember { mutableStateOf(false) }; var dropping by remember { mutableStateOf(false) }
    Scroll {
        LookShelf(data.categories + ("mine" to "My looks"), looks, r.look, { edit.step(edit.recipe.load(it)) }, stars = stars, onStar = a.star)
        Column(Modifier.padding(horizontal = 20.dp)) {
            Gap(12.dp)
            Text(look.name, style = Badge.copy(fontSize = 20.sp)); Text(look.blurb, color = b.soft)
            Gap(8.dp)
            Dial("Strength", r.strength, 0f, 1f, 1f, { edit.set(edit.recipe.copy(strength = it)) }, onDone = edit::keep)
            for (v in data.vibes) Dial(v.label, r.vibes[v.id] ?: 0f, -1f, 1f, 0f, { edit.set(edit.recipe.copy(vibes = edit.recipe.vibes + (v.id to it))) }, onDone = edit::keep,
                show = { n -> val p = (n * 100).roundToInt(); if (p == 0) "Off" else if (p > 0) "${v.hi} $p" else "${v.lo} ${-p}" })
            Gap(10.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextKey(if (look.id in stars) "Remove star" else "Star", { a.star(look) }); TextKey("Save as my look", { naming = true }); TextKey("Share look", a.shareLook); TextKey("Paste look", a.pasteLook)
                if (look.mine && looks.any { it.id == look.id }) TextKey("Delete look", { dropping = true })
            }
            Gap(16.dp)
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog({ naming = false }, { TextKey("Save look", { a.saveLook(name.trim()); naming = false }, strong = true, enabled = name.isNotBlank()) }, dismissButton = { TextKey("Cancel", { naming = false }) },
            title = { Text("Name this look", style = Badge.copy(fontSize = 20.sp)) }, text = {
                BasicTextField(name, { name = it.take(28) }, Modifier.fillMaxWidth().clip(KeyShape).background(b.shell).padding(14.dp).semantics { contentDescription = "Look name" }, textStyle = Text16.copy(color = b.ink), singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(b.bloom))
            })
    }
    if (dropping) Ask("Delete ${look.name}?", "Photos already using it keep their look.", "Delete", { a.deleteLook(look); dropping = false }) { dropping = false }
}

@Composable
private fun SliderPanel(edit: Edit, group: String) {
    val data = edit.data; val b = LocalBody.current
    val mode = edit.list("f_mode")[0]; val digi = edit.list("s_on")[0] > 0.5f
    Column(Modifier.padding(horizontal = 20.dp)) {
        if (group == "film" && mode < 0.5f) { Text("Load a film look to get the film controls. Grain works on anything.", color = b.soft); Gap(8.dp) }
        if (group == "light") { TextKey("Auto correct", edit::autoCorrect); Gap(4.dp) }
        if (group == "focus" && edit.list("blur")[0] > 0.02f && edit.list("blur_shape")[0] < 1.5f) { Text("Drag the photo to move the sharp area.", color = b.soft); Gap(4.dp) }
        if (group == "film" && mode > 0.5f) {
            Text("Film size"); Gap(4.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { data.gauges.forEach { g ->
                Pick(g.label, g.set.all { (id, x) -> kotlin.math.abs(edit.list(id)[0] - x) < 1e-3f }) { edit.step(g.set.entries.fold(edit.recipe) { r, (id, x) -> r.with(data.byId.getValue(id), listOf(x)) }) }
            } }
            Gap(6.dp)
        }
        if (group == "effects" && edit.recipe.photo["double"] != null) Dial("Second exposure", edit.list("double")[0], 0f, 1f, 1f, { edit.put("double", listOf(it)) }, onDone = edit::keep)
        for (p in data.params) {
            if ((p.id == "blur_x" || p.id == "blur_y") || p.group != group || (p.filmOnly && mode < 0.5f) || (p.digicamOnly && !digi)) continue
            key(p.id) {
                val v = edit.number(p)
                when (p.type) {
                    "switch" -> Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.label, Modifier.weight(1f)); Pick("Off", v < 0.5f) { edit.put(p.id, listOf(0f)); edit.keep() }; Pick("On", v > 0.5f) { edit.put(p.id, listOf(1f)); edit.keep() }
                    }
                    "choice" -> Column(Modifier.padding(vertical = 6.dp)) {
                        Text(p.label); Gap(4.dp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { p.options.forEachIndexed { i, o -> Pick(o, v.roundToInt() == i) { edit.put(p.id, listOf(i.toFloat())); edit.keep() } } }
                    }
                    else -> Dial(p.label, v, p.min, p.max, edit.rest(p), { edit.put(p.id, listOf(it)) }, onDone = edit::keep, show = { n ->
                        when (p.unit) { "°" -> "${n.roundToInt()}°"; null -> if (p.id == "exposure") stops(n) else if (p.min == 0f || p.min < 0f) percent(n, p.min, p.max) else ((n - p.min) / (p.max - p.min) * 100).roundToInt().toString()
                            else -> "${if (p.min < 0) stops(n) else String.format(java.util.Locale.getDefault(), "%.1f", n)} ${p.unit}" }
                    })
                }
            }
        }
        if (group == "filters" && edit.list("duotone")[0] > 0.01f) DuoPicker(edit)
        val mine = data.params.filter { it.group == group && it.id in edit.recipe.params }
        if (mine.isNotEmpty()) { Gap(8.dp); TextKey("Reset these", { edit.step(edit.recipe.copy(params = edit.recipe.params - mine.map { it.id }.toSet())) }) }
        Gap(12.dp)
    }
}

/** Ink pairs for the two-colour effect: shadows, then highlights. */
private val DUOS = listOf(0xFF290D5C to 0xFFFFB88C, 0xFF05215C to 0xFFEDF5F7, 0xFF1B1035 to 0xFFFF6FA8, 0xFF0B3D2E to 0xFFF4E9B8, 0xFF4A0D12 to 0xFFFFD9C7, 0xFF005BAD to 0xFFFFCCE0, 0xFF101010 to 0xFFFFD400, 0xFF123B48 to 0xFFFF8A5B)

@Composable
private fun DuoPicker(edit: Edit) {
    fun rgb(c: Long) = listOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
    val b = LocalBody.current; val dark = edit.list("duo_dark"); val light = edit.list("duo_light")
    Gap(6.dp); Text("Colours"); Gap(6.dp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DUOS.forEachIndexed { i, (d, l) ->
            val on = rgb(d).zip(dark).all { (x, y) -> kotlin.math.abs(x - y) < 0.01f } && rgb(l).zip(light).all { (x, y) -> kotlin.math.abs(x - y) < 0.01f }
            Row(Modifier.size(width = 64.dp, height = 48.dp).clip(KeyShape).background(if (on) b.ink else b.shell).selectable(on, role = Role.RadioButton) {
                edit.put("duo_dark", rgb(d)); edit.put("duo_light", rgb(l)); edit.keep()
            }.padding(4.dp).clip(KeyShape).semantics { contentDescription = "Colour pair ${i + 1}" }) {
                Box(Modifier.weight(1f).fillMaxHeight().background(Color(d))); Box(Modifier.weight(1f).fillMaxHeight().background(Color(l)))
            }
        }
    }
}

private val LUT_INPUTS = listOf("Normal photo", "ARRI LogC3", "Sony S-Log3")

@Composable
private fun LutPanel(edit: Edit, luts: List<LutInfo>, a: EditActions) {
    val b = LocalBody.current; val r = edit.recipe; var dropping by remember { mutableStateOf<LutInfo?>(null) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        if (luts.isEmpty()) { Text("Bring in .cube LUTs from other apps, cameras or creators. They go on after the look.", color = b.soft, style = Text16); Gap(12.dp) }
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Pick("None", r.lut == null) { edit.step(edit.recipe.copy(lut = null)) }
            luts.forEach { l -> Pick(l.name, r.lut == l.id) { edit.step(edit.recipe.copy(lut = l.id)) } }
        }
        val on = luts.firstOrNull { it.id == r.lut }
        if (on != null) {
            val p = edit.data.byId.getValue("lut_amount")
            Dial("LUT strength", edit.number(p), 0f, 1f, 1f, { edit.put(p.id, listOf(it)) }, onDone = edit::keep)
            Gap(4.dp); Text("Made for")
            FlowRow { LUT_INPUTS.forEachIndexed { i, n -> Pick(n, edit.list("lut_input")[0].roundToInt() == i) { edit.put("lut_input", listOf(i.toFloat())); edit.keep() } } }
            Text("Looks you share as a code leave the LUT out.", color = b.soft); Gap(8.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextKey("Add LUT", a.addLut); if (on != null) TextKey("Delete LUT", { dropping = on })
        }
        Gap(12.dp)
    }
    dropping?.let { l -> Ask("Delete ${l.name}?", "Photos using it will show without it.", "Delete", { a.deleteLut(l.id); edit.step(edit.recipe.copy(lut = null)); dropping = null }) { dropping = null } }
}

@Composable
private fun CropPanel(edit: Edit, lock: Float?, onLock: (Float?) -> Unit) {
    val shapes = listOf("Free" to null, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "2:3" to 2f / 3, "9:16" to 9f / 16, "4:3" to 4f / 3, "3:2" to 1.5f, "16:9" to 16f / 9)
    val p = edit.data.byId.getValue("straighten")
    FlowRow(Modifier.padding(horizontal = 16.dp)) { shapes.forEach { (n, s) -> Pick(n, lock == s) { onLock(s); if (s != null) edit.step(edit.recipe.with(edit.data.byId.getValue("crop"), Geometry.preset(s, edit.pictureAspect))) } } }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Dial("Straighten", edit.number(p), p.min, p.max, 0f, { edit.put(p.id, listOf(it)) }, onDone = edit::keep, show = { String.format(java.util.Locale.getDefault(), "%.1f°", it) })
        Gap(8.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextKey("Turn", { onLock(null); edit.step(Geometry.turn(edit.recipe)) }); TextKey("Mirror", { edit.step(Geometry.mirror(edit.recipe)) })
            TextKey("Reset crop", { onLock(null); edit.step(edit.recipe.copy(photo = edit.recipe.photo - setOf("crop", "straighten", "rot90", "flip"))) })
        }
    }
}

private val AREA_SLIDERS = listOf("Exposure" to 7, "Warmth" to 8, "Contrast" to 9, "Saturation" to 10, "Highlights" to 11, "Shadows" to 12, "Clarity" to 13)

@Composable
private fun AreasPanel(edit: Edit, area: Int, brush: Float, rub: Boolean, onBrush: (Float) -> Unit, onRub: (Boolean) -> Unit, onArea: (Int) -> Unit) {
    val crop = edit.list("crop"); val all = edit.list("mask"); val b = LocalBody.current; val s = Geometry.STRIDE
    val used = (0 until Geometry.MASKS).filter { all[it * s] > 0.5f }; val free = (0 until Geometry.MASKS).firstOrNull { it !in used }
    fun put(i: Int, m: List<Float>, keep: Boolean = true) { edit.put("mask", splice(edit.list("mask"), i, m)); if (keep) edit.keep() }
    Column(Modifier.padding(horizontal = 20.dp)) {
        if (used.isEmpty()) { Text("Edit just part of the photo. A gradient suits skies, a spot suits faces, and the brush goes anywhere.", color = b.soft, style = Text16); Gap(12.dp) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            used.forEach { i -> Pick("${when (all[i * s].roundToInt()) { 1 -> "Gradient"; 2 -> "Spot"; else -> "Brush" }} ${i + 1}", i == area) { onArea(i) } }
            if (free != null) {
                TextKey("Add gradient", { put(free, Geometry.fromView(listOf(1f, 0.5f, 0.15f, 0.5f, 0.55f, 0.5f, 0f) + List(7) { 0f }, crop)); onArea(free) })
                TextKey("Add spot", { put(free, Geometry.fromView(listOf(2f, 0.5f, 0.45f, 0.25f, 0.22f, 0.6f, 0f) + List(7) { 0f }, crop)); onArea(free) })
                TextKey("Add brush", { put(free, listOf(3f) + List(13) { 0f }); onArea(free) })
            }
        }
        if (area in used) {
            val m = all.subList(area * s, area * s + s)
            fun with(k: Int, v: Float) = m.toMutableList().apply { this[k] = v }
            Gap(6.dp)
            if (m[0] > 2.5f) {
                Row(verticalAlignment = Alignment.CenterVertically) { Pick("Paint", !rub) { onRub(false) }; Pick("Erase", rub) { onRub(true) } }
                Dial("Brush size", brush, 0.01f, 0.3f, 0.08f, onBrush)
                if (edit.recipe.strokes.none { it.area == area }) { Text("Paint over the photo, then change just that part below.", color = b.soft); Gap(4.dp) }
            }
            AREA_SLIDERS.forEach { (n, k) -> val top = if (k == 7) 3f else 1f; Dial(n, m[k], -top, top, 0f, { put(area, with(k, it), false) }, onDone = edit::keep, show = { if (k == 7) stops(it) else percent(it, -top, top) }) }
            if (m[0] > 1.5f && m[0] < 2.5f) Dial("Soft edge", m[5], 0.02f, 1f, 0.6f, { put(area, with(5, it), false) }, onDone = edit::keep)
            Gap(8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextKey(if (m[6] > 0.5f) "Edit inside" else "Edit outside", { put(area, with(6, 1f - m[6])) }); TextKey("Remove area", { edit.set(edit.recipe.copy(strokes = edit.recipe.strokes.filter { it.area != area })); put(area, List(s) { 0f }); onArea(used.firstOrNull { it != area } ?: 0) }) }
        }
        Gap(12.dp)
    }
}
