package app.shoegaze.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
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
    fun list(id: String): List<Float> = data.byId.getValue(id).let { p -> (recipe.photo[id] ?: recipe.params[id] ?: data.lookOf(recipe).params[id] ?: p.def).let { if (it.size == p.def.size) it else p.def } }
    fun rest(p: Param): Float = (data.lookOf(recipe).params[p.id] ?: p.def)[0]
    /** Corrects the photo itself. The offsets land on top of whatever the look already does. */
    fun autoCorrect() = step(auto.entries.fold(recipe) { r, (id, by) -> data.byId.getValue(id).let { p -> r.with(p, listOf((rest(p) + by).coerceIn(p.min, p.max))) } })
    fun put(id: String, v: List<Float>) = set(recipe.with(data.byId.getValue(id), v))

    /** One area's numbers, in the order params.json lists them. */
    fun area(i: Int) = list("mask").subList(i * Geometry.STRIDE, (i + 1) * Geometry.STRIDE)
    fun area(i: Int, m: List<Float>) = put("mask", list("mask").toMutableList().apply { m.forEachIndexed { k, v -> this[i * Geometry.STRIDE + k] = v } })
    val areas get() = (0 until Geometry.MASKS).filter { list("mask")[it * Geometry.STRIDE] > 0.5f }
    val freeArea get() = (0 until Geometry.MASKS).firstOrNull { list("mask")[it * Geometry.STRIDE] < 0.5f }
    fun removeArea(i: Int) { set(recipe.copy(strokes = recipe.strokes.filter { it.area != i })); area(i, List(Geometry.STRIDE) { 0f }); keep() }
    /** Colour of the photo under a spot in the cropped view, as the engine sees it. */
    fun colourAt(x: Float, y: Float): List<Float>? { val (px, py) = frame.toPicture(x, y); val (a, b) = Geometry.taken(recipe, px, py); return patch?.colour(a, b) }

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
    val frame get() = Frame(list("crop"), list("straighten")[0], pictureAspect, list("lean_v")[0], list("lean_h")[0])
    /** Width over height of the whole picture as it stands on screen, before cropping. */
    val pictureAspect get() = if (list("rot90")[0].roundToInt() % 2 == 1) 1 / sourceAspect else sourceAspect
}

class EditActions(
    val back: () -> Unit = {}, val save: () -> Unit = {}, val share: () -> Unit = {}, val updateLook: () -> Unit = {}, val saveLook: (String) -> Unit = {}, val shareLook: () -> Unit = {},
    val importLook: () -> Unit = {}, val exportLook: () -> Unit = {}, val pasteLook: () -> Unit = {}, val deleteLook: (Look) -> Unit = {}, val showing: (Values) -> Unit = {},
    val addLut: () -> Unit = {}, val deleteLut: (String) -> Unit = {}, val star: (Look) -> Unit = {},
)

/** What the editor can do, sorted the way people think about it. */
enum class Section(val label: String, val icon: ImageVector, val tabs: List<Pair<String, String>>) {
    Looks("Looks", Glyphs.Looks, listOf("looks" to "Looks")),
    Adjust("Adjust", Glyphs.Adjust, listOf("light" to "Light", "colour" to "Colour", "curve" to "Curve", "mix" to "Mix", "grade" to "Grading", "detail" to "Detail", "luts" to "LUTs")),
    Retouch("Retouch", Glyphs.Retouch, Touch.entries.map { it.name to it.label } + listOf("heal" to "Heal")),
    Areas("Areas", Glyphs.Areas, listOf("areas" to "Areas")),
    Film("Film", Glyphs.Film, listOf("film" to "Film", "darkroom" to "Darkroom", "glow" to "Glow", "digicam" to "Digicam", "lens" to "Lens")),
    Effects("Effects", Glyphs.Effects, listOf("focus" to "Focus", "filters" to "Filters", "effects" to "Wear")),
    Crop("Crop", Glyphs.Crop, listOf("crop" to "Crop"));
    companion object { fun of(tab: String) = entries.first { s -> s.tabs.any { it.first == tab } } }
}

/** Handles on the photo stay the same size however far in you are. */
val LocalZoom = compositionLocalOf { 1f }
/** The drawer under the photo: a row to choose from, the cells and their ruler, then things to press. */
val DRAWER = 172.dp

/** What the brushes and areas are set to. None of it is part of the photo. */
class Hand {
    var area by mutableIntStateOf(0)
    var size by mutableFloatStateOf(0.06f); var soft by mutableFloatStateOf(0.5f)
    var rub by mutableStateOf(false)
    /** Touching up an area that has a shape of its own. */ var over by mutableStateOf(false)
    var adding by mutableStateOf(false); var show by mutableStateOf(false); var painting by mutableStateOf(false)
    var spot by mutableIntStateOf(-1); var spotSize by mutableFloatStateOf(0.025f)
    var lock by mutableStateOf<Float?>(null)
}

@Composable
fun EditScreen(edit: Edit, looks: List<Look>, saving: Boolean, a: EditActions, picture: @Composable (Modifier) -> Unit, firstTab: String = "looks", luts: List<LutInfo> = emptyList(), stars: Set<String> = emptySet()) {
    val data = edit.data; val r = edit.recipe; val view = LocalView.current
    var section by remember { mutableStateOf(Section.of(firstTab)) }
    val tabs = remember { mutableStateMapOf<Section, String>().apply { for (s in Section.entries) this[s] = s.tabs[0].first; this[Section.of(firstTab)] = firstTab } }
    val tab = tabs.getValue(section); val touch = if (section == Section.Retouch) Touch.entries.firstOrNull { it.name == tab } else null
    var comparing by remember { mutableStateOf(false) }; var choosing by remember { mutableStateOf(false) }
    val hand = remember { Hand() }
    var folded by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(folded) { folded = false }
    var pulling by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val fold by animateFloatAsState(if (pulling) progress else if (folded) 1f else 0f,
        if (pulling) snap() else spring(.9f, 510f), label = "drawer hinge")
    val travel = with(LocalDensity.current) { (DRAWER + 52.dp).toPx() }
    val hinge = rememberDraggableState { dy ->
        progress = (progress + dy / travel).coerceIn(0f, 1f)
    }
    fun foldTo(closed: Boolean) {
        if (folded != closed) view.tick()
        folded = closed
    }
    // Both edges are handles. The upper one leaves more room for a downward pull.
    val pullDrawer = Modifier.draggable(hinge, Orientation.Vertical,
        onDragStarted = { progress = fold; pulling = true },
        onDragStopped = { speed ->
            val threshold = if (folded) .78f else .22f
            foldTo(if (kotlin.math.abs(speed) > travel * 1.5f) speed > 0 else progress > threshold)
            pulling = false
        })
    var trial by remember { mutableStateOf<Recipe?>(null) }
    var donor by remember(edit) { mutableStateOf<Look?>(null) }
    var parts by remember(edit) { mutableStateOf(GradePart.creative) }
    var amount by remember(edit) { mutableFloatStateOf(.5f) }
    val second = donor
    val mix = remember(r, second) { second?.let { GradeMix(data, r, Recipe().load(it)) } }
    val preview = remember(mix, parts, amount) { mix?.preview(parts, amount) }
    fun cancelMix() { donor = null; comparing = false }
    androidx.activity.compose.BackHandler(second != null) { cancelMix() }
    val cropping = !folded && section == Section.Crop
    val placing = !folded && (section == Section.Areas || section == Section.Retouch || tab == "focus")
    LaunchedEffect(r, section) { if (section == Section.Areas && hand.area !in edit.areas) hand.area = edit.areas.firstOrNull() ?: 0 }

    // What the engine should be drawing right now. Cropping shows the whole picture; handles need the frame out of the way.
    val m = edit.area(hand.area); val show = !folded && section == Section.Areas && hand.area in edit.areas && (hand.show || hand.painting && hand.over || m[0].roundToInt() !in 1..2 && (8 until Geometry.STRIDE).all { m[it] == 0f })
    LaunchedEffect(r, trial, preview, comparing, cropping, placing, show, hand.area) {
        var v = data.resolve(when {
            preview != null -> if (comparing) r else preview
            comparing -> Recipe(photo = r.photo.filterKeys { it !in RETOUCH })
            else -> trial ?: r
        })
        if (cropping) v = v.with("crop", 0f, 0f, 1f, 1f).with("frame", 0f)
        if (placing) v = v.with("frame", 0f)
        if (show && !comparing) v = v.with("mask_show", hand.area + 1f)
        a.showing(v)
    }

    Box(Modifier.fillMaxSize().background(Panel.Black)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().then(if (choosing) Modifier.clearAndSetSemantics {} else Modifier)) {
            if (second != null && preview != null) {
                TopBar("Mix looks", "Cancel mix", ::cancelMix, Glyphs.Close) {
                    Key(Glyphs.Compare, "Compare with first look", { comparing = !comparing }, on = comparing)
                    Pill("Apply", { edit.step(preview); cancelMix() }, strong = true, enabled = amount > 0f)
                }
                Table(edit, hand, Section.Looks, "looks", null, comparing, picture, { comparing = it },
                    Modifier.weight(1f).fillMaxWidth())
                val limit = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .42f
                Column(Modifier.fillMaxWidth().heightIn(max = minOf(294.dp, limit)).verticalScroll(rememberScrollState())) {
                    MixDrawer(looks, data, stars, a, second, { donor = it }, parts, { parts = it }, amount, { amount = it })
                }
            } else {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Key(Glyphs.Close, "Close photo", a.back)
                    Spacer(Modifier.weight(1f))
                    Key(Glyphs.Undo, "Undo", edit::undo, Modifier.width(44.dp), enabled = edit.canUndo)
                    Key(Glyphs.Redo, "Redo", edit::redo, Modifier.width(44.dp), enabled = edit.canRedo)
                    val ink by animateColorAsState(if (comparing) LocalAccent.current.colour else Panel.Ink, label = "compare")
                    Box(Modifier.size(44.dp, 48.dp).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); comparing = true; view.tick(); waitForUpOrCancellation(); comparing = false } }
                        .semantics { contentDescription = "Hold to see the original"; role = Role.Button; onClick { comparing = !comparing; true } }, contentAlignment = Alignment.Center) { Icon(Glyphs.Compare, null, tint = ink) }
                    Key(Glyphs.Share, "Share photo", a.share, Modifier.width(44.dp), enabled = !saving)
                    Pill(if (saving) "Saving" else "Save", a.save, Modifier.padding(start = 6.dp).height(40.dp), strong = true, enabled = !saving)
                }
                Table(edit, hand, if (folded) Section.Adjust else section, if (folded) "light" else tab,
                    touch.takeUnless { folded }, comparing, picture, { comparing = it }, Modifier.weight(1f).fillMaxWidth())
                val touched = remember(r) { touched(data, r) }
                // Keep the drawer composed at full size so panel scroll and selection survive inspection.
                val drawer = Modifier.clipToBounds().layout { measurable, constraints ->
                    val panel = measurable.measure(constraints)
                    val amount = if (pulling) progress else fold.coerceIn(0f, 1f)
                    layout(panel.width, (panel.height * (1 - amount)).roundToInt()) {
                        if (amount < 1f) panel.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(.5f, 0f)
                            rotationX = -82f * amount
                            alpha = 1 - amount * amount
                        }
                    }
                }.then(if (folded) Modifier.clearAndSetSemantics {} else Modifier)
                AnimatedContent(section, drawer, transitionSpec = { (fadeIn(tween(150)) + slideInVertically(spring(0.9f, 700f)) { it / 10 }) togetherWith fadeOut(tween(80)) }, label = "section") { s ->
                    val t = tabs.getValue(s)
                    Column(Modifier.ruled().padding(bottom = 8.dp)) {
                        Box(Modifier.fillMaxWidth().height(44.dp).then(pullDrawer)) { when (s) {
                            Section.Looks -> LookHead(edit, looks, a, stars, mix = {
                                comparing = false
                                amount = .5f
                                parts = GradePart.creative
                                donor = looks.firstOrNull { it.id != r.look && it.id in stars }
                                    ?: looks.firstOrNull { it.id == "neon-800t" && it.id != r.look }
                                    ?: looks.firstOrNull { it.id != r.look }
                            }) { choosing = true }
                            Section.Areas -> AreaHead(edit, hand)
                            Section.Crop -> CropShapes(edit, hand)
                            else -> Tabs(s.tabs, t, { view.tick(); tabs[s] = it; hand.spot = -1 }, marked = touched)
                        } }
                        Box(Modifier.fillMaxWidth().height(DRAWER)) { key(t) { when {
                            s == Section.Looks -> LooksPanel(edit, looks, a, stars)
                            s == Section.Areas -> AreasPanel(edit, hand)
                            s == Section.Crop -> CropPanel(edit, hand)
                            t == "curve" -> CurvePanel(r.curves ?: data.lookOf(r).curves ?: FLAT_CURVES, { edit.set(edit.recipe.copy(curves = it)) }, edit::keep)
                            t == "mix" -> MixPanel(edit)
                            t == "grade" -> GradePanel(edit)
                            t == "luts" -> LutPanel(edit, luts, a)
                            t == "heal" -> HealPanel(edit, hand)
                            s == Section.Retouch -> TouchPanel(edit, hand, Touch.valueOf(t))
                            else -> SliderPanel(edit, t)
                        } } }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().height(74.dp).then(pullDrawer)) {
                    val width = maxOf(maxWidth / Section.entries.size, 52.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
                    val scroll = rememberScrollState()
                    val offset = with(LocalDensity.current) { (width * section.ordinal + width / 2 - maxWidth / 2).roundToPx() }
                    LaunchedEffect(offset) { scroll.animateScrollTo(offset.coerceAtLeast(0)) }
                    Row(Modifier.horizontalScroll(scroll).padding(top = 15.dp, bottom = 2.dp)) {
                        for (s in Section.entries) {
                            val on = s == section
                            val accent = when (s) {
                                Section.Looks -> Tab.of("dream")
                                Section.Adjust -> Tab.Slate
                                Section.Retouch -> Tab.Plum
                                Section.Areas -> Tab.Teal
                                Section.Film -> Tab.Bronze
                                Section.Effects -> Tab.Brick
                                Section.Crop -> Tab.Moss
                            }
                            val ink by animateColorAsState(if (on) accent else Panel.Dim, label = "dock")
                            val source = remember { MutableInteractionSource() }
                            val fill by animateColorAsState(if (on) accent.copy(alpha = 0.16f) else Panel.Black, label = "tool")
                            Column(Modifier.width(width).fillMaxHeight()
                                .selectable(on, source, null, role = Role.Tab) {
                                    if (on) foldTo(!folded) else {
                                        folded = false
                                        view.tick()
                                        section = s
                                        hand.show = false
                                        hand.over = false
                                        hand.adding = false
                                        hand.rub = false
                                    }
                                }.gives(source), Arrangement.Center, Alignment.CenterHorizontally) {
                                Box(Modifier.size(42.dp, 30.dp).clip(PillShape).background(fill), contentAlignment = Alignment.Center) {
                                    Icon(s.icon, null, Modifier.size(22.dp), tint = accent)
                                    if (s != Section.Looks && s.tabs.any { it.first in touched }) {
                                        Box(Modifier.align(Alignment.TopEnd).offset((-4).dp, 3.dp).size(5.dp)
                                            .clip(PillShape).background(accent))
                                    }
                                }
                                Text(s.label, Modifier.padding(top = 3.dp), color = ink,
                                    style = Type.Label.copy(fontSize = 11.sp), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    val label = if (folded) "Show editing tools" else "Hide editing tools"
                    Box(Modifier.align(Alignment.TopCenter).size(90.dp, 16.dp)
                        .pointerInput(folded) { detectTapGestures { foldTo(!folded) } }
                        .semantics { role = Role.Button; contentDescription = label; onClick { foldTo(!folded); true } },
                        contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Spacer(Modifier.size(18.dp, 1.dp).background(Panel.Faint))
                            Icon(Glyphs.Down, null, Modifier.size(16.dp).graphicsLayer {
                                rotationZ = 180f * if (pulling) progress else fold
                            }, tint = Panel.Dim)
                            Spacer(Modifier.size(18.dp, 1.dp).background(Panel.Faint))
                        }
                    }
                }
            }
        }
        AnimatedVisibility(choosing, enter = fadeIn(tween(170)), exit = fadeOut(tween(130))) {
            LookPicker(data, looks, r, stars, a.star, { trial = it }, editing = true) { chosen ->
                trial = null
                if (chosen != null) edit.step(chosen)
                choosing = false
            }
        }
    }
}

private val RETOUCH = setOf("mask", "heal", "heal_n", "double")

/** The photo with whatever handles the open tool needs. Two fingers zoom in and move about, whatever else is going on. */
@Composable
private fun Table(edit: Edit, hand: Hand, section: Section, tab: String, touch: Touch?, comparing: Boolean, picture: @Composable (Modifier) -> Unit, onCompare: (Boolean) -> Unit, modifier: Modifier) {
    val r = edit.recipe; val cropping = section == Section.Crop
    var zoom by remember { mutableFloatStateOf(1f) }; var shift by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(cropping) { if (cropping) { zoom = 1f; shift = Offset.Zero } }
    fun settle(w: Int, h: Int) { val mx = w * (zoom - 1) / 2; val my = h * (zoom - 1) / 2; shift = Offset(shift.x.coerceIn(-mx, mx), shift.y.coerceIn(-my, my)) }
    val free = section != Section.Areas && section != Section.Retouch && section != Section.Crop && tab != "focus"; val idle by rememberUpdatedState(free); val still by rememberUpdatedState(cropping)
    BoxWithConstraints(modifier.clipToBounds().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial); val down = e.changes.count { it.pressed }
                if (!still && (down > 1 || down == 1 && idle && zoom > 1f)) {
                    val by = if (down > 1) e.calculateZoom() else 1f; val c = e.calculateCentroid(useCurrent = false); val next = (zoom * by).coerceIn(1f, 6f)
                    if (c != Offset.Unspecified) { val mid = c - Offset(size.width / 2f, size.height / 2f); shift = (shift - mid) * (next / zoom) + mid + e.calculatePan() }
                    zoom = next; settle(size.width, size.height); if (down > 1) e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
        }
    }.then(if (free) Modifier.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; shift = Offset.Zero } else { zoom = 2.5f; shift = (Offset(size.width / 2f, size.height / 2f) - it) * 1.5f; settle(size.width, size.height) } },
            onPress = { val held = kotlinx.coroutines.withTimeoutOrNull(320) { tryAwaitRelease() }; if (held == null) { onCompare(true); tryAwaitRelease(); onCompare(false) } })
    } else Modifier), contentAlignment = Alignment.Center) {
        val crop = edit.list("crop"); val data = edit.data
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp).graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }, contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val shown = if (cropping) edit.pictureAspect else edit.pictureAspect * crop[2] / crop[3]
                val whole = if (!free || comparing) shown else framed(data, r, shown)
                val fit = if (maxWidth / maxHeight > whole) Modifier.height(maxHeight).width(maxHeight * whole) else Modifier.width(maxWidth).height(maxWidth / whole)
                picture(Modifier.fillMaxSize())
                if (!comparing) CompositionLocalProvider(LocalZoom provides zoom) {
                    if (cropping) CropOverlay(crop, hand.lock?.let { it / edit.pictureAspect }, { edit.put("crop", it) }, edit::keep, fit)
                    if (tab == "focus" && section == Section.Effects && edit.list("blur")[0] > 0.02f && edit.list("blur_shape")[0] < 1.5f)
                        FocusOverlay(edit.list("blur_x")[0], edit.list("blur_y")[0], { x, y -> edit.put("blur_x", listOf(x)); edit.put("blur_y", listOf(y)) }, edit::keep, fit)
                    if (section == Section.Areas && hand.area in edit.areas) AreaOverlay(edit, hand, fit)
                    if (touch != null) TouchOverlay(edit, hand, touch, fit)
                    if (section == Section.Retouch && tab == "heal") HealOverlay(edit.heals, hand.spot, edit.frame, { x, y -> if (edit.heal(x, y, hand.spotSize)) hand.spot = edit.heals.lastIndex }, { hand.spot = it; hand.spotSize = edit.heals[it].r },
                        { i, h -> edit.heals = edit.heals.mapIndexed { k, o -> if (k == i) h else o } }, edit::keep, fit)
                }
            }
        }
        if (comparing) Text("Original", Modifier.align(Alignment.TopCenter).padding(top = 12.dp).clip(PillShape).background(Panel.Black.copy(alpha = 0.65f)).padding(horizontal = 14.dp, vertical = 6.dp), style = Type.Small)
    }
}

private fun framed(data: EngineData, r: Recipe, aspect: Float): Float {
    val (l, t, rt, bt) = data.frames[data.resolve(r).f("frame").roundToInt()]
    val w = if (aspect < 1) 1f else aspect; val h = if (aspect < 1) 1 / aspect else 1f
    return (w + l + rt) / (h + t + bt)
}

/** Tabs whose settings differ from what the look came with. */
private fun touched(data: EngineData, r: Recipe): Set<String> = buildSet {
    for (id in r.params.keys) when (id) { "hsl", "mix_r", "mix_g", "mix_b" -> add("mix"); "grade" -> add("grade"); "skin_soft" -> add(Touch.Smooth.name); else -> data.byId[id]?.group?.let(::add) }
    if (r.curves != null) add("curve")
    if (r.lut != null) add("luts")
    r.photo["mask"]?.chunked(Geometry.STRIDE)?.forEach { m -> if (m[0] > 0.5f) add(Touch.of(m)?.first?.name ?: "areas") }
    if ((r.photo["heal_n"]?.get(0) ?: 0f) > 0f) add("heal")
    if (listOf("crop" to Geometry.FULL, "straighten" to listOf(0f), "rot90" to listOf(0f), "flip" to listOf(0f), "lean_v" to listOf(0f), "lean_h" to listOf(0f)).any { (k, d) -> r.photo[k] != null && r.photo[k] != d }) add("crop")
}
