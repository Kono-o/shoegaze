package app.shoegaze.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One pass of the brush. Points are x, y pairs across the whole picture; [r] is in short-side units.
 * [flow] under 1 builds up stroke by stroke, like an airbrush. [over] strokes touch up an area that already
 * has a shape of its own, so they can add to it as well as take away.
 */
data class Stroke(val area: Int, val r: Float, val erase: Boolean, val pts: List<Float>, val flow: Float = 1f, val over: Boolean = false, val soft: Float = 0.45f)

/** Turns strokes into the two four-channel textures tone.glsl reads, one channel per area. */
class BrushRaster {
    var w = 1; private set
    var h = 1; private set
    private var base = arrayOfNulls<FloatArray>(AREAS)          // every stroke but the last, one sheet per area in use
    private var baseStrokes: List<Stroke> = emptyList()

    /** Dragging only ever extends the last stroke, so the finished ones underneath are kept. */
    fun draw(strokes: List<Stroke>, aspect: Float): List<ByteBuffer?> {
        val nw = if (aspect >= 1f) LONG else max(8, (LONG * aspect).roundToInt()); val nh = if (aspect >= 1f) max(8, (LONG / aspect).roundToInt()) else LONG
        val done = strokes.dropLast(1)
        if (nw != w || nh != h || baseStrokes.size > done.size || done.subList(0, baseStrokes.size) != baseStrokes) {
            w = nw; h = nh; base = arrayOfNulls(AREAS); baseStrokes = emptyList()
        }
        for (s in done.drop(baseStrokes.size)) sheet(base, s)?.let { lay(it, s) }
        baseStrokes = done
        val out = base.copyOf()
        strokes.lastOrNull()?.let { s -> if (s.area in 0 until AREAS) { out[s.area] = out[s.area]?.copyOf(); sheet(out, s)?.let { lay(it, s) } } }
        return List(2) { t ->
            val four = List(4) { out[t * 4 + it] }; if (four.all { it == null }) return@List null
            val px = ByteArray(w * h * 4)
            four.forEachIndexed { c, v -> if (v != null) for (i in v.indices) px[i * 4 + c] = (v[i] * 255f + 0.5f).toInt().toByte() }
            ByteBuffer.allocateDirect(px.size).order(ByteOrder.nativeOrder()).put(px).also { it.flip() }
        }
    }

    /** Brush areas start empty. Touch-ups start halfway, which means "as it was". */
    private fun sheet(all: Array<FloatArray?>, s: Stroke): FloatArray? =
        if (s.area !in 0 until AREAS) null else all[s.area] ?: FloatArray(w * h) { if (s.over) 0.5f else 0f }.also { all[s.area] = it }

    private fun lay(to: FloatArray, s: Stroke) {
        if (s.pts.size < 2) return
        val short = min(w, h); val r = max(1.2f, s.r * short); val soft = r * s.soft.coerceIn(0.05f, 1f)
        val n = s.pts.size / 2
        fun px(i: Int) = s.pts[i * 2] * w
        fun py(i: Int) = s.pts[i * 2 + 1] * h
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var rt = 0f; var b = 0f
        for (i in 0 until n) { l = min(l, px(i)); rt = max(rt, px(i)); t = min(t, py(i)); b = max(b, py(i)) }
        val x0 = floor(l - r).toInt().coerceIn(0, w - 1); val x1 = ceil(rt + r).toInt().coerceIn(0, w - 1); val y0 = floor(t - r).toInt().coerceIn(0, h - 1); val y1 = ceil(b + r).toInt().coerceIn(0, h - 1)
        val cw = x1 - x0 + 1; val cover = FloatArray(cw * (y1 - y0 + 1)) // a pass covers each point once, however often it crosses itself
        for (i in 0 until max(1, n - 1)) {
            val ax = px(i); val ay = py(i); val j = min(i + 1, n - 1); val bx = px(j); val by = py(j)
            val dx = bx - ax; val dy = by - ay; val len = dx * dx + dy * dy
            for (y in max(y0, floor(min(ay, by) - r).toInt())..min(y1, ceil(max(ay, by) + r).toInt()))
                for (x in max(x0, floor(min(ax, bx) - r).toInt())..min(x1, ceil(max(ax, bx) + r).toInt())) {
                    val qx = x + 0.5f - ax; val qy = y + 0.5f - ay
                    val u = if (len < 1e-6f) 0f else ((qx * dx + qy * dy) / len).coerceIn(0f, 1f)
                    val ex = qx - dx * u; val ey = qy - dy * u; val d = sqrt(ex * ex + ey * ey)
                    if (d < r) { val k = ((r - d) / soft).coerceAtMost(1f); val v = k * k * (3 - 2 * k); val at = (y - y0) * cw + x - x0; if (v > cover[at]) cover[at] = v }
                }
        }
        val end = if (s.erase) 0f else 1f
        for (y in y0..y1) for (x in x0..x1) {
            val v = cover[(y - y0) * cw + x - x0] * s.flow; if (v <= 0f) continue; val i = y * w + x
            to[i] = if (s.over || s.erase || s.flow < 1f) to[i] + (end - to[i]) * v else max(to[i], v)
        }
    }
    companion object { const val AREAS = 8; private const val LONG = 512 }
}
