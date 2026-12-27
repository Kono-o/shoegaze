package app.shoegaze

import android.Manifest
import android.content.ContentUris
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
import app.shoegaze.ui.CameraState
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

    @Test fun takeEditAndSave() {
        live(); snap("1-camera")
        val s = shoot(); assertTrue(s.thumb.length() > 0); assertNotNull(newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)); snap("2-taken")
        tap("Open your photos"); snap("3-roll"); find(By.descStartsWith("Photo on")).click(); find(By.text("Save")); snap("4-edit")
        tapText("Light"); find(By.text("Auto correct")).click(); snap("5-light")
        main { model.edit!!.let { e -> e.heal(0.5f, 0.5f, 0.05f) } }; tap("Share photo"); tapText("4:5"); tap("Cream"); snap("6-post")
        val was = newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI); tapText("Save"); until("a saved post") { newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI) != was }
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; app.contentResolver.openInputStream(newest(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)!!).use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        assertEquals(1080, o.outWidth); assertEquals(1350, o.outHeight)
        phone.pressBack(); find(By.text("Looks")); phone.pressBack(); find(By.text("Your photos")); phone.pressBack(); live(); snap("7-back")
    }

    @Test fun filmAVideo() {
        live(); val was = newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI); tapText("Video"); find(By.desc("Start recording")); live()
        tap("Start recording"); until("recording") { model.cam.recording }; Thread.sleep(4000); snap("video"); tap("Stop recording")
        until("a saved video") { newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI) != was }
        MediaMetadataRetriever().apply { setDataSource(app, newest(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)!!) }.let { m ->
            assertTrue("long enough", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() > 1500); assertEquals("1080", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)); assertEquals("yes", m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            val f = m.getFrameAtTime(1_000_000)!!; keep("video-frame.png").outputStream().use { f.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val px = IntArray(f.width * f.height); f.getPixels(px, 0, f.width, 0, 0, f.width, f.height); assertTrue("not a blank film", px.toSet().size > 500)
        }
    }

    @Test fun doubleExposureFrontCameraAndBurst() {
        live(); tap("Camera tools"); tapText("Double exposure"); find(By.text("Take the first of two")); tap("Take photo"); find(By.text("Line up the second")); snap("double-ghost")
        val s = shoot(); assertTrue(s.second.exists()); assertEquals(1f, s.recipe.photo["double"]!![0]); tapText("Double exposure"); tap("Close camera tools")
        val n = model.roll.shots.value.size; val b = find(By.desc("Take photo")); b.click(2500); until("a burst") { model.roll.shots.value.size >= n + 2 }; until("developing", 240) { model.darkroom.busy.value.isEmpty() }
        tap("Switch camera"); live(); shoot(); snap("front")
        tap("Camera tools"); tapText("Settings"); find(By.text("Shutter sound")); snap("settings"); phone.pressBack(); live()
    }

    @Test fun manualControlsReachTheCamera() {
        live(); if (model.cam.can.iso == null) return
        set { it.copy(pro = it.pro.copy(iso = 400, shutter = 20_000_000)) }; until("manual exposure", 15) { model.rig.iso in 380..420 && model.rig.shutter in 15_000_000L..25_000_000L }
        tap("Manual controls"); snap("manual")
    }
}
