package app.shoegaze.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    /** Loads upright, no larger than [maxLong] on its long side. */
    fun decode(file: File, maxLong: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        check(o.outWidth > 0) { "That file isn't a photo Shoegaze can open" }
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

    /** Writes a finished JPEG to Pictures/Shoegaze and returns its address. */
    fun saveToGallery(context: Context, b: Bitmap, takenAt: Long, from: File? = null, keepPlace: Boolean = false, motion: File? = null, motionAt: Long = 0, to: Uri? = null): Uri {
        val moving = motion != null && motion.length() > 0; val name = nameFor(if (moving) "MP.jpg" else "jpg") // the ending galleries look for
        val temp = File(context.cacheDir, name)
        try {
            temp.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG, 96, it)) { "Couldn't write the photo" } }
            ExifInterface(temp).apply {
                val date = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(takenAt))
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date); setAttribute(ExifInterface.TAG_DATETIME, date)
                setAttribute(ExifInterface.TAG_SOFTWARE, "Shoegaze")
                from?.let { f -> runCatching { ExifInterface(f) }.getOrNull() }?.let { old ->
                    for (t in SHOT_TAGS) old.getAttribute(t)?.let { setAttribute(t, it) }
                    if (keepPlace) old.latLong?.let { setLatLong(it[0], it[1]) }
                }
                saveAttributes()
            }
            if (moving) MotionPhoto.join(temp, motion!!, motionAt)
            if (to != null) { checkNotNull(context.contentResolver.openOutputStream(to)) { "The other app's file couldn't be written" }.use { o -> temp.inputStream().use { it.copyTo(o) } }; return to }
            return publish(context, temp, name, "image/jpeg")
        } finally { temp.delete() }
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
    private val SHOT_TAGS = listOf(ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM)

    /** Largest centred crop of a [w] x [h] photo with this shape. [portraitAspect] is width / height held upright. */
    fun cropFor(portraitAspect: Float, w: Int, h: Int): List<Float> {
        val want = if (w > h) 1f / portraitAspect else portraitAspect
        val have = w.toFloat() / h
        return if (want < have) (want / have).let { listOf((1 - it) / 2, 0f, it, 1f) }
        else (have / want).let { listOf(0f, (1 - it) / 2, 1f, it) }.map { (it * 1e4f).roundToInt() / 1e4f }
    }
}
