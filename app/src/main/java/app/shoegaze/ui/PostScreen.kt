package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
    val b = LocalBody.current; val aspect = post.photo.width.toFloat() / post.photo.height
    var s by remember { mutableStateOf(PostSpec(PostShape.Whole)) }
    Column(Modifier.fillMaxSize().background(b.shell).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphKey(Glyphs.Back, "Back to editing", a.back); Text("Post", Modifier.weight(1f).padding(start = 6.dp), style = Badge.copy(fontSize = 20.sp))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val whole = s.shape == PostShape.Whole; val shape = if (whole) aspect else s.shape.w.toFloat() * s.slides / s.shape.h
            Canvas((if (maxWidth / maxHeight > shape) Modifier.height(maxHeight).width(maxHeight * shape) else Modifier.width(maxWidth).height(maxWidth / shape)).clip(BoxShape).semantics { contentDescription = "Post preview" }) {
                drawIntoCanvas { post.draw(it.nativeCanvas, size.width, size.height, if (whole) PostSpec(margin = 0f) else s) }
                if (!whole) for (i in 1 until s.slides) { val x = size.width * i / s.slides; drawLine(Color.Black.copy(alpha = 0.35f), Offset(x + 1, 0f), Offset(x + 1, size.height), 3f); drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2f) }
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            FlowRow { PostShape.entries.forEach { p -> Pick(p.label, s.shape == p) { s = s.copy(shape = p, slides = if (p == PostShape.Whole || p == PostShape.Story) 1 else s.slides) } } }
            if (s.shape != PostShape.Whole) {
                Gap(6.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Backdrop.entries.forEach { d ->
                        val on = s.back == d
                        Box(Modifier.size(48.dp).selectable(on, role = Role.RadioButton) { s = s.copy(back = d) }.semantics { contentDescription = d.label }, contentAlignment = Alignment.Center) {
                            if (on) Box(Modifier.size(44.dp).clip(CircleShape).background(b.ink))
                            Box(Modifier.size(if (on) 36.dp else 34.dp).clip(CircleShape).background(when { d.colour != null -> Brush.linearGradient(listOf(Color(d.colour), Color(d.colour)))
                                d == Backdrop.Blur -> Brush.radialGradient(listOf(Color(0xFFD9A7B5), Color(0xFF4A5570))); else -> Brush.linearGradient(listOf(b.lift, b.lift)) }), contentAlignment = Alignment.Center) { if (d == Backdrop.Fill) Text("Fill", fontSize = 11.sp, color = b.ink) }
                        }
                    }
                }
                if (s.back != Backdrop.Fill) Dial("Border", s.margin, 0f, 0.2f, 0.06f, { s = s.copy(margin = it) })
                if (s.shape != PostShape.Story) {
                    Gap(4.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Slides", Modifier.weight(1f)); (1..5).forEach { n -> Pick("$n", s.slides == n) { s = s.copy(slides = n) } } }
                    if (s.slides == 1 && Post.suggested(aspect) > 1) Text("This photo is wide. ${Post.suggested(aspect)} slides would show all of it as people swipe.", color = b.soft)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextKey("Save", { a.save(s) }, Modifier.weight(1f), enabled = !busy); TextKey("Share", { a.share(s) }, Modifier.weight(1f), strong = a.instagram == null, enabled = !busy)
            a.instagram?.let { go -> TextKey("Instagram", { go(s) }, Modifier.weight(1.3f), strong = true, enabled = !busy) }
        }
    }
}
