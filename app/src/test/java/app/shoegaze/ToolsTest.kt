package app.shoegaze

import android.graphics.Bitmap
import android.graphics.Color
import app.shoegaze.camera.CameraRig
import app.shoegaze.camera.FilmClock
import app.shoegaze.camera.FilmPlan
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Reel
import app.shoegaze.camera.Sweep
import app.shoegaze.camera.VideoSize
import app.shoegaze.camera.uprightDegrees
import app.shoegaze.data.*
import app.shoegaze.engine.*
import app.shoegaze.ui.*
import com.google.zxing.RGBLuminanceSource
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ToolsTest {
    @Test fun landscapeEncoderUsesUprightPixels() {
        for (turn in listOf(android.view.Surface.ROTATION_90, android.view.Surface.ROTATION_270)) {
            val angle = uprightDegrees(turn)
            assertEquals(1920 to 1080, FilmPlan(9f / 16, degrees = angle).encodedSize)
            assertEquals(3840 to 2160, FilmPlan(9f / 16, short = 2160, degrees = angle).encodedSize)
            assertEquals(1440 to 1080, FilmPlan(.75f, degrees = angle).encodedSize)
        }
        assertEquals(1080 to 1920, FilmPlan(9f / 16, degrees = 0).encodedSize)
    }

    private fun near(a: List<Float>, b: List<Float>, by: Float = 1e-4f) { assertEquals(a.size, b.size); a.zip(b).forEachIndexed { i, (x, y) -> assertEquals("item $i", x, y, by) } }

    private fun BrushRaster.at(all: List<java.nio.ByteBuffer?>, x: Float, y: Float, area: Int) = all[area / 4]?.let { it.get(((y * h).toInt() * w + (x * w).toInt()) * 4 + area % 4).toInt() and 255 } ?: 0
    @Test fun `the brush paints where it went, softly, and rubs out`() {
        val b = BrushRaster(); val line = Stroke(1, 0.1f, false, listOf(0.2f, 0.5f, 0.8f, 0.5f))
        val one = b.draw(listOf(line), 0.75f)
        assertEquals(384, b.w); assertEquals(512, b.h); assertNull("the second four areas cost nothing until used", one[1])
        assertEquals(255, b.at(one, 0.5f, 0.5f, 1)); assertEquals("other areas stay clean", 0, b.at(one, 0.5f, 0.5f, 0)); assertEquals(0, b.at(one, 0.5f, 0.7f, 1))
        assertTrue(b.at(one, 0.5f, 0.5f + 0.085f * 0.75f, 1) in 1..254)
        val two = b.draw(listOf(line, Stroke(1, 0.1f, true, listOf(0.5f, 0.5f))), 0.75f)
        assertEquals(0, b.at(two, 0.5f, 0.5f, 1)); assertEquals(255, b.at(two, 0.25f, 0.5f, 1))
        assertEquals("undo brings it back", 255, b.at(b.draw(listOf(line), 0.75f), 0.5f, 0.5f, 1))
    }
    @Test fun `light passes build up, and touch-ups start from as it was`() {
        val b = BrushRaster(); val soft = Stroke(6, 0.1f, false, listOf(0.3f, 0.5f, 0.7f, 0.5f), flow = 0.4f)
        val once = b.at(b.draw(listOf(soft), 1f), 0.5f, 0.5f, 6); val twice = b.at(b.draw(listOf(soft, soft), 1f), 0.5f, 0.5f, 6); assertEquals(102, once); assertTrue("$twice", twice in 160..166)
        val over = Stroke(2, 0.1f, false, listOf(0.3f, 0.5f), over = true); val t = b.draw(listOf(over, over.copy(erase = true, pts = listOf(0.8f, 0.5f))), 1f)
        assertEquals(255, b.at(t, 0.3f, 0.5f, 2)); assertEquals(0, b.at(t, 0.8f, 0.5f, 2)); assertEquals(128, b.at(t, 0.5f, 0.1f, 2))
    }
    @Test fun `retouching brushes can be told apart from ordinary areas`() {
        for (t in Touch.entries) for (k in listOf(0.05f, 0.7f, 1f)) { val (got, much) = Touch.of(t.area(k))!!; assertEquals(t, got); assertEquals(k, much, 1e-3f) }
        assertNull(Touch.of(Touch.Smooth.area(1f).toMutableList().apply { this[12] = 0.4f })); assertNull(Touch.of(List(Geometry.STRIDE) { 0f }.toMutableList().apply { this[0] = 3f }))
    }

    @Test fun `film time stretches, skips and leaves out pauses`() {
        val s = 1_000_000_000L; fun run(p: FilmPlan, fps: Int, seconds: Int, pause: IntRange = IntRange.EMPTY): Pair<List<Long>, Float> { val c = FilmClock(p); val out = (0 until fps * seconds).mapNotNull { i -> c.paused = i / fps in pause; c.at(s + i * s / fps) }; return out to c.length(s + seconds * s) }
        val slow = run(FilmPlan(0.75f, slower = 4f), 120, 2).first; assertEquals(240, slow.size); assertEquals(8f, (slow.last() - slow.first()) / 1e9f, 0.1f); assertTrue(slow.zipWithNext().all { (a, b) -> b > a })
        val (fast, length) = run(FilmPlan(0.75f, faster = 30), 30, 60); assertEquals(60, fast.size); assertEquals(2f, length, 0.05f); assertEquals(s / 30, fast[1] - fast[0])
        val held = run(FilmPlan(0.75f, slower = 2f), 30, 6, 2..3); assertEquals(120, held.first.size); assertEquals(8f, held.second, 0.2f)
        assertEquals("ordinary film keeps the clock its sound runs on", listOf(s, s + s / 2), run(FilmPlan(0.75f), 2, 1).first)
    }

    @Test fun `a turning phone becomes one long picture`() {
        // A made-up street: soft blobs, so there is something to line up everywhere.
        val w = 2400; val h = 640; val street = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(street); c.drawColor(Color.rgb(120, 130, 140)); val r = java.util.Random(4)
        repeat(420) { c.drawCircle(r.nextInt(w).toFloat(), r.nextInt(h).toFloat(), 12f + r.nextInt(46), android.graphics.Paint(1).apply { color = Color.rgb(r.nextInt(255), r.nextInt(255), r.nextInt(255)) }) }
        for (way in listOf(1, -1)) {
            val s = Sweep(); val fw = 480; val px = IntArray(Sweep.N * Sweep.N); var x = if (way > 0) 20 else 1700; val start = x; var laid = 0
            while (if (way > 0) x <= 1500 else x >= 220) {
                val f = Bitmap.createBitmap(street, x, 0, fw, h); val small = Bitmap.createScaledBitmap(f, Sweep.N, Sweep.N, true); small.getPixels(px, 0, Sweep.N, 0, 0, Sweep.N, Sweep.N)
                if (s.wants(px)) { s.add(f.copy(Bitmap.Config.ARGB_8888, false)); laid++ }; x += 9 * way
            }
            val out = s.finish()!!; assertTrue("$laid frames", laid > 20); assertEquals("width", abs(x - start) + fw.toFloat(), out.width.toFloat(), 70f); assertTrue("height ${out.height}", out.height > h * 0.93f)
            // The middle of the panorama has to be the middle of the street, give or take a few pixels of drift.
            val left = if (way > 0) start else x - 9 * way; var best = Double.MAX_VALUE
            val got = IntArray(out.width * out.height).also { out.getPixels(it, 0, out.width, 0, 0, out.width, out.height) }; val real = IntArray(w * h).also { street.getPixels(it, 0, w, 0, 0, w, h) }
            for (d in -24..24) for (dy in -8..8 step 2) { var e = 0.0; var n = 0; for (yy in 100 until 500 step 9) for (xx in 300 until out.width - 300 step 13) { val sx = left + xx + d; if (sx !in 0 until w) continue; val a = got[yy * out.width + xx]; val b = real[(yy + dy) * w + sx]; e += abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)); n += 2 }; best = minOf(best, e / n) }
            assertTrue("off by $best going $way", best < 22)
        }
    }

    @Test fun `a motion photo opens as a photo and gives its film back`() {
        val dir = java.nio.file.Files.createTempDirectory("mp").toFile(); val jpg = java.io.File(dir, "a.jpg"); val film = java.io.File(dir, "f.mp4").apply { writeBytes(ByteArray(5000) { (it * 7).toByte() }) }
        jpg.outputStream().use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        MotionPhoto.join(jpg, film, 1_500_000); assertEquals(64, android.graphics.BitmapFactory.decodeFile(jpg.path).width)
        val back = java.io.File(dir, "b.mp4"); assertTrue(MotionPhoto.split(jpg, back)); assertArrayEquals(film.readBytes(), back.readBytes())
        val plain = java.io.File(dir, "c.jpg").apply { outputStream().use { Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) } }; assertFalse(MotionPhoto.split(plain, back))
    }

    @Test fun `strokes survive being saved`() {
        val r = Recipe(strokes = listOf(Stroke(2, 0.05f, true, listOf(0.1f, 0.2f, 0.3f, 0.4f), 0.4f, true, 0.7f)))
        assertEquals(r, recipeFromJson(parse(r.toJson().toString()))); assertEquals(emptyList<Stroke>(), recipeFromJson(parse(Recipe().toJson().toString())).strokes)
    }

    @Test fun `retouching turns and mirrors with the picture`() {
        val spot = listOf(0.2f, 0.3f, 0.4f, 0.5f, 0.03f)
        val r = Recipe(photo = mapOf("heal" to spot + List(55) { 0f }, "heal_n" to listOf(1f)), strokes = listOf(Stroke(0, 0.1f, false, listOf(0.1f, 0.2f))))
        val once = Geometry.turn(r); near(listOf(0.7f, 0.2f, 0.5f, 0.4f, 0.03f), once.photo["heal"]!!.take(5)); near(listOf(0.8f, 0.1f), once.strokes[0].pts)
        var t = r; repeat(4) { t = Geometry.turn(t) }; near(r.photo["heal"]!!, t.photo["heal"]!!); near(r.strokes[0].pts, t.strokes[0].pts)
        val m = Geometry.mirror(Geometry.mirror(r)); near(r.photo["heal"]!!, m.photo["heal"]!!); near(r.strokes[0].pts, m.strokes[0].pts)
    }

    @Test fun `taps land on the same spot of a straightened, cropped picture they came from`() {
        val f = Frame(listOf(0.1f, 0.2f, 0.6f, 0.5f), 7f, 0.75f)
        for ((x, y) in listOf(0.1f to 0.9f, 0.5f to 0.5f, 0.83f to 0.21f)) { val (px, py) = f.toPicture(x, y); val (bx, by) = f.toView(px, py); near(listOf(x, y), listOf(bx, by)) }
        val leant = Frame(listOf(0.1f, 0.2f, 0.6f, 0.5f), -5f, 1.4f, 0.4f, -0.3f); for ((x, y) in listOf(0.1f to 0.9f, 0.5f to 0.5f, 0.83f to 0.21f)) { val (px, py) = leant.toPicture(x, y); val (bx, by) = leant.toView(px, py); near(listOf(x, y), listOf(bx, by)) }
        val flat = Frame(Geometry.FULL, 0f, 1.5f).toPicture(0.3f, 0.4f); near(listOf(0.3f, 0.4f), listOf(flat.first, flat.second))
        for (kind in 1..2) { val m = listOf(kind.toFloat(), 0.3f, 0.4f, 0.2f, 0.6f) + List(15) { 0f }; val c = listOf(0.2f, 0.1f, 0.5f, 0.7f); near(m, Geometry.fromView(Geometry.toView(m, c), c)) }
    }

    @Test fun `finds the photo's own pixels through turns and mirrors`() {
        // The turn that takes the view to the file must undo what turning the recipe did.
        val turned = Geometry.turn(Recipe()); val (x, y) = Geometry.taken(turned, 1 - 0.2f, 0.1f); near(listOf(0.1f, 0.2f), listOf(x, y))
        val (mx, my) = Geometry.taken(Geometry.mirror(Recipe()), 0.3f, 0.6f); near(listOf(0.7f, 0.6f), listOf(mx, my))
    }

    @Test fun `healing borrows from somewhere calm`() {
        val b = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
        // Left half is noisy, right half is flat grey.
        for (y in 0 until 384) for (x in 0 until 384) b.setPixel(x, y, if (x < 200 && (x / 3 + y / 3) % 2 == 0) Color.WHITE else Color.GRAY)
        val e = Edit(testData, Recipe(), 1f, patch = Patch.of(b)); assertTrue(e.heal(0.56f, 0.5f, 0.02f))
        val h = e.heals.single(); assertTrue("picked ${h.fromX}", h.fromX > 0.54f); assertTrue(e.canUndo)
        repeat(20) { e.heal(0.3f, 0.3f, 0.02f) }; assertEquals(Geometry.HEALS, e.heals.size); assertEquals(60, e.recipe.photo["heal"]!!.size)
    }

    @Test fun `every look fits in a QR code and comes back the same`() {
        for (l in testData.looks) {
            val code = LookCode.encode(l); val m = Codes.make(code); val k = 4; val w = m.width * k
            val px = IntArray(w * w) { if (m[it % w / k, it / w / k]) Color.BLACK else Color.WHITE }
            assertEquals(l.name, code, Codes.read(RGBLuminanceSource(w, w, px)))
        }
        assertEquals("https://example.com/a", Codes.link(" https://example.com/a ")); assertNull(Codes.link("javascript:alert(1)")); assertNull(Codes.link("intent://x")); assertNull(Codes.link("hello"))
    }

    @Test fun `posts come out at feed sizes and slides join up`() {
        val photo = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888); for (y in 0 until 200) for (x in 0 until 400) photo.setPixel(x, y, Color.rgb(x * 255 / 399, 0, 0))
        val two = Post(photo).slides(PostSpec(PostShape.Square, Backdrop.Fill, slides = 2)); assertEquals(2, two.size); assertEquals(1080, two[0].width)
        assertEquals("no seam", Color.red(two[0].getPixel(1079, 500)).toFloat(), Color.red(two[1].getPixel(0, 500)).toFloat(), 3f); assertTrue(Color.red(two[0].getPixel(5, 5)) < 5)
        val framed = Post(photo).slides(PostSpec(PostShape.Portrait, Backdrop.White, 0.1f)).single(); assertEquals(1350, framed.height); assertEquals(Color.WHITE, framed.getPixel(3, 3)); assertEquals(Color.WHITE, framed.getPixel(540, 40)); assertNotEquals(Color.WHITE, framed.getPixel(540, 675))
        val blur = Post(photo).slides(PostSpec(PostShape.Story, Backdrop.Blur, 0.05f)).single(); assertEquals(255, Color.alpha(blur.getPixel(0, 0))); assertTrue(Color.red(blur.getPixel(1000, 60)) > Color.red(blur.getPixel(80, 60)))
        assertEquals(1, Post.suggested(0.75f)); assertEquals(2, Post.suggested(1.78f)); assertEquals(5, Post.suggested(4f))
    }

    private fun answer(tag: String = "v0.0.2", url: String = "https://github.com/Kono-o/shoegaze/releases/download/v0.0.2/shoegaze.apk", digest: String = "sha256:" + "a".repeat(64), extra: String = "") =
        """{"tag_name":"$tag","body":"## New\n- **More** [looks](https://x)","draft":false,"prerelease":false$extra,"assets":[{"name":"notes.txt","size":3,"browser_download_url":"x"},{"name":"shoegaze.apk","size":42,"digest":"$digest","browser_download_url":"$url"}]}"""
    private val home = "https://github.com/Kono-o/shoegaze/releases/download/"

    @Test fun `reads releases, and refuses ones it can't check`() {
        val r = releaseFrom(answer(), home)!!; assertEquals("0.0.2", r.version); assertEquals(42L, r.size); assertEquals("a".repeat(64), r.sha256)
        assertNull("somebody else's file", releaseFrom(answer(url = "https://evil.example/shoegaze.apk"), home)); assertNull("no digest", releaseFrom(answer(digest = ""), home))
        assertNull(releaseFrom("not json", home)); assertNull(releaseFrom("""{"message":"Not Found"}""", home))
        assertTrue(newer("0.0.2", "0.0.1")); assertTrue(newer("v0.10.0", "0.9.9")); assertTrue(newer("1.0", "0.9.9")); assertFalse(newer("0.0.1", "0.0.1")); assertFalse(newer("0.0.1", "0.0.2")); assertFalse(newer("junk", "0.0.1"))
    }

    @Test fun `zoom steps and turns suit the phone`() {
        assertEquals(listOf(0.6f, 1f, 2f, 5f), CameraRig.zoomStops(0.6f, 10f)); assertEquals(listOf(1f), CameraRig.zoomStops(1f, 1f)); assertEquals(listOf(1f, 2f), CameraRig.zoomStops(1f, 4f))
        assertEquals(270, uprightDegrees(android.view.Surface.ROTATION_90)); assertEquals("1/250", shutterText(4_000_000)); assertEquals("0.5s", shutterText(500_000_000)); assertEquals("1:05", clock(65f))
        val on = app.shoegaze.camera.Flash.On; assertTrue(on in CameraState(front = true).flashes); assertFalse(on in CameraState(front = true, mode = Mode.Video).flashes)
        assertFalse(Mode.Pano in CameraState(front = true).modes); assertFalse("no slow motion without the frames for it", Mode.Slow in CameraState().modes)
        assertEquals(1080 to 1440, Reel.sizeFor(0.75f)); assertEquals(1080 to 1920, Reel.sizeFor(9f / 16)); assertEquals(2160 to 3840, Reel.sizeFor(9f / 16, 2160)); assertEquals(0, Reel.sizeFor(0.45f).first % 16)
    }

    @Test fun `rows of photos end flush, and a short last row stays a normal size`() {
        val shapes = listOf(.75f, 1.5f, .75f, .56f, 1f, 3f, .75f); val r = app.shoegaze.ui.rows(shapes, 400f) { it }
        assertEquals(shapes, r.flatMap { it.shots })
        for (l in r.dropLast(1)) assertEquals(400f, l.shots.sumOf { (l.shape(it) * l.tall).toDouble() }.toFloat() + 4 * (l.shots.size - 1), 0.1f)
        assertTrue(r.last().tall <= 168f); assertEquals(1f, app.shoegaze.ui.round(1.2f), 1e-4f); assertEquals(0.25f, app.shoegaze.ui.round(0.245f), 1e-4f); assertEquals(100f, app.shoegaze.ui.round(90f), 1e-2f)
    }

    @Test fun `settings and stars are remembered`() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("t", 0); assertEquals(Settings(), Settings.from(p))
        val s = Settings(sound = false, raw = true, grid = Grid.Golden, updates = false, keys = Keys.Zoom, motion = true, zebra = true, peak = true, phone = true, size = VideoSize.Most, fps = 24, steady = false, small = true, accent = AccentChoice.Sky); s.store(p); assertEquals(s, Settings.from(p))
        val f = java.nio.file.Files.createTempFile("looks", ".json").toFile(); LookBook(f).apply { star("a"); star("b"); star("a") }; assertEquals(setOf("b"), LookBook(f).also { it.open() }.stars.value)
    }
}
