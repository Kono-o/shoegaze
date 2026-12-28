package app.shoegaze.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

object Photos {
    fun bounds(file: File): BitmapFactory.Options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.path, this)
        check(outWidth > 0 && outHeight > 0) { "That file isn't a photo Shoegaze can open" }
    }

    /** Loads upright, no larger than [maxLong] on its long side. */
    fun decode(file: File, maxLong: Int): Bitmap {
        val o = bounds(file)
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxLong) sample *= 2
        val raw = checkNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
            // Wide-gamut photos stay wide, in Display P3. Everything else becomes sRGB.
            val wide = Build.VERSION.SDK_INT >= 29 && o.outColorSpace?.isWideGamut == true
            inPreferredColorSpace = ColorSpace.get(if (wide) ColorSpace.Named.DISPLAY_P3 else ColorSpace.Named.SRGB)
        })) { "That photo is damaged and can't be opened" }
        val exif = runCatching { ExifInterface(file) }.getOrNull()
        val m = Matrix()
        val s = minOf(1f, maxLong.toFloat() / max(raw.width, raw.height))
        m.postScale(s, s)
        if (exif != null) { if (exif.isFlipped) m.postScale(-1f, 1f); m.postRotate(exif.rotationDegrees.toFloat()) }
        if (m.isIdentity) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }

    /** A few thousand evenly spread pixels, enough to judge exposure and colour from. */
    fun samples(b: Bitmap): IntArray {
        val step = max(1, max(b.width, b.height) / 160); val w = b.width / step; val h = b.height / step
        val row = IntArray(b.width)
        return IntArray(w * h).also { for (y in 0 until h) { b.getPixels(row, 0, b.width, 0, y * step, b.width, 1); for (x in 0 until w) it[y * w + x] = row[x * step] } }
    }

    fun takenAt(file: File): Long? = runCatching {
        val e = ExifInterface(file)
        SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null)?.time
    }.getOrNull()

    /** Writes a finished photo to Pictures/Shoegaze and returns its address. */
    fun saveToGallery(context: Context, b: Bitmap, takenAt: Long, from: File? = null, keepPlace: Boolean = false, motion: File? = null, motionAt: Long = 0, to: Uri? = null, output: PhotoOutput = PhotoOutput(), lookName: String? = null): Uri {
        val moving = motion != null && motion.length() > 0
        val format = if (moving || to != null) PhotoFormat.Jpeg else output.format
        val name = nameFor(if (moving) "MP.jpg" else format.extension) // the ending galleries look for
        val temp = File(context.cacheDir, name)
        try {
            // Only mark the disposable finished bitmap. Caller-owned captures,
            // roll originals and DNG files must stay untouched.
            val settings = Settings.from(context.getSharedPreferences("camera", Context.MODE_PRIVATE))
            if (to == null && settings.watermark) mark(b, settings.author, settings.badge.bitmap(context))
            encode(b, output.copy(format = format), temp)
            writeMetadata(temp, from, takenAt, settings, keepPlace, lookName, to == null)
            if (moving) MotionPhoto.join(temp, motion, motionAt)
            if (to != null) { checkNotNull(context.contentResolver.openOutputStream(to)) { "The other app's file couldn't be written" }.use { o -> temp.inputStream().use { it.copyTo(o) } }; return to }
            return publish(context, temp, name, format.mime)
        } finally { temp.delete() }
    }

    internal fun writeMetadata(target: File, from: File?, time: Long, settings: Settings, keepPlace: Boolean,
                               lookName: String?, personal: Boolean = true) {
        val m = settings.metadata
        if (!m.enabled) return
        val out = ExifInterface(target)
        if (m.date) {
            val date = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(time))
            out.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date)
            out.setAttribute(ExifInterface.TAG_DATETIME, date)
        }
        if (m.software) out.setAttribute(ExifInterface.TAG_SOFTWARE, "Shoegaze")
        if (m.look && !lookName.isNullOrBlank()) out.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "Look: $lookName")
        if (personal && m.credit) {
            if (settings.author.isNotBlank()) out.setAttribute(ExifInterface.TAG_ARTIST, settings.author.trim())
            if (m.rights.isNotBlank()) out.setAttribute(ExifInterface.TAG_COPYRIGHT, m.rights.trim())
        }
        if (from != null && (m.device || m.exposure || (keepPlace && m.location))) {
            runCatching { ExifInterface(from) }.getOrNull()?.let { old ->
                fun copy(tags: List<String>) = tags.forEach { t -> old.getAttribute(t)?.let { out.setAttribute(t, it) } }
                if (m.device) copy(DEVICE_TAGS)
                if (m.exposure) copy(SHOT_TAGS)
                if (keepPlace && m.location) old.latLong?.let { out.setLatLong(it[0], it[1]) }
            }
        }
        out.saveAttributes()
    }

    internal fun mark(image: Bitmap, author: String = "", charm: Bitmap? = null) {
        if (!image.isMutable) return
        val unit = minOf(image.width, image.height) / 1000f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xBFFFFFFF.toInt()
            textSize = 17f * unit
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = .19f
            setShadowLayer(2.5f * unit, 0f, unit, 0x88000000.toInt())
        }
        val canvas = Canvas(image)
        val y = image.height - 33f * unit
        if (charm != null) {
            canvas.drawBitmap(charm, null, android.graphics.RectF(20f * unit, y - 21f * unit, 62f * unit, y + 21f * unit),
                Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 188 })
            charm.recycle()
        }
        val label = if (author.isBlank()) "SHOEGAZE" else "Shoegaze  /  " + author.trim()
        if (author.isNotBlank()) paint.letterSpacing = .045f
        paint.textSize *= minOf(1f, 335f * unit / paint.measureText(label).coerceAtLeast(1f))
        canvas.drawText(label, (if (charm == null) 27f else 66f) * unit, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    @Suppress("DEPRECATION")
    internal fun encode(b: Bitmap, output: PhotoOutput, target: File) {
        val codec = when (output.format) {
            PhotoFormat.Jpeg -> Bitmap.CompressFormat.JPEG
            PhotoFormat.Png -> Bitmap.CompressFormat.PNG
            PhotoFormat.WebP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        }
        // Paper borders can extend beyond the rendered photo.
        val scale = output.size.edge.toFloat() / max(b.width, b.height)
        val print = if (scale >= 1f) b else Bitmap.createScaledBitmap(b,
            (b.width * scale).roundToInt().coerceAtLeast(1), (b.height * scale).roundToInt().coerceAtLeast(1), true)
        try {
            target.outputStream().use { check(print.compress(codec, output.quality, it)) { "Couldn't write the photo" } }
        } finally { if (print !== b) print.recycle() }
    }

    fun nameFor(ext: String) = "shoegaze-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}-${(100..999).random()}.$ext"

    /** Copies a finished file into the phone's shared gallery: photos under Pictures, videos under Movies. */
    fun publish(context: Context, file: File, name: String, mime: String): Uri {
        val video = mime.startsWith("video/"); val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val shelf = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime) }
        val r = context.contentResolver
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Shoegaze")
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val uri = checkNotNull(r.insert(shelf, values)) { "The gallery refused the file" }
            try {
                checkNotNull(r.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
                r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { r.delete(uri, null, null); throw e }
            return uri
        }
        check(context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            "Allow storage for Shoegaze in your phone's settings, then save again"
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(folder), "Shoegaze").apply { mkdirs() }
        val out = file.copyTo(File(dir, name))
        @Suppress("DEPRECATION") values.put(MediaStore.MediaColumns.DATA, out.path)
        MediaScannerConnection.scanFile(context, arrayOf(out.path), null, null)
        return checkNotNull(r.insert(shelf, values)) { "The gallery refused the file" }
    }

    /** Turns [b] clockwise in quarter steps. Hands back a new bitmap unless there is nothing to do. */
    fun turned(b: Bitmap, degrees: Int): Bitmap = if (degrees % 360 == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

    /** What the camera did for this shot, kept on the finished copy. Where it was is a separate choice. */
    private val DEVICE_TAGS = listOf(ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_MAKE)
    private val SHOT_TAGS = listOf(ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)

    /** Largest centred crop of a [w] x [h] photo with this shape. [portraitAspect] is width / height held upright. */
    fun cropFor(portraitAspect: Float, w: Int, h: Int): List<Float> {
        val want = if (w > h) 1f / portraitAspect else portraitAspect
        val have = w.toFloat() / h
        return if (want < have) (want / have).let { listOf((1 - it) / 2, 0f, it, 1f) }
        else (have / want).let { listOf(0f, (1 - it) / 2, 1f, it) }.map { (it * 1e4f).roundToInt() / 1e4f }
    }
}
