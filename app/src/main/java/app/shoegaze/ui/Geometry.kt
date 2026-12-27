package app.shoegaze.ui

import app.shoegaze.engine.Recipe
import kotlin.math.roundToInt

/** Crop, turn and mirror as plain functions on a recipe, so they can be tested without a screen. */
object Geometry {
    val FULL = listOf(0f, 0f, 1f, 1f)
    const val MASKS = 4
    const val STRIDE = 14

    fun crop(r: Recipe) = r.photo["crop"] ?: FULL
    private fun scalar(r: Recipe, id: String) = r.photo[id]?.firstOrNull() ?: 0f

    /** Quarter turn clockwise as seen on screen. The crop and masks turn with the picture. */
    fun turn(r: Recipe): Recipe {
        val (x, y, w, h) = crop(r)
        val step = if (scalar(r, "flip") > 0.5f) 3 else 1
        return r.copy(photo = r.photo + mapOf(
            "rot90" to listOf(((scalar(r, "rot90").roundToInt() + step) % 4).toFloat()),
            "crop" to listOf(1f - y - h, x, h, w)) + masks(r) { m ->
            val ax = m[1]; val ay = m[2]; val bx = m[3]; val by = m[4]
            m[1] = 1 - ay; m[2] = ax
            if (m[0].roundToInt() == 1) { m[3] = 1 - by; m[4] = bx } else { m[3] = by; m[4] = bx }
        })
    }

    fun mirror(r: Recipe): Recipe {
        val (x, y, w, h) = crop(r)
        return r.copy(photo = r.photo + mapOf(
            "flip" to listOf(if (scalar(r, "flip") > 0.5f) 0f else 1f),
            "straighten" to listOf(-scalar(r, "straighten")),
            "crop" to listOf(1f - x - w, y, w, h)) + masks(r) { m ->
            m[1] = 1 - m[1]; if (m[0].roundToInt() == 1) m[3] = 1 - m[3]
        })
    }

    private fun masks(r: Recipe, change: (FloatArray) -> Unit): Map<String, List<Float>> {
        val all = r.photo["mask"] ?: return emptyMap()
        return mapOf("mask" to all.chunked(STRIDE).flatMap { c -> c.toFloatArray().also { if (it[0] > 0.5f) change(it) }.toList() })
    }

    /** Biggest centred crop with [aspect] (width / height) inside a picture of [pictureAspect]. Null means free. */
    fun preset(aspect: Float, pictureAspect: Float): List<Float> =
        if (aspect < pictureAspect) (aspect / pictureAspect).let { listOf((1 - it) / 2, 0f, it, 1f) }
        else (pictureAspect / aspect).let { listOf(0f, (1 - it) / 2, 1f, it) }

    /** Drag one corner (0 TL, 1 TR, 2 BR, 3 BL) or the whole crop (-1) by a fraction of the picture. */
    fun drag(c: List<Float>, corner: Int, dx: Float, dy: Float, lock: Float?): List<Float> {
        var (l, t, w, h) = c
        if (corner < 0) return listOf(clamp(l + dx, 0f, 1 - w), clamp(t + dy, 0f, 1 - h), w, h)
        var r = l + w; var b = t + h
        val left = corner == 0 || corner == 3; val top = corner < 2
        // The smallest box has to fit the locked shape too, or locking would shrink it past the limit.
        val minW = if (lock != null) maxOf(MIN, MIN * lock) else MIN; val minH = if (lock != null) minW / lock else MIN
        if (left) l = clamp(l + dx, 0f, r - minW) else r = clamp(r + dx, l + minW, 1f)
        if (top) t = clamp(t + dy, 0f, b - minH) else b = clamp(b + dy, t + minH, 1f)
        w = r - l; h = b - t
        if (lock != null) { // lock is width / height in the same 0..1 units
            if (w / h > lock) w = h * lock else h = w / lock
            if (left) l = r - w; if (top) t = b - h
        }
        return listOf(l, t, w, h)
    }
    private const val MIN = 0.08f
    /** Rounding can push hi a hair below lo, which coerceIn answers with a crash. */
    private fun clamp(v: Float, lo: Float, hi: Float) = v.coerceIn(lo, maxOf(lo, hi))
}
