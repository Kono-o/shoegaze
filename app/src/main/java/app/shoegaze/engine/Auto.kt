package app.shoegaze.engine

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.max
import kotlin.math.min

/**
 * One-tap correction: neutral colour, sensible brightness, full tonal range. It returns
 * offsets for ordinary sliders, so the result can be adjusted like anything else.
 * [argb] is a small copy of the photo.
 */
fun autoCorrect(argb: IntArray): Map<String, Float> {
    if (argb.isEmpty()) return emptyMap()
    val lin = FloatArray(256) { val c = it / 255f; if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f) }
    val lum = FloatArray(argb.size); var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
    argb.forEachIndexed { i, p ->
        val x = p shr 16 and 255; val y = p shr 8 and 255; val z = p and 255
        lum[i] = 0.2126f * lin[x] + 0.7152f * lin[y] + 0.0722f * lin[z]
        val hi = max(x, max(y, z)); val lo = min(x, min(y, z))
        // Only near-grey, unclipped pixels say anything about the light. A red wall is just red.
        if (hi in 30..245 && hi - lo < hi * 0.35f) { r += lin[x]; g += lin[y]; b += lin[z]; n++ }
    }
    lum.sort()
    fun at(q: Float) = log2(lum[(q * (lum.size - 1)).toInt()] + 0.002f)
    val out = LinkedHashMap<String, Float>()
    val mid = at(0.5f); val top = at(0.99f); val low = at(0.01f)
    // Part of the way only: a night photo should stay a night photo.
    val lift = ((-2.6f - mid) * 0.45f).coerceIn(-1f, 1.2f).let { if (it > 0) min(it, max(0f, 0.6f - top)) else it }
    out["exposure"] = lift
    out["whites"] = ((-0.15f - (top + lift)) * 0.55f).coerceIn(-0.4f, 0.5f)
    // Hazy blacks get deepened. True blacks are left alone; lifting them would only wash the photo out.
    out["blacks"] = ((-7f - (low + lift)) * 0.18f).coerceIn(-0.5f, 0f)
    out["shadows"] = ((-6.2f - at(0.1f)) * 0.2f).coerceIn(0f, 0.35f)
    if (n > argb.size / 50) {
        // Stops red and blue must move to meet green. In develop.glsl one unit of temp is
        // +0.55 red and -0.75 blue; one unit of tint is +0.5 on both, relative to green.
        val red = log2(g / r).toFloat(); val blue = log2(g / b).toFloat()
        val temp = (red - blue) / 1.3f; val tint = (red - 0.55f * temp) / 0.5f
        out["temp"] = (temp * 0.7f).coerceIn(-0.6f, 0.6f)
        out["tint"] = (tint * 0.7f).coerceIn(-0.4f, 0.4f)
    }
    return out.filterValues { abs(it) >= 0.02f }
}
