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
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Shape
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
        Shot("$i", File(dir, "$i"), Recipe(looks[i - 1]), 1_766_860_000_000L, 1) }
    private fun show(name: String, accent: AccentChoice = AccentChoice.Lime, content: @Composable () -> Unit) { ui.setContent { ShoegazeTheme(accent, content) }; snap(name) }
    private fun snap(name: String) { ui.waitForIdle(); Thread.sleep(300); ui.waitForIdle(); ui.onRoot().captureRoboImage("build/screens/$name.png") }
    private fun dialog(name: String) = ui.onNode(isDialog()).captureRoboImage("build/screens/$name.png")
    private fun tap(label: String) = ui.onNodeWithContentDescription(label).performClick()
    private fun cell(label: String) = ui.onNode(hasContentDescription(label) and isSelectable()).let { runCatching { it.performScrollTo() }; it.performClick() }
    /** Brings something in a long strip into view, as a thumb would. */
    private fun reveal(label: String): SemanticsNodeInteraction {
        val strips = ui.onAllNodes(hasScrollToNodeAction())
        for (i in strips.fetchSemanticsNodes().indices) if (runCatching { strips[i].performScrollToNode(hasText(label)) }.isSuccess) break
        return ui.onNodeWithText(label)
    }
    private fun ruler(label: String) = ui.onNode(hasContentDescription(label) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress))
    private val said = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.StateDescription)

    @Composable private fun Live(m: Modifier, scale: ContentScale = ContentScale.Crop) = Image(pic("live").asImageBitmap(), null, m, contentScale = scale)
    private val cam = CameraState(last = shots[1])

    private val can = Abilities(listOf(0.6f, 1f, 2f, 5f), 50..3200, 100_000L..1_000_000_000L, true, listOf(1, 5, 6, 2, 3), night = true, raw = true, light = true, slow = 120, rates = listOf(24, 30, 60), steady = true, phone = true)
    private fun live(name: String, start: CameraState = cam.copy(can = can), accent: AccentChoice = AccentChoice.Lime, meters: Meters = Meters(), a: (set: (CameraState) -> Unit) -> CameraActions = { CameraActions(set = it) }): () -> CameraState {
        var s by mutableStateOf(start); var choosing by mutableStateOf(false)
        show(name, accent) { CameraScreen(testData, testData.looks, s, a { s = it }, meters, setOf("golden-hour", "party-2003"), choosing, { choosing = it }) { Live(it) } }
        return { s }
    }
    @Test fun camera() {
        var took = 0; val s = live("camera") { set -> CameraActions(set = set, shoot = { took++ }) }
        tap("Take photo"); assertEquals(1, took)
        tap("Adjust look"); cell("Dreamy"); ruler("Dreamy").performTouchInput { swipeLeft(centerX, left + 10) }
        assertTrue("dragging the scale left raises it", s().recipe.vibes.getValue("dream") > 0.2f); snap("camera-adjust")
        ruler("Dreamy").performTouchInput { doubleClick() }; assertEquals(0f, s().recipe.vibes.getValue("dream"))
    }
    @Test fun cameraPicker() {
        val s = live("camera-picker-shut"); ui.onAllNodesWithText("Shoegaze")[0].performClick(); snap("picker"); val was = s().recipe.look
        reveal("Instant").performClick(); snap("picker-instant"); assertEquals("instant", testData.look(s().recipe.look)!!.cat); assertNotEquals(was, s().recipe.look)
        reveal("Digicam").performClick(); snap("picker-digicam"); reveal("Cinema").performClick(); snap("picker-cinema"); reveal("Terrible cameras").performClick(); snap("picker-toy")
        reveal("Colour film").performClick(); snap("picker-colour"); ui.onNode(hasContentDescription("Use ", substring = true) and hasClickAction() and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button)).performClick(); ui.waitForIdle(); ui.onNodeWithContentDescription("Take photo").assertIsDisplayed()
    }
    @Test fun cameraGestures() {
        val aimed = mutableListOf<Boolean>(); val bursts = mutableListOf<Boolean>(); var zoom = 1f
        val s = live("camera-gestures") { set -> CameraActions(set = set, focus = { _, _, hold -> aimed += hold }, burst = { bursts += it }, zoom = { zoom = it }) }
        val finder = ui.onNodeWithContentDescription("Viewfinder"); val was = s().recipe.look; val up = androidx.compose.ui.geometry.Offset(0f, -180f)
        finder.performTouchInput { swipe(center - up, center - up - androidx.compose.ui.geometry.Offset(400f, 0f)) }; assertNotEquals("a swipe changes the film", was, s().recipe.look); finder.performTouchInput { swipe(center - up, center - up + androidx.compose.ui.geometry.Offset(400f, 0f)) }; assertEquals(was, s().recipe.look)
        finder.performTouchInput { swipe(center, center + up) }; assertTrue("up is brighter", s().brightness > 0.3f); snap("camera-brightness")
        finder.performTouchInput { click(center) }; ui.mainClock.advanceTimeBy(400); finder.performTouchInput { longClick(center) }; assertEquals(listOf(false, true), aimed)
        finder.performTouchInput { pinch(center - androidx.compose.ui.geometry.Offset(40f, 0f), center - androidx.compose.ui.geometry.Offset(160f, 0f), center + androidx.compose.ui.geometry.Offset(40f, 0f), center + androidx.compose.ui.geometry.Offset(160f, 0f)) }; assertTrue(zoom > 1.5f)
        ui.onNodeWithContentDescription("Take photo").performTouchInput { longClick(durationMillis = 900) }; assertEquals(listOf(true, false), bursts)
    }
    @Test fun cameraManual() {
        val s = live("camera-manual-shut"); tap("Manual controls")
        cell("ISO"); ruler("ISO").performTouchInput { swipeLeft(centerX, left + 60) }; assertTrue(s().pro.iso!! > 200)
        cell("Speed"); ruler("Speed").performTouchInput { swipeRight(centerX, centerX + 200) }; assertTrue(s().pro.shutter!! < 10_000_000L)
        snap("camera-manual"); tap("Speed back to automatic"); assertNull(s().pro.shutter)
        cell("White"); ui.onNodeWithText("Cloudy").performClick(); assertEquals(6, s().pro.white); snap("camera-white")
    }
    @Test fun cameraTools() {
        val m = Meters().apply { tilt = 6f; tones = FloatArray(48) { kotlin.math.sin(it / 9f).coerceAtLeast(0f) }; tones!![47] = 0.9f }
        val s = live("camera-tools-off", meters = m); tap("Camera tools")
        for (t in listOf("Grid", "Level", "Histogram", "RAW file")) tap(t)
        snap("camera-tools"); tap("Double exp.")
        assertEquals(Grid.Thirds, s().settings.grid); assertTrue(s().settings.level && s().settings.tones && s().settings.raw); assertEquals(Twice.First, s().twice); snap("camera-tools-on")
    }
    @Test fun cameraShapes() {
        val s = live("camera-shape-shut"); tap("Photo shape 3:4"); snap("camera-shapes"); ui.onNodeWithText("1:1").performClick(); assertEquals(Shape.Square, s().shape); snap("camera-square")
        tap("Photo shape 1:1"); ui.onNodeWithText("9:16").performClick(); snap("camera-tall"); tap("Photo shape 9:16"); ui.onNodeWithText("Full").performClick(); snap("camera-full"); tap("Photo shape Full"); reveal("24:65").performClick(); snap("camera-wide")
    }
    @Test fun cameraModes() {
        val s = live("camera-modes"); ui.onNodeWithText("Video").performClick(); assertEquals(Mode.Video, s().mode); ui.onNodeWithContentDescription("Start recording").assertIsDisplayed(); tap("Camera tools"); snap("camera-video")
        for (m in listOf(Mode.Slow, Mode.Lapse, Mode.Pano)) { reveal(m.label).performClick(); assertEquals(m, s().mode) }; snap("camera-panorama")
        reveal("Portrait").performClick(); tap("Adjust look"); cell("Blur"); ruler("Blur").performTouchInput { swipeLeft(centerX, left + 60) }; assertTrue(s().depth > 0.6f); snap("camera-portrait")
    }
    @Test fun cameraRecording() {
        var paused = 0; live("camera-recording", cam.copy(can = can, mode = Mode.Video, recording = true, recipe = Recipe("party-2003"), shape = Shape.Tall), meters = Meters().apply { seconds = 72f }) { CameraActions(set = it, pause = { paused++ }) }
        ui.onNodeWithText("1:12").assertIsDisplayed(); ui.onNodeWithContentDescription("Stop recording").assertIsDisplayed(); tap("Pause recording"); assertEquals(1, paused); ui.onNodeWithContentDescription("Take a photo while recording").assertIsDisplayed()
    }
    @Test fun cameraSweeping() { live("camera-sweeping", cam.copy(can = can, mode = Mode.Pano, sweeping = true), meters = Meters().apply { swept = 0.4f; hint = app.shoegaze.camera.Sweep.Hint.Slower }); ui.onNodeWithText("Slower").assertIsDisplayed() }
    @Test fun cameraCode() { var used = ""; live("camera-code", cam.copy(can = can, found = Found("Open example.com", "https://example.com"))) { CameraActions(set = it, code = { f -> used = f.text }) }; ui.onNodeWithText("Open example.com").performClick(); assertEquals("https://example.com", used) }
    @Test fun cameraCounting() { live("camera-counting", cam.copy(can = can, counting = 3, timer = 3), AccentChoice.Orange, Meters().apply { turn = 90 }) }
    @Test fun cameraNoPermission() { live("camera-permission", cam.copy(permitted = false)) }
    @Test fun cameraTrouble() { live("camera-trouble", cam.copy(can = can, trouble = "Another app is using the camera. Close it and the picture will come back.")) }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") fun cameraSmall() { live("camera-small"); ui.onNodeWithContentDescription("Take photo").assertIsDisplayed(); tap("Camera tools"); snap("camera-small-tools") }
    @Test @Config(qualifiers = "w360dp-h740dp-420dpi") fun cameraBigText() { ui.activity.resources.configuration.fontScale = 1.3f; live("camera-big-text"); ui.onNodeWithContentDescription("Take photo").assertIsDisplayed() }
    @Test fun settings() {
        var s by mutableStateOf(Settings()); show("settings") { SettingsScreen(s, "0.0.1", can, SettingsActions(set = { s = it })) }
        ui.onNodeWithText("Shutter sound").performScrollTo().performClick(); assertFalse(s.sound); ui.onNodeWithContentDescription("Pink").performScrollTo().performClick(); assertEquals(AccentChoice.Pink, s.accent); snap("settings-mid"); ui.onNodeWithText("Look for updates when Shoegaze opens").performScrollTo().performClick(); assertFalse(s.updates); snap("settings-end")
    }
    @Test fun post() {
        var got: PostSpec? = null; show("post") { PostScreen(Post(pic("live")), false, PostActions(save = { got = it }, instagram = {})) }
        ui.onNodeWithText("Save").performClick(); assertEquals(PostShape.Whole, got!!.shape)
        ui.onNodeWithText("4:5").performClick(); tap("Cream"); snap("post-cream"); tap("Blurred photo"); snap("post-blur")
        cell("Slides"); ui.onNodeWithText("3").performClick(); tap("Fill the frame"); snap("post-slides"); ui.onNodeWithText("Instagram").assertIsDisplayed(); ui.onNodeWithText("Save").performClick(); assertEquals(3, got!!.slides)
    }
    private val release = Release("0.0.2", "## What's new\n\n- Twelve new looks\n- **Faster** exports", "", 5_400_000, "")
    @Test fun updateOffer() {
        var went = false; show("update") { UpdatePrompt(UpdateStep.Offer(release), UpdateActions(go = { went = true })) }
        ui.onNodeWithText("Faster exports", substring = true).assertExists(); ui.onNodeWithText("Update").performClick(); assertTrue(went); dialog("update")
    }
    @Test fun updateFetching() { show("update-fetching") { UpdatePrompt(UpdateStep.Fetching(release, 0.42f), UpdateActions()) }; ui.onNodeWithText("42%").assertExists() }
    @Test fun lookCard() { val l = testData.look("golden-hour")!!; show("look-card") { LookCard(l, app.shoegaze.engine.LookCode.encode(l), {}) {} }; dialog("look-card") }
    @Test fun roll() {
        var opened = ""; val mixed = shots.mapIndexed { i, s -> s.copy(film = if (i == 3) "content://x" else null, starred = i == 1, hasMotion = i == 4, takenAt = System.currentTimeMillis() - i / 3 * 86_400_000L * 2) }; var pile by mutableStateOf(Pile.All)
        show("roll") { RollScreen(testData, mixed, setOf("3"), true, RollActions(open = { opened = it.id }), pile) { pile = it } }
        ui.onAllNodesWithContentDescription("Photo on", substring = true)[0].performClick(); assertEquals("1", opened)
        ui.onAllNodesWithContentDescription("Photo on", substring = true)[1].performTouchInput { longClick() }; ui.onNodeWithText("Copy edits").assertIsDisplayed(); snap("roll-picked"); tap("Clear selection")
        ui.onNodeWithText("Videos").performClick(); ui.waitForIdle(); ui.onAllNodesWithContentDescription("Photo on", substring = true).assertCountEquals(0); ui.onNodeWithContentDescription("Video").assertIsDisplayed()
    }
    @Test fun rollEmpty() = show("roll-empty") { RollScreen(testData, emptyList(), emptySet(), false, RollActions()) }
    @Test fun viewer() {
        var edited = ""; var gone = ""; var on by mutableStateOf(shots); show("viewer") { ViewScreen(testData, on, "2", emptySet(), ViewActions(edit = { edited = it.id }, delete = { id -> gone = id; on = on.filter { it.id != id } }, star = { id -> on = on.map { if (it.id == id) it.copy(starred = !it.starred) else it } })) }
        ui.onNodeWithText("Edit").performClick(); assertEquals("2", edited); tap("Star"); assertTrue(on[1].starred)
        ui.onRoot().performTouchInput { swipeLeft() }; ui.waitForIdle(); ui.onNodeWithText("Delete").performClick(); dialog("viewer-delete"); ui.onAllNodesWithText("Delete").onLast().performClick(); assertEquals("3", gone)
    }
    @Test fun facts() {
        show("facts") { FactsCard(testData, shots[1], ViewActions(), Facts(listOf("12 MP", "JPG", "4.2 MB", "Motion"), listOf("Aperture" to "ƒ/1.8", "Speed" to "1/100", "ISO" to "80"), "Google Pixel 9", "24 mm lens", 51.5072 to -0.1276)) {} }; dialog("facts")
    }

    private fun editor(name: String, tab: String, start: Recipe = Recipe("shoegaze")): Edit {
        val e = Edit(testData, start, 0.75f, mapOf("exposure" to 0.4f, "temp" to -0.1f), Patch.of(pic("live")))
        show("edit-$name") { EditScreen(e, testData.looks, false, EditActions(), { Live(it, ContentScale.Fit) }, tab, listOf(app.shoegaze.data.LutInfo("a", "Teal Night"), app.shoegaze.data.LutInfo("b", "Kitchen sink 709"))) }
        return e
    }
    private fun off(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)
    @Test fun editLooks() { val e = editor("looks", "looks"); tap("Tide Pool"); assertEquals("tide-pool", e.recipe.look); tap("Undo"); assertEquals("shoegaze", e.recipe.look); cell("Strength"); ruler("Strength").performTouchInput { swipeRight(centerX, centerX + 300) }; assertTrue(e.recipe.strength < 0.9f); snap("edit-looks-strength"); tap("More for this look"); dialog("edit-looks-more") }
    @Test fun editLight() {
        val e = editor("light", "light", Recipe("shoegaze", params = mapOf("shadows" to listOf(.4f), "highlights" to listOf(-.6f)))); cell("Contrast")
        ruler("Contrast").performTouchInput { swipeLeft(centerX, left + 40) }; assertTrue(e.list("contrast")[0] > 0.2f); snap("edit-light")
        ruler("Contrast").performTouchInput { doubleClick() }; assertEquals(e.rest(testData.byId.getValue("contrast")), e.list("contrast")[0]); ui.onNodeWithText("Reset").performClick(); assertTrue(e.recipe.params.isEmpty())
    }
    @Test fun editSections() { editor("sections", "looks"); for (s in Section.entries) { ui.onAllNodesWithText(s.label).onLast().performClick(); ui.waitForIdle() }; snap("edit-last-section") }
    @Test fun editCurve() {
        val e = editor("curve", "curve")
        ui.onNodeWithContentDescription("Tone curve").performTouchInput { down(center); moveBy(off(0f, -60f)); up() }
        assertEquals(3, e.recipe.curves!![0].size); assertTrue(e.recipe.curves!![0][1].y > .55f); snap("edit-curve")
    }
    @Test fun editHeal() {
        val e = editor("heal-empty", "heal"); val pad = ui.onNodeWithContentDescription("Tap a spot to fix it")
        pad.performTouchInput { click(center) }; assertEquals(1, e.heals.size); assertEquals(.5f, e.heals[0].x, .01f)
        pad.performTouchInput { swipe(center, center + off(0f, 150f)) }; assertTrue("dragging moves the spot", e.heals[0].y > .55f)
        ruler("Size").performTouchInput { swipeLeft(centerX, centerX - 200) }; assertTrue(e.heals[0].r > .03f); snap("edit-heal")
        ui.onNodeWithText("Remove").performClick(); assertEquals(0, e.heals.size)
    }
    @Test fun editTouch() {
        val e = editor("smooth-empty", Touch.Smooth.name); ui.onNodeWithContentDescription("Paint").performTouchInput { swipe(center, center + off(200f, 120f)) }
        assertEquals(1, e.recipe.strokes.size); assertTrue(e.recipe.strokes[0].pts.size >= 4); assertEquals(Touch.Smooth, Touch.of(e.area(0))!!.first); snap("edit-smooth")
        ruler("Strength").performTouchInput { swipeLeft(centerX, left + 40) }; assertTrue(e.area(0)[18] > 0.75f)
        ui.onNodeWithText("Teeth").performScrollTo().performClick(); ui.onNodeWithContentDescription("Paint").performTouchInput { swipe(center, center + off(60f, 0f)) }; assertEquals(listOf(0, 1), e.areas); assertEquals(1, e.recipe.strokes.last().area)
        tap("Undo"); assertEquals(1, e.recipe.strokes.size); assertEquals(listOf(0), e.areas)
    }
    @Test fun editAreas() {
        val e = editor("areas-empty", "areas"); tap("Add spot area"); assertEquals(2f, e.area(0)[0]); cell("Exposure"); ruler("Exposure").performTouchInput { swipeLeft(centerX, left + 40) }; assertTrue(e.area(0)[8] > .5f); snap("edit-areas")
        ui.onNodeWithText("Touch up").performClick(); ui.onNodeWithText("Take away").performClick(); ui.onNodeWithContentDescription("Erase").performTouchInput { swipe(center, center + off(150f, 0f)) }; assertTrue(e.recipe.strokes.single().let { it.over && it.erase }); assertEquals(1f, e.area(0)[7]); snap("edit-areas-touch"); ui.onNodeWithText("Done").performClick()
        tap("Add an area"); snap("edit-areas-add"); tap("Add colour area"); assertEquals(4f, e.area(1)[0]); ui.onNodeWithContentDescription("Tap a colour").performTouchInput { click(center + off(100f, 200f)) }; assertTrue((1..3).any { e.area(1)[it] > 0f }); snap("edit-areas-colour")
        tap("Remove this area"); assertEquals(listOf(0), e.areas)
    }
    @Test fun editZoomed() {
        editor("zoom-out", "light"); val c = ui.onRoot(); c.performTouchInput { val m = center - off(0f, 300f); pinch(m - off(40f, 0f), m - off(200f, 0f), m + off(40f, 0f), m + off(200f, 0f)) }; snap("edit-zoomed")
    }
    @Test fun editDarkroom() { editor("darkroom", "darkroom") }
    @Test fun editFilm() { val e = editor("film", "film"); ui.onNodeWithText("8 mm").performScrollTo().performClick(); assertEquals(3.4f, e.list("grain_size")[0]); snap("edit-film") }
    @Test fun editMix() { val e = editor("mix", "mix"); tap("Blue"); cell("Saturation"); ruler("Saturation").performTouchInput { swipeLeft(centerX, left + 40) }; assertTrue(e.list("hsl")[5 * 3 + 1] > .2f); snap("edit-mix"); ui.onNodeWithText("Channels").performClick(); snap("edit-channels") }
    @Test fun editGrade() { val e = editor("grade", "grade"); ui.onNodeWithContentDescription("Shadows colour wheel").performTouchInput { down(center); moveTo(centerRight - off(30f, 0f)); up() }; assertTrue(e.list("grade")[1] > .5f); snap("edit-grade") }
    @Test fun editDigicam() { editor("digicam", "digicam", Recipe("party-2003")) }
    @Test fun editEffects() { editor("effects", "effects") }
    @Test fun editCrop() { val e = editor("crop", "crop"); ui.onNodeWithText("1:1").performClick(); assertEquals(.75f, e.list("crop")[3], 1e-3f); snap("edit-crop") }
    @Test fun editLuts() { val e = editor("luts", "luts"); ui.onNodeWithText("Teal Night").performClick(); assertEquals("a", e.recipe.lut); snap("edit-luts") }
    @Test fun editFocus() {
        val e = editor("focus", "focus", Recipe("portrait-swirl")); val x = e.list("blur_x")[0]
        ui.onNodeWithContentDescription("Move the sharp area").performTouchInput { swipeRight(centerX, centerX + 200) }; assertTrue(e.list("blur_x")[0] > x + .05f); snap("edit-focus")
    }
    @Test fun editFilters() { val e = editor("filters", "filters", Recipe("riso-print")); ui.onNodeWithContentDescription("Colour pair 3").performScrollTo().performClick(); assertEquals(1f, e.list("duo_light")[0]); snap("edit-filters") }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") fun editSmall() { editor("small", "light"); ui.onNodeWithText("Save").assertIsDisplayed(); ui.onNodeWithText("Crop").assertIsDisplayed() }
    @Test fun autoCorrectAddsToTheLook() { val e = editor("auto", "light"); val was = e.list("exposure")[0]; ui.onNodeWithText("Auto").performClick(); assertEquals(was + .4f, e.list("exposure")[0], 1e-4f); tap("Undo"); assertEquals(was, e.list("exposure")[0]) }
}
