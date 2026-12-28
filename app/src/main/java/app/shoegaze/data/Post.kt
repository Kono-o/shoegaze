package app.shoegaze.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shapes a feed will show without cropping them itself. */
enum class PostShape(val label: String, val w: Int, val h: Int) {
    Whole("As it is", 0, 0), Portrait("4:5", 1080, 1350), Tall("3:4", 1080, 1440), Square("Square", 1080, 1080), Story("Story", 1080, 1920)
}
enum class Backdrop(val label: String, val colour: Int?) {
    Fill("Fill the frame", null), White("White", 0xFFFFFFFF.toInt()), Cream("Cream", 0xFFF4EDE0.toInt()), Black("Black", 0xFF0B0B0D.toInt()), Pink("Pink", 0xFFF6D3DD.toInt()), Blur("Blurred photo", null)
}
data class PostSpec(val shape: PostShape = PostShape.Portrait, val back: Backdrop = Backdrop.Fill, val margin: Float = 0.06f, val slides: Int = 1, val output: PhotoOutput = PhotoOutput())

/** Lays a finished photo out for posting. The preview and the saved file both come from [draw]. */
class Post(val photo: Bitmap, val output: PhotoOutput = PhotoOutput(), val motion: Boolean = false) {
    private val blurred by lazy { blur(photo) }

    /** [w] x [h] covers every slide side by side. */
    fun draw(c: Canvas, w: Float, h: Float, s: PostSpec) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val all = RectF(0f, 0f, w, h)
        when {
            s.back == Backdrop.Blur -> c.drawBitmap(blurred, null, cover(blurred, all), p)
            s.back.colour != null -> c.drawColor(s.back.colour)
        }
        if (s.back == Backdrop.Fill) { c.drawBitmap(photo, null, cover(photo, all), p); return }
        val m = min(w / s.slides, h) * s.margin; val k = min((w - m * 2) / photo.width, (h - m * 2) / photo.height)
        val pw = photo.width * k; val ph = photo.height * k
        c.drawBitmap(photo, null, RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), p)
    }

    fun slides(s: PostSpec): List<Bitmap> = (0 until s.slides).map { i ->
        Bitmap.createBitmap(s.shape.w, s.shape.h, Bitmap.Config.ARGB_8888).also { b ->
            draw(Canvas(b).apply { clipRect(0, 0, b.width, b.height); translate(-i * s.shape.w.toFloat(), 0f) }, (s.shape.w * s.slides).toFloat(), s.shape.h.toFloat(), s)
        }
    }

    companion object {
        /** How many upright slides a wide photo fills without losing much. */
        fun suggested(aspect: Float) = if (aspect < 1.3f) 1 else (aspect / 0.8f).roundToInt().coerceIn(2, 6)

        private fun cover(b: Bitmap, r: RectF): RectF {
            val k = max(r.width() / b.width, r.height() / b.height); val w = b.width * k; val h = b.height * k
            return RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        }

        /** Three passes of a box blur on a tiny copy: indistinguishable from the real thing once stretched. */
        private fun blur(b: Bitmap): Bitmap {
            val k = 200f / max(b.width, b.height); val w = max(8, (b.width * k).roundToInt()); val h = max(8, (b.height * k).roundToInt())
            val small = Bitmap.createScaledBitmap(b, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
            var px = IntArray(w * h); small.getPixels(px, 0, w, 0, 0, w, h)
            repeat(3) { px = box(px, w, h, 9); px = box(px, h, w, 9) }
            val d = { c: Int, s: Int -> ((c shr s and 255) * 0.82f).toInt() shl s }
            for (i in px.indices) { val c = px[i]; px[i] = (0xFF shl 24) or d(c, 16) or d(c, 8) or d(c, 0) }
            small.setPixels(px, 0, w, 0, 0, w, h); return small
        }
        /** Blurs along rows and hands the picture back on its side, so two calls do both directions. */
        private fun box(px: IntArray, w: Int, h: Int, r: Int): IntArray {
            val out = IntArray(px.size); val n = r * 2 + 1
            for (y in 0 until h) {
                var a = 0; var g = 0; var b = 0
                for (i in -r..r) { val c = px[y * w + i.coerceIn(0, w - 1)]; a += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
                for (x in 0 until w) {
                    out[x * h + y] = (a / n shl 16) or (g / n shl 8) or (b / n)
                    val i = px[y * w + min(x + r + 1, w - 1)]; val o = px[y * w + max(x - r, 0)]
                    a += (i shr 16 and 255) - (o shr 16 and 255); g += (i shr 8 and 255) - (o shr 8 and 255); b += (i and 255) - (o and 255)
                }
            }
            return out
        }
    }
}
