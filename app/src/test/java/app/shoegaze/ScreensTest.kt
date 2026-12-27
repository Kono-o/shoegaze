package app.shoegaze

import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.shoegaze.data.Shot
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

    @Test fun camera() {
        var recipe = Recipe("shoegaze"); var took = 0
        show("camera") { CameraScreen(testData, testData.looks, cam.copy(recipe = recipe), CameraActions(recipe = { recipe = it }, shoot = { took++ })) { Live(it) } }
        ui.onNodeWithText("Dreamy").assertIsSelected()
        ui.onNodeWithContentDescription("Take photo").performClick(); assertEquals(1, took)
        ui.onNodeWithContentDescription("Adjust look").performClick(); ui.onNodeWithContentDescription("Dreamy").assertIsDisplayed()
        ui.onNodeWithContentDescription("Dreamy").performTouchInput { swipeRight(left + 10, right - 10) }
        assertTrue("dragging Dreamy right should raise it", recipe.vibes.getValue("dream") > 0.3f)
        snap("camera-adjust")
    }
    @Test fun cameraDark() = show("camera-dark", true) { CameraScreen(testData, testData.looks, cam.copy(recipe = Recipe("party-2003"), grid = true, shape = Shape.Square), CameraActions()) { Live(it) } }
    @Test fun cameraNoPermission() = show("camera-permission") { CameraScreen(testData, testData.looks, cam.copy(permitted = false), CameraActions()) { Live(it) } }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") fun cameraSmall() = show("camera-small") { CameraScreen(testData, testData.looks, cam, CameraActions()) { Live(it) } }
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
