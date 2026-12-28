package app.shoegaze.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Builds a panorama from the live picture. Small copies of each frame show how far the phone has turned;
 * every time it has turned a little further, the middle of a full frame is laid on the strip and blended in.
 * Using only middles is what keeps straight lines straight, because lenses bend things towards their edges.
 */
class Sweep(private val longest: Int = 6) {
    private var w = 0; private var h = 0 // the size of the frames, known once the first arrives
    private val far get() = w * longest
    private var strip: Bitmap? = null
    private var first: Bitmap? = null
    private var key: FloatArray? = null
    private var guess = 0f
    private var x = 0f; private var y = 0f; private var low = 0f; private var high = 0f
    private var way = 0 // 1 turning right, -1 turning left, 0 not yet known
    private var left = 0; private var right = 0

    /** 0 to 1 along the longest panorama allowed. */
    @Volatile var done = 0f; private set
    @Volatile var hint = Hint.Start; private set
    enum class Hint { Start, Good, Slower, Level, Full }

    private var next = 0f to 0f
    /** Looks at a [N] x [N] copy of the newest frame. True means: hand the full one to [add] now. */
    fun wants(px: IntArray): Boolean {
        if (hint == Hint.Full) return false
        val now = FloatArray(px.size) { val c = px[it]; ((c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f) }
        val was = key ?: run { key = now; next = 0f to 0f; return true }
        val (dx, dy, cost) = shift(was, now, guess)
        guess = dx
        if (cost > LOST || abs(dx) >= REACH - 1) { hint = Hint.Slower; if (abs(dx) >= REACH - 1) guess = 0f; return false }
        if (way != 0 && dx * way < -STEP) return false // going back over what is already there
        if (abs(dx) < STEP) return false
        key = now; guess = 0f; next = dx * w / N to dy * h / N
        return true
    }

    /** Lays the frame [wants] asked for. Takes over the bitmap. */
    fun add(b: Bitmap) {
        if (first == null && strip == null) { w = b.width; h = b.height; first = b; return }
        val s = strip ?: Bitmap.createBitmap(far, h, Bitmap.Config.ARGB_8888).also { st ->
            way = if (next.first > 0) 1 else -1; x = if (way > 0) 0f else (far - w).toFloat(); left = x.toInt(); right = left + w
            Canvas(st).drawBitmap(first!!, x, 0f, null); first!!.recycle(); first = null; strip = st
        }
        x += next.first; y += next.second; low = minOf(low, y); high = maxOf(high, y)
        val c = Canvas(s); val soft = w * 0.07f; val mid = x + w / 2f; val from = mid - way * (abs(next.first) + soft) // everything ahead of here is new
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        val box = if (way > 0) floatArrayOf(from, x + w) else floatArrayOf(x, from)
        val layer = c.saveLayer(box[0], 0f, box[1], h.toFloat(), null)
        c.drawBitmap(b, x, -y, p)
        val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN); shader = LinearGradient(from, 0f, from + way * soft, 0f, 0x00FFFFFF, -1, Shader.TileMode.CLAMP) }
        c.drawRect(box[0], 0f, box[1], h.toFloat(), fade); c.restoreToCount(layer); b.recycle()
        left = minOf(left, x.toInt()); right = maxOf(right, (x + w).toInt()); done = (right - left - w) / (far - w).toFloat()
        hint = if ((way > 0 && x + w > far - w / 8) || (way < 0 && x < w / 8)) Hint.Full else if (abs(y) > h * 0.12f) Hint.Level else Hint.Good
    }

    /** The finished panorama with ragged edges trimmed off, or null if the phone never turned. */
    fun finish(): Bitmap? {
        first?.recycle(); first = null
        val s = strip ?: return null; strip = null
        val l = left.coerceIn(0, far - 1); val r = right.coerceIn(l + 1, far)
        // Content laid lower leaves a gap at the top, and the other way round.
        val top = (-low).roundToInt().coerceIn(0, h / 3); val bottom = (h - high).roundToInt().coerceIn(top + h / 3, h)
        val out = Bitmap.createBitmap(s, l, top, r - l, bottom - top); if (out !== s) s.recycle(); return out
    }

    companion object {
        const val N = 128
        private const val STEP = 11f; private const val REACH = 44; private const val LOST = 26f

        /** How far [b] has moved on from [a], and how badly they match. Positive means the camera turned right. */
        fun shift(a: FloatArray, b: FloatArray, near: Float): Triple<Float, Float, Float> {
            fun cost(dx: Int, dy: Int, skip: Int): Float {
                var sum = 0f; var bias = 0f; var n = 0; val x0 = maxOf(14, 14 - dx); val x1 = minOf(N - 14, N - 14 - dx)
                for (y in 14 until N - 14 step skip) { var x = x0; while (x < x1) { val d = a[(y + dy) * N + x + dx] - b[y * N + x]; sum += abs(d); bias += d; n++; x += 2 } }
                return if (n < 200) Float.MAX_VALUE else sum / n - abs(bias / n) * 0.5f + abs(dx - near) * 0.01f
            }
            var bx = 0; var least = Float.MAX_VALUE
            for (dx in -REACH..REACH step 2) for (dy in -4..4 step 4) { val c = cost(dx, dy, 5); if (c < least) { least = c; bx = dx } }
            var by = 0; least = Float.MAX_VALUE; val mid = bx
            for (dx in mid - 2..mid + 2) for (dy in -8..8) { val c = cost(dx, dy, 3); if (c < least) { least = c; bx = dx; by = dy } }
            // Fit a curve through the best match and its neighbours for a finer answer than whole pixels.
            fun fine(l: Float, m: Float, r: Float) = (l - 2 * m + r).let { if (it < 1e-4f || l == Float.MAX_VALUE || r == Float.MAX_VALUE) 0f else ((l - r) / (2 * it)).coerceIn(-0.5f, 0.5f) }
            return Triple(bx + fine(cost(bx - 1, by, 3), least, cost(bx + 1, by, 3)), by + fine(cost(bx, by - 1, 3), least, cost(bx, by + 1, 3)), least)
        }
    }
}
