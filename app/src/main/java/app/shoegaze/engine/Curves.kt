package app.shoegaze.engine

/** Monotone cubic through the points: never overshoots, so curves can't ring. Same maths as resolve.js. */
class CurveSampler(points: List<Pt>) {
    private val p = points.sortedBy { it.x }
    private val m: FloatArray

    init {
        val n = p.size
        val d = FloatArray((n - 1).coerceAtLeast(0)) { (p[it + 1].y - p[it].y) / maxOf(p[it + 1].x - p[it].x, 1e-5f) }
        m = FloatArray(n) { i ->
            when {
                n < 2 -> 0f
                i == 0 -> d[0]
                i == n - 1 -> d[n - 2]
                d[i - 1] * d[i] <= 0f -> 0f
                else -> 2 * d[i - 1] * d[i] / (d[i - 1] + d[i])
            }
        }
    }

    operator fun invoke(x: Float): Float {
        if (p.size < 2) return x
        if (x <= p.first().x) return p.first().y
        if (x >= p.last().x) return p.last().y
        var i = 0
        while (x > p[i + 1].x) i++
        val h = maxOf(p[i + 1].x - p[i].x, 1e-5f)
        val t = (x - p[i].x) / h; val t2 = t * t; val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * p[i].y + (t3 - 2 * t2 + t) * h * m[i] +
            (-2 * t3 + 3 * t2) * p[i + 1].y + (t3 - t2) * h * m[i + 1]
    }
}

/** 256 RGBA entries with the master curve already folded into each channel. */
fun bakeCurves(c: Curves): FloatArray {
    val (master, r, g, b) = c.map(::CurveSampler)
    val out = FloatArray(256 * 4)
    for (i in 0 until 256) {
        val m = master(i / 255f).coerceIn(0f, 1f)
        out[i * 4] = r(m).coerceIn(0f, 1f); out[i * 4 + 1] = g(m).coerceIn(0f, 1f)
        out[i * 4 + 2] = b(m).coerceIn(0f, 1f); out[i * 4 + 3] = 1f
    }
    return out
}
