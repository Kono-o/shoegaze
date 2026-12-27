package app.shoegaze.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One pass of the brush. Points are x, y pairs across the whole picture; [r] is in short-side units. */
data class Stroke(val area: Int, val r: Float, val erase: Boolean, val pts: List<Float>)

/** Turns strokes into the four-channel texture tone.glsl reads, one channel per area. */
class BrushRaster {
    var w = 1; private set
    var h = 1; private set
    private var base = FloatArray(4)          // every stroke but the last
    private var baseStrokes: List<Stroke> = emptyList()

    /** Dragging only ever extends the last stroke, so the finished ones underneath are kept. */
    fun draw(strokes: List<Stroke>, aspect: Float): ByteBuffer {
        val nw = if (aspect >= 1f) LONG else max(8, (LONG * aspect).roundToInt()); val nh = if (aspect >= 1f) max(8, (LONG / aspect).roundToInt()) else LONG
        val done = strokes.dropLast(1)
        if (nw != w || nh != h || baseStrokes.size > done.size || done.subList(0, baseStrokes.size) != baseStrokes) {
            w = nw; h = nh; base = FloatArray(w * h * 4); baseStrokes = emptyList()
        }
        for (s in done.drop(baseStrokes.size)) lay(base, s)
        baseStrokes = done
        val out = strokes.lastOrNull()?.let { base.copyOf().also { b -> lay(b, it) } } ?: base
        val buf = ByteBuffer.allocateDirect(out.size).order(ByteOrder.nativeOrder())
        for (v in out) buf.put((v * 255f + 0.5f).toInt().toByte())
        buf.flip(); return buf
    }

    private fun lay(to: FloatArray, s: Stroke) {
        if (s.area !in 0..3 || s.pts.size < 2) return
        val short = min(w, h); val r = max(1.2f, s.r * short); val soft = r * 0.45f
        val cover = HashMap<Int, Float>()
        val n = s.pts.size / 2
        for (i in 0 until max(1, n - 1)) {
            val ax = s.pts[i * 2] * w; val ay = s.pts[i * 2 + 1] * h; val j = min(i + 1, n - 1); val bx = s.pts[j * 2] * w; val by = s.pts[j * 2 + 1] * h
            val dx = bx - ax; val dy = by - ay; val len = dx * dx + dy * dy
            for (y in max(0, floor(min(ay, by) - r).toInt())..min(h - 1, ceil(max(ay, by) + r).toInt()))
                for (x in max(0, floor(min(ax, bx) - r).toInt())..min(w - 1, ceil(max(ax, bx) + r).toInt())) {
                    val px = x + 0.5f - ax; val py = y + 0.5f - ay
                    val t = if (len < 1e-6f) 0f else ((px * dx + py * dy) / len).coerceIn(0f, 1f)
                    val ex = px - dx * t; val ey = py - dy * t; val d = sqrt(ex * ex + ey * ey)
                    if (d < r) { val k = ((r - d) / soft).coerceAtMost(1f); val v = k * k * (3 - 2 * k); val at = y * w + x; if (v > (cover[at] ?: 0f)) cover[at] = v }
                }
        }
        for ((at, v) in cover) { val i = at * 4 + s.area; to[i] = if (s.erase) to[i] * (1 - v) else max(to[i], v) }
    }
    private companion object { const val LONG = 512 }
}
