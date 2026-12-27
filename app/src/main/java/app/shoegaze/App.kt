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
import app.shoegaze.camera.Reel
import app.shoegaze.camera.Setup
import app.shoegaze.camera.uprightDegrees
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
    val darkroom by lazy { Darkroom(this, data, roll, luts) { Settings.from(prefs).place } }
    val updater by lazy { Updater(this, prefs) }
}

sealed interface Place { data object Camera : Place; data object Photos : Place; data object Settings : Place; data class Editing(val id: String) : Place }

class AppModel(app: Application) : AndroidViewModel(app) {
    private val sg = app as ShoegazeApp
    val data = sg.data; val roll = sg.roll; val book = sg.looks; val darkroom = sg.darkroom; val luts = sg.luts
    val updater = sg.updater
    private val prefs = sg.prefs

    var place by mutableStateOf<Place>(Place.Camera)
    var cam by mutableStateOf(CameraState(
        recipe = prefs.getString("recipe", null)?.let { runCatching { recipeFromJson(parseRecipe(it)) }.getOrNull() } ?: Recipe(look = "shoegaze"),
        shape = Shape.entries.firstOrNull { it.name == prefs.getString("shape", null) } ?: Shape.Classic, settings = Settings.from(prefs),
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
    /** Decides where leaks and dust land. The photo reuses the one on screen, so it matches. */
    private var seed = newSeed()
    /** First half of a double exposure, turned the way the viewfinder is. */
    private val half = File(app.cacheDir, "first.jpg")

    val stage = GlStage(data, "view", luts::load) { say(it.message ?: "The film engine stopped") }
    val rig = CameraRig(app, stage)
    private val reel = Reel(app, stage)
    private val sounds by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK); load(MediaActionSound.START_VIDEO_RECORDING); load(MediaActionSound.STOP_VIDEO_RECORDING) } }

    init {
        stage.show(liveValues()); listen()
        rig.onCode = { t -> viewModelScope.launch { found(t) } }
        if (cam.settings.updates && !BuildConfig.DEBUG) updater.check(asked = false)
    }

    fun allowed(p: String) = ContextCompat.checkSelfPermission(getApplication(), p) == PackageManager.PERMISSION_GRANTED
    fun say(text: String) { notice.value = Note(text) }
    private fun sound(id: Int) { if (cam.settings.sound) runCatching { sounds.play(id) } }
    fun permitted(ok: Boolean) { cam = cam.copy(permitted = ok) }

    /** What the camera has to be opened for. A change here reopens it. */
    val setup get() = Setup(cam.front, cam.video, cam.night, cam.settings.raw, cam.settings.codes)

    /** Every change the camera screen makes comes through here, and whatever it touches follows. */
    fun setCamera(next: CameraState) {
        val old = cam; var s = next
        if (s.front != old.front) s = s.copy(zoom = 1f, brightness = 0f, pro = Pro(), flash = Flash.Off)
        if (s.video != old.video) s = s.copy(flash = Flash.Off, twice = Twice.Off, pro = s.pro.copy(shutter = null))
        cam = s
        if (s.twice != old.twice && s.twice != Twice.Second) { half.delete(); stage.setSecond(null) }
        if (s.recipe != old.recipe || s.shape != old.shape || s.twice != old.twice) { stage.show(liveValues()); prefs.edit { putString("recipe", s.recipe.toJson().toString()); putString("shape", s.shape.name) } }
        if (s.brightness != old.brightness) rig.exposure(s.brightness)
        if (s.pro != old.pro) rig.tune(s.pro)
        if ((s.flash == Flash.Torch) != (old.flash == Flash.Torch)) rig.light(s.flash == Flash.Torch)
        if (s.settings != old.settings) { s.settings.store(prefs); listen(); if (s.settings.place != old.settings.place) rig.locate(s.settings.place) }
    }
    private fun listen() { stage.onTones = if (cam.settings.tones) { t -> meters.tones = t } else null }

    suspend fun openCamera(owner: LifecycleOwner) {
        stage.setSecond(if (cam.twice == Twice.Second) withContext(Dispatchers.IO) { runCatching { Photos.decode(half, 1600) }.getOrNull() } else null)
        stage.show(liveValues())
        val can = rig.start(owner, setup)
        cam = cam.copy(can = can).let { if (it.flash in it.flashes) it else it.copy(flash = Flash.Off) }
        rig.exposure(cam.brightness); rig.tune(cam.pro); if (cam.zoom != 1f) zoom(cam.zoom); if (cam.flash == Flash.Torch) rig.light(true)
        if (cam.settings.place) rig.locate(allowed(Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    fun zoom(to: Float) { cam = cam.copy(zoom = rig.zoomTo(to)) }

    /** The LCD shows the picture inside the frame. Paper borders appear on the finished photo. */
    fun liveValues(): Values {
        val c = Photos.cropFor(cam.shape.aspect, 3, 4)
        return data.resolve(cam.recipe.forPhoto(System.currentTimeMillis(), seed = seed)).with("crop", *c.toFloatArray()).with("frame", 0f).with("double", if (cam.twice == Twice.Second) 1f else 0f)
    }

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
        if (countdown?.isActive == true) { if (cam.counting > 0) { countdown?.cancel(); cam = cam.copy(counting = 0) }; return }
        countdown = viewModelScope.launch {
            for (n in cam.timer downTo 1) { cam = cam.copy(counting = n); delay(1000) }
            cam = cam.copy(counting = 0)
            if (cam.video) film() else expose()
        }
    }
    /** Holding the shutter keeps taking photos until it's let go. */
    fun burst(on: Boolean) {
        bursting = on
        if (on && countdown?.isActive != true) countdown = viewModelScope.launch { var n = 0; while (bursting && n++ < BURST) if (!expose()) break }
    }

    private suspend fun expose(): Boolean {
        val s = cam; val held = rotation; val mark = seed; val glow = s.front && !s.can.light && s.flash == Flash.On
        val id = roll.newId(); val dir = roll.dir(id); val dng = File(getApplication<Application>().cacheDir, "$id.dng")
        try {
            if (glow) { cam = cam.copy(glow = true); delay(450) } // long enough for the camera to settle on the new light
            sound(MediaActionSound.SHUTTER_CLICK); if (!glow) cam = cam.copy(shooting = true)
            val file = File(dir, "original.jpg")
            coroutineScope {
                val blink = launch { delay(110); cam = cam.copy(shooting = false) }
                rig.take(file, if (glow) Flash.Off else s.flash, held, s.settings.mirror, dng.takeIf { s.settings.raw }); blink.join()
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
                roll.add(id, s.recipe.forPhoto(now, cropOf(file, s.shape.aspect), mark).let { if (both) it.copy(photo = it.photo + ("double" to listOf(1f))) else it }, now)
            }
            if (both) { half.delete(); stage.setSecond(null); cam = cam.copy(twice = Twice.First) }
            seed = newSeed(); if (place == Place.Camera) stage.show(liveValues())
            darkroom.develop(shot, toGallery = true); return true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { dir.deleteRecursively(); say(e.message ?: "The camera didn't take that photo. Try again."); return false }
        finally { dng.delete(); cam = cam.copy(shooting = false, glow = false) }
    }

    private fun film() {
        val (w, h) = Reel.sizeFor(cam.shape.aspect); sound(MediaActionSound.START_VIDEO_RECORDING)
        try { reel.start(w, h, uprightDegrees(rotation), allowed(Manifest.permission.RECORD_AUDIO)) } catch (e: IllegalStateException) { say(e.message!!); return }
        cam = cam.copy(recording = true); meters.seconds = 0
        clock = viewModelScope.launch { val t = SystemClock.elapsedRealtime(); while (true) { delay(250); meters.seconds = ((SystemClock.elapsedRealtime() - t) / 1000).toInt() } }
    }
    fun stopFilm() {
        if (!cam.recording) return
        clock?.cancel(); cam = cam.copy(recording = false)
        viewModelScope.launch {
            try {
                val uri = reel.stop(); sound(MediaActionSound.STOP_VIDEO_RECORDING)
                notice.value = if (uri == null) Note("That was too short to save") else Note("Video saved", "Watch") { view(uri, "video/mp4") }
            } catch (e: Exception) { say(e.message ?: "That video couldn't be saved") }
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
            edit = e; stage.setSecond(second)
            stage.show(data.resolve(s.recipe)); stage.setBitmap(bmp); place = Place.Editing(s.id)
        }.onFailure { say(it.message ?: "That photo couldn't be opened") }
    }

    /** Edits are kept on their own; saving is only about the copy in the gallery. */
    private fun keep(): Shot? {
        val id = (place as? Place.Editing)?.id ?: return null; val e = edit ?: return null
        val s = roll.find(id)?.copy(recipe = e.recipe) ?: return null
        roll.update(s); return s
    }
    fun close() {
        val changed = edit?.let { it.recipe != it.started } == true
        keep()?.let { if (changed) darkroom.develop(it, toGallery = false) }
        edit = null; post = null; place = Place.Photos; stage.blank(); stage.setSecond(null)
    }
    fun pause() { if (edit != null) keep(); stopFilm(); bursting = false }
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
        for (id in ids) roll.find(id)?.let { s -> runCatching { darkroom.export(s) }.onSuccess { n++ } }
        say(if (n == ids.size) "Saved $n to your gallery" else "Saved $n of ${ids.size}. Check there's free space and try the rest again.")
    }
    fun paste(ids: Set<String>) {
        val c = copied ?: return
        for (id in ids) roll.find(id)?.let { s ->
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
    override fun onCleared() { stage.close() }
    private companion object { const val BURST = 20 }
}

private fun parseRecipe(s: String) = kotlinx.serialization.json.Json.parseToJsonElement(s) as kotlinx.serialization.json.JsonObject

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel>()
    private lateinit var tilt: OrientationEventListener
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val gravity = object : SensorEventListener {
        var x = 0f; var y = 9.8f
        override fun onSensorChanged(e: SensorEvent) {
            x = x * 0.85f + e.values[0] * 0.15f; y = y * 0.85f + e.values[1] * 0.15f
            // Lying flat there is no telling which way is up, so the line stays where it was.
            if (x * x + y * y > 4f) model.meters.tilt = Math.toDegrees(kotlin.math.atan2(-x, y).toDouble()).toFloat()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(d: Int) {
                if (d == ORIENTATION_UNKNOWN) return
                model.rotation = when (d) { in 45 until 135 -> Surface.ROTATION_270; in 135 until 225 -> Surface.ROTATION_180; in 225 until 315 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }
            }
        }
        if (savedInstanceState == null) shared(intent)
        setContent { ShoegazeTheme { Root(model) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); shared(intent) }
    private fun shared(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val u = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        if (u != null) {
            if (model.edit != null) model.close() else model.place = Place.Photos // lets go of the camera first
            model.import(listOf(u))
        }
    }
    override fun onStart() {
        super.onStart(); tilt.enable()
        (sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))?.let { sensors.registerListener(gravity, it, SensorManager.SENSOR_DELAY_UI) }
    }
    override fun onStop() { super.onStop(); tilt.disable(); sensors.unregisterListener(gravity); model.pause() }
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val shutter = code == KeyEvent.KEYCODE_CAMERA || (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && model.cam.settings.volumeKeys
        if (!shutter || model.place != Place.Camera || !model.cam.permitted) return super.onKeyDown(code, e)
        if (e.repeatCount == 0) model.shoot()
        return true
    }
    override fun onKeyUp(code: Int, e: KeyEvent) = if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && model.cam.settings.volumeKeys && model.place == Place.Camera) true else super.onKeyUp(code, e)
}

@Composable
private fun Root(m: AppModel) {
    val shots by m.roll.shots.collectAsStateWithLifecycle(); val mine by m.book.mine.collectAsStateWithLifecycle(); val stars by m.book.stars.collectAsStateWithLifecycle()
    val busy by m.darkroom.busy.collectAsStateWithLifecycle(); val trouble by m.darkroom.errors.collectAsStateWithLifecycle()
    val notice by m.notice.collectAsStateWithLifecycle()
    val looks = remember(mine) { m.data.looks + mine }
    val view = LocalView.current; val ctx = view.context; val body = LocalBody.current
    val clipboard = remember { ctx.getSystemService(ClipboardManager::class.java) }
    LaunchedEffect(trouble) { trouble?.let { m.say(it); m.darkroom.errors.value = null } }
    LaunchedEffect(notice) { if (notice != null) { delay(if (notice?.key != null) 6000 else 3200); m.notice.value = null } }
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) m.import(it) }
    val pickLut = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) m.addLuts(it) }
    val luts by m.luts.all.collectAsStateWithLifecycle()
    val write = rememberLauncherForActivityResult(RequestPermission()) { ok -> if (!ok) m.say("Allow storage so photos can reach your gallery") }
    val askCamera = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        m.permitted(ok)
        if (!ok) m.say("Turn the camera on for Shoegaze in your phone's settings")
        else if (Build.VERSION.SDK_INT < 29) write.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    val askSound = rememberLauncherForActivityResult(RequestPermission()) { ok -> if (!ok) m.say("Videos will have no sound until you allow the microphone") }
    val askPlace = rememberLauncherForActivityResult(RequestMultiplePermissions()) { got -> if (got.values.any { it }) m.setCamera(m.cam.copy(settings = m.cam.settings.copy(place = true))) else m.say("Allow location for Shoegaze in your phone's settings first") }
    fun share(i: Intent, title: String) = ctx.startActivity(Intent.createChooser(i, title))
    fun send(uris: List<Uri>, to: String? = null) {
        val i = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)))
            .setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Sharing sheets only pass on permission for things named in the clip as well.
        i.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        if (to == null) share(i, "Share photo") else runCatching { ctx.startActivity(i.setPackage(to)) }.onFailure { m.say("Instagram didn't open. Try Share instead.") }
    }
    val update by m.updater.step.collectAsStateWithLifecycle()
    val allowInstall = rememberLauncherForActivityResult(StartActivityForResult()) { (m.updater.step.value as? UpdateStep.NeedsPermission)?.let { s -> if (ctx.packageManager.canRequestPackageInstalls()) m.updater.install(s.release) } }

    Box(Modifier.fillMaxSize()) {
        when (val p = m.place) {
            Place.Camera -> {
                val owner = LocalLifecycleOwner.current
                LaunchedEffect(m.cam.permitted, m.setup) {
                    if (m.cam.permitted) runCatching { m.openCamera(owner) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; m.say(it.message ?: "The camera didn't start") }
                }
                val window = (ctx as? ComponentActivity)?.window
                DisposableEffect(Unit) {
                    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); m.stopFilm(); m.rig.stop() }
                }
                LaunchedEffect(m.cam.glow) { window?.attributes = window.attributes.apply { screenBrightness = if (m.cam.glow) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
                LaunchedEffect(Unit) { while (true) { m.meters.iso = m.rig.iso; m.meters.shutter = m.rig.shutter; delay(400) } }
                BackHandler(m.cam.recording) { m.stopFilm() }
                val last = shots.firstOrNull()
                CameraScreen(m.data, looks, m.cam.copy(last = last, developing = last?.id in busy), CameraActions(
                    set = { s ->
                        if (s.video && !m.cam.video && !m.allowed(Manifest.permission.RECORD_AUDIO)) askSound.launch(Manifest.permission.RECORD_AUDIO)
                        m.setCamera(s)
                    },
                    shoot = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); m.shoot() }, burst = { if (it) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); m.burst(it) },
                    roll = { m.place = Place.Photos }, focus = m.rig::focus, zoom = m::zoom, allow = { askCamera.launch(Manifest.permission.CAMERA) },
                    settings = { m.place = Place.Settings }, code = m::useCode, surprise = m::surprise,
                    star = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); m.book.star(it.id) },
                ), m.meters, stars) { StageView(m.stage, it, fill = true, clear = Color.Black) }
            }
            Place.Settings -> {
                BackHandler { m.place = Place.Camera }
                SettingsScreen(m.cam.settings, BuildConfig.VERSION_NAME, m.cam.can.raw, SettingsActions(back = { m.place = Place.Camera },
                    set = { s ->
                        if (s.place && !m.cam.settings.place && !m.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) askPlace.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        else m.setCamera(m.cam.copy(settings = s))
                    }, check = { m.updater.check(asked = true, m::say) }, source = { m.view("https://github.com/Kono-o/shoegaze".toUri(), null) }))
            }
            Place.Photos -> {
                BackHandler { m.place = Place.Camera }
                RollScreen(m.data, shots, busy, m.copied != null, RollActions(back = { m.place = Place.Camera }, open = { m.open(it) },
                    import = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, delete = { it.forEach(m.roll::delete) },
                    copyEdits = { id -> m.copied = m.roll.find(id)?.recipe; m.say("Edits copied. Pick photos to paste onto.") }, pasteEdits = m::paste, save = { m.saveAll(it) }))
            }
            is Place.Editing -> {
                BackHandler { if (m.post != null) m.post = null else m.close() }
                val e = m.edit ?: return@Box
                key(p.id) {
                    EditScreen(e, looks, m.saving, EditActions(back = m::close, save = { m.save() },
                        share = m::lay, saveLook = m::saveLook, shareLook = m::shareLook, star = { m.book.star(it.id) },
                        pasteLook = { m.addLook(clipboard.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()) },
                        deleteLook = { m.book.remove(it.id) }, showing = m.stage::show,
                        addLut = { pickLut.launch(arrayOf("*/*")) }, deleteLut = { m.luts.remove(it) }), { StageView(m.stage, it, fill = false, clear = body.shell) }, luts = luts, stars = stars)
                }
                m.post?.let { post ->
                    val insta = remember { ctx.packageManager.getLaunchIntentForPackage(INSTAGRAM) != null }
                    PostScreen(post, m.saving, PostActions(back = { m.post = null }, save = { m.savePost(it) }, share = { m.savePost(it) { u -> send(u) } }, instagram = if (insta) { s -> m.savePost(s) { u -> send(u, INSTAGRAM) } } else null))
                }
                m.card?.let { (look, code) -> LookCard(look, code, { share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${look.name}, a look for Shoegaze:\n$code"), "Share look") }) { m.card = null } }
            }
        }
        UpdatePrompt(update, UpdateActions(m.updater::install, m.updater::later, m.updater::skip, { allowInstall.launch(m.updater.permissionPage()) }))
        Notice(notice?.let { n -> n.copy(run = { n.run(); m.notice.value = null }) }, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = if (m.place == Place.Camera) 140.dp else 0.dp)) // clear of the shutter
    }
}

private const val INSTAGRAM = "com.instagram.android"
