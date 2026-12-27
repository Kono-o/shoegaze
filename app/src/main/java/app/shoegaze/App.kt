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
import androidx.compose.foundation.layout.safeDrawingPadding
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
import app.shoegaze.engine.*
import app.shoegaze.ui.*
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
    val darkroom by lazy { Darkroom(this, data, roll, luts) }
}

sealed interface Place { data object Camera : Place; data object Photos : Place; data class Editing(val id: String) : Place }

class AppModel(app: Application) : AndroidViewModel(app) {
    private val sg = app as ShoegazeApp
    val data = sg.data; val roll = sg.roll; val book = sg.looks; val darkroom = sg.darkroom; val luts = sg.luts
    private val prefs = app.getSharedPreferences("camera", Context.MODE_PRIVATE)

    var place by mutableStateOf<Place>(Place.Camera)
    var cam by mutableStateOf(CameraState(
        recipe = prefs.getString("recipe", null)?.let { runCatching { recipeFromJson(parseRecipe(it)) }.getOrNull() } ?: Recipe(look = "shoegaze"),
        permitted = ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED))
    var front by mutableStateOf(false)
    var edit by mutableStateOf<Edit?>(null)
    var saving by mutableStateOf(false)
    var copied by mutableStateOf<Recipe?>(null)
    val notice = MutableStateFlow<String?>(null)
    var rotation = Surface.ROTATION_0
    private var countdown: Job? = null
    /** Decides where leaks and dust land. The photo reuses the one on screen, so it matches. */
    private var seed = newSeed()

    val stage = GlStage(data, "view", luts::load) { say(it.message ?: "The film engine stopped") }
    val rig = CameraRig(app, stage)

    init { stage.show(liveValues()) }

    fun say(text: String) { notice.value = text }
    fun setCamera(s: CameraState) {
        val changed = s.recipe != cam.recipe || s.shape != cam.shape
        cam = s
        if (changed) { stage.show(liveValues()); prefs.edit { putString("recipe", s.recipe.toJson().toString()) } }
    }
    /** The LCD shows the picture inside the frame. Paper borders appear on the finished photo. */
    fun liveValues(): Values {
        val c = Photos.cropFor(cam.shape.aspect, 3, 4)
        return data.resolve(cam.recipe.forPhoto(System.currentTimeMillis(), seed = seed)).with("crop", *c.toFloatArray()).with("frame", 0f)
    }

    fun shoot() {
        if (countdown?.isActive == true) { countdown?.cancel(); cam = cam.copy(counting = 0); return }
        if (cam.shooting) return
        countdown = viewModelScope.launch {
            for (n in cam.timer downTo 1) { cam = cam.copy(counting = n); delay(1000) }
            cam = cam.copy(counting = 0, shooting = true)
            val id = roll.newId(); val dir = roll.dir(id)
            try {
                val blink = launch { delay(120); cam = cam.copy(shooting = false) }
                val file = File(dir, "original.jpg"); val recipe = cam.recipe; val shape = cam.shape; val mark = seed
                rig.take(file, cam.flash, rotation); blink.join()
                val now = System.currentTimeMillis()
                val shot = withContext(Dispatchers.IO) { roll.add(id, recipe.forPhoto(now, cropOf(file, shape.aspect), mark), now) }
                seed = newSeed(); if (place == Place.Camera) stage.show(liveValues())
                darkroom.develop(shot, toGallery = true)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { dir.deleteRecursively(); say(e.message ?: "The camera didn't take that photo. Try again.") }
            finally { cam = cam.copy(shooting = false) }
        }
    }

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
            val (bmp, auto) = withContext(Dispatchers.IO) { Photos.decode(s.original, 2048).let { it to autoCorrect(Photos.samples(it)) } }
            edit = Edit(data, s.recipe, bmp.width.toFloat() / bmp.height, auto)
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
        edit = null; place = Place.Photos; stage.blank()
    }
    fun pause() { if (edit != null) keep() }
    fun save(then: (Uri) -> Unit = { say("Saved to your gallery") }) {
        val s = keep() ?: return
        viewModelScope.launch { saving = true; try { then(darkroom.export(s)) } catch (e: Exception) { say(e.message ?: "That photo couldn't be saved") } finally { saving = false } }
    }
    fun saveAll(ids: Set<String>) = viewModelScope.launch {
        var n = 0
        for (id in ids) roll.find(id)?.let { s -> runCatching { darkroom.export(s) }.onSuccess { n++ } }
        say(if (n == ids.size) "Saved $n to your gallery" else "Saved $n of ${ids.size}. Check there's free space and try the rest again.")
    }
    fun paste(ids: Set<String>) {
        val c = copied ?: return
        for (id in ids) roll.find(id)?.let { s ->
            // Crop, masks and the date belong to the photo, so they stay as they were.
            val n = s.copy(recipe = c.copy(photo = s.recipe.photo)); roll.update(n); darkroom.develop(n, toGallery = false)
        }
        say("Pasted onto ${ids.size} ${if (ids.size == 1) "photo" else "photos"}")
    }
    fun saveLook(name: String) {
        val e = edit ?: return; val l = data.bake(e.recipe, "my-${System.currentTimeMillis()}", name)
        book.add(l); e.step(e.recipe.load(l).copy(vibes = emptyMap())); say("Saved $name to your looks")
    }
    fun pasteLook(text: String) {
        val l = LookCode.decode(text, data, "my-${System.currentTimeMillis()}") ?: return say("Copy a Shoegaze look code first, then paste it here")
        book.add(l); edit?.let { it.step(it.recipe.load(l)) }; say("Added ${l.name} to your looks")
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
}

private fun parseRecipe(s: String) = kotlinx.serialization.json.Json.parseToJsonElement(s) as kotlinx.serialization.json.JsonObject

class MainActivity : ComponentActivity() {
    private val model by viewModels<AppModel>()
    private lateinit var tilt: OrientationEventListener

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
    override fun onStart() { super.onStart(); tilt.enable() }
    override fun onStop() { super.onStop(); tilt.disable(); model.pause() }
}

@Composable
private fun Root(m: AppModel) {
    val shots by m.roll.shots.collectAsStateWithLifecycle(); val mine by m.book.mine.collectAsStateWithLifecycle()
    val busy by m.darkroom.busy.collectAsStateWithLifecycle(); val trouble by m.darkroom.errors.collectAsStateWithLifecycle()
    val notice by m.notice.collectAsStateWithLifecycle()
    val looks = remember(mine) { m.data.looks + mine }
    val view = LocalView.current; val ctx = view.context; val body = LocalBody.current
    val clipboard = remember { ctx.getSystemService(ClipboardManager::class.java) }
    LaunchedEffect(trouble) { trouble?.let { m.say(it); m.darkroom.errors.value = null } }
    LaunchedEffect(notice) { if (notice != null) { delay(3200); m.notice.value = null } }
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) m.import(it) }
    val pickLut = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) m.addLuts(it) }
    val luts by m.luts.all.collectAsStateWithLifecycle()
    val write = rememberLauncherForActivityResult(RequestPermission()) { ok -> if (!ok) m.say("Allow storage so photos can reach your gallery") }
    val askCamera = rememberLauncherForActivityResult(RequestPermission()) { ok ->
        m.cam = m.cam.copy(permitted = ok)
        if (!ok) m.say("Turn the camera on for Shoegaze in your phone's settings")
        else if (Build.VERSION.SDK_INT < 29) write.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
    fun share(i: Intent, title: String) = ctx.startActivity(Intent.createChooser(i, title))

    Box(Modifier.fillMaxSize()) {
        when (val p = m.place) {
            Place.Camera -> {
                val owner = LocalLifecycleOwner.current
                LaunchedEffect(m.cam.permitted, m.front) {
                    if (m.cam.permitted) runCatching { m.stage.show(m.liveValues()); m.rig.start(owner, m.front) }.onFailure { if (it !is kotlinx.coroutines.CancellationException) m.say(it.message ?: "The camera didn't start") }
                }
                DisposableEffect(Unit) {
                    val w = (ctx as? ComponentActivity)?.window; w?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); m.rig.stop() }
                }
                val last = shots.firstOrNull()
                CameraScreen(m.data, looks, m.cam.copy(last = last, developing = last?.id in busy), CameraActions(
                    recipe = { m.setCamera(m.cam.copy(recipe = it)) },
                    flash = { m.cam = m.cam.copy(flash = Flash.entries[(m.cam.flash.ordinal + 1) % 3]) },
                    timer = { m.cam = m.cam.copy(timer = when (m.cam.timer) { 0 -> 3; 3 -> 10; else -> 0 }) },
                    shape = { m.setCamera(m.cam.copy(shape = Shape.entries[(m.cam.shape.ordinal + 1) % 3])) },
                    grid = { m.cam = m.cam.copy(grid = !m.cam.grid) }, flip = { m.front = !m.front; m.cam = m.cam.copy(zoom = 1f, brightness = 0f) },
                    shoot = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); m.shoot() }, roll = { m.place = Place.Photos },
                    focus = m.rig::focus, zoom = { m.cam = m.cam.copy(zoom = m.rig.zoomBy(it)) },
                    brightness = { m.cam = m.cam.copy(brightness = it); m.rig.exposure(it) }, allow = { askCamera.launch(Manifest.permission.CAMERA) },
                )) { StageView(m.stage, it, fill = true, clear = Color.Black) }
            }
            Place.Photos -> {
                BackHandler { m.place = Place.Camera }
                RollScreen(m.data, shots, busy, m.copied != null, RollActions(back = { m.place = Place.Camera }, open = { m.open(it) },
                    import = { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, delete = { it.forEach(m.roll::delete) },
                    copyEdits = { id -> m.copied = m.roll.find(id)?.recipe; m.say("Edits copied. Pick photos to paste onto.") }, pasteEdits = m::paste, save = { m.saveAll(it) }))
            }
            is Place.Editing -> {
                BackHandler { m.close() }
                val e = m.edit ?: return@Box
                key(p.id) {
                    EditScreen(e, looks, m.saving, EditActions(back = m::close, save = { m.save() },
                        share = { m.save { uri -> share(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share photo") } },
                        saveLook = m::saveLook,
                        shareLook = {
                            val l = m.data.bake(e.recipe, "shared", m.data.lookOf(e.recipe).name)
                            share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${l.name}, a look for Shoegaze:\n${LookCode.encode(l)}"), "Share look")
                        },
                        pasteLook = { m.pasteLook(clipboard.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()) },
                        deleteLook = { m.book.remove(it.id) }, showing = m.stage::show,
                        addLut = { pickLut.launch(arrayOf("*/*")) }, deleteLut = { m.luts.remove(it) }), { StageView(m.stage, it, fill = false, clear = body.shell) }, luts = luts)
                }
            }
        }
        Notice(notice, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
}
