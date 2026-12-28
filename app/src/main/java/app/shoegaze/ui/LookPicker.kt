package app.shoegaze.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.Look
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * Every look as a camera on a table: its own body, a print from it and its neighbours' prints underneath.
 * Swipe the camera or tap a print to move along; the row at the bottom has all of them.
 */
@Composable
fun LookPicker(data: EngineData, looks: List<Look>, picked: String, stars: Set<String>, onPick: (Look) -> Unit, onStar: (Look) -> Unit, onSurprise: () -> Unit, onClose: () -> Unit) {
    val shelf = rememberShelf(data.categories, looks, stars); val view = LocalView.current
    var family by remember { mutableStateOf(shelf.looks.firstOrNull { it.second.id == picked && it.first != STARRED }?.first ?: shelf.families.first().first) }
    val at = shelf.looks.indexOfFirst { it.first == family && it.second.id == picked }.let { i -> if (i >= 0) i else shelf.looks.indexOfFirst { it.second.id == picked } }.coerceAtLeast(0)
    val look = shelf.looks[at].second
    // Moving along the row carries on into the next family.
    fun go(i: Int) { val (f, l) = shelf.looks[(i + shelf.looks.size) % shelf.looks.size]; family = f; view.tick(); onPick(l) }
    LaunchedEffect(shelf, picked) { if (shelf.looks.none { it.first == family && it.second.id == picked }) shelf.looks.firstOrNull { it.second.id == picked && it.first != STARRED }?.let { family = it.first } }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Panel.Black).dots().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = false) {}.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tabs(shelf.families, family, { f -> go(shelf.looks.indexOfFirst { it.first == f }) }, Modifier.weight(1f), colour = Tab::of)
        }
        Table(shelf, at, ::go, Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(look, transitionSpec = { fadeIn(tween(200, 60)) togetherWith fadeOut(tween(80)) }, label = "name") { l ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(l.name, Modifier.semantics { heading() }, style = Type.Hero, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(l.blurb, Modifier.heightIn(min = 42.dp).padding(top = 4.dp), color = Panel.Dim, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Gap(14.dp)
        LookStrip(shelf, picked, stars, { l -> go(shelf.looks.withIndex().filter { it.value.second.id == l.id }.minBy { (it.index - at).absoluteValue }.index) }, onStar)
        Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Key(if (look.id in stars) Glyphs.StarOn else Glyphs.Star, if (look.id in stars) "Remove star" else "Star this look", { onStar(look) }, tint = if (look.id in stars) LocalAccent.current.colour else Panel.Ink)
            val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(Modifier.size(58.dp).gives(source).clip(CircleShape).background(Panel.Ink).clickable(source, null, role = Role.Button, onClick = onClose).semantics { contentDescription = "Use ${look.name}" }, contentAlignment = Alignment.Center) { Icon(Glyphs.Down, null, Modifier.size(26.dp), tint = Panel.Black) }
            Key(Glyphs.Dice, "Surprise me", onSurprise)
        }
    }
}

/** The camera, with prints fanned out behind it. */
@Composable
private fun Table(shelf: Shelf, at: Int, go: (Int) -> Unit, modifier: Modifier) {
    val pull = remember { Animatable(0f) }; val scope = rememberCoroutineScope(); var way by remember { mutableIntStateOf(1) }
    val hop by rememberUpdatedState(go); val here by rememberUpdatedState(at)
    BoxWithConstraints(modifier.draggable(rememberDraggableState { d -> scope.launch { pull.snapTo(pull.value + d) } }, Orientation.Horizontal, onDragStopped = { v ->
        val by = if (pull.value + v * 0.12f < -90) 1 else if (pull.value + v * 0.12f > 90) -1 else 0
        if (by != 0) { way = by; hop(here + by) }; scope.launch { pull.animateTo(0f, spring(0.7f, 380f)) }
    }), contentAlignment = Alignment.Center) {
        val n = shelf.looks.size; val unit = minOf(maxWidth * 0.72f, maxHeight * 0.62f); val print = unit * 0.62f
        fun print(i: Int) = shelf.looks[(i + n) % n].second
        for ((by, x, y, tilt) in listOf(listOf(-1f, -0.54f, -0.24f, -13f), listOf(1f, 0.54f, -0.20f, 12f), listOf(0f, 0.02f, -0.44f, -3f))) {
            val i = at + by.toInt()
            AnimatedContent(print(i), Modifier.offset(unit * x, unit * y).graphicsLayer { rotationZ = tilt + pull.value * 0.012f * (1 + by * 0.5f); translationX = pull.value * (0.25f + 0.15f * by.absoluteValue) },
                transitionSpec = { (fadeIn(tween(160)) + scaleIn(spring(0.62f, 420f), 0.7f)) togetherWith (fadeOut(tween(110)) + scaleOut(targetScale = 0.9f)) }, label = "print", contentKey = { it.id }) { l ->
                Box(Modifier.shadow(10.dp, PrintShape).background(Color(0xFFF1EFE9)).then(if (by == 0f) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Use ${l.name}") { way = by.toInt(); go(i) }).padding(5.dp).semantics { contentDescription = if (by == 0f) "A print from ${l.name}" else l.name }) {
                    LookPicture(l, Modifier.size(print, print))
                }
            }
        }
        AnimatedContent(shelf.looks[at].second, Modifier.offset(y = unit * 0.36f).graphicsLayer { translationX = pull.value * 0.8f; rotationZ = pull.value * 0.01f }, contentKey = { it.id }, transitionSpec = {
            (slideInHorizontally(spring(0.72f, 330f)) { it / 2 * way } + fadeIn(tween(140))) togetherWith (slideOutHorizontally(tween(180)) { -it / 2 * way } + fadeOut(tween(120)))
        }, label = "camera") { l -> CameraDrawing(l, Modifier.size(unit, unit * 0.8f)) }
    }
}
private val STRIPES = listOf(Color(0xFFE5533D), Color(0xFFF2B233), Color(0xFF5DA271), Color(0xFF4C7DB8))
private enum class Build { Reflex, Compact, Movie, Toy, Instant, Box }

/** A camera that could have taken it, in the colours of the look's own packaging. No two families are built alike. */
@Composable
fun CameraDrawing(look: Look, modifier: Modifier) = Canvas(modifier) {
    val kind = when (look.cat) { "digicam", "feed" -> Build.Compact; "cine" -> Build.Movie; "toy" -> Build.Toy; "instant" -> Build.Instant; "dream", "odd", "art" -> Build.Box; else -> Build.Reflex }
    val odd = look.id.hashCode().absoluteValue
    val skin = lerp(Color(look.box), Color(0xFF6D7074), 0.10f).let { if (it.red + it.green + it.blue < 0.35f) lerp(it, Color.White, 0.13f) else it }; val ink = Color(look.ink)
    val w = size.width; val h = size.height; val metal = Color(0xFFC9CBCB); val dark = Color(0xFF17181A)
    drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent), Offset(w / 2, h * 0.95f), w * 0.5f), Offset(0f, h * 0.86f), Size(w, h * 0.18f))
    when (kind) {
        Build.Reflex -> {
            block(metal, w * 0.33f, h * 0.10f, w * 0.34f, h * 0.24f, 0.035f); knob(metal, w * 0.13f, h * 0.2f, w * 0.13f, h * 0.10f); knob(metal, w * 0.75f, h * 0.18f, w * 0.11f, h * 0.12f)
            block(metal, w * 0.05f, h * 0.28f, w * 0.90f, h * 0.60f, 0.05f); block(skin, w * 0.05f, h * 0.42f, w * 0.90f, h * 0.33f, 0.012f)
            plate(ink, skin, w * 0.40f, h * 0.17f, w * 0.20f, h * 0.06f); lens(Offset(w * 0.5f, h * 0.60f), w * 0.225f, metal, ink)
        }
        Build.Compact -> {
            block(metal, w * 0.68f, h * 0.18f, w * 0.13f, h * 0.08f, 0.02f)
            block(skin, w * 0.05f, h * 0.24f, w * 0.90f, h * 0.62f, if (odd % 2 == 0) 0.05f else 0.11f); block(lerp(skin, Color.White, 0.28f), w * 0.05f, h * 0.24f, w * 0.22f, h * 0.62f, if (odd % 2 == 0) 0.05f else 0.11f)
            block(Color(0xFFF4F1E4), w * 0.70f, h * 0.31f, w * 0.17f, h * 0.09f, 0.015f); block(dark, w * 0.35f, h * 0.31f, w * 0.09f, h * 0.07f, 0.012f)
            plate(ink, skin, w * 0.09f, h * 0.75f, w * 0.14f, h * 0.045f); lens(Offset(w * 0.57f, h * 0.60f), w * 0.185f, metal, ink)
        }
        Build.Movie -> {
            for (x in listOf(0.36f, 0.66f)) { val c = Offset(w * x, h * 0.24f); val r = w * 0.155f; disc(skin, c, r); drawCircle(dark, r * 0.80f, c, style = Stroke(r * 0.16f)); for (i in 0 until 5) { val a = i * 1.2566f + odd % 7; drawCircle(dark, r * 0.17f, c + Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (r * 0.44f)) } }
            block(skin, w * 0.22f, h * 0.38f, w * 0.60f, h * 0.44f, 0.04f); block(dark, w * 0.80f, h * 0.44f, w * 0.13f, h * 0.11f, 0.02f); block(metal, w * 0.44f, h * 0.82f, w * 0.16f, h * 0.10f, 0.02f)
            plate(ink, skin, w * 0.58f, h * 0.71f, w * 0.18f, h * 0.05f); lens(Offset(w * 0.36f, h * 0.60f), w * 0.17f, metal, ink)
        }
        Build.Toy -> {
            block(ink, w * 0.60f, h * 0.10f, w * 0.24f, h * 0.20f, 0.05f); block(Color(0xFFF7F3E2), w * 0.635f, h * 0.14f, w * 0.17f, h * 0.09f, 0.02f)
            block(skin, w * 0.10f, h * 0.24f, w * 0.80f, h * 0.62f, 0.13f); knob(ink, w * 0.20f, h * 0.19f, w * 0.13f, h * 0.07f)
            block(dark, w * 0.18f, h * 0.33f, w * 0.13f, h * 0.10f, 0.03f); plate(ink, skin, w * 0.68f, h * 0.74f, w * 0.15f, h * 0.05f); lens(Offset(w * 0.5f, h * 0.60f), w * 0.21f, ink, skin)
        }
        Build.Instant -> {
            block(skin, w * 0.16f, h * 0.06f, w * 0.68f, h * 0.44f, 0.05f); block(dark, w * 0.21f, h * 0.12f, w * 0.40f, h * 0.09f, 0.02f); block(dark, w * 0.67f, h * 0.12f, w * 0.12f, h * 0.10f, 0.015f)
            block(lerp(skin, Color.Black, 0.16f), w * 0.08f, h * 0.46f, w * 0.84f, h * 0.42f, 0.05f)
            for (i in 0 until 4) drawRect(STRIPES[i], Offset(w * (0.70f + i * 0.028f), h * 0.46f), Size(w * 0.022f, h * 0.28f))
            block(dark, w * 0.18f, h * 0.79f, w * 0.64f, h * 0.035f, 0.01f); knob(Color(0xFFD9412F), w * 0.17f, h * 0.55f, w * 0.09f, h * 0.10f); lens(Offset(w * 0.46f, h * 0.49f), w * 0.20f, dark, ink)
        }
        Build.Box -> {
            block(metal, w * 0.38f, h * 0.06f, w * 0.24f, h * 0.06f, 0.02f); block(skin, w * 0.18f, h * 0.10f, w * 0.64f, h * 0.78f, 0.035f); drawRoundRect(ink.copy(alpha = 0.7f), Offset(w * 0.205f, h * 0.133f), Size(w * 0.59f, h * 0.714f), CornerRadius(w * 0.02f), Stroke(w * 0.006f))
            block(dark, w * 0.27f, h * 0.18f, w * 0.12f, h * 0.10f, 0.012f); block(dark, w * 0.61f, h * 0.18f, w * 0.12f, h * 0.10f, 0.012f); plate(ink, skin, w * 0.41f, h * 0.79f, w * 0.18f, h * 0.035f); lens(Offset(w * 0.5f, h * 0.53f), w * 0.19f, metal, ink)
        }
    }
}

/** A lit slab: bright along the top edge, falling away underneath. */
private fun DrawScope.block(c: Color, x: Float, y: Float, w: Float, h: Float, round: Float) {
    val o = Offset(x, y); val s = Size(w, h); val r = CornerRadius(size.width * round)
    drawRoundRect(Brush.verticalGradient(0f to lerp(c, Color.White, 0.24f), 0.14f to c, 0.72f to lerp(c, Color.Black, 0.16f), 1f to lerp(c, Color.Black, 0.5f), startY = y, endY = y + h), o, s, r)
    drawRoundRect(Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.16f), 0.18f to Color.Transparent, 0.82f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.34f), startX = x, endX = x + w), o, s, r)
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), y, y + h * 0.4f), o, s, r, style = Stroke(size.width * 0.004f))
}
private fun DrawScope.knob(c: Color, x: Float, y: Float, w: Float, h: Float) { block(c, x, y, w, h, 0.015f); for (i in 1..6) drawLine(Color.Black.copy(alpha = 0.22f), Offset(x + w * i / 7, y + h * 0.2f), Offset(x + w * i / 7, y + h * 0.95f), size.width * 0.003f) }
private fun DrawScope.disc(c: Color, o: Offset, r: Float) = drawCircle(Brush.linearGradient(listOf(lerp(c, Color.White, 0.3f), c, lerp(c, Color.Black, 0.45f)), o - Offset(r, r), o + Offset(r, r)), r, o)
/** Where the maker's name would be. Just a mark, because these makers don't exist. */
private fun DrawScope.plate(ink: Color, skin: Color, x: Float, y: Float, w: Float, h: Float) {
    val c = if ((ink.red + ink.green + ink.blue - skin.red - skin.green - skin.blue).absoluteValue < 0.3f) Color.White else ink
    drawCircle(c, h / 2, Offset(x + h / 2, y + h / 2)); drawRoundRect(c, Offset(x + h * 1.35f, y + h * 0.2f), Size((w - h * 1.35f).coerceAtLeast(h), h * 0.6f), CornerRadius(h))
}
private fun DrawScope.lens(o: Offset, r: Float, rim: Color, mark: Color) {
    drawCircle(Color.Black.copy(alpha = 0.32f), r * 1.07f, o + Offset(r * 0.05f, r * 0.09f)); disc(rim, o, r); disc(Color(0xFF1B1C1E), o, r * 0.90f)
    for (i in 0 until 60) { val a = i * 0.10472f; val u = Offset(kotlin.math.cos(a), kotlin.math.sin(a)); drawLine(Color.White.copy(alpha = 0.13f), o + u * (r * 0.82f), o + u * (r * 0.89f), r * 0.022f) }
    drawCircle(mark, r * 0.70f, o, style = Stroke(r * 0.035f)); drawCircle(Color(0xFF050506), r * 0.62f, o)
    drawCircle(Brush.radialGradient(0f to Color(0xFF0A0812), 0.45f to Color(0xFF241A46), 0.75f to Color(0xFF1E4860), 1f to Color(0xFF07090C), center = o + Offset(r * 0.08f, r * 0.1f), radius = r * 0.56f), r * 0.55f, o)
    drawCircle(Color.Black, r * 0.19f, o); drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent), o - Offset(r * 0.22f, r * 0.26f), r * 0.24f), o - Offset(r * 0.46f, r * 0.46f), Size(r * 0.48f, r * 0.40f))
    drawCircle(Color.White.copy(alpha = 0.35f), r * 0.045f, o + Offset(r * 0.24f, r * 0.27f))
}
