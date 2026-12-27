package app.shoegaze.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Shot
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.lookOf

class RollActions(
    val back: () -> Unit = {}, val open: (Shot) -> Unit = {}, val import: () -> Unit = {}, val delete: (Set<String>) -> Unit = {},
    val copyEdits: (String) -> Unit = {}, val pasteEdits: (Set<String>) -> Unit = {}, val save: (Set<String>) -> Unit = {},
)

/** Photos keep their own shapes, pinned up in columns. Long-press picks several. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RollScreen(data: EngineData, shots: List<Shot>, busy: Set<String>, canPaste: Boolean, a: RollActions) {
    val b = LocalBody.current
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(b.shell).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphKey(if (picked.isEmpty()) Glyphs.Camera else Glyphs.Back, if (picked.isEmpty()) "Back to camera" else "Clear selection", { if (picked.isEmpty()) a.back() else picked = emptySet() })
            Text(if (picked.isEmpty()) "Your photos" else "${picked.size} picked", style = Badge.copy(fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1)
            if (picked.isEmpty()) TextKey("Add photos", a.import) else GlyphKey(Glyphs.Bin, "Delete picked photos", { asking = true })
        }
        if (shots.isEmpty()) Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center) {
            Text("Nothing on the roll yet", style = Badge)
            Gap(8.dp)
            Text("Take a photo, or add some you already have. You can change the film on any of them later.", style = Text16, color = b.soft)
            Gap(20.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { TextKey("Open camera", a.back, strong = true); TextKey("Add photos", a.import) }
        } else LazyVerticalStaggeredGrid(StaggeredGridCells.Adaptive(160.dp), Modifier.weight(1f), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalItemSpacing = 8.dp) {
            items(shots, key = { it.id }) { s ->
                val on = s.id in picked; val name = data.lookOf(s.recipe).name
                val img = rememberPicture(s.id to s.thumbStamp) { android.graphics.BitmapFactory.decodeFile(s.thumb.path) }
                Box(Modifier.fillMaxWidth().aspectRatio(img?.let { it.width.toFloat() / it.height } ?: 0.75f)
                    .border(if (on) 4.dp else 0.dp, if (on) b.bloom else Color.Transparent, BoxShape).padding(if (on) 7.dp else 0.dp).clip(BoxShape).background(b.groove)
                    .combinedClickable(onLongClickLabel = "Pick", onLongClick = { picked = picked + s.id }) {
                        if (picked.isEmpty()) a.open(s) else picked = if (on) picked - s.id else picked + s.id
                    }.semantics { contentDescription = "Photo on $name"; selected = on }) {
                    if (img != null) androidx.compose.foundation.Image(img, null, Modifier.fillMaxSize())
                    if (s.id in busy) Text("Developing", Modifier.align(Alignment.Center), color = Color.White)
                }
            }
        }
        if (picked.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (picked.size == 1) TextKey("Copy edits", { a.copyEdits(picked.first()); picked = emptySet() }, Modifier.weight(1f))
            TextKey("Paste edits", { a.pasteEdits(picked); picked = emptySet() }, Modifier.weight(1f), enabled = canPaste)
            TextKey("Save", { a.save(picked); picked = emptySet() }, Modifier.weight(1f), strong = true)
        }
    }
    if (asking) Ask("Delete ${if (picked.size == 1) "this photo" else "${picked.size} photos"}?", "The original goes too. Copies already saved to your gallery stay there.", "Delete", { a.delete(picked); picked = emptySet(); asking = false }) { asking = false }
}

@Composable
fun Ask(title: String, body: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) = androidx.compose.material3.AlertDialog(
    onDismissRequest = onNo, title = { Text(title, style = Badge.copy(fontSize = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp))) }, text = { Text(body, style = Text16) },
    confirmButton = { TextKey(yes, onYes, strong = true) }, dismissButton = { TextKey("Cancel", onNo) })
