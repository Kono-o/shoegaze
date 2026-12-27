package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.engine.CurveSampler
import app.shoegaze.engine.Curves
import app.shoegaze.engine.FLAT_CURVES
import app.shoegaze.engine.Pt
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Tap the line to add a point, drag to bend, drag a point off the top or bottom to remove it. */
@Composable
fun CurvePanel(curves: Curves, onChange: (Curves) -> Unit, onDone: () -> Unit) {
    val b = LocalBody.current
    var ch by remember { mutableIntStateOf(0) }
    val colours = listOf(b.ink, Color(0xFFD03A3A), Color(0xFF2E8B4F), Color(0xFF3A62D0))
    val now by rememberUpdatedState(curves)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("All", "Red", "Green", "Blue").forEachIndexed { i, n -> Pick(n, i == ch) { ch = i } }
            TextKey("Reset", { onChange(now.mapIndexed { i, c -> if (i == ch) FLAT_CURVES[0] else c }); onDone() })
        }
        Canvas(Modifier.weight(1f).height(230.dp).clip(BoxShape).background(b.lift).semantics { contentDescription = "Tone curve" }.pointerInput(ch) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                val pad = 12.dp.toPx(); val w = size.width - pad * 2; val h = size.height - pad * 2
                fun pt(o: Offset) = Pt((o.x - pad) / w, 1 - (o.y - pad) / h)
                var pts = now[ch]; val p = pt(down.position)
                var i = pts.indices.minBy { hypot((pts[it].x - p.x) * w, (pts[it].y - p.y) * h) }
                if (hypot((pts[i].x - p.x) * w, (pts[i].y - p.y) * h) > 26.dp.toPx()) {
                    if (pts.size >= 10 || p.x <= pts.first().x + 0.03f || p.x >= pts.last().x - 0.03f) return@awaitEachGesture
                    val y = CurveSampler(pts)(p.x)
                    i = pts.count { it.x < p.x }
                    pts = pts.toMutableList().apply { add(i, Pt(p.x, y)) }
                    onChange(now.mapIndexed { k, c -> if (k == ch) pts else c })
                }
                var gone = false
                drag(down.id) { c ->
                    c.consume(); if (gone) return@drag
                    val q = pt(c.position); val end = i == 0 || i == pts.lastIndex
                    if (!end && (q.y < -0.12f || q.y > 1.12f)) { gone = true; pts = pts.toMutableList().apply { removeAt(i) } }
                    else {
                        val lo = if (i == 0) 0f else pts[i - 1].x + 0.02f; val hi = if (i == pts.lastIndex) 1f else pts[i + 1].x - 0.02f
                        pts = pts.toMutableList().apply { this[i] = Pt(q.x.coerceIn(lo, maxOf(lo, hi)), q.y.coerceIn(0f, 1f)) }
                    }
                    onChange(now.mapIndexed { k, cv -> if (k == ch) pts else cv })
                }
                onDone()
            }
        }) {
            val pad = 12.dp.toPx(); val w = size.width - pad * 2; val h = size.height - pad * 2
            for (i in 0..4) { val t = i / 4f
                drawLine(b.groove.copy(alpha = 0.6f), Offset(pad + w * t, pad), Offset(pad + w * t, pad + h)); drawLine(b.groove.copy(alpha = 0.6f), Offset(pad, pad + h * t), Offset(pad + w, pad + h * t)) }
            for (k in (0..3).sortedBy { it == ch }) {
                if (k != ch && curves[k] == FLAT_CURVES[0]) continue
                val f = CurveSampler(curves[k]); val path = Path()
                for (i in 0..80) { val x = i / 80f; val o = Offset(pad + x * w, pad + (1 - f(x).coerceIn(0f, 1f)) * h); if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
                drawPath(path, colours[k].copy(alpha = if (k == ch) 1f else 0.4f), style = Stroke(if (k == ch) 2.5.dp.toPx() else 1.5.dp.toPx()))
            }
            curves[ch].forEach { p -> val o = Offset(pad + p.x * w, pad + (1 - p.y) * h); drawCircle(b.lift, 8.dp.toPx(), o); drawCircle(colours[ch], 5.5.dp.toPx(), o) }
        }
    }
}

@Composable
fun Pick(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val b = LocalBody.current
    Box(modifier.heightIn(min = 44.dp).clip(KeyShape).background(if (on) b.ink else Color.Transparent).selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) b.shell else b.ink, maxLines = 1)
    }
}

private val BANDS = listOf("Red" to 0f, "Orange" to 30f, "Yellow" to 56f, "Green" to 120f, "Aqua" to 180f, "Blue" to 220f, "Purple" to 270f, "Pink" to 310f)

/** Pick a colour in the photo's palette, then move, strengthen or lighten just that colour. */
@Composable
fun MixPanel(hsl: List<Float>, onChange: (List<Float>) -> Unit, channels: List<List<Float>>, onChannel: (Int, List<Float>) -> Unit, onDone: () -> Unit) {
    val b = LocalBody.current
    var band by remember { mutableIntStateOf(0) }
    var byChannel by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 12.dp)) { Pick("By colour", !byChannel) { byChannel = false }; Pick("By channel", byChannel) { byChannel = true } }
    Gap(4.dp)
    if (byChannel) ChannelMixer(channels, onChannel, onDone) else Column(Modifier.padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BANDS.forEachIndexed { i, (name, h) ->
                Box(Modifier.size(width = 38.dp, height = 48.dp).selectable(i == band, role = Role.RadioButton) { band = i }.semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                    if (i == band) Box(Modifier.size(36.dp).clip(CircleShape).background(b.ink))
                    Box(Modifier.size(if (i == band) 28.dp else 26.dp).clip(CircleShape).background(Color.hsv(h, 0.72f, 0.88f)))
                }
            }
        }
        val put = { k: Int, v: Float -> onChange(hsl.toMutableList().apply { this[band * 3 + k] = v }) }
        val name = BANDS[band].first
        listOf("$name hue", "$name saturation", "$name lightness").forEachIndexed { k, l -> Dial(l, hsl[band * 3 + k], -1f, 1f, 0f, { put(k, it) }, onDone = onDone) }
    }
}

/** What each finished channel is made from. Swapping them is how infrared and cross-colour looks are built. */
@Composable
private fun ChannelMixer(rows: List<List<Float>>, onChange: (Int, List<Float>) -> Unit, onDone: () -> Unit) {
    var out by remember { mutableIntStateOf(0) }
    val names = listOf("Red", "Green", "Blue"); val now by rememberUpdatedState(rows)
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Build", Modifier.padding(end = 6.dp)); names.forEachIndexed { i, n -> Pick(n, i == out) { out = i } } }
        names.forEachIndexed { k, n -> key(out, k) { Dial("From ${n.lowercase()}", rows[out][k], -1f, 2f, if (k == out) 1f else 0f, { v -> onChange(out, now[out].toMutableList().apply { this[k] = v }) }, onDone = onDone, show = { "${(it * 100).roundToInt()}%" }) } }
    }
}

/** Drag anywhere to move the sharp area of the blur. */
@Composable
fun FocusOverlay(x: Float, y: Float, onChange: (Float, Float) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val at by rememberUpdatedState(Offset(x, y))
    Canvas(modifier.semantics { contentDescription = "Move the sharp area" }.pointerInput(Unit) {
        var held = at
        detectDragGestures(onDragStart = { held = at }, onDragEnd = onDone, onDragCancel = onDone) { c, d ->
            c.consume(); held = Offset((held.x + d.x / size.width).coerceIn(0f, 1f), (held.y + d.y / size.height).coerceIn(0f, 1f)); onChange(held.x, held.y)
        }
    }) {
        val o = Offset(x * size.width, y * size.height)
        drawCircle(Color.Black.copy(alpha = 0.4f), 17.dp.toPx(), o, style = Stroke(4.dp.toPx())); drawCircle(Color.White, 17.dp.toPx(), o, style = Stroke(2.dp.toPx())); drawCircle(Color.White, 2.5.dp.toPx(), o)
    }
}

/** Colour wheels for shadows, middle and highlights: direction is hue, distance is strength. */
@Composable
fun GradePanel(g: List<Float>, onChange: (List<Float>) -> Unit, onDone: () -> Unit) {
    val b = LocalBody.current; val now by rememberUpdatedState(g)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("Shadows", "Midtones", "Highlights").forEachIndexed { i, name ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "$name colour wheel" }.pointerInput(i) {
                    awaitEachGesture {
                        val d = awaitFirstDown(); d.consume(); val r = min(size.width, size.height) / 2f - 6.dp.toPx()
                        fun set(o: Offset) {
                            val x = o.x - size.width / 2f; val y = o.y - size.height / 2f
                            val hue = ((atan2(-y, x) / (2 * PI) + 1) % 1).toFloat(); val s = (hypot(x, y) / r).coerceAtMost(1f)
                            onChange(now.toMutableList().apply { this[i * 3] = hue; this[i * 3 + 1] = if (s < 0.08f) 0f else s })
                        }
                        set(d.position); drag(d.id) { it.consume(); set(it.position) }; onDone()
                    }
                }) {
                    val r = size.minDimension / 2 - 6.dp.toPx()
                    drawCircle(Brush.sweepGradient((0..12).map { Color.hsv((360f - it * 30f) % 360f, 0.75f, 0.92f) }), r)
                    drawCircle(Brush.radialGradient(listOf(b.lift, b.lift.copy(alpha = 0f)), radius = r * 0.95f), r)
                    val a = g[i * 3] * 2 * PI.toFloat(); val o = center + Offset(cos(a), -sin(a)) * (r * g[i * 3 + 1])
                    drawCircle(b.shell, 9.dp.toPx(), o); drawCircle(b.ink, 6.dp.toPx(), o)
                }
                Dial(name, g[i * 3 + 2], -1f, 1f, 0f, { v -> onChange(now.toMutableList().apply { this[i * 3 + 2] = v }) }, onDone = onDone, compact = true)
            }
        }
    }
}

/** Dims what the crop throws away. Drag corners to resize, the middle to move. */
@Composable
fun CropOverlay(crop: List<Float>, lock: Float?, onChange: (List<Float>) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(crop); val lk by rememberUpdatedState(lock)
    Canvas(modifier.semantics { contentDescription = "Crop" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume()
            var held = now // several moves can land before the next redraw, so don't read them back from state
            val (l, t, w, h) = held; val px = d.position.x / size.width; val py = d.position.y / size.height
            val corners = listOf(l to t, l + w to t, l + w to t + h, l to t + h)
            val near = corners.indices.minBy { hypot((corners[it].first - px) * size.width, (corners[it].second - py) * size.height) }
            val grab = if (hypot((corners[near].first - px) * size.width, (corners[near].second - py) * size.height) < 40.dp.toPx()) near else -1
            drag(d.id) { c -> val m = c.positionChange(); c.consume(); held = Geometry.drag(held, grab, m.x / size.width, m.y / size.height, lk); onChange(held) }
            onDone()
        }
    }) {
        val r = Rect(crop[0] * size.width, crop[1] * size.height, (crop[0] + crop[2]) * size.width, (crop[1] + crop[3]) * size.height)
        val dim = Color.Black.copy(alpha = 0.55f)
        drawRect(dim, size = Size(size.width, r.top)); drawRect(dim, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
        drawRect(dim, Offset(0f, r.top), Size(r.left, r.height)); drawRect(dim, Offset(r.right, r.top), Size(size.width - r.right, r.height))
        val thin = Color.White.copy(alpha = 0.5f)
        for (i in 1..2) { drawLine(thin, Offset(r.left + r.width * i / 3, r.top), Offset(r.left + r.width * i / 3, r.bottom)); drawLine(thin, Offset(r.left, r.top + r.height * i / 3), Offset(r.right, r.top + r.height * i / 3)) }
        drawRect(Color.White, r.topLeft, r.size, style = Stroke(1.5.dp.toPx()))
        val k = 20.dp.toPx(); val sw = 4.dp.toPx()
        for ((x, y, sx, sy) in listOf(listOf(r.left, r.top, 1f, 1f), listOf(r.right, r.top, -1f, 1f), listOf(r.right, r.bottom, -1f, -1f), listOf(r.left, r.bottom, 1f, -1f))) {
            drawLine(Color.White, Offset(x, y), Offset(x + k * sx, y), sw); drawLine(Color.White, Offset(x, y), Offset(x, y + k * sy), sw)
        }
    }
}

/** Handles for one gradient or spot. [m] is that mask's slice of the parameter list. */
@Composable
fun MaskOverlay(m: List<Float>, onChange: (List<Float>) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(m)
    Canvas(modifier.semantics { contentDescription = "Area handles" }.pointerInput(m[0]) {
        var grab = 0; var held = now
        detectDragGestures(onDragStart = { p ->
            held = now
            val w = size.width.toFloat(); val h = size.height.toFloat(); val a = Offset(now[1] * w, now[2] * h)
            val e = if (now[0] < 1.5f) Offset(now[3] * w, now[4] * h) else null
            grab = if (e != null) { if ((p - a).getDistance() < (p - e).getDistance()) 0 else 1 }
                   else if ((p.x - a.x).let { it * it } / (now[3] * w).let { it * it } + (p.y - a.y).let { it * it } / (now[4] * h).let { it * it } < 0.45f) 0 else 2
        }, onDragEnd = onDone, onDragCancel = onDone) { c, d ->
            c.consume(); val dx = d.x / size.width; val dy = d.y / size.height
            val right = c.position.x > held[1] * size.width; val below = c.position.y > held[2] * size.height
            held = held.toMutableList().apply {
                when (grab) {
                    0 -> { this[1] += dx; this[2] += dy }
                    1 -> { this[3] += dx; this[4] += dy }
                    else -> { // pull an edge of the spot
                        this[3] = (this[3] + if (right) dx else -dx).coerceIn(0.04f, 1.5f)
                        this[4] = (this[4] + if (below) dy else -dy).coerceIn(0.04f, 1.5f)
                    }
                }
            }
            onChange(held)
        }
    }) {
        val a = Offset(m[1] * size.width, m[2] * size.height); val line = Stroke(1.5.dp.toPx())
        fun dot(o: Offset) { drawCircle(Color.Black.copy(alpha = 0.4f), 11.dp.toPx(), o); drawCircle(Color.White, 9.dp.toPx(), o) }
        if (m[0] < 1.5f) {
            val e = Offset(m[3] * size.width, m[4] * size.height); val d = e - a; val n = d.getDistance().coerceAtLeast(1f)
            val side = Offset(-d.y / n, d.x / n) * size.maxDimension
            drawLine(Color.White, a - side, a + side, line.width); drawLine(Color.White.copy(alpha = 0.5f), e - side, e + side, line.width); drawLine(Color.White, a, e, line.width)
            dot(a); dot(e)
        } else {
            val rx = m[3] * size.width; val ry = m[4] * size.height
            drawOval(Color.White, a - Offset(rx, ry), Size(rx * 2, ry * 2), style = line); dot(a)
        }
    }
}
