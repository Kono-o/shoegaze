package app.shoegaze.ui

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.shoegaze.engine.GlStage
import app.shoegaze.engine.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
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

@Composable
fun GlyphKey(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, dot: Boolean = false) {
    val b = LocalBody.current
    Box(modifier.size(48.dp).clip(KeyShape).background(if (on) b.ink else Color.Transparent)
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = null, onClick = onClick).semantics { contentDescription = label }
        .alpha(if (enabled) 1f else 0.35f), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (on) b.shell else b.ink)
        if (dot) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(b.bloom))
    }
}

@Composable
fun TextKey(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, strong: Boolean = false, enabled: Boolean = true) {
    val b = LocalBody.current
    Box(modifier.heightIn(min = 48.dp).clip(KeyShape).background(if (strong) b.ink else b.lift).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .alpha(if (enabled) 1f else 0.4f).padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (strong) b.shell else b.ink, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A row of words where one is picked. */
@Composable
fun <T> Tabs(items: List<Pair<T, String>>, picked: T, onPick: (T) -> Unit, modifier: Modifier = Modifier, marked: Set<T> = emptySet()) {
    val b = LocalBody.current
    val state = rememberLazyListState()
    val index = items.indexOfFirst { it.first == picked }
    LaunchedEffect(index) { if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) state.animateScrollToItem(maxOf(0, index - 1)) }
    LazyRow(modifier.fillMaxWidth(), state, contentPadding = PaddingValues(horizontal = 12.dp)) {
        items(items) { (id, label) ->
            val on = id == picked
            Column(Modifier.selectable(on, role = Role.Tab) { onPick(id) }.heightIn(min = 48.dp).padding(horizontal = 10.dp).width(IntrinsicSize.Max), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(label, color = if (on) b.ink else b.soft, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    if (id in marked) Box(Modifier.padding(start = 3.dp, top = 3.dp).size(5.dp).clip(androidx.compose.foundation.shape.CircleShape).background(b.bloom))
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(2.5.dp).background(if (on) b.ink else Color.Transparent))
            }
        }
    }
}

/**
 * The one slider used everywhere. Drag anywhere on the row; it moves relative to where it
 * was, so a tap never makes the value jump. Double-tap puts it back.
 */
@Composable
fun Dial(label: String, value: Float, min: Float, max: Float, rest: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier,
         onDone: () -> Unit = {}, show: (Float) -> String = { percent(it, min, max) }, compact: Boolean = false) {
    val b = LocalBody.current
    val now by rememberUpdatedState(value); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val moved = abs(value - rest) > (max - min) * 0.004f
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp)
        .pointerInput(min, max, rest) {
            var lastTap = 0L
            awaitEachGesture {
                val down = awaitFirstDown()
                var v = now
                val travel = size.width * 0.92f
                fun move(dx: Float) {
                    val before = v
                    v = (v + dx / travel * (max - min)).coerceIn(min, max)
                    // Rest is easy to find: crossing it stops there for a moment.
                    if ((before - rest) * (v - rest) < 0f) v = rest
                    change(v)
                }
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, over -> c.consume(); move(over) }
                if (drag != null) { horizontalDrag(drag.id) { move(it.positionChange().x); it.consume() }; done(); lastTap = 0 }
                else if (currentEvent.changes.all { !it.pressed }) {
                    if (down.uptimeMillis - lastTap < doubleTap) { change(rest); done(); lastTap = 0 } else lastTap = down.uptimeMillis
                }
            }
        }.clearAndSetSemantics {
            contentDescription = label; stateDescription = show(value)
            progressBarRangeInfo = ProgressBarRangeInfo(value, min..max)
            setProgress { change(it.coerceIn(min, max)); done(); true }
        }, verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false), style = if (compact) Text14.copy(fontSize = 13.sp) else Text14)
            Text(show(value), color = if (moved) b.ink else b.soft, fontWeight = if (moved) FontWeight.Bold else FontWeight.Normal, style = Text14.copy(fontFeatureSettings = "tnum"))
        }
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            val y = size.height / 2; val r = 4.dp.toPx(); val pad = 7.dp.toPx(); val w = size.width - pad * 2
            fun x(v: Float) = pad + (v - min) / (max - min) * w
            drawRoundRect(b.groove, Offset(0f, y - r / 2), Size(size.width, r), CornerRadius(r))
            val a = x(rest); val z = x(value)
            if (moved) drawRoundRect(b.ink, Offset(minOf(a, z), y - r / 2), Size(abs(z - a), r))
            if (rest > min && rest < max) drawRoundRect(b.ink, Offset(a - 1.dp.toPx(), y - 5.dp.toPx()), Size(2.dp.toPx(), 10.dp.toPx()), CornerRadius(2f))
            drawCircle(b.shell, 10.dp.toPx(), Offset(z, y)); drawCircle(if (moved) b.bloom else b.ink, 7.dp.toPx(), Offset(z, y))
        }
    }
}

fun percent(v: Float, min: Float, max: Float): String {
    val top = maxOf(abs(min), abs(max)); val n = (v / top * 100).roundToInt()
    return if (min < 0 && n > 0) "+$n" else "$n"
}

@Composable
fun rememberPicture(key: Any?, load: () -> android.graphics.Bitmap?): ImageBitmap? {
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(key) { img = withContext(Dispatchers.IO) { runCatching(load).getOrNull()?.asImageBitmap() } ?: img }
    return img
}

@Composable
fun FilePicture(file: File, stamp: Long, label: String?, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val img = rememberPicture(file to stamp) { BitmapFactory.decodeFile(file.path) }
    if (img != null) Image(img, label, modifier, contentScale = scale) else Box(modifier.background(LocalBody.current.groove))
}

/** A film box: what the look does on top, its label underneath. Hold it to star it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FilmBox(look: Look, picked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, starred: Boolean = false, onStar: () -> Unit = {}) {
    val b = LocalBody.current; val assets = LocalContext.current.assets
    // Short phones give the space to the viewfinder instead.
    val tall = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 640) 34.dp else 76.dp
    val img = rememberPicture(look.id) { if (look.mine) null else assets.open("thumbs/${look.id}.webp").use(BitmapFactory::decodeStream) }
    Box(modifier.border(if (picked) 3.dp else 0.dp, if (picked) b.ink else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(9.dp)).padding(5.dp)) {
        Column(Modifier.width(92.dp).height(tall + 50.dp).clip(BoxShape).background(Color(look.box)).combinedClickable(role = Role.RadioButton, onLongClickLabel = if (starred) "Remove star" else "Star", onLongClick = onStar, onClick = onClick).semantics { selected = picked }) {
            if (img != null) Image(img, null, Modifier.fillMaxWidth().height(tall), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxWidth().height(tall).background(Color(look.ink)))
            Box(Modifier.fillMaxSize().padding(horizontal = 7.dp, vertical = 5.dp), contentAlignment = Alignment.CenterStart) {
                Text(look.name, color = Color(look.ink), fontFamily = BoxFont, fontSize = 15.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (starred) Icon(Glyphs.Star, "Starred", Modifier.align(Alignment.TopEnd).padding(4.dp).clip(BoxShape).background(Color(look.box)).padding(2.dp).size(14.dp), tint = Color(look.ink))
    }
}

@Composable
fun LookShelf(categories: List<Pair<String, String>>, looks: List<Look>, picked: String, onPick: (Look) -> Unit, modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(),
              stars: Set<String> = emptySet(), onStar: (Look) -> Unit = {}) {
    // Starred looks get a shelf of their own at the front and keep their usual place too.
    val sorted = remember(categories, looks, stars) { looks.filter { it.id in stars }.map { STARRED to it } + categories.flatMap { (id, _) -> looks.filter { it.cat == id }.map { id to it } } }
    val shown = remember(categories, looks, stars) { (listOf(STARRED to "Starred") + categories).filter { (id, _) -> sorted.any { it.first == id } } }
    // Name the shelf the picked box is on while it's in view, otherwise whatever has been scrolled to.
    val first by remember(sorted, picked) { derivedStateOf {
        val seen = state.layoutInfo.visibleItemsInfo
        val i = seen.firstOrNull { sorted.getOrNull(it.index)?.second?.id == picked }?.index
        sorted.getOrNull(i ?: state.firstVisibleItemIndex)?.first
    } }
    var goTo by remember { mutableStateOf<String?>(null) }
    // Also follows a look picked some other way, like a swipe on the viewfinder.
    LaunchedEffect(picked) {
        if (state.layoutInfo.visibleItemsInfo.any { sorted.getOrNull(it.index)?.second?.id == picked && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) return@LaunchedEffect
        sorted.indexOfFirst { it.second.id == picked }.let { if (it >= 0) state.scrollToItem(maxOf(0, it - 1)) }
    }
    LaunchedEffect(goTo) { goTo?.let { id -> state.animateScrollToItem(sorted.indexOfFirst { it.first == id }.coerceAtLeast(0)); goTo = null } }
    Column(modifier) {
        Tabs(shown, goTo ?: first ?: "", { goTo = it })
        Spacer(Modifier.height(4.dp))
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(sorted, key = { "${it.first}/${it.second.id}" }) { (_, l) -> FilmBox(l, l.id == picked, { onPick(l) }, starred = l.id in stars, onStar = { onStar(l) }) }
        }
    }
}

private const val STARRED = "starred"

/** Something worth telling the user, with at most one thing to do about it. */
data class Note(val text: String, val key: String? = null, val run: () -> Unit = {})

/** A line at the bottom that says what just happened. */
@Composable
fun Notice(note: Note?, modifier: Modifier = Modifier) {
    if (note == null) return
    val b = LocalBody.current
    Row(modifier.padding(20.dp).clip(KeyShape).background(b.ink).padding(start = 16.dp, end = if (note.key == null) 16.dp else 4.dp).heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Text(note.text, Modifier.weight(1f, false).padding(vertical = 12.dp), color = b.shell)
        if (note.key != null) Box(Modifier.padding(start = 6.dp).height(48.dp).clip(KeyShape).clickable(role = Role.Button, onClick = note.run).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text(note.key, color = b.shell, fontWeight = FontWeight.Bold) }
    }
}

@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))
fun stops(v: Float) = String.format(Locale.getDefault(), "%+.1f", v).let { if (it.drop(1).all { c -> c == '0' || !c.isDigit() }) it.drop(1) else it }
fun tenths(v: Float): String = String.format(Locale.getDefault(), "%.1f", v)

/** A line of text with an on and off beside it. */
@Composable
fun Switch(label: String, note: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val b = LocalBody.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(KeyShape).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).alpha(if (enabled) 1f else 0.45f).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(label, style = Text16, fontWeight = FontWeight.SemiBold); if (note != null) Text(note, color = b.soft) }
        val x by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, label = "switch")
        Canvas(Modifier.size(width = 50.dp, height = 28.dp)) {
            drawRoundRect(if (on) b.ink else b.groove, cornerRadius = CornerRadius(size.height / 2))
            val r = size.height / 2 - 4.dp.toPx(); drawCircle(if (on) b.bloom else b.shell, r, Offset(size.height / 2 + (size.width - size.height) * x, size.height / 2))
        }
    }
}
