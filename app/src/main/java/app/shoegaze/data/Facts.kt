package app.shoegaze.data

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import java.util.Locale
import kotlin.math.roundToInt

/** What there is to know about a photo or film, already worded. */
data class Facts(val tags: List<String> = emptyList(), val readings: List<Pair<String, String>> = emptyList(), val device: String? = null, val lens: String? = null, val place: Pair<Double, Double>? = null) {
    companion object {
        fun of(context: Context, s: Shot): Facts = if (s.film != null) film(context, s.film) else photo(s)

        private fun photo(s: Shot): Facts {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(s.original.path, o); val e = ExifInterface(s.original)
            fun num(t: String) = e.getAttributeDouble(t, 0.0).takeIf { it > 0 }
            val time = num(ExifInterface.TAG_EXPOSURE_TIME); val wide = num(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM) ?: num(ExifInterface.TAG_FOCAL_LENGTH)
            return Facts(
                tags = listOfNotNull("${(o.outWidth * o.outHeight / 1e6).roundToInt().coerceAtLeast(1)} MP", if (o.outMimeType == "image/png") "PNG" else if (o.outMimeType == "image/webp") "WEBP" else if (o.outMimeType == "image/heif") "HEIF" else "JPG", size(s.original.length()), "Motion".takeIf { s.moving }, "Double".takeIf { s.second.exists() }),
                readings = listOfNotNull(num(ExifInterface.TAG_F_NUMBER)?.let { "Aperture" to "ƒ/" + String.format(Locale.getDefault(), "%.1f", it) }, time?.let { "Speed" to if (it >= 0.3) String.format(Locale.getDefault(), "%.1fs", it) else "1/${(1 / it).roundToInt()}" }, num(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO" to "${it.roundToInt()}" }),
                device = listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE)?.trim(), e.getAttribute(ExifInterface.TAG_MODEL)?.trim()).let { l -> if (l.size == 2 && l[1].startsWith(l[0], true)) l[1] else l.joinToString(" ") }.takeIf { it.isNotBlank() },
                lens = wide?.let { "${it.roundToInt()} mm lens" }, place = e.latLong?.let { it[0] to it[1] })
        }

        private fun film(context: Context, uri: String): Facts {
            val m = MediaMetadataRetriever()
            return try {
                m.setDataSource(context, uri.toUri()); fun key(k: Int) = m.extractMetadata(k)
                val w = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0; val h = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0; val ms = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                val bytes = runCatching { context.contentResolver.openAssetFileDescriptor(uri.toUri(), "r")?.use { it.length } }.getOrNull() ?: 0
                Facts(listOfNotNull(if (minOf(w, h) >= 2000) "4K" else "${minOf(w, h)}p", "MP4", size(bytes).takeIf { bytes > 0 }), listOf("Length" to "%d:%02d".format(Locale.ROOT, ms / 60000, ms / 1000 % 60), "Size" to "$w × $h"))
            } finally { m.release() }
        }
        private fun size(b: Long) = if (b > 1_000_000) String.format(Locale.getDefault(), "%.1f MB", b / 1e6) else "${b / 1000} KB"
    }
}
