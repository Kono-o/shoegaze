package app.shoegaze.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.R
import app.shoegaze.camera.Mode
import app.shoegaze.data.Grid
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Adaptive icons include extra room for launcher masks. Crop that margin on the camera itself. */
@Composable
internal fun CameraCharm(modifier: Modifier = Modifier, description: String? = null) {
    CharmArt(LocalBadge.current, modifier, description)
}

@Composable
internal fun ToolsKey(open: Boolean, design: () -> Unit, toggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val swing = remember { Animatable(0f) }
    val view = LocalView.current
    LaunchedEffect(open) {
        if (open) swing.snapTo(-28f)
        swing.animateTo(0f, spring(.34f, 280f))
    }
    val turn = LocalTurn.current
    Box(Modifier.size(48.dp).gives(interaction).combinedClickable(interaction, null, role = Role.Button,
        onLongClickLabel = "Customize camera charm", onLongClick = { view.land(); design() }) {
        view.tick()
        toggle()
    }.semantics { contentDescription = if (open) "Close camera tools" else "Camera tools" },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(41.dp).graphicsLayer { rotationZ = turn + swing.value }) {
            CameraCharm(Modifier.fillMaxSize())
        }
    }
}

private data class Tool(
    val name: String, val short: String, val icon: ImageVector,
    val value: String, val next: String, val on: Boolean, val apply: () -> Unit
)

private fun cameraTools(s: CameraState, a: CameraActions, dismiss: () -> Unit): List<Tool> = buildList {
    val g = s.settings
    fun word(on: Boolean) = if (on) "On" else "Off"
    fun toggle(name: String, short: String, icon: ImageVector, on: Boolean, apply: () -> Unit) {
        add(Tool(name, short, icon, word(on), word(!on), on, apply))
    }
    fun keep(settings: app.shoegaze.data.Settings) = a.set(s.copy(settings = settings))
    val grid = Grid.entries[(g.grid.ordinal + 1) % Grid.entries.size]
    add(Tool("Grid", "Grid", Glyphs.Tools, g.grid.label, grid.label, g.grid != Grid.Off) { keep(g.copy(grid = grid)) })
    toggle("Level", "Level", Glyphs.Level, g.level) { keep(g.copy(level = !g.level)) }
    toggle("Histogram", "Histogram", Glyphs.Histogram, g.tones) { keep(g.copy(tones = !g.tones)) }
    toggle("Bright stripes", "Zebra", Glyphs.Stripes, g.zebra) { keep(g.copy(zebra = !g.zebra)) }
    toggle("Focus outline", "Peaking", Glyphs.Spot, g.peak) { keep(g.copy(peak = !g.peak)) }
    if (s.mode == Mode.Photo && !s.asked) {
        toggle("Double exp.", "Double", Glyphs.Looks, s.twice != Twice.Off) {
            a.set(s.copy(twice = if (s.twice == Twice.Off) Twice.First else Twice.Off))
            dismiss()
        }
        if (s.can.raw) toggle("RAW file", "RAW", Glyphs.Sensor, g.raw) { keep(g.copy(raw = !g.raw, phone = false)) }
    }
    if (s.can.phone && !s.mode.films && s.mode != Mode.Pano) {
        add(Tool("Processing", "Process", Glyphs.Phone, if (g.phone) "Phone" else "Plain",
            if (g.phone) "Plain" else "Phone", g.phone) { keep(g.copy(phone = !g.phone, raw = false)) })
    }
    if (s.mode.films && !s.smallVideo && s.movieSizes.size > 1) {
        val sizes = s.movieSizes
        val next = sizes[(sizes.indexOf(s.movieSize) + 1) % sizes.size]
        add(Tool("Video size", s.movieSize.label, Glyphs.Whole, s.movieSize.label, next.label, false) { keep(g.copy(size = next)) })
    }
    if (s.mode == Mode.Video) {
        if (s.can.rates.size > 1) {
            val rates = s.can.rates
            val next = rates[(rates.indexOf(s.movieRate) + 1) % rates.size]
            add(Tool("Frames a second", "${s.movieRate} fps", Glyphs.Film, "${s.movieRate}", "$next", false) { keep(g.copy(fps = next)) })
        }
        if (s.can.steady) toggle("Steady", "Steady", Glyphs.Motion, g.steady) { keep(g.copy(steady = !g.steady)) }
    }
}

@Composable
internal fun ToolWheel(s: CameraState, a: CameraActions, dismiss: () -> Unit, modifier: Modifier) {
    val items = cameraTools(s, a, dismiss)
    BoxWithConstraints(modifier.fillMaxWidth()
        .background(Brush.verticalGradient(0f to Color.Transparent, .55f to Color.Black.copy(.42f), 1f to Color.Black))
        .pointerInput(Unit) { detectTapGestures { dismiss() } },
        contentAlignment = Alignment.BottomCenter) {
        val diameter = minOf(364.dp, maxWidth - 10.dp, maxHeight - 58.dp).coerceAtLeast(0.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Wheel(items, Modifier.size(diameter), dismiss)
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(58.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                Key(Glyphs.Shuffle, "Surprise me", { a.surprise(); dismiss() }, note = "Shuffle")
                Key(Glyphs.Close, "Done with tools", dismiss, Modifier.clip(CircleShape).background(Panel.Raise))
                Key(Glyphs.Gear, "Settings", { dismiss(); a.settings() }, note = "Settings")
            }
        }
    }
}

/** One gesture owns the whole ring. Crossing a detent only previews it. Release commits once. */
@Composable
private fun Wheel(items: List<Tool>, modifier: Modifier, dismiss: () -> Unit) {
    val accent = LocalAccent.current.colour
    val view = LocalView.current
    val latest by rememberUpdatedState(items)
    val count = items.size
    var hover by remember(count) { mutableIntStateOf(-1) }
    var last by remember(count) { mutableIntStateOf(-1) }
    val display = if (hover >= 0) hover else last
    fun apply(index: Int) {
        last = index
        view.land()
        latest[index].apply()
    }
    val spin = remember { Animatable(0f) }
    val step = 360f / count
    LaunchedEffect(display) {
        if (display >= 0) {
            val delta = (display * step - spin.value + 180f).mod(360f) - 180f
            spin.animateTo(spin.value + delta, spring(.79f, 850f))
        }
    }
    BoxWithConstraints(modifier.clip(CircleShape).background(Color(0xFA141519)).border(1.dp, Panel.Line, CircleShape)
        .pointerInput(count) {
            fun hit(p: Offset): Int {
                val radius = size.width / 2f
                val d = p - Offset(radius, radius)
                if (d.getDistance() !in radius * .47f..radius) return -1
                return ((atan2(d.x, -d.y) * 180 / PI) / step).roundToInt().mod(count)
            }
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                hover = hit(first.position)
                val fromCenter = hover < 0
                var moved = false
                try {
                    while (true) {
                        val e = awaitPointerEvent()
                        val p = e.changes.singleOrNull()?.takeIf { it.id == first.id && !it.isConsumed } ?: break
                        p.consume()
                        if ((p.position - first.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        val index = hit(p.position)
                        if (hover != index && index >= 0) view.tick()
                        hover = index
                        if (!p.pressed) {
                            if (index >= 0) apply(index) else if (fromCenter && !moved) dismiss()
                            break
                        }
                    }
                } finally { hover = -1 }
            }
        }.semantics { isTraversalGroup = true }, contentAlignment = Alignment.Center) {
        val diameter = maxWidth
        val small = diameter < 293.dp || LocalDensity.current.fontScale > 1.23f
        val showLabels = diameter >= 264.dp && LocalDensity.current.fontScale <= 1.23f
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.width / 2
            val track = radius * .95f
            repeat(count * 8) { i ->
                rotate(i * step / 8f) {
                    drawLine(if (i % 8 == 0) Panel.Dim else Panel.Faint.copy(.65f),
                        Offset(radius, radius - track), Offset(radius, radius - track + if (i % 8 == 0) 6.dp.toPx() else 2.dp.toPx()), 1.dp.toPx())
                }
            }
            if (display >= 0) {
                val mid = radius * .7f
                val start = spin.value - 90f - step * .45f
                drawArc(accent.copy(if (hover >= 0) .19f else .09f), start, step * .9f, false,
                    center - Offset(mid, mid), Size(2 * mid, 2 * mid), style = Stroke(radius * .41f))
                drawArc(accent, start, step * .9f, false, center - Offset(track, track),
                    Size(2 * track, 2 * track), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        items.forEachIndexed { i, tool ->
            val theta = i * 2 * PI / count
            val tint = if (tool.on || i == hover) accent else Panel.Ink
            Column(Modifier.offset(x = diameter * (.353f * sin(theta).toFloat()), y = -diameter * (.353f * cos(theta).toFloat()))
                .size(if (showLabels) 74.dp else 48.dp, 54.dp)
                .clearAndSetSemantics {
                    role = Role.Button
                    contentDescription = tool.name
                    stateDescription = tool.value
                    onClick("Set to ${tool.next}") { apply(i); true }
                }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(tool.icon, null, Modifier.size(23.dp), tint = if (i == hover || tool.on) accent else toolInk(tool.icon))
                if (showLabels) Text(tool.short, style = Type.Label.copy(fontSize = if (small) 10.sp else 11.sp), color = tint, maxLines = 1)
                Spacer(Modifier.padding(top = 3.dp).size(4.dp).background(if (tool.on) accent else Color.Transparent, CircleShape))
            }
        }
        Box(Modifier.fillMaxSize(.456f).background(Panel.Black, CircleShape)
            .border(1.dp, Panel.Line, CircleShape).padding(6.dp), contentAlignment = Alignment.Center) {
            val item = items.getOrNull(display)
            if (item == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CameraCharm(Modifier.size(if (small) 48.dp else 64.dp))
                    Text("Tap or slide", style = Type.Label, color = Panel.Dim)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(item.name, style = Type.Small, textAlign = TextAlign.Center, color = Panel.Dim)
                    AnimatedContent(if (hover >= 0) item.next else item.value, label = "value",
                        transitionSpec = { fadeIn(tween(90)) togetherWith fadeOut(tween(60)) }) {
                        Text(it, style = if (small) Type.Reading else Type.Title, color = accent)
                    }
                    if (hover >= 0 && !small) Text("Release to set", style = Type.Label, color = Panel.Dim)
                }
            }
        }
    }
}
