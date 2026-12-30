package app.shoegaze.ui

import androidx.compose.animation.core.tween

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.shoegaze.engine.GlStage
import app.shoegaze.engine.Look
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** Where the engine draws. */
@Composable
fun StageView(stage: GlStage, modifier: Modifier, fill: Boolean, clear: Color) {
    AndroidView(modifier = modifier, factory = { ctx ->
        TextureView(ctx).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                var surface: Surface? = null
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    surface = Surface(st).also { stage.attach(it, w, h, fill, floatArrayOf(clear.red, clear.green, clear.blue)) }
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { stage.resize(w, h) }
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { surface?.let(stage::detach); surface?.release(); surface = null; return true }
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
    })
}

/** Everything that can be pressed gives a little under the finger. */
@Composable
fun Modifier.gives(source: MutableInteractionSource, to: Float = 0.92f): Modifier {
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) to else 1f, spring(0.55f, 900f), label = "press")
    return scale(s)
}

/** An icon on its own. [note] is a word or number that says how it's set. */
@Composable
fun Key(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, note: String? = null, tint: Color = Panel.Ink) {
    val a = LocalAccent.current; val source = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (on) a.colour else tint, label = "key")
    Row(modifier.height(48.dp).widthIn(min = 48.dp).clip(PillShape).clickable(source, androidx.compose.material3.ripple(color = Panel.Ink), enabled, null, Role.Button, onClick)
        .semantics { contentDescription = label }.alpha(if (enabled) 1f else 0.32f).gives(source).rotate(LocalTurn.current), Arrangement.Center, Alignment.CenterVertically) {
        Icon(icon, null, tint = ink)
        if (note != null) Text(note, Modifier.padding(start = 3.dp), color = ink, style = Type.Small)
    }
}

/** A button with words on it. The bright one is the thing most people came to do. */
@Composable
fun Pill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null, danger: Boolean = false) {
    val a = LocalAccent.current; val source = remember { MutableInteractionSource() }
    val confirmation = LocalView.current
    val ink = if (strong && danger) Color(0xFF2A0705) else if (strong) a.on else if (danger) Panel.Red else Panel.Ink
    Row(modifier.heightIn(min = 48.dp).gives(source, 0.96f).clip(RoundedCornerShape(7.dp)).background(if (strong && danger) Panel.Red else if (strong) a.colour else Panel.Raise)
        .clickable(source, androidx.compose.material3.ripple(), enabled, null, Role.Button) { if (strong) { confirmation.land(); confirmation.cue(true) }; onClick() }.alpha(if (enabled) 1f else 0.4f).padding(horizontal = 13.dp, vertical = 8.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Text(label, color = ink, style = Type.Strong, maxLines = 1, softWrap = false)
    }
}

/** One of a few. The picked one is white, like the lit figure on a lens barrel. */
@Composable
fun Pick(label: String, on: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, sample: (@Composable (Color) -> Unit)? = null, onClick: () -> Unit) {
    val view = LocalView.current
    val back by animateColorAsState(if (on) Panel.Ink else Panel.Lift, tween(135), label = "pick")
    val ink by animateColorAsState(if (on) Panel.Black else Panel.Ink, tween(135), label = "pick ink")
    Row(modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(13.dp)).background(back).selectable(on, enabled = enabled, role = Role.RadioButton) { if (!on) { view.tick(); view.cue() }; onClick() }.alpha(if (enabled) 1f else 0.4f).padding(horizontal = 15.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        sample?.invoke(ink)
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = if (on) ink else toolInk(icon))
        Text(label, color = ink, style = Type.Small.copy(fontSize = 14.sp), maxLines = 1)
    }
}

/** A sideways row of [Pick]s that brings the chosen one into view. */
@Composable
fun <T> Picks(items: List<Pair<T, String>>, picked: T?, onPick: (T) -> Unit, modifier: Modifier = Modifier, pad: Dp = 16.dp, symbol: (T) -> ImageVector? = { null }) {
    val state = rememberLazyListState(); val at = items.indexOfFirst { it.first == picked }
    LaunchedEffect(at) { state.reveal(at) }
    LazyRow(modifier.fillMaxWidth(), state, PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(items) { (id, label) -> Pick(label, id == picked, icon = symbol(id), sample = choiceArt(id, label)) { onPick(id) } } }
}

suspend fun LazyListState.reveal(at: Int) {
    if (at < 0) return
    val seen = layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
    if (seen == null || seen.offset < 0 || seen.offset + seen.size > layoutInfo.viewportEndOffset) animateScrollToItem(maxOf(0, at - 1))
}

/** Words in a row, one of them current. A tab in its family's colour runs under it. */
@Composable
fun Tabs(items: List<Pair<String, String>>, picked: String, onPick: (String) -> Unit, modifier: Modifier = Modifier, marked: Set<String> = emptySet(), colour: (String) -> Color = { toolInk(tabSymbol(it)) }) {
    val a = LocalAccent.current; val state = rememberLazyListState(); val index = items.indexOfFirst { it.first == picked }
    LaunchedEffect(index) { state.reveal(index) }
    LazyRow(modifier.fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 8.dp)) {
        items(items) { (id, label) ->
            val on = id == picked; val w by animateFloatAsState(if (on) 1f else 0f, spring(0.8f, 500f), label = "tab")
            Box(Modifier.height(44.dp).selectable(on, role = Role.Tab) { onPick(id) }.drawBehind {
                val h = 1.5.dp.toPx(); val pad = 11.dp.toPx(); val full = size.width - pad * 2
                drawRoundRect(colour(id), Offset(size.width / 2 - full * w / 2, size.height - h - 3.dp.toPx()), Size(full * w, h), CornerRadius(h))
            }.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(tabSymbol(id), null, Modifier.size(18.dp).graphicsLayer {
                        scaleX = .92f + w * .15f
                        scaleY = scaleX
                        rotationZ = (1f - w) * -5f
                    }, tint = colour(id))
                    Text(label, color = if (on) Panel.Ink else Panel.Dim, style = Type.Body.copy(fontSize = 15.sp), maxLines = 1)
                }
                if (id in marked) Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp).offset(x = 8.dp).size(5.dp).clip(CircleShape).background(a.colour))
            }
        }
    }
}

/** A label over a reading. Bright label: you changed it. [tight] cells share the width of the screen, so long readings are set smaller. */
@Composable
fun Cell(label: String, value: String, open: Boolean, changed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tight: Boolean = false, symbol: ImageVector? = null) {
    val a = LocalAccent.current
    val ink by animateColorAsState(if (open || changed) a.colour else Panel.Dim, label = "meter")
    val fill by animateColorAsState(if (open) Panel.Lift else Color.Transparent, label = "meter fill")
    Column(modifier.height(54.dp).background(fill).dividerEnd()
        .selectable(open, enabled = enabled, role = Role.Tab, onClick = onClick)
        .clearAndSetSemantics {
            contentDescription = label
            stateDescription = value
            selected = open
            role = Role.Tab
            if (enabled) onClick { onClick(); true } else disabled()
        }.alpha(if (enabled) 1f else 0.4f).padding(horizontal = if (tight) 5.dp else 10.dp), Arrangement.Center) {
        Text(label.uppercase(), color = ink, style = Type.Meter, maxLines = 1, softWrap = false)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (symbol != null) Icon(symbol, null, Modifier.size(16.dp), tint = toolInk(symbol))
            Text(value, color = Panel.Ink, style = if (tight && value.length > 4) Type.Reading.copy(fontSize = 15.sp) else Type.Reading,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

fun Modifier.dividerEnd() = drawBehind {
    val x = size.width - 0.35.dp.toPx()
    drawLine(Panel.Line, Offset(x, 0f), Offset(x, size.height), 0.7.dp.toPx())
}

/** What a cell holds and how its ruler behaves. A cell with [options] offers those instead of a ruler. */
class Gauge(val id: String, val label: String, val value: Float, val min: Float = -1f, val max: Float = 1f, val rest: Float = 0f, val show: (Float) -> String = { percent(it, min, max) },
            val options: List<String> = emptyList(), val changed: Boolean = abs(value - rest) > (max - min) * 0.004f, val set: (Float) -> Unit)

/** The grammar of the whole app: a strip of cells, and one ruler for whichever is open. */
@Composable
fun Gauges(all: List<Gauge>, open: String?, onOpen: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val now = all.firstOrNull { it.id == open } ?: all.firstOrNull() ?: return
    val state = rememberLazyListState(); val at = all.indexOf(now)
    LaunchedEffect(at) { state.reveal(at) }
    Column(modifier) {
        LazyRow(Modifier.fillMaxWidth().ruled(), state) {
            itemsIndexed(all, key = { _, g -> g.id }) { _, g -> Cell(g.label, if (g.options.isEmpty()) g.show(g.value) else g.options.getOrElse(g.value.roundToInt()) { "" }, g === now, g.changed, { onOpen(g.id) }, Modifier.widthIn(min = 72.dp).quickAdjust(g, { onOpen(g.id) }, onDone), symbol = gaugeSymbol(g.id)) }
        }
        key(now.id) {
            if (now.options.isEmpty()) Ruler(now.label, now.value, now.min, now.max, now.rest, now.set, onDone = onDone, show = now.show)
            else Box(Modifier.height(RULER), contentAlignment = Alignment.Center) { Picks(now.options.mapIndexed { i, o -> i to o }, now.value.roundToInt(), { now.set(it.toFloat()); onDone() }) }
        }
    }
}
val RULER = 74.dp

/** Hairlines above and below. */
fun Modifier.ruled(top: Boolean = true, bottom: Boolean = true) = drawBehind {
    val w = 0.7.dp.toPx()
    if (top) drawLine(Panel.Line, Offset(0f, w / 2), Offset(size.width, w / 2), w)
    if (bottom) drawLine(Panel.Line, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
}

/**
 * Drag it like the ring on a lens. The needle stays put and the scale moves under it, clicking as marks go by.
 * It never jumps to where you touched, it rests for a moment where the setting started, and a double tap goes back there.
 */
@Composable
fun Ruler(label: String, value: Float, min: Float, max: Float, rest: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, onDone: () -> Unit = {},
          show: (Float) -> String = { percent(it, min, max) }, marks: Int = 40, travel: Float = 1.5f, stops: List<Float>? = null) {
    val a = LocalAccent.current; val view = LocalView.current; val text = rememberTextMeasurer(); val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(value); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis; val span = max - min
    val touch = remember { Animatable(0f) }
    var glide by remember { mutableStateOf<Job?>(null) }
    Canvas(modifier.fillMaxWidth().height(RULER).pointerInput(min, max, rest) {
        var lastTap = 0L
        fun move(from: Float, dx: Float): Float {
            var v = (from - dx / (size.width * travel) * span).coerceIn(min, max)
            if ((from - rest) * (v - rest) < 0f) { v = rest; view.land() } // rest is easy to find: crossing it stops there for a moment
            else if ((from / span * marks).toInt() != (v / span * marks).toInt()) view.tick()
            change(v); return v
        }
        awaitEachGesture {
            val down = awaitFirstDown(); glide?.cancel(); var v = now; val speed = VelocityTracker()
            scope.launch { touch.animateTo(1f) }
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, over -> c.consume(); v = move(v, over) }
            if (drag != null) {
                horizontalDrag(drag.id) { speed.addPosition(it.uptimeMillis, it.position); v = move(v, it.positionChange().x); it.consume() }
                val fling = speed.calculateVelocity().x; lastTap = 0
                if (abs(fling) > 500f) glide = scope.launch {
                    var last = 0f
                    Animatable(0f).animateDecay(fling, exponentialDecay(2.4f)) { val d = this.value - last; last = this.value; val before = v; v = move(v, d); if (v == rest && before != rest) throw kotlinx.coroutines.CancellationException() }
                }.also { it.invokeOnCompletion { done() } } else done()
            } else if (currentEvent.changes.all { !it.pressed }) {
                if (down.uptimeMillis - lastTap < doubleTap) { change(rest); view.land(); done(); lastTap = 0 } else lastTap = down.uptimeMillis
            }
            scope.launch { touch.animateTo(0f) }
        }
    }.clearAndSetSemantics {
        contentDescription = label; stateDescription = show(value); progressBarRangeInfo = ProgressBarRangeInfo(value, min..max)
        setProgress { change(it.coerceIn(min, max)); done(); true }
    }) {
        val mid = size.width / 2; val unit = size.width * travel / span; val base = size.height - 9.dp.toPx(); val short = 9.dp.toPx(); val tall = 16.dp.toPx()
        fun x(v: Float) = mid + (v - value) * unit
        fun fade(at: Float) = (1f - abs(at - mid) / mid * 0.85f).coerceIn(0f, 1f)
        val moved = abs(value - rest) > span * 0.002f; val lo = minOf(rest, value); val hi = maxOf(rest, value)
        val big = Type.Big.copy(fontSize = 27.sp, color = Panel.Ink); val small = Type.Meter.copy(color = Panel.Dim)
        val here = text.measure(show(value), big); val clear = here.size.width / 2 + 14.dp.toPx()
        fun name(v: Float) { val at = x(v); if (at < -40 || at > size.width + 40) return; val t = text.measure(show(v).replace(ENDLESS, ""), small); val gap = abs(at - mid); val seen = ((gap - clear - t.size.width / 2) / 14.dp.toPx()).coerceIn(0f, 1f) * fade(at)
            if (seen > 0f) drawText(t, Panel.Dim, Offset(at - t.size.width / 2, 17.dp.toPx()), alpha = seen) }
        if (stops != null) { // the figures engraved on real lenses, thinned out until they fit
            val every = (1..stops.size).firstOrNull { n -> stops.size < 2 || abs(stops[1] - stops[0]) * unit * n > 58.dp.toPx() } ?: 1
            stops.forEachIndexed { i, s -> drawLine(Panel.Dim.copy(alpha = fade(x(s))), Offset(x(s), base), Offset(x(s), base - tall), 1.dp.toPx()); if (i % every == 0) name(s) }
        }
        val step = if (stops == null) round(span / 4) / 10 else span / marks; val from = if (stops == null) kotlin.math.ceil(min / step - 0.01f).toInt() else 0; val to = if (stops == null) kotlin.math.floor(max / step + 0.01f).toInt() else marks
        for (i in from..to) {
            val v = if (stops == null) step * i else min + step * i; val at = x(v); if (at < 0 || at > size.width) continue
            val major = stops == null && i % 10 == 0; val lit = moved && v in lo..hi
            drawLine((if (lit) a.colour else Panel.Faint).copy(alpha = fade(at)), Offset(at, base), Offset(at, base - if (major) tall else short), (if (lit) 1.5f else 1f).dp.toPx())
            if (major) name(v)
        }
        if (rest > min && rest < max) drawCircle(if (moved) Panel.Dim else a.colour, 2.dp.toPx(), Offset(x(rest), base + 5.dp.toPx()), alpha = fade(x(rest)))
        val lift = 4.dp.toPx() * touch.value
        drawLine(a.colour, Offset(mid, base + 2.dp.toPx()), Offset(mid, base - 18.dp.toPx() - lift), 2.dp.toPx())
        drawText(here, topLeft = Offset(mid - here.size.width / 2, 5.dp.toPx() - lift * 0.4f))
    }
}

private val ENDLESS = Regex("[.,]0(?=\\D*$)")
/** The nearest number people count in: 1, 2, 2.5 or 5, and so on up and down. */
internal fun round(v: Float): Float { val ten = 10f.pow(kotlin.math.floor(kotlin.math.log10(v))); return listOf(1f, 2f, 2.5f, 5f, 10f).minBy { abs(kotlin.math.ln(it * ten / v)) } * ten }

fun percent(v: Float, min: Float, max: Float): String {
    val top = maxOf(abs(min), abs(max)); val n = (v / top * 100).roundToInt()
    return if (min < 0 && n > 0) "+$n" else "$n"
}
fun stops(v: Float) = String.format(Locale.getDefault(), "%+.1f", v).let { if (it.drop(1).all { c -> c == '0' || !c.isDigit() }) it.drop(1) else it }
fun tenths(v: Float): String = String.format(Locale.getDefault(), "%.1f", v)

/** Small pictures already decoded, so scrolling back up costs nothing. */
private val shelfOfPictures = object : android.util.LruCache<Any, ImageBitmap>(24 * 1024) { override fun sizeOf(key: Any, value: ImageBitmap) = value.width * value.height * 4 / 1024 }

@Composable
fun rememberPicture(key: Any?, cached: Boolean = false, load: () -> android.graphics.Bitmap?): ImageBitmap? {
    var img by remember { mutableStateOf(if (cached && key != null) shelfOfPictures[key] else null) }
    LaunchedEffect(key) {
        val had = if (cached && key != null) shelfOfPictures[key] else null
        img = had ?: withContext(Dispatchers.IO) { runCatching(load).getOrNull()?.asImageBitmap() }?.also { if (cached && key != null) shelfOfPictures.put(key, it) } ?: img
    }
    return img
}

/** Scoped to one screen. Personal previews never go into the shared asset cache. */
class LookPreviews(val live: Boolean, val source: Any, private val render: suspend (Look) -> android.graphics.Bitmap?) {
    private val gate = Mutex()
    suspend fun proof(look: Look): ImageBitmap? = gate.withLock {
        // Space out GPU readbacks and drop tiles scrolled away before their turn.
        delay(if (live) 68L else 24L)
        try { render(look)?.asImageBitmap() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
}

val LocalPreviews = compositionLocalOf<LookPreviews?> { null }

/** A print appears immediately and gives way to the user's own scene. */
@Composable
fun LookPicture(look: Look, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val previews = LocalPreviews.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var proof by remember(look.id, previews?.source) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(look, previews, lifecycle) {
        if (previews == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(100)
            do {
                previews.proof(look)?.let { proof = it }
                if (previews.live) delay(1450)
            } while (previews.live)
        }
    }
    val img = proof ?: rememberPicture("look/${look.id}", cached = true) { if (look.mine) null else assets.open("thumbs/${look.id}.webp").use(BitmapFactory::decodeStream) }
    if (img != null) Image(img, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(Color(look.box)), contentAlignment = Alignment.Center) { Text(look.name.take(1), color = Color(look.ink), style = Type.Title) }
}

/** A look on the strip. Hold it to star it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LookTile(look: Look, picked: Boolean, starred: Boolean, onClick: () -> Unit, onStar: () -> Unit) {
    val a = LocalAccent.current; val spring by animateFloatAsState(if (picked) 1f else 0f, spring(0.6f, 500f), label = "tile"); val grow = spring.coerceAtLeast(0f); val source = remember { MutableInteractionSource() }
    Column(Modifier.width(77.dp).combinedClickable(source, null, role = Role.RadioButton, onLongClickLabel = if (starred) "Remove star" else "Star", onLongClick = onStar, onClick = onClick).semantics { selected = picked; contentDescription = look.name }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(70.dp, 60.dp).gives(source).border((2 * grow).dp, if (picked) a.colour else Color.Transparent, PrintShape).padding((4 * grow).dp).clip(PrintShape)) {
            LookPicture(look, Modifier.fillMaxSize())
            if (starred) Icon(Glyphs.StarOn, null, Modifier.align(Alignment.TopEnd).padding(3.dp).size(13.dp), tint = Color.White)
        }
        Text(look.name, Modifier.padding(top = 4.dp), color = if (picked) Panel.Ink else Panel.Dim, style = Type.Label.copy(fontSize = 11.sp, letterSpacing = 0.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Every look in one row, family by family. Starred ones come first and keep their usual place too. */
class Shelf(val looks: List<Pair<String, Look>>, val families: List<Pair<String, String>>)
@Composable
fun rememberShelf(categories: List<Pair<String, String>>, looks: List<Look>, stars: Set<String>) = remember(categories, looks, stars) {
    val sorted = looks.filter { it.id in stars }.map { STARRED to it } + (listOf("mine" to "My looks") + categories).flatMap { (id, _) -> looks.filter { it.cat == id }.map { id to it } }
    Shelf(sorted, (listOf(STARRED to "Starred", "mine" to "My looks") + categories).filter { (id, _) -> sorted.any { it.first == id } })
}
const val STARRED = "starred"

@Composable
fun LookStrip(shelf: Shelf, picked: String, stars: Set<String>, onPick: (Look) -> Unit, onStar: (Look) -> Unit, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(picked, shelf) {
        if (state.layoutInfo.visibleItemsInfo.any { shelf.looks.getOrNull(it.index)?.second?.id == picked && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) return@LaunchedEffect
        val at = shelf.looks.indexOfFirst { it.second.id == picked }; if (at < 0) return@LaunchedEffect
        if (abs(at - state.firstVisibleItemIndex) < 12) state.animateScrollToItem(maxOf(0, at - 2)) else state.scrollToItem(maxOf(0, at - 2))
    }
    LazyRow(modifier.fillMaxWidth(), state, PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        itemsIndexed(shelf.looks, key = { _, l -> "${l.first}/${l.second.id}" }) { i, (family, l) ->
            Row { // a bar in the family's colour stands where a new one starts
                if (i == 0 || shelf.looks[i - 1].first != family) Box(Modifier.padding(end = 5.dp, start = if (i == 0) 0.dp else 6.dp).width(3.dp).height(60.dp).clip(PillShape).background(Tab.of(family)))
                LookTile(l, l.id == picked, l.id in stars, { onPick(l) }, { onStar(l) })
            }
        }
    }
}

/** Something worth telling the user, with at most one thing to do about it. */
data class Note(val text: String, val key: String? = null, val run: () -> Unit = {})

/** Says what just happened, then goes. */
@Composable
fun Notice(note: Note?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf(note) }; if (note != null) last = note
    val a = LocalAccent.current
    AnimatedVisibility(note != null, modifier, fadeIn() + slideInVertically { it / 2 }, fadeOut() + slideOutVertically { it / 2 }) {
        val n = last ?: return@AnimatedVisibility
        Row(Modifier.padding(16.dp).clip(CardShape).background(Panel.Lift).padding(start = 18.dp, end = if (n.key == null) 18.dp else 4.dp).heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Text(n.text, Modifier.weight(1f, false).padding(vertical = 13.dp))
            if (n.key != null) Box(Modifier.padding(start = 6.dp).height(48.dp).clip(PillShape).clickable(role = Role.Button, onClick = n.run).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(n.key, color = a.colour, style = Type.Strong) }
        }
    }
}

/** The one kind of pop-up: a card with a title, what it's about, and its buttons along the bottom. */
@Composable
fun Card(title: String, onClose: () -> Unit, keys: @Composable RowScope.() -> Unit, solid: Boolean = false, body: @Composable ColumnScope.() -> Unit) {
    Dialog(onClose, DialogProperties(dismissOnClickOutside = !solid, dismissOnBackPress = !solid, usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(20.dp).widthIn(max = 420.dp).fillMaxWidth().clip(CardShape).background(Panel.Raise).border(1.dp, Panel.Line, CardShape).padding(20.dp)) {
            Text(title, style = Type.Title, modifier = Modifier.semantics { heading() }); Gap(10.dp); body(); Gap(18.dp)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), content = keys)
        }
    }
}

/** Asks before something is gone for good. The button is red because of it. */
@Composable
fun Ask(title: String, body: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) =
    Card(title, onNo, { CardKey("Cancel", onNo); Pill(yes, onYes, strong = true, danger = true) }) { Text(body, color = Panel.Dim) }

/** A quieter button for cards, which are already raised. */
@Composable
fun CardKey(label: String, onClick: () -> Unit) = Box(Modifier.heightIn(min = 48.dp).clip(PillShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(label, style = Type.Strong, maxLines = 1) }

@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))

/** The bar across the top of every screen that isn't the camera. */
@Composable
fun TopBar(title: String, back: String, onBack: () -> Unit, icon: ImageVector = Glyphs.Back, keys: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Key(icon, back, onBack); Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = Type.Title, maxLines = 1, overflow = TextOverflow.Ellipsis); keys()
    }

/** A line of text with an on and off beside it. */
@Composable
fun Switch(label: String, note: String?, on: Boolean, enabled: Boolean = true, leading: ImageVector? = null, onChange: (Boolean) -> Unit) {
    val a = LocalAccent.current; val view = LocalView.current
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = { view.tick(); view.cue(); onChange(it) }).alpha(if (enabled) 1f else 0.45f).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) { ToolBadge(leading); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(label, style = Type.Strong); if (note != null) Text(note, Modifier.padding(top = 3.dp), color = Panel.Dim, style = Type.Small) }
        val x by animateFloatAsState(if (on) 1f else 0f, spring(0.65f, 700f), label = "switch"); val back by animateColorAsState(if (on) a.colour else Panel.Lift, label = "switch")
        Canvas(Modifier.size(width = 46.dp, height = 28.dp)) {
            drawRoundRect(back, cornerRadius = CornerRadius(size.height / 2))
            drawCircle(if (on) a.on else Panel.Dim, size.height / 2 - 3.dp.toPx(), Offset(size.height / 2 + (size.width - size.height) * x, size.height / 2))
        }
    }
}

/** Marks the corners of a frame the way a printer does. */
fun Modifier.registration(colour: Color = Color.White.copy(alpha = 0.55f)) = drawBehind {
    val r = 5.dp.toPx(); val inset = 14.dp.toPx(); val w = 1.dp.toPx()
    for (x in listOf(inset, size.width - inset)) for (y in listOf(inset, size.height - inset)) { drawLine(colour, Offset(x - r, y), Offset(x + r, y), w); drawLine(colour, Offset(x, y - r), Offset(x, y + r), w) }
}

/** Animate only a deliberate tap. Swiping past a saved look should stay quiet. */
@Composable
internal fun FavouriteKey(starred: Boolean, remove: String, add: String, ink: Color, saved: Color, toggle: () -> Unit) {
    val pop = remember { Animatable(0f) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    Key(if (starred) Glyphs.StarOn else Glyphs.Star, if (starred) remove else add, {
        view.tick()
        toggle()
        scope.launch {
            pop.snapTo(1f)
            pop.animateTo(0f, spring(.42f, 480f))
        }
    }, Modifier.graphicsLayer {
        rotationZ = -23f * pop.value
        scaleX = 1 + .18f * pop.value
        scaleY = scaleX
    }, tint = if (starred) saved else ink)
}
