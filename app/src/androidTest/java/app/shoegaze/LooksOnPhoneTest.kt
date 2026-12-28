package app.shoegaze

import android.graphics.Bitmap
import app.shoegaze.data.Photos
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.GlStage
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.Stroke
import app.shoegaze.engine.resolve
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Where Gradle collects files a test wants to keep. */
fun keep(name: String): File = File(InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.path, name)

/** The app draws with its own GL code. Its pictures have to match the ones the browser lab made. */
class LooksOnPhoneTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val data = EngineData.load(app.assets)
    private val failed = mutableListOf<Throwable>()
    private val stage = GlStage(data, "test") { failed += it }
    private fun sample(file: String = "sample") = InstrumentationRegistry.getInstrumentation().context.assets.open("$file.jpg").use(BitmapFactory::decodeStream)
    private fun recipe(look: String, crop: List<Float>) = Recipe(look, params = mapOf("frame" to listOf(0f), "date_on" to listOf(0f)), photo = mapOf("crop" to crop))

    private fun gap(a: Bitmap, b: Bitmap): Float {
        assertTrue("sizes ${a.width}x${a.height} and ${b.width}x${b.height}", a.width == b.width && a.height == b.height)
        val x = IntArray(a.width * a.height); val y = IntArray(x.size); a.getPixels(x, 0, a.width, 0, 0, a.width, a.height); b.getPixels(y, 0, a.width, 0, 0, a.width, a.height)
        var sum = 0L; for (i in x.indices) for (s in intArrayOf(0, 8, 16)) sum += abs((x[i] shr s and 255) - (y[i] shr s and 255))
        return sum / (x.size * 3f)
    }

    @Test fun everyLookMatchesTheLab() = runBlocking {
        val scenes = InstrumentationRegistry.getInstrumentation().context.assets.open("scenes.json").bufferedReader().use {
            org.json.JSONObject(it.readText())
        }
        var active = ""
        var crop = emptyList<Float>()
        val sheet = Bitmap.createBitmap(10 * 150, (data.looks.size + 9) / 10 * 200, Bitmap.Config.ARGB_8888); val c = Canvas(sheet); val p = Paint(Paint.FILTER_BITMAP_FLAG); val off = mutableListOf<String>()
        data.looks.forEachIndexed { i, l ->
            val file = scenes.optString(l.cat, "sample")
            if (file != active) {
                val source = sample(file)
                crop = Photos.cropFor(1f, source.width, source.height)
                stage.setBitmap(source)
                active = file
            }
            val mine = stage.export(data.resolve(recipe(l.id, crop)), 300); val theirs = app.assets.open("thumbs/${l.id}.webp").use(BitmapFactory::decodeStream)
            val g = gap(mine, theirs); Log.i("ShoegazeTest", "${l.id} $g"); if (g > 12f) off += "${l.id} %.1f".format(g)
            c.drawBitmap(mine, null, android.graphics.Rect(i % 10 * 150, i / 10 * 200, i % 10 * 150 + 148, i / 10 * 200 + 198), p)
        }
        keep("looks.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("$failed", failed.isEmpty()); assertTrue("Different from the lab: $off", off.isEmpty())
    }

    @Test fun paintingAndDoubleExposuresReachTheGpu() = runBlocking {
        stage.setBitmap(sample()); val plain = stage.export(data.resolve(Recipe("clean")), 600)
        val mask = List(56) { 0f }.toMutableList().apply { this[0] = 3f; this[7] = -3f }
        val painted = stage.export(data.resolve(Recipe("clean", photo = mapOf("mask" to mask), strokes = listOf(Stroke(0, 0.2f, false, listOf(0.5f, 0.5f))))), 600)
        fun light(b: Bitmap, x: Float, y: Float) = b.getPixel((b.width * x).toInt(), (b.height * y).toInt()).let { (it and 255) + (it shr 8 and 255) + (it shr 16 and 255) }
        assertTrue("painted middle is darker", light(painted, .5f, .5f) < light(plain, .5f, .5f) * 0.7f); assertTrue("corner untouched", abs(light(painted, .03f, .03f) - light(plain, .03f, .03f)) < 12)
        stage.setSecond(Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) })
        assertTrue("a white second frame brightens", gap(stage.export(data.resolve(Recipe("clean", photo = mapOf("double" to listOf(1f)))), 600), plain) > 30f)
        assertTrue("$failed", failed.isEmpty())
    }

    @Test fun fullSizeExport() = runBlocking {
        // Exercise the actual large-print upload and strip readback with a
        // partial final strip. The legacy cap would shrink this to 4096 px.
        val source = Bitmap.createScaledBitmap(sample(), 3462, 4616, true)
        val print = stage.develop(source, null, null, data.resolve(Recipe("shoegaze")), maxOf(source.width, source.height))
        try {
            assertTrue("${print.width}x${print.height}", print.width == 3462 && print.height == 4616)
            val colours = (0 until print.height step 256).map { print.getPixel(print.width / 2, it) }
            assertTrue("readback strips must differ", colours.distinct().size > 6)
            assertTrue("$failed", failed.isEmpty())
        } finally {
            print.recycle()
            stage.close()
        }
    }
}
