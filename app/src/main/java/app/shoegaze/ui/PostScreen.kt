package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Backdrop
import app.shoegaze.data.Post
import app.shoegaze.data.PostShape
import app.shoegaze.data.PostSpec

class PostActions(val back: () -> Unit = {}, val save: (PostSpec) -> Unit = {}, val share: (PostSpec) -> Unit = {}, val instagram: ((PostSpec) -> Unit)? = null)

/** Fits a finished photo to a feed: shape, border and swipeable slides. */
@Composable
fun PostScreen(post: Post, busy: Boolean, a: PostActions) {
    val aspect = post.photo.width.toFloat() / post.photo.height
    var s by remember { mutableStateOf(PostSpec(PostShape.Whole, output = post.output)) }; var open by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        val whole = s.shape == PostShape.Whole
        val locked = whole && post.motion
        val output = if (locked) s.output.copy(format = app.shoegaze.data.PhotoFormat.Jpeg) else s.output
        val dimensions = if (whole) output.size.label else "${s.shape.w} × ${s.shape.h}"
        var options by remember { mutableStateOf(false) }
        TopBar("Share", "Back to editing", a.back) {
            Row(Modifier.heightIn(min = 48.dp).clip(PillShape).clickable(enabled = !busy, role = Role.Button) { options = true }
                .semantics { contentDescription = "Export settings" }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${output.format.label} · $dimensions", style = Type.Label, color = LocalAccent.current.colour)
                Icon(Glyphs.Down, null, Modifier.size(16.dp), tint = LocalAccent.current.colour)
            }
        }
        if (options) {
            var draft by remember { mutableStateOf(output) }
            Card("Export settings", { options = false }, {
                CardKey("Cancel") { options = false }
                Pill("Apply", { s = s.copy(output = draft); options = false }, strong = true)
            }) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    PrintControls(draft, if (locked) "Motion photos use JPEG." else null,
                        fixedSize = dimensions.takeUnless { whole }) { draft = it }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val shape = if (whole) aspect else s.shape.w.toFloat() * s.slides / s.shape.h
            Canvas((if (maxWidth / maxHeight > shape) Modifier.height(maxHeight).width(maxHeight * shape) else Modifier.width(maxWidth).height(maxWidth / shape)).clip(PrintShape).semantics { contentDescription = "Post preview" }) {
                drawIntoCanvas { post.draw(it.nativeCanvas, size.width, size.height, if (whole) PostSpec(margin = 0f) else s) }
                if (!whole) for (i in 1 until s.slides) { val x = size.width * i / s.slides; drawLine(Color.Black.copy(alpha = 0.35f), Offset(x + 1, 0f), Offset(x + 1, size.height), 3f); drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2f) }
            }
        }
        Text("ASPECT RATIO", Modifier.padding(start = 16.dp, bottom = 8.dp), style = Type.Meter, color = Panel.Dim)
        Picks(PostShape.entries.map { it to it.label }, s.shape, { p -> s = s.copy(shape = p, slides = if (p == PostShape.Whole || p == PostShape.Story) 1 else s.slides) })
        Column(Modifier.fillMaxWidth().animateContentSize().height(if (s.shape == PostShape.Whole) 16.dp else 196.dp)) {
            if (s.shape != PostShape.Whole) {
                Gap(8.dp)
                Gauges(listOfNotNull(Gauge("border", "Border", s.margin, 0f, 0.2f, 0.06f, { "${(it * 500).toInt()}" }) { s = s.copy(margin = it) }.takeIf { s.back != Backdrop.Fill },
                    Gauge("slides", "Slides", s.slides - 1f, 0f, 4f, 0f, options = (1..5).map { "$it" }) { s = s.copy(slides = it.toInt() + 1) }.takeIf { s.shape != PostShape.Story }), open, { open = it }, {}, Modifier.height(128.dp))
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Backdrop.entries.forEach { d -> val on = s.back == d
                        Box(Modifier.size(48.dp).clip(PrintShape).selectable(on, role = Role.RadioButton) { s = s.copy(back = d) }
                            .semantics { contentDescription = d.label }, contentAlignment = Alignment.Center) {
                            val rim = if (on) LocalAccent.current.colour else Panel.Line
                            Canvas(Modifier.size(46.dp).border(if (on) 2.dp else 1.dp, rim, PrintShape)
                                .padding(4.dp).clip(PrintShape)) {
                                drawIntoCanvas { canvas ->
                                    post.draw(canvas.nativeCanvas, size.width, size.height,
                                        s.copy(back = d, margin = .13f, slides = 1))
                                }
                            }
                        } }
                }
            }
        }
        if (s.shape != PostShape.Whole && s.shape != PostShape.Story && s.slides == 1 && Post.suggested(aspect) > 1) Text("This photo is wide. ${Post.suggested(aspect)} slides would show all of it as people swipe.", Modifier.padding(horizontal = 16.dp), color = Panel.Dim, style = Type.Small)
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Save", { a.save(s) }, Modifier.weight(1f), enabled = !busy); Pill("Share", { a.share(s) }, Modifier.weight(1f), strong = a.instagram == null, enabled = !busy)
            a.instagram?.let { go -> Pill("Instagram", { go(s) }, Modifier.weight(1.3f), strong = true, enabled = !busy) }
        }
    }
}
