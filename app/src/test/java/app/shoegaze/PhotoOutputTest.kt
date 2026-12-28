package app.shoegaze

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import app.shoegaze.data.*
import app.shoegaze.ui.Badge
import app.shoegaze.ui.Launcher
import app.shoegaze.ui.Shell
import app.shoegaze.ui.Tilt
import app.shoegaze.engine.Recipe
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PhotoOutputTest {
    @Test fun metadataPolicy() {
        val dir = Files.createTempDirectory("metadata").toFile()
        val image = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        fun jpeg(name: String) = File(dir, "$name.jpg").also { Photos.encode(image, PhotoOutput(), it) }
        try {
            val original = jpeg("source")
            ExifInterface(original).apply {
                setLatLong(12.0, 3.0)
                setAttribute(ExifInterface.TAG_MODEL, "Example")
                setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "320")
                saveAttributes()
            }
            val policy = app.shoegaze.data.Metadata(location = false, device = false, credit = true,
                rights = "Studio", look = true, date = false)
            val settings = Settings(author = "Luna", metadata = policy)
            val prefs = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("fields", 0)
            settings.store(prefs)
            assertEquals(policy, Settings.from(prefs).metadata)
            val target = jpeg("print")
            Photos.writeMetadata(target, original, 1000L, settings, true, "Night")
            with(ExifInterface(target)) {
                assertEquals(null, latLong)
                assertEquals(null, getAttribute(ExifInterface.TAG_MODEL))
                assertEquals(null, getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                assertEquals("320", getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY))
                assertEquals("Luna", getAttribute(ExifInterface.TAG_ARTIST))
                assertEquals("Studio", getAttribute(ExifInterface.TAG_COPYRIGHT))
                assertEquals("Look: Night", getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION))
            }
            val blank = jpeg("plain")
            val length = blank.length()
            Photos.writeMetadata(blank, original, 1000L, settings.copy(metadata = policy.copy(enabled = false)), true, "Night")
            assertEquals(length, blank.length())
        } finally { image.recycle(); dir.deleteRecursively() }
    }

    @Test fun signatureVariants() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val designs = mutableSetOf<Int>()
        val pixels = IntArray(128 * 128)
        for (colour in Launcher.entries) for (shell in Shell.entries) for (tilt in Tilt.entries) {
            val art = Badge(colour, shell, tilt, "LL").bitmap(context, 128)
            art.getPixels(pixels, 0, 128, 0, 0, 128, 128)
            designs.add(pixels.contentHashCode())
            art.recycle()
        }
        assertEquals(36, designs.size)
        val b = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        Photos.mark(b, "Luna Lake", Badge(initials = "LL").bitmap(context))
        val row = IntArray(1000 * 80)
        b.getPixels(row, 0, 1000, 0, 1120, 1000, 80)
        org.junit.Assert.assertTrue(row.indices.any { it % 1000 < 60 && row[it] != 0 })
        org.junit.Assert.assertTrue(row.indices.any { it % 1000 > 140 && row[it] != 0 })
        b.recycle()
    }

    @Test fun signatureStaysInLowerLeft() {
        val image = Bitmap.createBitmap(1000, 1200, Bitmap.Config.ARGB_8888)
        Photos.mark(image)
        val pixels = IntArray(1000 * 1200)
        image.getPixels(pixels, 0, 1000, 0, 0, 1000, 1200)
        org.junit.Assert.assertTrue(pixels.any { it != 0 })
        org.junit.Assert.assertTrue(pixels.indices.none { pixels[it] != 0 && (it % 1000 > 220 || it / 1000 < 1140) })
        image.recycle()
    }

    @Test fun nativePrintKeepsPixelsBeyond4096() {
        val dir = Files.createTempDirectory("native-print").toFile()
        val image = Bitmap.createBitmap(5120, 768, Bitmap.Config.ARGB_8888)
        try {
            for (format in PhotoFormat.entries) {
                val file = File(dir, "native.${format.extension}")
                Photos.encode(image, PhotoOutput(format, PhotoSize.Full), file)
                val bounds = Photos.bounds(file)
                assertEquals(5120, bounds.outWidth)
                assertEquals(768, bounds.outHeight)
                val decoded = Photos.decode(file, PhotoSize.Full.edge)
                assertEquals(5120, decoded.width)
                decoded.recycle()
            }
        } finally { image.recycle(); dir.deleteRecursively() }
    }

    @Test fun encodedPrints() {
        val dir = Files.createTempDirectory("prints").toFile()
        val image = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
        try {
            val roll = Roll(dir)
            for (format in PhotoFormat.entries) {
                val spec = PhotoOutput(format, PhotoSize.Small, 90)
                val shot = roll.add(format.name, Recipe(), 0, spec)
                shot.original.writeText("original")
                val print = File(shot.dir, "print.${format.extension}")
                Photos.encode(image, spec, print)
                ExifInterface(print).apply {
                    setAttribute(ExifInterface.TAG_SOFTWARE, "Shoegaze")
                    saveAttributes()
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(print.path, bounds)
                assertEquals(format.mime, bounds.outMimeType)
                assertEquals(810, bounds.outWidth)
                assertEquals(1080, bounds.outHeight)
                assertEquals(spec, Roll(dir).apply { open() }.find(format.name)?.output)
            }
        } finally {
            image.recycle()
            dir.deleteRecursively()
        }
    }
}
