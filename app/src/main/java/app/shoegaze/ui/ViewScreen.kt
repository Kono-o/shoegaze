package app.shoegaze.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateUtils
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.net.toUri
import app.shoegaze.data.Facts
import app.shoegaze.data.Shot
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.lookOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ViewActions(val back: () -> Unit = {}, val seeing: (String) -> Unit = {}, val star: (String) -> Unit = {}, val share: (Shot) -> Unit = {}, val edit: (Shot) -> Unit = {}, val delete: (String) -> Unit = {}, val map: (Double, Double) -> Unit = { _, _ -> })

/** One photo at a time, as large as it goes. Swipe for the next, pinch or double tap to look closer. */
@Composable
fun ViewScreen(data: EngineData, shots: List<Shot>, start: String, busy: Set<String>, a: ViewActions) {
    if (shots.isEmpty()) { LaunchedEffect(Unit) { a.back() }; return }
    val pager = rememberPagerState(shots.indexOfFirst { it.id == start }.coerceAtLeast(0)) { shots.size }; val s = shots[pager.currentPage.coerceIn(shots.indices)]
    var bars by remember { mutableStateOf(true) }; var zoomed by remember { mutableStateOf(false) }; var asking by remember { mutableStateOf(false) }; var facts by remember { mutableStateOf(false) }
    LaunchedEffect(s.id) { a.seeing(s.id); zoomed = false }
    Box(Modifier.fillMaxSize().background(Panel.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, pageSpacing = 16.dp, key = { shots.getOrNull(it)?.id ?: it }) { i ->
            val p = shots.getOrNull(i) ?: return@HorizontalPager; val here = pager.settledPage == i
            if (p.film != null) FilmPage(p, here) { bars = !bars } else PhotoPage(p, here, { zoomed = it }) { bars = !bars }
        }
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), fadeIn(), fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Panel.Black.copy(alpha = 0.55f)).statusBarsPadding().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Key(Glyphs.Back, "Back to your photos", a.back)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(if (s.film != null) "Video" else data.lookOf(s.recipe).name, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (s.id in busy) "Developing" else DateUtils.formatDateTime(LocalContext.current, s.takenAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME), color = Panel.Dim, style = Type.Small)
                }
                Key(if (s.starred) Glyphs.StarOn else Glyphs.Star, if (s.starred) "Remove star" else "Star", { a.star(s.id) }, tint = if (s.starred) LocalAccent.current.colour else Panel.Ink)
            }
        }
        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), fadeIn(), fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Panel.Black.copy(alpha = 0.55f)).navigationBarsPadding().height(68.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Under(Glyphs.Share, "Share") { a.share(s) }; if (s.film == null) Under(Glyphs.Edit, "Edit") { a.edit(s) }; Under(Glyphs.Info, "Details") { facts = true }; Under(Glyphs.Bin, "Delete") { asking = true }
            }
        }
    }
    if (asking) AskDelete(1, s.film != null, { asking = false; a.delete(s.id) }) { asking = false }
    if (facts) FactsCard(data, s, a) { facts = false }
}

@Composable
private fun Under(icon: ImageVector, label: String, onClick: () -> Unit) { val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column(Modifier.width(76.dp).fillMaxHeight().gives(source).clickable(source, null, role = Role.Button, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) { Icon(icon, null); Text(label, Modifier.padding(top = 3.dp), style = Type.Small) } }

@Composable
private fun PhotoPage(s: Shot, here: Boolean, onZoomed: (Boolean) -> Unit, onTap: () -> Unit) {
    val img = rememberPicture(s.id to s.thumbStamp) { BitmapFactory.decodeFile(if (s.view.exists()) s.view.path else s.thumb.path) }
    val zoom = remember { Animatable(1f) }; var shift by remember { mutableStateOf(Offset.Zero) }; val scope = rememberCoroutineScope(); var playing by remember { mutableStateOf(false) }
    LaunchedEffect(here) { if (!here) { zoom.snapTo(1f); shift = Offset.Zero; playing = false } }
    LaunchedEffect(zoom.value > 1.01f) { if (here) onZoomed(zoom.value > 1.01f) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val e = awaitPointerEvent(PointerEventPass.Initial); val n = e.changes.count { it.pressed }
                if (n > 1 || n == 1 && zoom.value > 1.01f) {
                    val c = e.calculateCentroid(useCurrent = false); val next = (zoom.value * if (n > 1) e.calculateZoom() else 1f).coerceIn(1f, 8f); val half = Offset(size.width / 2f, size.height / 2f)
                    if (c != Offset.Unspecified) shift = (shift - (c - half)) * (next / zoom.value) + (c - half) + e.calculatePan()
                    val mx = half.x * (next - 1); val my = half.y * (next - 1); shift = Offset(shift.x.coerceIn(-mx, mx), shift.y.coerceIn(-my, my)); scope.launch { zoom.snapTo(next) }
                    if (n > 1) e.changes.forEach { it.consume() }
                }
            } while (e.changes.any { it.pressed })
        }
    }.pointerInput(s.moving) {
        detectTapGestures(onTap = { onTap() }, onLongPress = { if (s.moving) playing = true }, onPress = { tryAwaitRelease(); playing = false }, onDoubleTap = { p ->
            val to = if (zoom.value > 1.01f) 1f else 3f; val from = zoom.value; val begin = shift; val mx = size.width / 2f * (to - 1); val my = size.height / 2f * (to - 1); val end = if (to == 1f) Offset.Zero else ((Offset(size.width / 2f, size.height / 2f) - p) * (to - 1)).let { Offset(it.x.coerceIn(-mx, mx), it.y.coerceIn(-my, my)) }
            scope.launch { zoom.animateTo(to, spring(0.9f, 400f)) { val t = ((value - from) / (to - from)).coerceIn(0f, 1f); shift = begin + (end - begin) * t } }
        })
    }, contentAlignment = Alignment.Center) {
        if (img != null) Image(img, "Photo", Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value; translationX = shift.x; translationY = shift.y }, contentScale = ContentScale.Fit)
        if (playing) Film(s.motion.toUri(), true, Modifier.fillMaxSize()) { playing = false }
        else if (s.moving && zoom.value < 1.01f) Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp).clip(PillShape).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Glyphs.Motion, null, Modifier.size(16.dp)); Text("Hold to play", style = Type.Small) }
    }
}

@Composable
private fun Film(uri: Uri, play: Boolean, modifier: Modifier, hold: (VideoView) -> Unit = {}, onEnd: () -> Unit) = Box(modifier, contentAlignment = Alignment.Center) {
    val end by rememberUpdatedState(onEnd)
    AndroidView({ c -> VideoView(c).apply { setAudioFocusRequest(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK); setOnCompletionListener { end() }; setOnErrorListener { _, _, _ -> end(); true }; setVideoURI(uri); hold(this) } },
        onRelease = { it.stopPlayback() }) { v -> if (play) v.start() else v.pause() }
}

@Composable
private fun FilmPage(s: Shot, here: Boolean, onTap: () -> Unit) {
    var on by remember { mutableStateOf(false) }; var open by remember { mutableStateOf(false) }; var v by remember { mutableStateOf<VideoView?>(null) }; var at by remember { mutableFloatStateOf(0f) }; var length by remember { mutableIntStateOf(0) }
    val still = rememberPicture(s.id to s.thumbStamp, cached = true) { BitmapFactory.decodeFile(s.thumb.path) }
    LaunchedEffect(here) { if (!here) { on = false; open = false; v = null; at = 0f } }
    LaunchedEffect(on, v) { while (on) { v?.let { length = it.duration.coerceAtLeast(0); if (length > 0) at = it.currentPosition / length.toFloat() }; kotlinx.coroutines.delay(60) } }
    Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Show or hide the buttons", onClick = onTap), contentAlignment = Alignment.Center) {
        if (still != null && at == 0f) Image(still, "Video", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (open) Film(s.film!!.toUri(), on, Modifier.fillMaxSize(), { v = it }) { on = false; at = 0f; v?.seekTo(1) }
        Box(Modifier.size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = if (on) 0f else 0.5f)).clickable(role = Role.Button) { open = true; on = !on }.semantics { contentDescription = if (on) "Pause" else "Play" }, contentAlignment = Alignment.Center) { if (!on) Icon(Glyphs.Play, null, Modifier.size(30.dp), tint = Color.White) }
        if (open) { val accent = LocalAccent.current.colour
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 72.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(clock(at * length / 1000f), style = Type.Small)
                Canvas(Modifier.weight(1f).height(44.dp).semantics { contentDescription = "Position"; progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f) }.pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> c.consume(); at = (c.position.x / size.width).coerceIn(0.001f, 1f); v?.seekTo((at * length).toInt()) } }) {
                    val y = size.height / 2; drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx()); drawLine(accent, Offset(0f, y), Offset(size.width * at, y), 3.dp.toPx()); drawLine(accent, Offset(size.width * at, y - 9.dp.toPx()), Offset(size.width * at, y + 9.dp.toPx()), 2.dp.toPx())
                }
                Text(clock(length / 1000f), color = Panel.Dim, style = Type.Small)
            } }
    }
}

/** What the camera did, laid out like the label on the back of a print. */
@Composable
fun FactsCard(data: EngineData, s: Shot, a: ViewActions, known: Facts? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current; val f by produceState(known, s.id) { if (value == null) value = withContext(Dispatchers.IO) { runCatching { Facts.of(ctx, s) }.getOrDefault(Facts()) } }
    Dialog(onClose) {
        Column(Modifier.widthIn(max = 400.dp).fillMaxWidth().clip(CardShape).background(Color(0xFF101112)).border(1.dp, Panel.Line, CardShape)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(DateUtils.formatDateTime(ctx, s.takenAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR), style = Type.Title.copy(fontSize = Type.Body.fontSize * 1.2f), modifier = Modifier.semantics { heading() }); Text(DateUtils.formatDateTime(ctx, s.takenAt, DateUtils.FORMAT_SHOW_TIME), color = Panel.Dim, style = Type.Small) }
                Key(Glyphs.Close, "Close", onClose)
            }
            val i = f ?: Facts()
            Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) { for (t in i.tags) Text(t, Modifier.clip(PrintShape).background(Panel.Lift).padding(horizontal = 8.dp, vertical = 4.dp), style = Type.Label) }
            if (i.readings.isNotEmpty()) Row(Modifier.fillMaxWidth().ruled()) { for ((l, v) in i.readings) Column(Modifier.weight(1f).padding(start = 20.dp, top = 12.dp, bottom = 12.dp)) { Text(l, color = Panel.Dim, style = Type.Label, maxLines = 1); Text(v, style = Type.Reading, maxLines = 1) } }
            @Composable fun row(icon: ImageVector, top: String, note: String?, go: (() -> Unit)? = null) = Row(Modifier.fillMaxWidth().then(if (go != null) Modifier.clickable(role = Role.Button, onClick = go) else Modifier).ruled(top = false).heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Icon(icon, null, tint = Panel.Dim); Column(Modifier.weight(1f)) { Text(top); if (note != null) Text(note, color = Panel.Dim, style = Type.Small) } }
            if (s.film == null) { val l = data.lookOf(s.recipe); row(Glyphs.Looks, l.name, l.blurb) }
            if (i.device != null) row(Glyphs.Camera, i.device, null)
            if (i.lens != null) row(Glyphs.Lens, i.lens, null)
            i.place?.let { (x, y) -> row(Glyphs.Pin, "%.4f, %.4f".format(java.util.Locale.ROOT, x, y), "Open in maps") { a.map(x, y) } }
            Gap(10.dp)
        }
    }
}
