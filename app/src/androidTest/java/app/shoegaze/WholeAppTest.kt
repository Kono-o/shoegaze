package app.shoegaze

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Shape
import app.shoegaze.ui.CameraState
import app.shoegaze.ui.Twice
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Uses the real app on a real Android, the way a person would. */
class WholeAppTest {
    @get:Rule val allow: GrantPermissionRule = GrantPermissionRule.grant(*listOfNotNull(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE.takeIf { Build.VERSION.SDK_INT < 29 }).toTypedArray())
    private val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var model: AppModel

    @Before fun open() { ActivityScenario.launch(MainActivity::class.java).onActivity { model = ViewModelProvider(it)[AppModel::class.java] } }
    private fun find(s: BySelector, wait: Long = 20_000): UiObject2 = phone.wait(Until.findObject(s), wait) ?: run { snap("missing"); throw AssertionError("Not on screen: $s, notice: ${model.notice.value?.text}") }
    private fun tap(label: String) = find(By.desc(label)).click()
    private fun tapText(label: String) = find(By.text(label)).click()
    private fun snap(name: String) { Thread.sleep(700); phone.takeScreenshot(keep("$name.png")) }
    private fun until(what: String, seconds: Int = 60, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { if (System.currentTimeMillis() > end) { snap("stuck"); fail("$what never happened, notice: ${model.notice.value?.text}") }; Thread.sleep(150) }
    }
    private fun main(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)
    private fun set(change: (CameraState) -> CameraState) = main { model.setCamera(change(model.cam)) }
    /** Waits for frames from the camera, judged by the histogram they feed. */
    private fun live() { set { it.copy(settings = it.settings.copy(tones = true)) }; main { model.meters.tones = null }; until("a live picture") { model.meters.tones != null } }
    private fun shoot(): app.shoegaze.data.Shot { val before = model.roll.shots.value.size; tap("Take photo"); until("a photo") { model.roll.shots.value.size > before }; until("developing", 120) { model.darkroom.busy.value.isEmpty() }; assertNull(model.darkroom.errors.value); return model.roll.shots.value.first() }
    private fun newest(shelf: Uri): Uri? = app.contentResolver.query(shelf, arrayOf("_id"), null, null, "_id DESC")?.use { if (it.moveToFirst()) ContentUris.withAppendedId(shelf, it.getLong(0)) else null }

    private fun mode(m: Mode) { set { it.copy(mode = m) }; until("${m.label} mode") { model.cam.mode == m }; live() }
    private fun film(seconds: Int, during: () -> Unit = {}): Uri {
        val was = newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI); tap("Start recording"); until("recording") { model.cam.recording }; Thread.sleep(seconds * 1000L); during(); tap("Stop recording")
        until("a saved video") { newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI) != was }; return newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)!!
    }
    private fun millis(film: Uri) = MediaMetadataRetriever().apply { setDataSource(app, film) }.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()

    @Test fun takeEditAndSave() {
        live(); snap("1-camera"); tapText("Shoegaze"); find(By.descStartsWith("Use ")); snap("1-picker"); phone.pressBack(); find(By.desc("Take photo"))
        val s = shoot(); assertTrue(s.thumb.length() > 0); assertNotNull(newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)); snap("2-taken")
        tap("Open your photos"); find(By.text("Details")).click(); find(By.desc("Close")); snap("3-details"); tap("Close"); tapText("Edit"); find(By.text("Save")); snap("4-edit")
        tapText("Adjust"); tapText("Auto"); snap("5-light"); tapText("Retouch"); find(By.desc("Paint")).let { it.drag(android.graphics.Point(it.visibleCenter.x + 200, it.visibleCenter.y + 200)) }; until("a brush stroke") { model.edit!!.recipe.strokes.isNotEmpty() }; snap("5-smooth")
        tapText("Areas"); tap("Add people area"); until("finding people", 90) { model.edit!!.areas.size == 2 }; snap("5-people")
        main { model.edit!!.heal(0.5f, 0.5f, 0.05f) }; tap("Share photo"); tapText("4:5"); tap("Cream"); snap("6-post")
        val was = newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI); tapText("Save"); until("a saved post") { newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI) != was }
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; app.contentResolver.openInputStream(newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)!!).use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        assertEquals(1080, o.outWidth); assertEquals(1350, o.outHeight)
        phone.pressBack(); find(By.text("Looks")); phone.pressBack(); find(By.text("Details")); phone.pressBack(); find(By.text("Your photos")); snap("7-photos"); phone.pressBack(); live(); snap("8-back")
    }

    @Test fun filmAVideo() {
        live(); tapText("Video"); find(By.desc("Start recording")); live(); val had = model.roll.shots.value.size
        val film = film(3) { snap("video"); tap("Take a photo while recording"); tap("Pause recording"); until("a pause") { model.cam.paused }; Thread.sleep(3000); tap("Carry on recording"); Thread.sleep(1500) }
        MediaMetadataRetriever().apply { setDataSource(app, film) }.let { m ->
            assertTrue("long enough", millis(film) > 1500); assertEquals("1080", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)); assertEquals("yes", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            val f = m.getFrameAtTime(1_000_000)!!; keep("video-frame.png").outputStream().use { f.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val px = IntArray(f.width * f.height); f.getPixels(px, 0, f.width, 0, 0, f.width, f.height); assertTrue("not a blank film", px.toSet().size > 500)
        }
        until("the film and the photo taken during it") { model.roll.shots.value.size == had + 2 }; assertEquals(1, model.roll.shots.value.count { it.film != null })
    }

    @Test fun doubleExposureFrontCameraAndBurst() {
        live(); tap("Camera tools"); snap("tools"); tap("Double exp."); find(By.text("Take the first of two")); tap("Take photo"); find(By.text("Line up the second")); snap("double-ghost")
        val s = shoot(); assertTrue(s.second.exists()); assertEquals(1f, s.recipe.photo["double"]!![0]); set { it.copy(twice = Twice.Off) }
        val n = model.roll.shots.value.size; val b = find(By.desc("Take photo")); b.click(2500); until("a burst") { model.roll.shots.value.size >= n + 2 }; until("developing", 240) { model.darkroom.busy.value.isEmpty() }
        tap("Switch camera"); live(); shoot(); snap("front")
        tap("Camera tools"); tapText("Settings"); find(By.text("Photos")); snap("settings"); phone.pressBack(); live()
    }

    @Test fun everyMode() {
        live(); set { it.copy(settings = it.settings.copy(motion = true)) }; live(); Thread.sleep(2500); val s = shoot(); until("the moment around it", 90) { model.roll.find(s.id)?.moving == true }; set { it.copy(settings = it.settings.copy(motion = false)) }
        if (Mode.Portrait in model.cam.modes) { mode(Mode.Portrait); val p = shoot(); assertTrue(p.thumb.length() > 0); snap("portrait") }
        mode(Mode.Lapse); set { it.copy(lapse = 5) }; val film = film(8); assertTrue("time runs faster: ${millis(film)}", millis(film) < 4000)
        mode(Mode.Pano); tap("Start panorama"); until("sweeping") { model.cam.sweeping }; Thread.sleep(1500); snap("panorama"); tap("Finish panorama"); until("the end of it") { !model.cam.sweeping }
        mode(Mode.Photo); for (shape in Shape.entries) { set { it.copy(shape = shape) }; live() }; snap("last-shape")
    }

    @Test fun givesAPhotoToAnotherApp() {
        val to = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, "asked-${System.currentTimeMillis()}.jpg"); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg") })!!
        val ask = Intent(MediaStore.ACTION_IMAGE_CAPTURE).setClass(app, CaptureActivity::class.java).putExtra(MediaStore.EXTRA_OUTPUT, to)
        ActivityScenario.launchActivityForResult<CaptureActivity>(ask).use { sc ->
            sc.onActivity { model = ViewModelProvider(it)[AppModel::class.java] }; live(); snap("asked"); tap("Take photo"); find(By.text("Use photo").enabled(true), 90_000); snap("asked-offer"); tapText("Use photo")
            assertEquals(android.app.Activity.RESULT_OK, sc.result.resultCode)
        }
        assertNotNull(app.contentResolver.openInputStream(to).use { android.graphics.BitmapFactory.decodeStream(it) })
    }

    @Test fun manualControlsReachTheCamera() {
        live(); if (model.cam.can.iso == null) return
        set { it.copy(pro = it.pro.copy(iso = 400, shutter = 20_000_000)) }; until("manual exposure", 15) { model.rig.iso in 380..420 && model.rig.shutter in 15_000_000L..25_000_000L }
        tap("Manual controls"); snap("manual")
    }
}
