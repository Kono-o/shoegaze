package app.shoegaze.engine

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Finds the people in a picture. It runs Google's small selfie segmenter in plain Kotlin:
 * about 30 million sums, so a fraction of a second on a phone, with no native library to ship.
 * tools/people-model.py writes the file it reads.
 */
class People(file: InputStream) {
    private class Sheet(val w: Int, val c: Int, val v: FloatArray) // square, so w is also the height
    private val plan: List<List<String>>
    private val weights: FloatArray

    init {
        val b = ByteBuffer.wrap(file.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        val text = ByteArray(b.int).also(b::get)
        plan = String(text).lines().map { it.split(' ') }
        weights = FloatArray(b.remaining() / 2) { half(b.short.toInt()) }
    }

    /** [px] is a [SIZE] x [SIZE] picture as packed RGB. Answers how likely each point is to be a person, 0 to 1. */
    fun find(px: IntArray): FloatArray {
        val on = HashMap<String, Sheet>()
        on["0"] = Sheet(SIZE, 3, FloatArray(SIZE * SIZE * 3) { (px[it / 3] shr (16 - it % 3 * 8) and 255) / 255f })
        // Knowing when each sheet is last needed keeps only a few in memory at once.
        val last = HashMap<String, Int>()
        plan.forEachIndexed { i, s -> last[s[1]] = i; if (s[0] == "add" || s[0] == "mul") last[s[2]] = i }
        var out = on.getValue("0")
        plan.forEachIndexed { i, s ->
            val a = on.getValue(s[1]); fun n(k: Int) = s[k].toInt()
            val both = s[0] == "add" || s[0] == "mul"
            out = when (s[0]) {
                "conv" -> conv(a, n(3), n(4), n(5), n(6), n(7))
                "deep" -> deep(a, n(3), n(4), n(6), n(7))
                "mean" -> mean(a)
                "grow" -> grow(a, n(3), n(4) == 1)
                "add" -> on.getValue(s[2]).let { b -> Sheet(a.w, a.c, FloatArray(a.v.size) { a.v[it] + b.v[it] }) }
                "mul" -> on.getValue(s[2]).let { b -> Sheet(a.w, a.c, FloatArray(a.v.size) { a.v[it] * b.v[it % a.c] }) }
                "relu" -> a.each { max(it, 0f) }
                "swish" -> a.each { it * (it + 3f).coerceIn(0f, 6f) / 6f }
                "sigmoid" -> a.each { 1f / (1f + exp(-it)) }
                "up" -> up(a, n(3), n(4))
                else -> error("Unknown step ${s[0]}")
            }
            on[s[if (both) 3 else 2]] = out
            for (k in if (both) 1..2 else 1..1) if (last[s[k]] == i) on.remove(s[k])
        }
        return out.v
    }

    private inline fun Sheet.each(f: (Float) -> Float) = Sheet(w, c, FloatArray(v.size).also { o -> for (i in o.indices) o[i] = f(v[i]) })

    private fun pad(w: Int, k: Int, stride: Int): Int = max(0, ((w + stride - 1) / stride - 1) * stride + k - w) / 2

    private fun conv(a: Sheet, k: Int, stride: Int, c: Int, at: Int, bias: Int): Sheet {
        val w = (a.w + stride - 1) / stride; val out = FloatArray(w * w * c); val p = pad(a.w, k, stride); val f = weights; val v = a.v; val n = a.c
        for (y in 0 until w) for (x in 0 until w) {
            val y0 = y * stride - p; val x0 = x * stride - p; val o = (y * w + x) * c
            for (m in 0 until c) {
                var s = f[bias + m]
                for (j in max(0, -y0) until min(k, a.w - y0)) for (i in max(0, -x0) until min(k, a.w - x0)) {
                    val from = ((y0 + j) * a.w + x0 + i) * n; val by = at + ((m * k + j) * k + i) * n
                    for (q in 0 until n) s += v[from + q] * f[by + q]
                }
                out[o + m] = s
            }
        }
        return Sheet(w, c, out)
    }

    /** One filter per layer. */
    private fun deep(a: Sheet, k: Int, stride: Int, at: Int, bias: Int): Sheet {
        val w = (a.w + stride - 1) / stride; val c = a.c; val out = FloatArray(w * w * c); val p = pad(a.w, k, stride); val f = weights; val v = a.v
        for (y in 0 until w) for (x in 0 until w) {
            val y0 = y * stride - p; val x0 = x * stride - p; val o = (y * w + x) * c
            for (q in 0 until c) out[o + q] = f[bias + q]
            for (j in max(0, -y0) until min(k, a.w - y0)) for (i in max(0, -x0) until min(k, a.w - x0)) {
                val from = ((y0 + j) * a.w + x0 + i) * c; val by = at + (j * k + i) * c
                for (q in 0 until c) out[o + q] += v[from + q] * f[by + q]
            }
        }
        return Sheet(w, c, out)
    }

    private fun mean(a: Sheet): Sheet {
        val out = FloatArray(a.c); for (i in a.v.indices) out[i % a.c] += a.v[i]
        for (q in out.indices) out[q] /= (a.w * a.w).toFloat()
        return Sheet(1, a.c, out)
    }

    private fun grow(a: Sheet, w: Int, middle: Boolean): Sheet {
        val c = a.c; val out = FloatArray(w * w * c); val k = a.w.toFloat() / w; val v = a.v
        fun at(i: Int) = max(0f, if (middle) (i + 0.5f) * k - 0.5f else i * k)
        for (y in 0 until w) for (x in 0 until w) {
            val fy = at(y); val fx = at(x); val y0 = min(fy.toInt(), a.w - 1); val x0 = min(fx.toInt(), a.w - 1); val y1 = min(y0 + 1, a.w - 1); val x1 = min(x0 + 1, a.w - 1)
            val ty = fy - y0; val tx = fx - x0; val o = (y * w + x) * c
            for (q in 0 until c) {
                val t = v[(y0 * a.w + x0) * c + q] * (1 - tx) + v[(y0 * a.w + x1) * c + q] * tx
                val b = v[(y1 * a.w + x0) * c + q] * (1 - tx) + v[(y1 * a.w + x1) * c + q] * tx
                out[o + q] = t * (1 - ty) + b * ty
            }
        }
        return Sheet(w, c, out)
    }

    /** Doubles the size, each point becoming four. */
    private fun up(a: Sheet, at: Int, bias: Int): Sheet {
        val w = a.w * 2; val c = a.c; val out = FloatArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            var s = weights[bias]; val from = (y / 2 * a.w + x / 2) * c; val by = at + (y % 2 * 2 + x % 2) * c
            for (q in 0 until c) s += a.v[from + q] * weights[by + q]
            out[y * w + x] = s
        }
        return Sheet(w, 1, out)
    }

    companion object {
        const val SIZE = 256
        private fun half(h: Int): Float {
            val e = h shr 10 and 31; val m = h and 1023; val s = if (h and 0x8000 != 0) -1f else 1f
            return s * if (e == 0) m / 16777216f else Float.fromBits((e + 112 shl 23) or (m shl 13))
        }
    }
}
