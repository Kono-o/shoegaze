package app.shoegaze.ui

import android.graphics.BitmapFactory
import app.shoegaze.engine.GradePart
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Shot
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.lookOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

class RollActions(
    val back: () -> Unit = {}, val open: (Shot) -> Unit = {}, val import: () -> Unit = {}, val delete: (Set<String>) -> Unit = {},
    val copyEdits: (String) -> Unit = {}, val pasteEdits: (Set<String>, Set<GradePart>) -> Unit = { _, _ -> }, val save: (Set<String>) -> Unit = {}, val share: (Set<String>) -> Unit = {},
)

enum class Pile(val label: String, val none: String) {
    All("All", ""), Photos("Photos", "No photos here yet."), Videos("Videos", "Videos you film will be here."), Starred("Starred", "Open a photo and press the star to keep it here.");
    fun has(s: Shot) = when (this) { All -> true; Photos -> s.film == null; Videos -> s.film != null; Starred -> s.starred }
}

/** Photos keep their own shapes, laid in rows that end flush, newest first. Hold one to pick several. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RollScreen(data: EngineData, shots: List<Shot>, busy: Set<String>, canPaste: Boolean, a: RollActions, pile: Pile = Pile.All, onPile: (Pile) -> Unit = {}) {
    var pasting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<String>()) }; var asking by remember { mutableStateOf(false) }; val view = LocalView.current; val accent = LocalAccent.current
    val seen = remember(shots, pile) { shots.filter(pile::has) }; val days = remember(seen) { seen.groupBy { dayOf(it.takenAt) }.toList() }; val photosOnly = seen.filter { it.id in picked }.all { it.film == null }
    LaunchedEffect(seen) { picked = picked.filter { id -> seen.any { it.id == id } }.toSet() }
    androidx.activity.compose.BackHandler(picked.isNotEmpty()) { picked = emptySet() }
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        if (picked.isEmpty()) TopBar("Your photos", "Back to camera", a.back, Glyphs.Camera) { Key(Glyphs.Add, "Add photos from your gallery", a.import, Modifier.clip(CircleShape).background(Panel.Raise), tint = accent.colour) }
        else TopBar("${picked.size} picked", "Clear selection", { picked = emptySet() }, Glyphs.Close) {
            Key(Glyphs.Share, "Share picked", { a.share(picked) }); Key(Glyphs.Bin, "Delete picked", { asking = true })
        }
        if (shots.isEmpty()) Column(Modifier.fillMaxSize().dots().padding(32.dp), Arrangement.Center) {
            Text("No photos yet", style = Type.Hero); Gap(8.dp)
            Text("Take a photo, or add some you already have. You can change the look on any of them later.", color = Panel.Dim); Gap(20.dp)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Pill("Open camera", a.back, strong = true); Pill("Add photos", a.import) }
        } else {
            Picks(Pile.entries.map { it to it.label }, pile, { view.tick(); onPile(it) }, Modifier.padding(top = 6.dp), pad = EDGE, symbol = {
                when (it) {
                    Pile.All -> Glyphs.Layers
                    Pile.Photos -> Glyphs.Picture
                    Pile.Videos -> Glyphs.Film
                    Pile.Starred -> Glyphs.StarOn
                }
            })
            if (seen.isEmpty()) Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Text(pile.none, color = Panel.Dim) }
            else BoxWithConstraints(Modifier.weight(1f)) {
                val across = maxWidth - EDGE * 2; val shapes by produceState(emptyMap<String, Float>(), shots) { value = withContext(Dispatchers.IO) { shots.associate { it.id to shapeOf(it) } } }
                val laid = remember(days, shapes, across) { days.map { (day, list) -> Triple(day, list[0].takenAt, rows(list, across.value) { shapes[it.id] ?: 0.75f }) } }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(EDGE), verticalArrangement = Arrangement.spacedBy(GAP)) {
                    for ((day, at, lines) in laid) {
                        item("day$day") {
                            Row(Modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 16.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(dayName(at), Modifier.weight(1f).semantics { heading() }, style = Type.Strong)
                                Text(lines.sumOf { it.shots.size }.toString().padStart(2, '0'), style = Type.Meter, color = Panel.Dim)
                            }
                        }
                        items(lines, key = { it.shots[0].id }) { line -> Row(Modifier.animateItem(), Arrangement.spacedBy(GAP)) {
                            for (s in line.shots) key(s.id) { val on = s.id in picked
                                Print(data, s, on, picked.isNotEmpty(), s.id in busy, accent.colour, Modifier.size(line.tall.dp * line.shape(s), line.tall.dp), Modifier.combinedClickable(onLongClickLabel = "Pick", onLongClick = { view.land(); picked = if (on) picked - s.id else picked + s.id }) { if (picked.isEmpty()) a.open(s) else { view.tick(); picked = if (on) picked - s.id else picked + s.id } })
                            }
                        } }
                    }
                }
            }
        }
        AnimatedVisibility(picked.isNotEmpty(), enter = expandVertically(spring(0.9f, 500f)), exit = shrinkVertically()) {
            Row(Modifier.fillMaxWidth().ruled(bottom = false).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Copy edits", { a.copyEdits(picked.first()); picked = emptySet() }, Modifier.weight(1f), enabled = picked.size == 1 && photosOnly)
                Pill("Paste", { pasting = true }, Modifier.weight(0.8f), enabled = canPaste && photosOnly)
                Pill("Save", { a.save(picked); picked = emptySet() }, Modifier.weight(0.8f), strong = true, enabled = photosOnly)
            }
        }
    }
    if (pasting && picked.isNotEmpty()) PastePanel(picked.size, { pasting = false }) {
        a.pasteEdits(picked, it)
        picked = emptySet()
        pasting = false
    }
    if (asking) AskDelete(picked.size, picked.size == 1 && !photosOnly, { a.delete(picked); picked = emptySet(); asking = false }) { asking = false }
}

@Composable
fun AskDelete(n: Int, film: Boolean, yes: () -> Unit, no: () -> Unit) =
    Ask("Delete ${if (n > 1) "these $n" else if (film) "this video" else "this photo"}?", "${if (n > 1) "They go" else "It goes"} from Shoegaze and from your phone's gallery. This can't be undone.", "Delete", yes, no)

@Composable
private fun Print(data: EngineData, s: Shot, on: Boolean, picking: Boolean, busy: Boolean, accent: Color, place: Modifier, modifier: Modifier) {
    val img = rememberPicture(s.id to s.thumbStamp, cached = true) { BitmapFactory.decodeFile(s.thumb.path) }; val k by animateFloatAsState(if (on) 0.9f else 1f, spring(0.6f, 600f), label = "pick"); val name = data.lookOf(s.recipe).name
    Box(place.scale(k).border(if (on) 3.dp else 0.dp, if (on) accent else Color.Transparent, PrintShape).clip(PrintShape).background(Panel.Raise).then(modifier)
        .semantics { contentDescription = if (s.film != null) "Video" else "Photo on $name"; selected = on }) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Row(Modifier.align(Alignment.BottomStart).padding(6.dp), Arrangement.spacedBy(4.dp)) {
            for (i in listOfNotNull(Glyphs.Play.takeIf { s.film != null }, Glyphs.Motion.takeIf { s.moving }, Glyphs.StarOn.takeIf { s.starred })) Icon(i, null, Modifier.size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)).padding(3.dp), tint = Color.White)
        }
        if (busy) Text("Developing", Modifier.align(Alignment.Center).clip(PillShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp), color = Color.White, style = Type.Small)
        if (picking) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(if (on) accent else Color.Black.copy(alpha = 0.4f)).border(1.5.dp, if (on) accent else Color.White, CircleShape), contentAlignment = Alignment.Center) { if (on) Icon(Glyphs.Check, null, Modifier.size(15.dp), tint = LocalAccent.current.on) }
    }
}

private val EDGE = 12.dp
private val GAP = 5.dp

/** One row of the wall: photos side by side, all [tall] high. */
internal class Line<T>(val shots: List<T>, val tall: Float, val shape: (T) -> Float)

/** Fills rows left to right, then sizes each so it ends exactly at the edge. The last one of a day stays at a normal height. */
internal fun <T> rows(all: List<T>, across: Float, gap: Float = GAP.value, about: Float = 168f, shapeOf: (T) -> Float): List<Line<T>> {
    val out = mutableListOf<Line<T>>(); var row = mutableListOf<T>(); var sum = 0f
    val shape = { t: T -> shapeOf(t).coerceIn(0.5f, 2.4f) }
    for (t in all) {
        row += t; sum += shape(t); val room = across - gap * (row.size - 1)
        if (sum * about >= room) { out += Line(row, room / sum, shape); row = mutableListOf(); sum = 0f }
    }
    if (row.isNotEmpty()) out += Line(row, minOf(about, (across - gap * (row.size - 1)) / sum), shape)
    return out
}

/** Read from the head of the file, so the wall doesn't jump about as pictures arrive. */
private val shapes = android.util.LruCache<Pair<String, Any?>, Float>(4000)
private fun shapeOf(s: Shot): Float = shapes[s.id to s.thumbStamp] ?: BitmapFactory.Options().run {
    inJustDecodeBounds = true; BitmapFactory.decodeFile(s.thumb.path, this); if (outWidth > 0 && outHeight > 0) (outWidth.toFloat() / outHeight).also { shapes.put(s.id to s.thumbStamp, it) } else 0.75f
}

private fun dayOf(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
@Composable
private fun dayName(t: Long): String {
    val today = dayOf(System.currentTimeMillis())
    return when (dayOf(t)) { today -> "Today"; dayOf(System.currentTimeMillis() - 86_400_000) -> "Yesterday"
        else -> DateUtils.formatDateTime(LocalContext.current, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or if (dayOf(t) / 1000 == today / 1000) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR) }
}
