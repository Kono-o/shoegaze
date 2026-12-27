package app.shoegaze

import android.graphics.Bitmap
import android.graphics.Color
import app.shoegaze.camera.CameraRig
import app.shoegaze.camera.uprightDegrees
import app.shoegaze.data.*
import app.shoegaze.engine.*
import app.shoegaze.ui.*
import com.google.zxing.RGBLuminanceSource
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
    private fun near(a: List<Float>, b: List<Float>, by: Float = 1e-4f) { assertEquals(a.size, b.size); a.zip(b).forEachIndexed { i, (x, y) -> assertEquals("item $i", x, y, by) } }

    @Test fun `the brush paints where it went, softly, and rubs out`() {
        val b = BrushRaster(); val line = Stroke(1, 0.1f, false, listOf(0.2f, 0.5f, 0.8f, 0.5f))
        fun at(buf: java.nio.ByteBuffer, x: Float, y: Float, c: Int) = buf.get(((y * b.h).toInt() * b.w + (x * b.w).toInt()) * 4 + c).toInt() and 255
        val one = b.draw(listOf(line), 0.75f)
        assertEquals(384, b.w); assertEquals(512, b.h)
        assertEquals(255, at(one, 0.5f, 0.5f, 1)); assertEquals("other areas stay clean", 0, at(one, 0.5f, 0.5f, 0)); assertEquals(0, at(one, 0.5f, 0.7f, 1))
        assertTrue(at(one, 0.5f, 0.5f + 0.085f * 0.75f, 1) in 1..254)
        val two = b.draw(listOf(line, Stroke(1, 0.1f, true, listOf(0.5f, 0.5f))), 0.75f)
        assertEquals(0, at(two, 0.5f, 0.5f, 1)); assertEquals(255, at(two, 0.25f, 0.5f, 1))
        assertEquals("undo brings it back", 255, at(b.draw(listOf(line), 0.75f), 0.5f, 0.5f, 1))
    }

    @Test fun `strokes survive being saved`() {
        val r = Recipe(strokes = listOf(Stroke(2, 0.05f, true, listOf(0.1f, 0.2f, 0.3f, 0.4f))))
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
        val flat = Frame(Geometry.FULL, 0f, 1.5f).toPicture(0.3f, 0.4f); near(listOf(0.3f, 0.4f), listOf(flat.first, flat.second))
        for (kind in 1..2) { val m = listOf(kind.toFloat(), 0.3f, 0.4f, 0.2f, 0.6f) + List(9) { 0f }; val c = listOf(0.2f, 0.1f, 0.5f, 0.7f); near(m, Geometry.fromView(Geometry.toView(m, c), c)) }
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
        assertEquals(270, uprightDegrees(android.view.Surface.ROTATION_90)); assertEquals("1/250", shutterText(4_000_000)); assertEquals("0.5 s", shutterText(500_000_000)); assertEquals("1:05", clock(65))
        val front = CameraState(front = true); assertEquals(app.shoegaze.camera.Flash.On, front.nextFlash().flash); assertEquals(app.shoegaze.camera.Flash.Off, front.copy(video = true).nextFlash().flash)
    }

    @Test fun `settings and stars are remembered`() {
        val p = RuntimeEnvironment.getApplication().getSharedPreferences("t", 0); assertEquals(Settings(), Settings.from(p))
        val s = Settings(sound = false, raw = true, grid = Grid.Golden, updates = false); s.store(p); assertEquals(s, Settings.from(p))
        val f = java.nio.file.Files.createTempFile("looks", ".json").toFile(); LookBook(f).apply { star("a"); star("b"); star("a") }; assertEquals(setOf("b"), LookBook(f).also { it.open() }.stars.value)
    }
}
