package app.shoegaze.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.engine.Stroke
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One fixed blemish, on the level picture. [r] is in short-side units. */
data class Heal(val x: Float, val y: Float, val fromX: Float, val fromY: Float, val r: Float) {
    fun flat() = listOf(x, y, fromX, fromY, r)
}

/** Brightness of a small copy of the photo, for finding a clean patch to borrow from. */
class Patch(private val light: FloatArray, private val w: Int, private val h: Int) {
    private fun at(x: Float, y: Float) = light[(y * h).toInt().coerceIn(0, h - 1) * w + (x * w).toInt().coerceIn(0, w - 1)]

    /** The calmest nearby place whose brightness matches. [aspect] is the level picture's, [map] goes from there to the file. */
    fun source(x: Float, y: Float, r: Float, aspect: Float, map: (Float, Float) -> Pair<Float, Float>): Pair<Float, Float> {
        val px = r / max(aspect, 1f); val py = r / max(1 / aspect, 1f)
        fun ring(cx: Float, cy: Float, k: Float) = List(12) { i -> val t = i * 0.5236f; map(cx + cos(t) * px * k, cy + sin(t) * py * k).let { (a, b) -> at(a, b) } }
        val around = ring(x, y, 1.15f).average()
        var best = x + px * 2.4f to y; var least = Double.MAX_VALUE
        for (d in listOf(2.3f, 3.4f, 5f)) for (i in 0 until 12) {
            val t = i * 0.5236f; val cx = x + cos(t) * px * d; val cy = y + sin(t) * py * d
            if (cx - px < 0 || cx + px > 1 || cy - py < 0 || cy + py > 1) continue
            val seen = ring(cx, cy, 1f) + ring(cx, cy, 0.55f) + map(cx, cy).let { (a, b) -> at(a, b) }; val mean = seen.average()
            val rough = sqrt(seen.sumOf { (it - mean) * (it - mean) } / seen.size)
            val cost = rough + abs(mean - around) * 0.6 + d * 0.002
            if (cost < least) { least = cost; best = cx to cy }
        }
        return best
    }

    companion object {
        fun of(b: Bitmap): Patch {
            val k = 384f / max(b.width, b.height); val w = max(8, (b.width * k).roundToInt()); val h = max(8, (b.height * k).roundToInt())
            val s = Bitmap.createScaledBitmap(b, w, h, true); val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h); if (s !== b) s.recycle()
            return Patch(FloatArray(px.size) { val c = px[it]; ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) / 255f }, w, h)
        }
    }
}

/** Where things on the whole, level picture land in the cropped view, and back. */
class Frame(private val crop: List<Float>, private val degrees: Float, private val aspect: Float) {
    fun toPicture(x: Float, y: Float) = Geometry.level(crop[0] + x * crop[2], crop[1] + y * crop[3], degrees, aspect)
    fun toView(x: Float, y: Float) = Geometry.tilt(x, y, degrees, aspect).let { (a, b) -> (a - crop[0]) / crop[2] to (b - crop[1]) / crop[3] }
    /** Pixels in the view per short-side unit of the picture. */
    fun unit(viewW: Float, viewH: Float) = min(viewW / crop[2], viewH / crop[3]) * Geometry.zoom(degrees, aspect)
}

/** Tap to fix a spot. The solid ring is the blemish, the thin one is where the clean patch comes from. */
@Composable
fun HealOverlay(spots: List<Heal>, picked: Int, frame: Frame, onAdd: (Float, Float) -> Unit, onPick: (Int) -> Unit, onChange: (Int, Heal) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(spots); val at by rememberUpdatedState(picked); val f by rememberUpdatedState(frame)
    val add by rememberUpdatedState(onAdd)
    Canvas(modifier.semantics { contentDescription = "Tap a spot to fix it" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); val w = size.width.toFloat(); val h = size.height.toFloat()
            fun o(x: Float, y: Float) = f.toView(x, y).let { (a, b) -> Offset(a * w, b * h) }
            val reach = 26.dp.toPx(); val s = now
            var i = -1; var source = false; var near = Float.MAX_VALUE
            fun test(k: Int, src: Boolean) { val c = if (src) o(s[k].fromX, s[k].fromY) else o(s[k].x, s[k].y); val r = (c - d.position).getDistance(); if (r < max(reach, s[k].r * f.unit(w, h)) && r < near) { near = r; i = k; source = src } }
            if (at in s.indices) { test(at, false); test(at, true) }
            for (k in s.indices) if (k != at) test(k, false)
            if (i >= 0) onPick(i)
            var held = s.getOrNull(i); var last = d.position; var moved = false
            val up = drag(d.id) { c ->
                c.consume(); val spot = held ?: return@drag
                if (!moved && (c.position - d.position).getDistance() < viewConfiguration.touchSlop) return@drag
                moved = true
                val (ax, ay) = f.toPicture(last.x / w, last.y / h); val (bx, by) = f.toPicture(c.position.x / w, c.position.y / h); last = c.position
                val dx = bx - ax; val dy = by - ay
                fun g(v: Float) = v.coerceIn(0f, 1f)
                held = if (source) spot.copy(fromX = g(spot.fromX + dx), fromY = g(spot.fromY + dy)) else spot.copy(x = g(spot.x + dx), y = g(spot.y + dy), fromX = g(spot.fromX + dx), fromY = g(spot.fromY + dy))
                onChange(i, held!!)
            }
            if (moved) onDone() else if (i < 0 && up) add(d.position.x / w, d.position.y / h)
        }
    }) {
        val unit = frame.unit(size.width, size.height)
        fun o(x: Float, y: Float) = frame.toView(x, y).let { (a, b) -> Offset(a * size.width, b * size.height) }
        fun ring(c: Offset, r: Float, wide: Float) { drawCircle(Color.Black.copy(alpha = 0.4f), r, c, style = Line(wide + 2.dp.toPx())); drawCircle(Color.White, r, c, style = Line(wide)) }
        spots.forEachIndexed { i, s ->
            val c = o(s.x, s.y); val r = max(s.r * unit, 5.dp.toPx())
            if (i == picked) {
                val e = o(s.fromX, s.fromY); val d = e - c; val n = d.getDistance()
                if (n > r * 2) drawLine(Color.White, c + d * (r / n), e - d * (r / n), 1.5.dp.toPx())
                ring(e, r, 1.dp.toPx())
            }
            ring(c, r, if (i == picked) 2.5.dp.toPx() else 1.dp.toPx())
        }
    }
}

/** Paints with a finger. What has been painted shows in pink while [show] is on or the finger is down. */
@Composable
fun BrushOverlay(strokes: List<Stroke>, area: Int, crop: List<Float>, r: Float, erase: Boolean, show: Boolean, onStroke: (List<Stroke>) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val b = LocalBody.current; val now by rememberUpdatedState(strokes); val c by rememberUpdatedState(crop); val size_ by rememberUpdatedState(r); val rub by rememberUpdatedState(erase); val which by rememberUpdatedState(area)
    var painting by remember { mutableStateOf(false) }
    Canvas(modifier.semantics { contentDescription = "Paint the area" }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume(); val before = now
            fun pt(o: Offset) = listOf(round4(c[0] + o.x / size.width * c[2]), round4(c[1] + o.y / size.height * c[3]))
            val step = size_ * min(size.width / c[2], size.height / c[3]) * 0.22f
            var pts = pt(d.position); var last = d.position; painting = true
            onStroke(before + Stroke(which, size_, rub, pts))
            drag(d.id) { e -> e.consume(); if ((e.position - last).getDistance() >= step && pts.size < 1600) { last = e.position; pts = pts + pt(e.position); onStroke(before + Stroke(which, size_, rub, pts)) } }
            painting = false; onDone()
        }
    }) {
        if (!(painting || show)) return@Canvas
        val mine = strokes.filter { it.area == area }; if (mine.isEmpty()) return@Canvas
        val unit = min(size.width / crop[2], size.height / crop[3])
        drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = 0.5f }) }
        for (s in mine) trace(s, crop, unit, b.bloom)
        drawIntoCanvas { it.restore() }
    }
}
private fun DrawScope.trace(s: Stroke, crop: List<Float>, unit: Float, colour: Color) {
    fun o(i: Int) = Offset((s.pts[i * 2] - crop[0]) / crop[2] * size.width, (s.pts[i * 2 + 1] - crop[1]) / crop[3] * size.height)
    val mode = if (s.erase) BlendMode.DstOut else BlendMode.SrcOver; val wide = s.r * unit * 1.7f // the soft edge fades before it gets to the full width
    if (s.pts.size < 4) { drawCircle(colour, wide / 2, o(0), blendMode = mode); return }
    val p = Path().apply { o(0).let { moveTo(it.x, it.y) }; for (i in 1 until s.pts.size / 2) o(i).let { lineTo(it.x, it.y) } }
    drawPath(p, colour, style = Line(wide, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = mode)
}
private fun round4(v: Float) = (v * 1e4f).roundToInt() / 1e4f

@Composable
fun HealPanel(edit: Edit, picked: Int, size: Float, onSize: (Float) -> Unit, onPick: (Int) -> Unit) {
    val b = LocalBody.current; val all = edit.heals
    Column(Modifier.padding(horizontal = 20.dp)) {
        Text(when { all.isEmpty() -> "Tap a blemish, speck or stray hair and it's patched from somewhere clean nearby."; all.size >= Geometry.HEALS -> "That's all ${Geometry.HEALS} spots used. Remove one to add another."; else -> "Drag the thin ring to choose what it's patched with." }, color = b.soft, style = Text16)
        Gap(10.dp)
        Dial("Size", size, 0.006f, 0.12f, 0.025f, onSize, onDone = edit::keep)
        Gap(8.dp)
        if (all.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextKey("Remove spot", { edit.heals = all.filterIndexed { i, _ -> i != picked }; edit.keep(); onPick(all.size - 2) }, enabled = picked in all.indices)
            TextKey("Remove all", { edit.heals = emptyList(); edit.keep(); onPick(-1) })
        }
    }
}
