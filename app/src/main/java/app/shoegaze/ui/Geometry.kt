package app.shoegaze.ui

import app.shoegaze.engine.Recipe
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Crop, turn and mirror as plain functions on a recipe, so they can be tested without a screen. */
object Geometry {
    val FULL = listOf(0f, 0f, 1f, 1f)
    const val MASKS = 8
    const val STRIDE = 20

    fun crop(r: Recipe) = r.photo["crop"] ?: FULL
    private fun scalar(r: Recipe, id: String) = r.photo[id]?.firstOrNull() ?: 0f

    /** Quarter turn clockwise as seen on screen. The crop and masks turn with the picture. */
    fun turn(r: Recipe): Recipe {
        val (x, y, w, h) = crop(r)
        val step = if (scalar(r, "flip") > 0.5f) 3 else 1
        return r.copy(strokes = strokes(r) { px, py -> 1 - py to px }, photo = r.photo + mapOf(
            "rot90" to listOf(((scalar(r, "rot90").roundToInt() + step) % 4).toFloat()),
            "lean_v" to listOf(scalar(r, "lean_h")), "lean_h" to listOf(-scalar(r, "lean_v")),
            "crop" to listOf(1f - y - h, x, h, w)) + heals(r) { px, py -> 1 - py to px } + masks(r) { m ->
            if (m[0].roundToInt() !in 1..2) return@masks // the others have no place of their own
            val ax = m[1]; val ay = m[2]; val bx = m[3]; val by = m[4]
            m[1] = 1 - ay; m[2] = ax
            if (m[0].roundToInt() == 1) { m[3] = 1 - by; m[4] = bx } else { m[3] = by; m[4] = bx }
        })
    }

    fun mirror(r: Recipe): Recipe {
        val (x, y, w, h) = crop(r)
        return r.copy(strokes = strokes(r) { px, py -> 1 - px to py }, photo = r.photo + mapOf(
            "flip" to listOf(if (scalar(r, "flip") > 0.5f) 0f else 1f),
            "straighten" to listOf(-scalar(r, "straighten")), "lean_h" to listOf(-scalar(r, "lean_h")),
            "crop" to listOf(1f - x - w, y, w, h)) + heals(r) { px, py -> 1 - px to py } + masks(r) { m ->
            if (m[0].roundToInt() !in 1..2) return@masks
            m[1] = 1 - m[1]; if (m[0].roundToInt() == 1) m[3] = 1 - m[3]
        })
    }

    private fun strokes(r: Recipe, move: (Float, Float) -> Pair<Float, Float>) =
        r.strokes.map { s -> s.copy(pts = s.pts.chunked(2).flatMap { (x, y) -> move(x, y).toList() }) }
    private fun heals(r: Recipe, move: (Float, Float) -> Pair<Float, Float>): Map<String, List<Float>> {
        val all = r.photo["heal"] ?: return emptyMap()
        return mapOf("heal" to all.chunked(HEAL).flatMap { h -> if (h[4] <= 0f) h else move(h[0], h[1]).toList() + move(h[2], h[3]).toList() + h[4] })
    }

    const val HEAL = 5
    const val HEALS = 12
    /**
     * Healing spots are stored on the level picture, so straightening later doesn't slide them off the blemish.
     * This maps a point on screen (0 to 1 over the uncropped view) to there, exactly as develop.glsl does.
     */
    fun level(sx: Float, sy: Float, degrees: Float, aspect: Float, leanV: Float = 0f, leanH: Float = 0f): Pair<Float, Float> {
        val kx = leanH * 0.9f; val ky = leanV * 0.9f; val k0 = (1 - 0.5f * (abs(kx) + abs(ky))) / (1 + kx * (sx - 0.5f) + ky * (sy - 0.5f))
        val x = (sx - 0.5f) * k0 + 0.5f; val y = (sy - 0.5f) * k0 + 0.5f
        val a = Math.toRadians(degrees.toDouble()); val s = sin(a).toFloat(); val k = cos(a).toFloat()
        val zoom = 1f / (k + abs(s) * maxOf(aspect, 1 / aspect)); val qx = (x - 0.5f) * aspect; val qy = y - 0.5f
        return (k * qx - s * qy) * zoom / aspect + 0.5f to (s * qx + k * qy) * zoom + 0.5f
    }
    /** And back again, for drawing handles. */
    fun tilt(x: Float, y: Float, degrees: Float, aspect: Float, leanV: Float = 0f, leanH: Float = 0f): Pair<Float, Float> {
        val a = Math.toRadians(degrees.toDouble()); val s = sin(a).toFloat(); val k = cos(a).toFloat()
        val zoom = k + abs(s) * maxOf(aspect, 1 / aspect); val qx = (x - 0.5f) * aspect; val qy = y - 0.5f
        val ax = (k * qx + s * qy) * zoom / aspect; val ay = (-s * qx + k * qy) * zoom
        val kx = leanH * 0.9f; val ky = leanV * 0.9f; val back = 1 / ((1 - 0.5f * (abs(kx) + abs(ky))) - kx * ax - ky * ay)
        return ax * back + 0.5f to ay * back + 0.5f
    }

    /** How much straightening enlarges the picture so its corners stay filled. */
    fun zoom(degrees: Float, aspect: Float): Float { val a = Math.toRadians(degrees.toDouble()); return cos(a).toFloat() + abs(sin(a).toFloat()) * maxOf(aspect, 1 / aspect) }
    /** From the upright view back to the photo as it was taken, exactly as develop.glsl does. */
    fun taken(r: Recipe, px: Float, y: Float): Pair<Float, Float> {
        val x = if (scalar(r, "flip") > 0.5f) 1 - px else px
        return when (scalar(r, "rot90").roundToInt()) { 1 -> y to 1 - x; 2 -> 1 - x to 1 - y; 3 -> 1 - y to x; else -> x to y }
    }

    /** One mask as the cropped view sees it, and back. Masks are kept on the whole picture so a new crop can't move them. */
    fun toView(m: List<Float>, c: List<Float>) = m.toMutableList().apply {
        if (m[0] !in 0.5f..2.5f) return@apply
        this[1] = (m[1] - c[0]) / c[2]; this[2] = (m[2] - c[1]) / c[3]
        if (m[0] < 1.5f) { this[3] = (m[3] - c[0]) / c[2]; this[4] = (m[4] - c[1]) / c[3] } else { this[3] = m[3] / c[2]; this[4] = m[4] / c[3] }
    }.toList()
    fun fromView(m: List<Float>, c: List<Float>) = m.toMutableList().apply {
        if (m[0] !in 0.5f..2.5f) return@apply
        this[1] = c[0] + m[1] * c[2]; this[2] = c[1] + m[2] * c[3]
        if (m[0] < 1.5f) { this[3] = c[0] + m[3] * c[2]; this[4] = c[1] + m[4] * c[3] } else { this[3] = m[3] * c[2]; this[4] = m[4] * c[3] }
    }.toList()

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
