package app.shoegaze

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.shoegaze.camera.Abilities
import app.shoegaze.data.*
import app.shoegaze.engine.Recipe
import app.shoegaze.ui.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/** Draws the real screens on the JVM. Pictures land in app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private fun pic(n: String) = BitmapFactory.decodeStream(javaClass.getResourceAsStream("/pics/$n.jpg"))
    private val dir = Files.createTempDirectory("shots").toFile()
    private val looks = listOf("corner-shop-200", "neon-800t", "disposable", "party-2003", "newsprint-400", "instant-600", "holiday-2006", "first-light")
    private val shots = (1..8).map { i -> File(dir, "$i").mkdirs(); javaClass.getResourceAsStream("/pics/r$i.jpg")!!.use { s -> File(dir, "$i/thumb.webp").outputStream().use(s::copyTo) }
        Shot("$i", File(dir, "$i"), Recipe(looks[i - 1]), 0, 1) }
    private fun show(name: String, dark: Boolean = false, content: @Composable () -> Unit) { ui.setContent { ShoegazeTheme(dark, content) }; snap(name) }
    private fun snap(name: String) { ui.waitForIdle(); Thread.sleep(400); ui.waitForIdle(); ui.onRoot().captureRoboImage("build/screens/$name.png") }

    @Composable private fun Live(m: Modifier, scale: ContentScale = ContentScale.Crop) = Image(pic("live").asImageBitmap(), null, m, contentScale = scale)
    private val cam = CameraState(last = shots[1])

    private val can = Abilities(listOf(0.6f, 1f, 2f, 5f), 50..3200, 100_000L..1_000_000_000L, true, listOf(1, 5, 6, 2, 3), night = true, raw = true, light = true)
    private fun live(name: String, start: CameraState = cam.copy(can = can), dark: Boolean = false, meters: Meters = Meters(), a: (set: (CameraState) -> Unit) -> CameraActions = { CameraActions(set = it) }): () -> CameraState {
        var s by mutableStateOf(start)
        show(name, dark) { CameraScreen(testData, testData.looks, s, a { s = it }, meters, setOf("golden-hour", "party-2003")) { Live(it) } }
        return { s }
    }
    @Test fun camera() {
        var took = 0; val s = live("camera") { set -> CameraActions(set = set, shoot = { took++ }) }
        ui.onNodeWithText("Dreamy").assertIsSelected()
        ui.onNodeWithContentDescription("Take photo").performClick(); assertEquals(1, took)
        ui.onNodeWithContentDescription("Adjust look").performClick(); ui.onNodeWithContentDescription("Dreamy").assertIsDisplayed()
        ui.onNodeWithContentDescription("Dreamy").performTouchInput { swipeRight(left + 10, right - 10) }
        assertTrue("dragging Dreamy right should raise it", s().recipe.vibes.getValue("dream") > 0.3f)
        snap("camera-adjust")
    }
    @Test fun cameraGestures() {
        val aimed = mutableListOf<Boolean>(); val bursts = mutableListOf<Boolean>(); var zoom = 1f
        val s = live("camera-gestures") { set -> CameraActions(set = set, focus = { _, _, hold -> aimed += hold }, burst = { bursts += it }, zoom = { zoom = it }) }
        val finder = ui.onNodeWithContentDescription("Viewfinder"); val was = s().recipe.look
        finder.performTouchInput { swipeLeft() }; assertNotEquals("a swipe changes the film", was, s().recipe.look); finder.performTouchInput { swipeRight() }; assertEquals(was, s().recipe.look)
        finder.performTouchInput { swipe(center, topCenter + androidx.compose.ui.geometry.Offset(0f, 40f)) }; assertTrue("up is brighter", s().brightness > 0.5f)
        finder.performTouchInput { click(center) }; ui.mainClock.advanceTimeBy(400); finder.performTouchInput { longClick(center) }; assertEquals(listOf(false, true), aimed)
        finder.performTouchInput { pinch(center - androidx.compose.ui.geometry.Offset(40f, 0f), center - androidx.compose.ui.geometry.Offset(160f, 0f), center + androidx.compose.ui.geometry.Offset(40f, 0f), center + androidx.compose.ui.geometry.Offset(160f, 0f)) }; assertTrue(zoom > 1.5f)
        ui.onNodeWithContentDescription("Take photo").performTouchInput { longClick(durationMillis = 900) }; assertEquals(listOf(true, false), bursts)
    }
    @Test fun cameraPro() {
        val s = live("camera-pro-auto"); ui.onNodeWithContentDescription("Manual controls").performClick()
        ui.onNodeWithContentDescription("ISO").performTouchInput { swipeRight(centerX, right - 10) }; assertTrue(s().pro.iso!! > 200)
        ui.onNodeWithText("Shutter").performClick(); ui.onNodeWithContentDescription("Shutter").performTouchInput { swipeLeft(centerX, left + 60) }; assertTrue(s().pro.shutter!! < 10_000_000L)
        snap("camera-pro"); ui.onNode(hasTextExactly("Auto") and hasClickAction()).performClick(); assertNull(s().pro.shutter)
        ui.onNodeWithText("White").performClick(); ui.onNodeWithText("Cloudy").performClick(); assertEquals(6, s().pro.white)
    }
    @Test fun cameraTools() {
        val m = Meters().apply { tilt = 6f; tones = FloatArray(48) { kotlin.math.sin(it / 9f).coerceAtLeast(0f) }; tones!![47] = 0.9f }
        val s = live("camera-tools-off", meters = m); ui.onNodeWithContentDescription("Camera tools").performClick()
        for (t in listOf("Grid", "Level", "Histogram", "Double exposure", "RAW")) ui.onNodeWithText(t).performClick()
        assertEquals(Grid.Thirds, s().settings.grid); assertTrue(s().settings.level && s().settings.tones && s().settings.raw); assertEquals(Twice.First, s().twice); snap("camera-tools")
    }
    @Test fun cameraVideo() {
        val s = live("camera-video-ready"); ui.onNodeWithText("Video").performClick(); assertTrue(s().video); ui.onNodeWithContentDescription("Start recording").assertIsDisplayed()
    }
    @Test fun cameraRecording() { live("camera-recording", cam.copy(can = can, video = true, recording = true, recipe = Recipe("party-2003")), meters = Meters().apply { seconds = 72 }); ui.onNodeWithText("1:12").assertIsDisplayed(); ui.onNodeWithContentDescription("Stop recording").assertIsDisplayed() }
    @Test fun cameraCode() { var used = ""; live("camera-code", cam.copy(can = can, found = Found("Open example.com", "https://example.com"))) { CameraActions(set = it, code = { f -> used = f.text }) }; ui.onNodeWithText("Open example.com").performClick(); assertEquals("https://example.com", used) }
    @Test fun cameraDark() { live("camera-dark", cam.copy(can = can, recipe = Recipe("party-2003"), settings = Settings(grid = Grid.Thirds), shape = Shape.Square), true) }
    @Test fun cameraNoPermission() { live("camera-permission", cam.copy(permitted = false)) }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") fun cameraSmall() { live("camera-small"); ui.onNodeWithContentDescription("Take photo").assertIsDisplayed(); ui.onNodeWithContentDescription("Camera tools").performClick(); snap("camera-small-tools") }
    @Test fun settings() {
        var s by mutableStateOf(Settings()); show("settings") { SettingsScreen(s, "0.0.1", false, SettingsActions(set = { s = it })) }
        ui.onNodeWithText("Shutter sound").performClick(); assertFalse(s.sound); ui.onNodeWithText("Look for updates when Shoegaze opens").performScrollTo().performClick(); assertFalse(s.updates); snap("settings-end")
    }
    @Test fun post() {
        var got: PostSpec? = null; show("post") { PostScreen(Post(pic("live")), false, PostActions(save = { got = it }, instagram = {})) }
        ui.onNodeWithText("Save").performClick(); assertEquals(PostShape.Whole, got!!.shape)
        ui.onNodeWithText("4:5").performClick(); ui.onNodeWithContentDescription("Cream").performClick(); snap("post-cream"); ui.onNodeWithContentDescription("Blurred photo").performClick(); snap("post-blur")
        ui.onNodeWithText("3").performScrollTo().performClick(); ui.onNodeWithContentDescription("Fill the frame").performScrollTo().performClick(); snap("post-slides"); ui.onNodeWithText("Instagram").assertIsDisplayed(); ui.onNodeWithText("Save").performClick(); assertEquals(3, got!!.slides)
    }
    private val release = Release("0.0.2", "## What's new\n\n- Twelve new looks\n- **Faster** exports", "", 5_400_000, "")
    @Test fun updateOffer() {
        var went = false; show("update") { UpdatePrompt(UpdateStep.Offer(release), UpdateActions(go = { went = true })) }
        ui.onNodeWithText("Faster exports", substring = true).assertExists(); ui.onNodeWithText("Update").performClick(); assertTrue(went)
        ui.onNode(isDialog()).captureRoboImage("build/screens/update.png")
    }
    @Test fun updateFetching() { show("update-fetching") { UpdatePrompt(UpdateStep.Fetching(release, 0.42f), UpdateActions()) }; ui.onNodeWithText("42%").assertExists() }
    @Test fun lookCard() { val l = testData.look("golden-hour")!!; show("look-card") { LookCard(l, app.shoegaze.engine.LookCode.encode(l), {}) {} }; ui.onNode(isDialog()).captureRoboImage("build/screens/look-card.png") }
    @Test fun roll() {
        var opened = ""; show("roll") { RollScreen(testData, shots, setOf("3"), true, RollActions(open = { opened = it.id })) }
        ui.onAllNodesWithContentDescription("Photo on", substring = true)[0].performClick(); assertEquals("1", opened)
        ui.onAllNodesWithContentDescription("Photo on", substring = true)[1].performTouchInput { longClick() }; snap("roll-picked")
        ui.onNodeWithText("Copy edits").assertIsDisplayed()
    }
    @Test fun rollEmpty() = show("roll-empty") { RollScreen(testData, emptyList(), emptySet(), false, RollActions()) }

    private fun editor(name: String, tab: String, start: Recipe = Recipe("shoegaze"), dark: Boolean = false): Edit {
        val e = Edit(testData, start, 0.75f, mapOf("exposure" to 0.4f, "temp" to -0.1f))
        show("edit-$name", dark) { EditScreen(e, testData.looks, false, EditActions(), { Live(it, ContentScale.Fit) }, tab, listOf(app.shoegaze.data.LutInfo("a", "Teal Night"), app.shoegaze.data.LutInfo("b", "Kitchen sink 709"))) }
        return e
    }
    @Test fun editLooks() { val e = editor("looks", "looks"); ui.onNodeWithText("Tide Pool").performClick(); assertEquals("tide-pool", e.recipe.look); ui.onNodeWithContentDescription("Undo").performClick(); assertEquals("shoegaze", e.recipe.look) }
    @Test fun editLight() {
        val e = editor("light", "light", Recipe("shoegaze", params = mapOf("shadows" to listOf(.4f), "highlights" to listOf(-.6f))))
        ui.onNodeWithContentDescription("Contrast").performTouchInput { swipeRight(left + 10, centerX) }; assertTrue(e.list("contrast")[0] > 0.2f)
        ui.onNodeWithContentDescription("Contrast").performTouchInput { doubleClick() }; assertEquals(0f, e.list("contrast")[0])
    }
    @Test fun editCurve() {
        val e = editor("curve", "curve")
        ui.onNodeWithContentDescription("Tone curve").performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, -60f)); up() }
        assertEquals(3, e.recipe.curves!![0].size); assertTrue(e.recipe.curves!![0][1].y > .55f); snap("edit-curve")
    }
    @Test fun editHeal() {
        val e = editor("heal-empty", "heal"); val pad = ui.onNodeWithContentDescription("Tap a spot to fix it")
        pad.performTouchInput { click(center) }; assertEquals(1, e.heals.size); assertEquals(.5f, e.heals[0].x, .01f); val from = e.heals[0].fromX
        pad.performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 150f)) }; assertTrue("dragging moves the spot", e.heals[0].y > .55f); assertEquals(from, e.heals[0].fromX, .01f)
        ui.onNodeWithContentDescription("Size").performTouchInput { swipeRight(centerX, centerX + 200) }; assertTrue(e.heals[0].r > .03f); snap("edit-heal")
        ui.onNodeWithText("Remove spot").performClick(); assertEquals(0, e.heals.size)
    }
    @Test fun editBrush() {
        val e = editor("brush-empty", "areas"); ui.onNodeWithText("Add brush").performClick()
        ui.onNodeWithContentDescription("Paint the area").performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(200f, 120f)) }
        assertEquals(1, e.recipe.strokes.size); assertTrue(e.recipe.strokes[0].pts.size >= 4); snap("edit-brush")
        ui.onNodeWithContentDescription("Undo").performClick(); assertEquals(0, e.recipe.strokes.size)
    }
    @Test fun editDarkroom() { editor("darkroom", "darkroom") }
    @Test fun editFilm() { val e = editor("film", "film"); ui.onNodeWithText("8 mm").performClick(); assertEquals(3.4f, e.list("grain_size")[0]); snap("edit-film") }
    @Test fun editMix() { editor("mix", "mix") }
    @Test fun editGrade() { val e = editor("grade", "grade", dark = true); ui.onNodeWithContentDescription("Shadows colour wheel").performTouchInput { down(center); moveTo(centerRight - androidx.compose.ui.geometry.Offset(30f, 0f)); up() }; assertTrue(e.list("grade")[1] > .5f); snap("edit-grade") }
    @Test fun editDigicam() { editor("digicam", "digicam", Recipe("party-2003")) }
    @Test fun editEffects() { editor("effects", "effects") }
    @Test fun editCrop() { val e = editor("crop", "crop"); ui.onNodeWithText("1:1").performClick(); assertEquals(.75f, e.list("crop")[3], 1e-3f); snap("edit-crop") }
    @Test fun editAreas() { val e = editor("areas-empty", "areas"); ui.onNodeWithText("Add spot").performClick(); assertEquals(2f, e.list("mask")[0]); snap("edit-areas") }
    @Test fun editLuts() { val e = editor("luts", "luts"); ui.onNodeWithText("Teal Night").performClick(); assertEquals("a", e.recipe.lut); snap("edit-luts") }
    @Test fun editFocus() {
        val e = editor("focus", "focus", Recipe("portrait-swirl")); val x = e.list("blur_x")[0]
        ui.onNodeWithContentDescription("Move the sharp area").performTouchInput { swipeRight(centerX, centerX + 200) }; assertTrue(e.list("blur_x")[0] > x + .05f); snap("edit-focus")
    }
    @Test fun editFilters() { val e = editor("filters", "filters", Recipe("riso-print")); ui.onNodeWithContentDescription("Colour pair 3").performScrollTo().performClick(); assertEquals(1f, e.list("duo_light")[0]); snap("edit-filters") }
    @Test fun editChannels() { editor("channels", "mix"); ui.onNodeWithText("By channel").performClick(); snap("edit-channels") }
    @Test fun autoCorrectAddsToTheLook() { val e = editor("auto", "light"); val was = e.list("exposure")[0]; ui.onNodeWithText("Auto correct").performClick(); assertEquals(was + .4f, e.list("exposure")[0], 1e-4f); ui.onNodeWithContentDescription("Undo").performClick(); assertEquals(was, e.list("exposure")[0]) }
}
