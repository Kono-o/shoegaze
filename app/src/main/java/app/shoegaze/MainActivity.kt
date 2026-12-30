package app.shoegaze

import android.Manifest
import android.app.KeyguardManager
import android.provider.MediaStore
import android.view.MotionEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.layout.ContentScale
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.content.edit
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shoegaze.data.*
import app.shoegaze.engine.*
import app.shoegaze.ui.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.core.net.toUri
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Shape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The app. Its two small children below open the same screens in other ways. */
open class MainActivity : ComponentActivity() {
    protected val model by viewModels<AppModel>()
    private lateinit var tilt: OrientationEventListener
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    /** When the screen was last touched. The camera lets the phone fall asleep some time after. */
    var touched by mutableLongStateOf(SystemClock.elapsedRealtime()); private set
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
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
        resources.displayMetrics.let { d -> val h = if (Build.VERSION.SDK_INT >= 30) windowManager.currentWindowMetrics.bounds.let { it.width().toFloat() / it.height() } else d.widthPixels.toFloat() / d.heightPixels; Shape.screen = h.coerceIn(0.4f, 0.75f) }
        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(d: Int) {
                if (d == ORIENTATION_UNKNOWN) return
                // A little past halfway before it turns, so the edges don't flicker.
                val now = when (model.rotation) { Surface.ROTATION_90 -> 270; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 90; else -> 0 }
                if (kotlin.math.abs((d - now + 540) % 360 - 180) < 55) return
                model.rotation = when (d) { in 45 until 135 -> Surface.ROTATION_270; in 135 until 225 -> Surface.ROTATION_180; in 225 until 315 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }
                model.meters.turn = when (model.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_270 -> -90; Surface.ROTATION_180 -> 180; else -> 0 }
            }
        }
        if (savedInstanceState == null) {
            model.startWelcome(this !is LockActivity && this !is CaptureActivity && intent.action == Intent.ACTION_MAIN)
            arrive(intent)
        }
        setContent {
            val settings = model.cam.settings
            CompositionLocalProvider(LocalBadge provides settings.badge) {
                ShoegazeTheme(settings.accent) { Root(model, this) }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_MAIN) model.startWelcome(false)
        arrive(intent)
    }

    /** Opened from a share sheet, a shortcut or one of the phone's own camera buttons. */
    protected open fun arrive(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val all = if (i.action == Intent.ACTION_SEND) listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                if (all.isNotEmpty()) { if (model.edit != null) model.close(); model.place = Place.Photos; model.import(all.take(50)) } // lets go of the camera first
            }
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE -> toCamera(Mode.Photo)
            MediaStore.INTENT_ACTION_VIDEO_CAMERA -> toCamera(Mode.Video)
            SHORTCUT -> toCamera(Mode.entries.firstOrNull { it.name == i.getStringExtra("mode") } ?: Mode.Photo, i.getStringExtra("side") == "front")
        }
    }
    protected fun toCamera(mode: Mode, front: Boolean = model.cam.front) { if (model.edit != null) model.close(); model.place = Place.Camera; model.setCamera(model.cam.copy(mode = mode, front = front)) }

    /** Runs [then] once the phone is unlocked, asking for that if it's needed. */
    fun unlocked(then: () -> Unit) {
        val k = getSystemService(KeyguardManager::class.java)
        if (model.lockedSince == null || !k.isKeyguardLocked) { model.lockedSince = null; then(); return }
        k.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() { model.lockedSince = null; then() } })
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_DOWN) touched = SystemClock.elapsedRealtime(); return super.dispatchTouchEvent(e) }
    override fun onStart() {
        super.onStart(); tilt.enable(); touched = SystemClock.elapsedRealtime()
        // A denied permission may have been changed in Android settings.
        model.permitted(model.allowed(Manifest.permission.CAMERA))
        if (model.lockedSince != null && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) model.lockedSince = null
        (sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER))?.let { sensors.registerListener(gravity, it, SensorManager.SENSOR_DELAY_UI) }
    }
    override fun onStop() { super.onStop(); tilt.disable(); sensors.unregisterListener(gravity); model.pause() }

    private fun volume(code: Int) = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
    private fun ours(code: Int) = model.place == Place.Camera && model.cam.permitted && !model.welcoming && !model.picking && (code == KeyEvent.KEYCODE_CAMERA || volume(code) && model.cam.settings.keys != Keys.Volume)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (!ours(code)) return super.onKeyDown(code, e)
        touched = SystemClock.elapsedRealtime()
        if (volume(code) && model.cam.settings.keys == Keys.Zoom) model.zoom(model.cam.zoom * if (code == KeyEvent.KEYCODE_VOLUME_UP) 1.08f else 1 / 1.08f)
        else if (e.repeatCount == 0) e.startTracking()
        else if (e.repeatCount == 6 && model.cam.mode == Mode.Photo && model.order == null) model.burst(true) // held down
        return true
    }
    override fun onKeyUp(code: Int, e: KeyEvent): Boolean {
        if (!ours(code)) return super.onKeyUp(code, e)
        if (!(volume(code) && model.cam.settings.keys == Keys.Zoom)) { val long = e.eventTime - e.downTime > 450; model.burst(false); if (!long || model.cam.mode != Mode.Photo || model.order != null) model.shoot() }
        return true
    }
    companion object { const val SHORTCUT = "app.shoegaze.CAMERA" }
}

/** Opened over the lock screen. It can take pictures and show those; anything older needs the phone unlocked. */
class LockActivity : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true) else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        super.onCreate(savedInstanceState)
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked && model.lockedSince == null) model.lockedSince = System.currentTimeMillis()
    }
}

/** Opened by another app that wants one photo or one film handed back. */
class CaptureActivity : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setResult(RESULT_CANCELED)
        val i = intent; val film = i.action == MediaStore.ACTION_VIDEO_CAPTURE
        @Suppress("DEPRECATION") val to = i.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
        model.order = Order(film, to, i.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, 0) * 1000L, film && i.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1) == 0)
        model.onFilled = { uri, small -> setResult(RESULT_OK, Intent().apply { if (uri != null) { data = uri; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }; if (small != null) putExtra("data", small) }); finish() }
        if (savedInstanceState == null) model.setCamera(model.cam.copy(mode = if (film) Mode.Video else Mode.Photo, asked = true, smallVideo = model.order?.small == true, front = i.getIntExtra("android.intent.extras.CAMERA_FACING", 0) == 1))
        super.onCreate(savedInstanceState)
    }
    override fun arrive(i: Intent?) {}
}

@Composable
private fun Root(m: AppModel, home: MainActivity) {
    val every by m.roll.shots.collectAsStateWithLifecycle(); val shots = m.lockedSince.let { since -> if (since == null) every else every.filter { it.takenAt >= since } }; val mine by m.book.mine.collectAsStateWithLifecycle(); val stars by m.book.stars.collectAsStateWithLifecycle()
    val busy by m.darkroom.busy.collectAsStateWithLifecycle(); val trouble by m.darkroom.errors.collectAsStateWithLifecycle()
    val notice by m.notice.collectAsStateWithLifecycle()
    val looks = remember(mine) { m.data.looks + mine }
    val view = LocalView.current; val ctx = view.context
    val clipboard = remember { ctx.getSystemService(ClipboardManager::class.java) }
    LaunchedEffect(trouble) { trouble?.let { m.say(it); m.darkroom.errors.value = null } }
    LaunchedEffect(notice) { if (notice != null) { delay(if (notice?.key != null) 6000 else 3200); m.notice.value = null } }
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { if (it.isNotEmpty()) m.import(it) }
    val openLook = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) {
        if (it != null) m.readLook(it)
    }
    var charmShortcut by remember { mutableStateOf(false) }
    var exportingPack by remember { mutableStateOf(false) }
    val savePreset = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { m.writeLook(it) }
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
        if (uris.isEmpty()) return
        val kinds = uris.map { ctx.contentResolver.getType(it) ?: "image/jpeg" }.distinct()
        val i = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)))
            .setType(kinds.singleOrNull() ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Sharing sheets only pass on permission for things named in the clip as well.
        i.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        if (to == null) share(i, "Share") else runCatching { ctx.startActivity(i.setPackage(to)) }.onFailure { m.say("Instagram didn't open. Try Share instead.") }
    }
    var asked by remember { mutableStateOf(false) }
    val update by m.updater.step.collectAsStateWithLifecycle()
    val allowInstall = rememberLauncherForActivityResult(StartActivityForResult()) { (m.updater.step.value as? UpdateStep.NeedsPermission)?.let { s -> if (ctx.packageManager.canRequestPackageInstalls()) m.updater.install(s.release) } }

    if (m.welcoming) {
        Welcome(m.data, sign = { author, mark ->
            val initials = creditInitials(author)
            m.setCamera(m.cam.copy(settings = m.cam.settings.copy(author = author, initials = initials, watermark = mark)))
        }, skip = { m.finishWelcome(null) }, start = { look ->
            m.finishWelcome(look)
            asked = true
            askCamera.launch(Manifest.permission.CAMERA)
        }, editPhoto = {
            m.finishWelcome(null)
            m.place = Place.Photos
            home.unlocked { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
        })
        return
    }

    val source = remember(m.place, m.cam.front, m.cam.lens, m.edit) { Any() }
    val proofs = remember(source, m.edit?.recipe, m.cam.settings.liveTiles) {
        if (!m.cam.settings.liveTiles) null else LookPreviews(m.place == Place.Camera, source, m::thumbnail)
    }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPreviews provides proofs) {
            when (val p = m.place) {
                Place.Camera -> {
                    val owner = LocalLifecycleOwner.current; val window = home.window
                    LaunchedEffect(m.cam.permitted, m.setup) {
                        if (m.cam.permitted) runCatching { m.openCamera(owner) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; m.say(it.message ?: "The camera didn't start") }
                    }
                    DisposableEffect(Unit) { onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); m.closeCamera() } }
                    val working = m.cam.busy || m.cam.counting > 0 || m.cam.bursting > 0
                    LaunchedEffect(home.touched, working) { // awake while it's being used, then the phone's own timer takes over
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (!working) { delay(120_000); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                    }
                    LaunchedEffect(m.cam.glow) { window.attributes = window.attributes.apply { screenBrightness = if (m.cam.glow) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
                    LaunchedEffect(Unit) { var n = 0; while (true) { m.meters.activeId = m.rig.activeId; m.meters.aperture = m.rig.aperture; m.meters.iso = m.rig.iso; m.meters.shutter = m.rig.shutter; if (n++ % 12 == 0) m.rest(); delay(400) } }
                    BackHandler(m.cam.busy) { m.shoot() }
                    val last = shots.firstOrNull()
                    // On a tablet or an unfolded phone the camera keeps the proportions of a camera.
                    BoxWithConstraints(Modifier.fillMaxSize().background(Panel.Black), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxHeight().widthIn(max = maxHeight * 0.7f)) {
                    CameraScreen(m.data, looks, m.cam.copy(last = last, developing = last?.id in busy), CameraActions(
                        set = { s ->
                            if (s.mode == Mode.Video && m.cam.mode != Mode.Video && !m.allowed(Manifest.permission.RECORD_AUDIO)) askSound.launch(Manifest.permission.RECORD_AUDIO)
                            m.setCamera(s)
                        },
                        shoot = { view.land(); m.shoot() }, burst = { if (it) view.land(); m.burst(it) },
                        roll = { if (last != null) m.place = Place.Viewing(last.id) else home.unlocked { m.place = Place.Photos } }, focus = m.rig::focus, zoom = m::zoom, allow = {
                            // After a second refusal Android stops asking, so the settings page is the only way left.
                            if (asked && !home.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri()))
                            else { asked = true; askCamera.launch(Manifest.permission.CAMERA) }
                        },
                        design = { home.unlocked { charmShortcut = true; m.place = Place.Settings } },
                        settings = { home.unlocked { charmShortcut = false; m.place = Place.Settings } }, code = { f -> home.unlocked { m.useCode(f) } }, surprise = m::surprise,
                        star = { m.book.star(it.id) }, preview = m::preview, previewShape = m::previewShape, pause = m::pauseFilm, snap = { view.land(); m.snap() },
                    ), m.meters, stars, m.picking, { m.picking = it }) { StageView(m.stage, it, fill = true, clear = Color.Black) }
                    } }
                    m.offered?.let { s -> Offer(shots.firstOrNull { it.id == s.id } ?: s, m.saving, { m.settle(true) }) { m.settle(false) } }
                }
                Place.Settings -> {
                    BackHandler { m.place = Place.Camera }
                    SettingsScreen(m.cam.settings, BuildConfig.VERSION_NAME, m.cam.can, SettingsActions(back = { m.place = Place.Camera },
                        set = { s ->
                            if (s.place && !m.cam.settings.place && !m.allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) askPlace.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                            else m.setCamera(m.cam.copy(settings = s))
                        }, closeCharm = if (charmShortcut) ({ charmShortcut = false; m.place = Place.Camera }) else null,
                        lookCount = mine.size, exportLooks = { exportingPack = true },
                        importLooks = { openLook.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                        check = { m.updater.check(asked = true, m::say) }, source = { m.view("https://github.com/Kono-o/shoegaze".toUri(), null) },
                        choose = { runCatching { ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }.onFailure { m.say("This phone doesn't let you choose a camera app") } }))
                }
                Place.Photos -> {
                    BackHandler { m.place = Place.Camera }
                    RollScreen(m.data, shots, busy, m.copied != null, RollActions(back = { m.place = Place.Camera }, open = { m.place = Place.Viewing(it.id) },
                        import = { home.unlocked { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } }, delete = { m.delete(it) },
                        copyEdits = { id -> m.copied = m.roll.find(id)?.recipe; m.say("Edits copied. Pick photos to paste onto.") }, pasteEdits = m::paste, save = { m.saveAll(it) },
                        share = { ids -> home.unlocked { m.lend(ids) { send(it) } } }), m.pile) { m.pile = it }
                }
                is Place.Viewing -> {
                    BackHandler { m.place = Place.Photos }
                    ViewScreen(m.data, shots.filter { m.pile.has(it) || it.id == p.id }, p.id, busy, ViewActions(back = { m.place = Place.Photos }, seeing = { m.seen = it }, star = { m.roll.star(it) }, share = { s -> home.unlocked { m.lend(setOf(s.id)) { send(it) } } },
                        original = { s -> home.unlocked { m.saveOriginal(s) } },
                        edit = { s -> home.unlocked { m.open(s) } }, delete = { m.delete(setOf(it)) }, map = { x, y -> home.unlocked { m.view("geo:$x,$y?q=$x,$y".toUri(), null) } }))
                }
                is Place.Editing -> {
                    BackHandler { if (m.post != null) m.post = null else m.close() }
                    val e = m.edit ?: return@CompositionLocalProvider
                    LaunchedEffect(p.id, e.recipe.wantsPeople) { if (e.recipe.wantsPeople) m.meet() }
                    key(p.id) { Box(if (m.post != null) Modifier.clearAndSetSemantics {} else Modifier) { // out of a screen reader's way while covered
                        EditScreen(e, looks, m.saving, EditActions(back = m::close, save = { m.save() },
                            share = m::lay, saveLook = m::saveLook, updateLook = m::updateLook, shareLook = m::shareLook, star = { m.book.star(it.id) },
                            importLook = { openLook.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                            exportLook = { m.prepareLook()?.let { savePreset.launch(it) } },
                            pasteLook = { m.addLook(clipboard.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()) },
                            deleteLook = { m.book.remove(it.id) }, showing = m.stage::show,
                            addLut = { pickLut.launch(arrayOf("*/*")) }, deleteLut = { m.luts.remove(it) }), { StageView(m.stage, it, fill = false, clear = Color.Black) }, luts = luts, stars = stars)
                    } }
                    m.post?.let { post ->
                        val insta = remember { ctx.packageManager.getLaunchIntentForPackage(INSTAGRAM) != null }
                        PostScreen(post, m.saving, PostActions(back = { m.post = null }, save = { m.savePost(it) }, share = { m.savePost(it) { u -> send(u) } }, instagram = if (insta) { s -> m.savePost(s) { u -> send(u, INSTAGRAM) } } else null))
                    }
                    m.card?.let { (look, code) -> LookCard(look, code, { share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${look.name}, a look for Shoegaze:\n$code"), "Share look") }) { m.card = null } }
                }
            }
        }
        if (exportingPack) PackPicker(mine, false, { exportingPack = false }) {
            exportingPack = false
            savePreset.launch(m.preparePack(it))
        }
        m.incoming?.let { PackPicker(it, true, { m.incoming = null }, m::importPack) }
        UpdatePrompt(update, UpdateActions(m.updater::install, m.updater::later, m.updater::skip, { allowInstall.launch(m.updater.permissionPage()) }))
        Notice(notice?.let { n -> n.copy(run = { n.run(); m.notice.value = null }) }, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = if (m.place == Place.Camera) 264.dp else if (m.place is Place.Viewing) 60.dp else 0.dp)) // clear of the controls
    }
}

private const val INSTAGRAM = "com.instagram.android"

/** The photo another app asked for, to take or leave. */
@Composable
private fun Offer(s: Shot, saving: Boolean, onUse: () -> Unit, onAgain: () -> Unit) {
    BackHandler(onBack = onAgain); val img = rememberPicture(s.id to s.thumbStamp) { android.graphics.BitmapFactory.decodeFile(s.view.path) }
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { if (img != null) Image(img, "Your photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else Text("Developing", color = Panel.Dim) }
        Row(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(10.dp)) { Pill("Take again", onAgain, Modifier.weight(1f), enabled = !saving); Pill(if (saving) "Saving" else "Use photo", onUse, Modifier.weight(1f), strong = true, enabled = img != null && !saving) }
    }
}
