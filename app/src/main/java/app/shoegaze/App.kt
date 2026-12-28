package app.shoegaze

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.shoegaze.camera.CameraRig
import app.shoegaze.camera.Flash
import app.shoegaze.data.*
import app.shoegaze.data.Updater
import app.shoegaze.engine.*
import app.shoegaze.ui.*
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaActionSound
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.net.toUri
import androidx.lifecycle.LifecycleOwner
import app.shoegaze.camera.Pro
import app.shoegaze.camera.FilmPlan
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Moment
import app.shoegaze.camera.Reel
import app.shoegaze.camera.Shape
import app.shoegaze.camera.Sweep
import app.shoegaze.camera.VideoSize
import app.shoegaze.camera.Setup
import app.shoegaze.camera.uprightDegrees
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ShoegazeApp : Application() {
    val data by lazy { EngineData.load(assets) }
    val roll by lazy { Roll(File(filesDir, "roll")).also { it.open() } }
    val looks by lazy { LookBook(File(filesDir, "looks.json")).also { it.open() } }
    val luts by lazy { LutBox(File(filesDir, "luts")).also { it.open() } }
    val prefs: SharedPreferences by lazy { getSharedPreferences("camera", Context.MODE_PRIVATE) }
    val darkroom by lazy { Darkroom(this, data, roll, luts, { people }) { Settings.from(prefs).place } }
    /** Finds people in pictures. Reading it in takes a moment, so only when something first asks. */
    val people by lazy { People(assets.open("people.bin")) }
    val updater by lazy { Updater(this, prefs) }
}

sealed interface Place { data object Camera : Place; data object Photos : Place; data object Settings : Place; data class Viewing(val id: String) : Place; data class Editing(val id: String) : Place }

/** Another app wants one photo or film. [to] is where it wants it, if it said. */
data class Order(val film: Boolean, val to: Uri?, val longest: Long = 0, val small: Boolean = false)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val sg = app as ShoegazeApp
    val data = sg.data; val roll = sg.roll; val book = sg.looks; val darkroom = sg.darkroom; val luts = sg.luts
    val updater = sg.updater
    private val prefs = sg.prefs

    var place by mutableStateOf<Place>(Place.Camera)
    var cam by mutableStateOf(CameraState(
        recipe = prefs.getString("recipe", null)?.let { runCatching { recipeFromJson(parseRecipe(it)) }.getOrNull() } ?: Recipe(look = "shoegaze"),
        lapse = prefs.getInt("lapse", 30), depth = prefs.getFloat("depth", 0.5f), shape = Shape.entries.firstOrNull { it.name == prefs.getString("shape", null) } ?: Shape.Classic, settings = Settings.from(prefs),
        permitted = allowed(Manifest.permission.CAMERA)))
        private set
    var edit by mutableStateOf<Edit?>(null)
    var saving by mutableStateOf(false)
    var post by mutableStateOf<Post?>(null)
    var card by mutableStateOf<Pair<Look, String>?>(null)
    var copied by mutableStateOf<Recipe?>(null)
    val notice = MutableStateFlow<Note?>(null)
    val meters = Meters()
    var rotation = Surface.ROTATION_0
    private var countdown: Job? = null
    private var bursting = false
    private var clock: Job? = null
    private var foundOff: Job? = null
    /** Set while another app is waiting for a picture, and the picture once there is one to agree to. */
    var order by mutableStateOf<Order?>(null)
    var offered by mutableStateOf<Shot?>(null)
    var onFilled: (Uri?, Bitmap?) -> Unit = { _, _ -> }
    /** Opened over the lock screen: only what was taken since then can be seen. */
    var lockedSince by mutableStateOf<Long?>(null)
    var pile by mutableStateOf(Pile.All)
    /** The photo last looked at, for coming back to. */
    var seen: String? = null
    var picking by mutableStateOf(false)
    private var sweep: Sweep? = null
    /** Decides where leaks and dust land. The photo reuses the one on screen, so it matches. */
    private var seed = newSeed()
    /** First half of a double exposure, turned the way the viewfinder is. */
    private val half = File(app.cacheDir, "first.jpg")

    val stage = GlStage(data, "view", luts::load) { say(it.message ?: "The film engine stopped") }
    val rig = CameraRig(app, stage)
    private val reel = Reel(app, stage).also { r -> r.onFull = { viewModelScope.launch { stopFilm() } } }
    private val moment = Moment(stage)
    private val scout by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "people").apply { priority = Thread.NORM_PRIORITY - 1 } } }
    private val sounds by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK); load(MediaActionSound.START_VIDEO_RECORDING); load(MediaActionSound.STOP_VIDEO_RECORDING) } }

    init {
        stage.show(liveValues()); listen()
        rig.onTrouble = { t -> if (cam.trouble != t) cam = cam.copy(trouble = t) }
        rig.onFrame = { stage.show(liveValues()) }
        rig.onCode = { t -> viewModelScope.launch { found(t) } }
        if (cam.settings.updates && !BuildConfig.DEBUG) updater.check(asked = false)
    }

    fun allowed(p: String) = ContextCompat.checkSelfPermission(getApplication(), p) == PackageManager.PERMISSION_GRANTED
    fun say(text: String) { notice.value = Note(text) }
    private fun sound(id: Int) { if (cam.settings.sound) runCatching { sounds.play(id) } }
    fun permitted(ok: Boolean) { cam = cam.copy(permitted = ok) }

    /** What the camera has to be opened for. A change here reopens it. */
    val setup get() = cam.settings.let { g -> val film = cam.mode.films; Setup(cam.front, cam.mode, g.raw && !film, g.codes && !film && order == null, g.phone && !film, if (film) g.fps else 30, if (film) g.size else VideoSize.Full, g.steady || !film, film && cam.shape.aspect < 0.7f) }

    /** Every change the camera screen makes comes through here, and whatever it touches follows. */
    fun setCamera(next: CameraState) {
        val old = cam; var s = next
        if (s.front != old.front) s = s.copy(zoom = 1f, brightness = 0f, pro = Pro(), flash = Flash.Off)
        if (s.mode != old.mode) s = s.copy(flash = Flash.Off, twice = Twice.Off, brightness = 0f, pro = Pro(), zoom = 1f)
        if (!s.can.allows(s.mode, s.front)) s = s.copy(mode = Mode.Photo)
        cam = s
        if (s.twice != old.twice && s.twice != Twice.Second) { half.delete(); stage.setSecond(null) }
        if (s.recipe != old.recipe || s.framed != old.framed || s.twice != old.twice || s.mode != old.mode || s.depth != old.depth) stage.show(liveValues())
        if (s.recipe != old.recipe || s.shape != old.shape || s.depth != old.depth || s.lapse != old.lapse) prefs.edit { putString("recipe", s.recipe.toJson().toString()); putString("shape", s.shape.name); putFloat("depth", s.depth); putInt("lapse", s.lapse) }
        if (s.brightness != old.brightness) rig.exposure(s.brightness)
        if (s.pro != old.pro) rig.tune(s.pro)
        if ((s.flash == Flash.Torch) != (old.flash == Flash.Torch)) rig.light(s.flash == Flash.Torch)
        if (s.settings != old.settings) { s.settings.store(prefs); listen(); if (s.settings.place != old.settings.place) rig.locate(s.settings.place) }
        if (place == Place.Camera && (s.mode != old.mode || s.shape != old.shape || s.settings.motion != old.settings.motion)) attend()
    }
    private fun listen() { stage.onTones = if (cam.settings.tones) { t -> meters.tones = t } else null; stage.aids(cam.settings.zebra, cam.settings.peak) }

    private val moving get() = cam.settings.motion && cam.mode == Mode.Photo && order == null
    private var held: FloatArray? = null
    /** Starts and stops the helpers that run beside the live picture. Each costs battery, so only while it's needed. */
    private fun attend() {
        if (moving) moment.start(cam.shape.aspect) else moment.stop()
        stage.follow(if (cam.mode != Mode.Portrait) null else { px, tell -> scout.execute {
            val now = runCatching { sg.people.find(px) }.getOrNull() ?: return@execute; val was = held
            // Leaning on the last answer keeps the edge from flickering.
            if (was != null) for (i in now.indices) now[i] = now[i] * 0.6f + was[i] * 0.4f
            held = now; tell(bytes(now))
        } })
    }
    fun closeCamera() { if (cam.sweeping) endSweep(keep = false); stopFilm(); moment.stop(); stage.follow(null); held = null; rig.stop() }

    /** Slows the viewfinder down when the phone is hot or saving its battery. Photos are unaffected. */
    fun rest() {
        val p = getApplication<Application>().getSystemService(android.os.PowerManager::class.java)
        stage.resting = p.isPowerSaveMode || Build.VERSION.SDK_INT >= 29 && p.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE
    }

    suspend fun openCamera(owner: LifecycleOwner) {
        stage.setSecond(if (cam.twice == Twice.Second) withContext(Dispatchers.IO) { runCatching { Photos.decode(half, 1600) }.getOrNull() } else null)
        stage.show(liveValues())
        val can = rig.start(owner, setup)
        cam = cam.copy(can = can).let { if (it.flash in it.flashes) it else it.copy(flash = Flash.Off) }.let { if (can.allows(it.mode, it.front)) it else it.copy(mode = Mode.Photo) }
        rig.exposure(cam.brightness); rig.tune(cam.pro); if (cam.zoom != 1f) zoom(cam.zoom); if (cam.flash == Flash.Torch) rig.light(true)
        if (cam.settings.place) rig.locate(allowed(Manifest.permission.ACCESS_COARSE_LOCATION))
        attend()
    }
    fun zoom(to: Float) { cam = cam.copy(zoom = rig.zoomTo(to)) }

    /** The LCD shows the picture inside the frame. Paper borders appear on the finished photo. */
    fun liveValues(): Values {
        val (w, h) = rig.frame; val c = Photos.cropFor(cam.framed.aspect, w, h)
        return data.resolve(asked(cam.recipe).forPhoto(System.currentTimeMillis(), seed = seed)).with("crop", *c.toFloatArray()).with("frame", 0f).with("double", if (cam.twice == Twice.Second) 1f else 0f)
    }
    /** The look with what the mode adds to it. */
    private fun asked(r: Recipe) = if (cam.mode != Mode.Portrait) r else r.with(data.byId.getValue("blur"), listOf(cam.depth)).with(data.byId.getValue("blur_shape"), listOf(3f))

    /** A random look, nudged a little, so it's never quite one from the shelf. */
    fun surprise() {
        val l = (data.looks.filter { it.id != "clean" && it.id != cam.recipe.look }).random()
        setCamera(cam.copy(recipe = cam.recipe.load(l).copy(strength = 1f, vibes = data.vibes.shuffled().take(2).associate { it.id to (-4..6).random() / 10f })))
    }

    private fun found(text: String) {
        val f = LookCode.decode(text, data, "seen")?.let { Found("Add ${it.name} to your looks", text) } ?: Codes.link(text)?.let { Found("Open ${it.toUri().host}", it) } ?: return
        if (cam.found != f) cam = cam.copy(found = f)
        foundOff?.cancel(); foundOff = viewModelScope.launch { delay(2500); cam = cam.copy(found = null) }
    }

    /** The shutter button, the volume keys and the timer all end up here. */
    fun shoot() {
        if (cam.recording) { stopFilm(); return }
        if (cam.sweeping) { endSweep(); return }
        if (offered != null) return
        if (countdown?.isActive == true) { if (cam.counting > 0) { countdown?.cancel(); cam = cam.copy(counting = 0) }; return }
        countdown = viewModelScope.launch {
            for (n in cam.timer downTo 1) { cam = cam.copy(counting = n); delay(1000) }
            cam = cam.copy(counting = 0)
            if (cam.mode.films) film() else if (cam.mode == Mode.Pano) startSweep() else expose()
        }
    }
    /** Holding the shutter keeps taking photos until it's let go. */
    fun burst(on: Boolean) {
        bursting = on
        if (on && countdown?.isActive != true) countdown = viewModelScope.launch { var n = 0; while (bursting && n++ < BURST) { cam = cam.copy(bursting = n); if (!expose(burst = true)) break }; cam = cam.copy(bursting = 0) }
    }

    private fun full(): Boolean = (getApplication<Application>().filesDir.usableSpace < 80_000_000L).also { if (it) say("Your phone is out of space. Delete something, then try again.") }

    private suspend fun expose(burst: Boolean = false): Boolean {
        if (full()) return false
        val s = cam; val held = rotation; val mark = seed; val glow = s.front && !s.can.light && s.flash == Flash.On; val wanted = order
        val id = roll.newId(); val dir = roll.dir(id); val dng = File(getApplication<Application>().cacheDir, "$id.dng")
        try {
            if (glow) { cam = cam.copy(glow = true); delay(450) } // long enough for the camera to settle on the new light
            sound(MediaActionSound.SHUTTER_CLICK); if (!glow && !burst) cam = cam.copy(shooting = true)
            val file = File(dir, "original.jpg")
            val moved = if (moving && !burst && s.twice == Twice.Off) viewModelScope.async { moment.keep(File(dir, "motion.mp4"), uprightDegrees(held)) } else null
            coroutineScope {
                val blink = launch { delay(90); cam = cam.copy(shooting = false) }
                rig.take(file, if (glow) Flash.Off else s.flash, held, s.settings.mirror, dng.takeIf { s.settings.raw && s.mode == Mode.Photo && wanted == null }); blink.join()
            }
            if (s.twice == Twice.First) {
                withContext(Dispatchers.IO) {
                    val upright = Photos.decode(file, 2048); val p = Photos.turned(upright, -uprightDegrees(held))
                    half.outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    stage.setSecond(p); if (p !== upright) upright.recycle(); dir.deleteRecursively()
                }
                cam = cam.copy(twice = Twice.Second); stage.show(liveValues()); return true
            }
            val now = System.currentTimeMillis(); val both = s.twice == Twice.Second && half.exists()
            val shot = withContext(Dispatchers.IO) {
                if (both) { val h = Photos.decode(half, 2048); val t = Photos.turned(h, uprightDegrees(held)); File(dir, "second.jpg").outputStream().use { t.compress(Bitmap.CompressFormat.JPEG, 95, it) }; t.recycle(); h.recycle() }
                if (dng.length() > 0) runCatching { Photos.publish(getApplication(), dng, Photos.nameFor("dng"), "image/x-adobe-dng") }.onFailure { say(it.message ?: "The RAW file couldn't be saved") }
                roll.add(id, asked(s.recipe).forPhoto(now, cropOf(file, s.shape.aspect), mark).let { if (both) it.copy(photo = it.photo + ("double" to listOf(1f))) else it }, now)
            }
            if (both) { half.delete(); stage.setSecond(null); cam = cam.copy(twice = Twice.First) }
            seed = newSeed(); if (place == Place.Camera) stage.show(liveValues())
            if (wanted != null) { offered = shot; darkroom.develop(shot, toGallery = false); return true }
            if (moved == null) darkroom.develop(shot, toGallery = true)
            else viewModelScope.launch { // the gallery copy waits for the half second after the photo
                val at = runCatching { moved.await() }.getOrNull(); if (at != null) { withContext(Dispatchers.IO) { File(dir, "motion.at").writeText("$at") }; roll.moved(id) } else shot.motion.delete()
                roll.find(id)?.let { darkroom.develop(it, toGallery = true) }
            }
            return true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { dir.deleteRecursively(); say(e.message ?: "The camera didn't take that photo. Try again."); return false }
        finally { dng.delete(); cam = cam.copy(shooting = false, glow = false) }
    }

    /** Hands the photo over to the app that asked, or throws it away for another go. */
    fun settle(use: Boolean) {
        val s = offered ?: return; val o = order
        if (!use || o == null) { offered = null; roll.delete(s.id); return }
        viewModelScope.launch {
            saving = true
            try {
                if (o.to != null) { darkroom.export(s, o.to); onFilled(o.to, null) } else onFilled(null, darkroom.picture(s, 512))
                offered = null; roll.delete(s.id)
            } catch (e: Exception) { say(e.message ?: "The other app didn't take the photo") } finally { saving = false }
        }
    }

    private fun film() {
        if (full()) return
        val g = cam.settings; val slow = cam.mode == Mode.Slow; val o = order; moment.stop(); val short = if (slow) minOf(g.size.short, 1080) else g.size.short
        val plan = FilmPlan(cam.shape.aspect, if (o?.small == true) 720 else short, if (cam.mode == Mode.Video) g.fps else 30, uprightDegrees(rotation), allowed(Manifest.permission.RECORD_AUDIO),
            if (slow) cam.can.slow / 30f else 1f, if (cam.mode == Mode.Lapse) cam.lapse else 1, g.small, o?.longest ?: 0)
        sound(MediaActionSound.START_VIDEO_RECORDING)
        try { reel.start(plan) } catch (e: IllegalStateException) { say(e.message!!); return }
        cam = cam.copy(recording = true, paused = false); meters.seconds = 0f
        clock = viewModelScope.launch { while (true) { delay(200); meters.seconds = reel.seconds } }
    }
    fun pauseFilm() { if (cam.recording) { val p = !cam.paused; reel.pause(p); cam = cam.copy(paused = p) } }
    fun stopFilm() {
        if (!cam.recording) return
        clock?.cancel(); cam = cam.copy(recording = false, paused = false); val held = rotation; val o = order
        // Not tied to this screen: leaving the app shouldn't lose what was just filmed.
        darkroom.scope.launch(Dispatchers.Main) {
            try {
                val still = runCatching { stage.export(liveValues(), 480).let { b -> Photos.turned(b, uprightDegrees(held)) } }.getOrNull()
                val uri = reel.stop(o?.to); sound(MediaActionSound.STOP_VIDEO_RECORDING)
                if (uri == null) { say("That was too short to save"); return@launch }
                if (o != null) { onFilled(uri, null); return@launch }
                withContext(Dispatchers.IO) { roll.addFilm(uri.toString(), still, System.currentTimeMillis()) }
            } catch (e: Exception) { say(e.message ?: "That video couldn't be saved") } finally { if (place == Place.Camera && cam.mode == Mode.Photo) attend() }
        }
    }
    /** A photo from the middle of a film. It's the live picture, so it's as big as the film is. */
    fun snap() {
        if (!cam.recording) return; val held = rotation; val s = cam
        viewModelScope.launch {
            runCatching { keepLive(Photos.turned(stage.snap(1920), uprightDegrees(held)), s.shape.aspect, s.recipe) }.onFailure { say("That photo couldn't be saved") }
        }
    }
    private suspend fun keepLive(b: Bitmap, aspect: Float?, r: Recipe) {
        val shot = withContext(Dispatchers.IO) {
            val id = roll.newId(); val f = File(roll.dir(id), "original.jpg"); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 96, it) }; val now = System.currentTimeMillis()
            roll.add(id, r.forPhoto(now, aspect?.let { Photos.cropFor(it, b.width, b.height) }), now).also { b.recycle() }
        }
        darkroom.develop(shot, toGallery = true)
    }

    private fun startSweep() {
        if (full()) return
        val sw = Sweep(); sweep = sw; rig.hold(true); sound(MediaActionSound.START_VIDEO_RECORDING); meters.swept = 0f; meters.hint = Sweep.Hint.Start; cam = cam.copy(sweeping = true); stage.sweep(sw)
        clock = viewModelScope.launch { while (true) { delay(80); meters.swept = sw.done; meters.hint = sw.hint; if (sw.hint == Sweep.Hint.Full) { endSweep(); break } } }
    }
    private fun endSweep(keep: Boolean = true) {
        val sw = sweep ?: return; sweep = null; stage.sweep(null); rig.hold(false); cam = cam.copy(sweeping = false); clock?.cancel(); val r = cam.recipe
        viewModelScope.launch {
            sound(MediaActionSound.STOP_VIDEO_RECORDING)
            // Through the render thread, so a frame still being laid is finished first.
            val wide = stage.after { sw.finish() }
            if (!keep) wide?.recycle() else if (wide == null) say("Turn the phone while it's taking a panorama") else runCatching { keepLive(wide, null, r) }.onFailure { say(it.message ?: "That panorama couldn't be saved") }
        }
    }
    fun view(uri: Uri, type: String?) {
        val i = Intent(Intent.ACTION_VIEW).apply { if (type != null) setDataAndType(uri, type) else data = uri }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { getApplication<Application>().startActivity(i) }.onFailure { say("Nothing on this phone can open that") }
    }
    fun useCode(f: Found) { cam = cam.copy(found = null); if (LookCode.decode(f.text, data, "seen") != null) addLook(f.text) else view(f.text.toUri(), null) }

    private fun cropOf(f: File, aspect: Float): List<Float> { val (w, h) = upright(f); return Photos.cropFor(aspect, w, h) }
    private fun upright(f: File): Pair<Int, Int> {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(f.path, o)
        val turned = androidx.exifinterface.media.ExifInterface(f).rotationDegrees % 180 != 0
        return if (turned) o.outHeight to o.outWidth else o.outWidth to o.outHeight
    }

    fun import(uris: List<Uri>) = viewModelScope.launch {
        var last: Shot? = null; var failed = 0
        for (u in uris) withContext(Dispatchers.IO) {
            val id = roll.newId(); val dir = roll.dir(id)
            runCatching {
                val f = File(dir, "original.jpg")
                checkNotNull(getApplication<Application>().contentResolver.openInputStream(u)).use { i -> f.outputStream().use { i.copyTo(it) } }
                check(upright(f).first > 0)
                val taken = Photos.takenAt(f) ?: System.currentTimeMillis()
                last = roll.add(id, Recipe().forPhoto(taken), taken).also { darkroom.develop(it, toGallery = false) }
            }.onFailure { failed++; dir.deleteRecursively() }
        }
        if (failed > 0) say(if (failed == 1) "One photo couldn't be opened" else "$failed photos couldn't be opened")
        if (uris.size == 1) last?.let(::open)
    }

    fun open(s: Shot) = viewModelScope.launch {
        runCatching {
            val second = withContext(Dispatchers.IO) { if (s.second.exists()) runCatching { Photos.decode(s.second, 1600) }.getOrNull() else null }
            val (bmp, e) = withContext(Dispatchers.IO) { Photos.decode(s.original, 2048).let { it to Edit(data, s.recipe, it.width.toFloat() / it.height, autoCorrect(Photos.samples(it)), Patch.of(it)) } }
            edit = e; stage.setPeople(null); stage.setSecond(second)
            stage.show(data.resolve(s.recipe)); stage.setBitmap(bmp); place = Place.Editing(s.id)
        }.onFailure { say(it.message ?: "That photo couldn't be opened") }
    }
    /** Works out where the people are, once something in the open photo depends on it. */
    suspend fun meet() {
        val s = roll.find((place as? Place.Editing)?.id ?: return) ?: return
        runCatching { withContext(Dispatchers.IO) { darkroom.peopleIn(s) } }.onSuccess { stage.setPeople(it) }.onFailure { say("People couldn't be found in this photo") }
    }

    /** Edits are kept on their own; saving is only about the copy in the gallery. */
    private fun keep(): Shot? {
        val id = (place as? Place.Editing)?.id ?: return null; val e = edit ?: return null
        val s = roll.find(id)?.copy(recipe = e.recipe) ?: return null
        roll.update(s); return s
    }
    fun close() {
        val changed = edit?.let { it.recipe != it.started } == true
        val s = keep(); if (s != null && changed) darkroom.develop(s, toGallery = false)
        edit = null; post = null; place = s?.let { Place.Viewing(it.id) } ?: Place.Photos; stage.blank(); stage.setSecond(null); stage.setPeople(null)
    }
    fun pause() { if (edit != null) keep(); stopFilm(); if (cam.sweeping) endSweep(); bursting = false }

    /** Takes them out of the phone's gallery as well, because that's what deleting a photo means. */
    fun delete(ids: Set<String>) = viewModelScope.launch {
        val r = getApplication<Application>().contentResolver
        for (id in ids) roll.find(id)?.let { s -> withContext(Dispatchers.IO) { for (u in s.copies + listOfNotNull(s.film)) runCatching { r.delete(u.toUri(), null, null) }; roll.delete(id) } }
    }
    /** Gallery addresses to hand to other apps. A photo edited since it was last saved is saved again first. */
    fun lend(ids: Set<String>, then: (List<Uri>) -> Unit) = viewModelScope.launch {
        saving = true
        try { then(ids.mapNotNull(roll::find).map { s -> s.film?.toUri() ?: s.copies.lastOrNull()?.takeIf { File(s.dir, "saved").lastModified() >= File(s.dir, "recipe.json").lastModified() }?.toUri() ?: darkroom.export(s) }) }
        catch (e: Exception) { say(e.message ?: "That couldn't be shared") } finally { saving = false }
    }
    fun save(then: (Uri) -> Unit = { say("Saved to your gallery") }) {
        val s = keep() ?: return
        viewModelScope.launch { saving = true; try { then(darkroom.export(s)) } catch (e: Exception) { say(e.message ?: "That photo couldn't be saved") } finally { saving = false } }
    }
    /** Renders the photo so it can be laid out for a feed. */
    fun lay() {
        val s = keep() ?: return; if (saving) return
        viewModelScope.launch { saving = true; try { post = Post(darkroom.picture(s, 2400)) } catch (e: Exception) { say(e.message ?: "That photo couldn't be opened") } finally { saving = false } }
    }
    /** Untouched shape means the full-size photo; anything else is drawn at the size feeds use. */
    fun savePost(s: PostSpec, then: (List<Uri>) -> Unit = { say(if (it.size == 1) "Saved to your gallery" else "Saved ${it.size} slides to your gallery") }) {
        if (s.shape == PostShape.Whole) { save { then(listOf(it)) }; return }
        val p = post ?: return; val shot = keep() ?: return
        viewModelScope.launch {
            saving = true
            try { then(withContext(Dispatchers.IO) { p.slides(s).map { b -> Photos.saveToGallery(getApplication(), b, shot.takenAt, shot.original, cam.settings.place).also { b.recycle() } } }) }
            catch (e: Exception) { say(e.message ?: "That photo couldn't be saved") } finally { saving = false }
        }
    }
    fun saveAll(ids: Set<String>) = viewModelScope.launch {
        var n = 0
        for (id in ids) roll.find(id)?.takeIf { it.film == null }?.let { s -> runCatching { darkroom.export(s) }.onSuccess { n++ } }
        say(if (n == ids.size) "Saved $n to your gallery" else "Saved $n of ${ids.size}. Check there's free space and try the rest again.")
    }
    fun paste(ids: Set<String>) {
        val c = copied ?: return
        for (id in ids) roll.find(id)?.takeIf { it.film == null }?.let { s ->
            // Crop, masks, retouching and the date belong to the photo, so they stay as they were.
            val n = s.copy(recipe = c.copy(photo = s.recipe.photo, strokes = s.recipe.strokes)); roll.update(n); darkroom.develop(n, toGallery = false)
        }
        say("Pasted onto ${ids.size} ${if (ids.size == 1) "photo" else "photos"}")
    }
    fun saveLook(name: String) {
        val e = edit ?: return; val l = data.bake(e.recipe, "my-${System.currentTimeMillis()}", name)
        book.add(l); e.step(e.recipe.load(l).copy(vibes = emptyMap())); say("Saved $name to your looks")
    }
    fun shareLook() { val e = edit ?: return; val l = data.bake(e.recipe, "shared", data.lookOf(e.recipe).name); card = l to LookCode.encode(l) }
    fun addLook(text: String) {
        val l = LookCode.decode(text, data, "my-${System.currentTimeMillis()}") ?: return say("Copy a Shoegaze look code first, then paste it here")
        book.add(l); val e = edit; if (e != null) e.step(e.recipe.load(l)) else setCamera(cam.copy(recipe = cam.recipe.load(l))); say("Added ${l.name} to your looks")
    }
    fun addLuts(uris: List<Uri>) = viewModelScope.launch {
        for (u in uris) runCatching {
            withContext(Dispatchers.IO) {
                val r = getApplication<Application>().contentResolver
                val name = r.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                luts.import(checkNotNull(r.openInputStream(u)) { "That file couldn't be opened" }, name ?: "LUT")
            }
        }.onSuccess { l -> edit?.let { it.step(it.recipe.copy(lut = l.id)) } }.onFailure { say(it.message ?: "That LUT couldn't be opened") }
    }
    override fun onCleared() { moment.close(); stage.close(); runCatching { scout.shutdown() } }
    private companion object { const val BURST = 20 }
}

private fun parseRecipe(s: String) = kotlinx.serialization.json.Json.parseToJsonElement(s) as kotlinx.serialization.json.JsonObject
