package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.data.Backdrop
import app.shoegaze.data.Post
import app.shoegaze.data.PostShape
import app.shoegaze.data.PostSpec

class PostActions(val back: () -> Unit = {}, val save: (PostSpec) -> Unit = {}, val share: (PostSpec) -> Unit = {}, val instagram: ((PostSpec) -> Unit)? = null)

/** Fits a finished photo to a feed: shape, border and swipeable slides. */
@Composable
fun PostScreen(post: Post, busy: Boolean, a: PostActions) {
    val aspect = post.photo.width.toFloat() / post.photo.height
    var s by remember { mutableStateOf(PostSpec(PostShape.Whole)) }; var open by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        TopBar("Share", "Back to editing", a.back)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val whole = s.shape == PostShape.Whole; val shape = if (whole) aspect else s.shape.w.toFloat() * s.slides / s.shape.h
            Canvas((if (maxWidth / maxHeight > shape) Modifier.height(maxHeight).width(maxHeight * shape) else Modifier.width(maxWidth).height(maxWidth / shape)).clip(PrintShape).semantics { contentDescription = "Post preview" }) {
                drawIntoCanvas { post.draw(it.nativeCanvas, size.width, size.height, if (whole) PostSpec(margin = 0f) else s) }
                if (!whole) for (i in 1 until s.slides) { val x = size.width * i / s.slides; drawLine(Color.Black.copy(alpha = 0.35f), Offset(x + 1, 0f), Offset(x + 1, size.height), 3f); drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2f) }
            }
        }
        Picks(PostShape.entries.map { it to it.label }, s.shape, { p -> s = s.copy(shape = p, slides = if (p == PostShape.Whole || p == PostShape.Story) 1 else s.slides) })
        Column(Modifier.fillMaxWidth().height(if (s.shape == PostShape.Whole) 16.dp else 196.dp)) {
            if (s.shape != PostShape.Whole) {
                Gap(8.dp)
                Gauges(listOfNotNull(Gauge("border", "Border", s.margin, 0f, 0.2f, 0.06f, { "${(it * 500).toInt()}" }) { s = s.copy(margin = it) }.takeIf { s.back != Backdrop.Fill },
                    Gauge("slides", "Slides", s.slides - 1f, 0f, 4f, 0f, options = (1..5).map { "$it" }) { s = s.copy(slides = it.toInt() + 1) }.takeIf { s.shape != PostShape.Story }), open, { open = it }, {}, Modifier.height(128.dp))
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Backdrop.entries.forEach { d -> val on = s.back == d
                        Box(Modifier.size(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { s = s.copy(back = d) }.semantics { contentDescription = d.label }, contentAlignment = Alignment.Center) {
                            if (on) Box(Modifier.size(44.dp).clip(CircleShape).background(LocalAccent.current.colour))
                            Box(Modifier.size(38.dp).border(1.dp, Panel.Faint.copy(alpha = 0.6f), CircleShape).clip(CircleShape).background(when { d.colour != null -> Brush.linearGradient(listOf(Color(d.colour), Color(d.colour)))
                                d == Backdrop.Blur -> Brush.radialGradient(listOf(Color(0xFFD9A7B5), Color(0xFF4A5570))); else -> Brush.linearGradient(listOf(Panel.Lift, Panel.Lift)) }), contentAlignment = Alignment.Center) { if (d == Backdrop.Fill) Text("Fill", style = Type.Label) }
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
