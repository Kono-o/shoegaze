package app.shoegaze.data

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import java.util.Locale
import kotlin.math.roundToInt

/** What there is to know about a photo or film, already worded. */
data class Facts(val tags: List<String> = emptyList(), val readings: List<Pair<String, String>> = emptyList(), val device: String? = null, val lens: String? = null, val place: Pair<Double, Double>? = null,
    val originalSize: String? = null, val gallerySize: String? = null, val extra: List<Pair<String, String>> = emptyList()) {
    companion object {
        fun of(context: Context, s: Shot): Facts = if (s.film != null) film(context, s.film) else photo(context, s)

        private fun photo(context: Context, s: Shot): Facts {
            val o = Photos.bounds(s.original); val e = ExifInterface(s.original)
            fun num(t: String) = e.getAttributeDouble(t, 0.0).takeIf { it > 0 }
            val time = num(ExifInterface.TAG_EXPOSURE_TIME); val wide = num(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)
            val print = s.copies.lastOrNull()?.let { uri ->
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri.toUri())?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    if (bounds.outWidth > 0)
                        "${bounds.outMimeType?.substringAfter('/')?.uppercase(Locale.ROOT)} · ${bounds.outWidth} × ${bounds.outHeight}" else null
                }.getOrNull()
            }
            val rotated = e.rotationDegrees % 180 != 0
            val w = if (rotated) o.outHeight else o.outWidth
            val h = if (rotated) o.outWidth else o.outHeight
            tailrec fun gcd(x: Int, y: Int): Int = if (y == 0) x else gcd(y, x % y)
            val divisor = gcd(w, h).coerceAtLeast(1)
            val mp = w.toDouble() * h / 1e6
            val format = o.outMimeType?.substringAfter('/')?.uppercase(Locale.ROOT)
            val extra = listOfNotNull(
                e.getAttribute(ExifInterface.TAG_LENS_MODEL)?.let { "Lens model" to it },
                num(ExifInterface.TAG_FOCAL_LENGTH)?.let { "Focal length" to "%.1f mm".format(it) },
                e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, Double.NaN).takeIf { it.isFinite() }
                    ?.let { "Exposure bias" to "%+.1f EV".format(it) },
                when (e.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)) {
                    0 -> "White balance" to "Auto"
                    1 -> "White balance" to "Manual"
                    else -> null
                },
                e.getAttributeInt(ExifInterface.TAG_FLASH, -1).takeIf { it >= 0 }?.let {
                    "Flash" to if (it and 1 == 1) "Fired" else "Off"
                },
                e.getAttribute(ExifInterface.TAG_ARTIST)?.let { "Artist" to it },
                e.getAttribute(ExifInterface.TAG_COPYRIGHT)?.let { "Copyright" to it }
            )
            return Facts(
                tags = listOfNotNull((if (mp < 1) "%.2f MP" else "%.1f MP").format(mp), format,
                    "${w / divisor}:${h / divisor}".takeIf { maxOf(w, h) / divisor < 100 },
                    size(s.original.length()), "Motion".takeIf { s.moving }, "Double".takeIf { s.second.exists() }),
                originalSize = "$w × $h", gallerySize = print, extra = extra,
                readings = listOfNotNull(num(ExifInterface.TAG_F_NUMBER)?.let { "Aperture" to "ƒ/" + String.format(Locale.getDefault(), "%.1f", it) }, time?.let { "Speed" to if (it >= 0.3) String.format(Locale.getDefault(), "%.1fs", it) else "1/${(1 / it).roundToInt()}" }, num(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO" to "${it.roundToInt()}" }),
                device = listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE)?.trim(), e.getAttribute(ExifInterface.TAG_MODEL)?.trim()).let { l -> if (l.size == 2 && l[1].startsWith(l[0], true)) l[1] else l.joinToString(" ") }.takeIf { it.isNotBlank() },
                lens = wide?.let { "${it.roundToInt()} mm equiv." }, place = e.latLong?.let { it[0] to it[1] })
        }

        private fun film(context: Context, uri: String): Facts {
            val m = MediaMetadataRetriever()
            return try {
                m.setDataSource(context, uri.toUri()); fun key(k: Int) = m.extractMetadata(k)
                val w = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0; val h = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0; val ms = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                val bytes = runCatching { context.contentResolver.openAssetFileDescriptor(uri.toUri(), "r")?.use { it.length } }.getOrNull() ?: 0
                val rotated = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?.let { it % 180 != 0 } == true
                val rate = key(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                Facts(listOfNotNull(if (minOf(w, h) >= 2000) "4K" else "${minOf(w, h)}p", "MP4", size(bytes).takeIf { bytes > 0 }), listOf("Length" to "%d:%02d".format(Locale.ROOT, ms / 60000, ms / 1000 % 60), "Size" to if (rotated) "$h × $w" else "$w × $h"),
                    extra = listOfNotNull(rate?.let { "Bit rate" to "%.1f Mbps".format(it / 1e6) }))
            } finally { m.release() }
        }
        private fun size(b: Long) = if (b > 1_000_000) String.format(Locale.getDefault(), "%.1f MB", b / 1e6) else "${b / 1000} KB"
    }
}
