package app.shoegaze.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.location.Location
import android.location.LocationManager
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.shoegaze.data.Codes
import app.shoegaze.engine.GlStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

enum class Flash(val label: String) { Off("Flash off"), Auto("Flash auto"), On("Flash on"), Torch("Light on") }

/** What the camera is being opened for. Changing any of it reopens the camera. */
data class Setup(val front: Boolean = false, val video: Boolean = false, val night: Boolean = false, val raw: Boolean = false, val codes: Boolean = true)

/** Manual settings. Null leaves that one to the phone. [focus] runs from 0, far away, to 1, as close as it goes. */
data class Pro(val iso: Int? = null, val shutter: Long? = null, val white: Int = CameraMetadata.CONTROL_AWB_MODE_AUTO, val focus: Float? = null) {
    val touched get() = this != Pro()
}

/** What this camera can do, so the screen only offers things that work. */
data class Abilities(
    val zooms: List<Float> = listOf(1f), val iso: IntRange? = null, val shutter: LongRange? = null, val focus: Boolean = false,
    val whites: List<Int> = emptyList(), val night: Boolean = false, val raw: Boolean = false, val light: Boolean = false,
)

/** CameraX, set up to hand over the plainest picture the phone can give. */
class CameraRig(private val context: Context, private val stage: GlStage) {
    private val main = ContextCompat.getMainExecutor(context)
    private val reader by lazy { Executors.newSingleThreadExecutor() }
    private var provider: ProcessCameraProvider? = null
    private var extensions: ExtensionsManager? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var nearest = 0f
    private var setup = Setup()
    private var pro = Pro()
    private var locked = false
    private var where: Location? = null

    /** Told what a QR code in view says. Called off the main thread. */
    @Volatile var onCode: ((String) -> Unit)? = null
    /** ISO and shutter time the phone last used. */
    @Volatile var iso = 100; private set
    @Volatile var shutter = 10_000_000L; private set

    @OptIn(ExperimentalCamera2Interop::class)
    suspend fun start(owner: LifecycleOwner, s: Setup): Abilities {
        val p = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
        val wanted = if (s.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val selector = if (p.hasCamera(wanted)) wanted
            else p.availableCameraInfos.firstOrNull()?.cameraSelector ?: error("This phone has no camera Shoegaze can use")
        val info = p.getCameraInfo(selector); val c2 = Camera2CameraInfo.from(info)
        val ext = extensions ?: try { ExtensionsManager.getInstance(context, p).also { extensions = it } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Shoegaze", "extensions", e); null }
        val canNight = ext?.isExtensionAvailable(selector, ExtensionMode.NIGHT) == true
        val canRaw = ImageCapture.OUTPUT_FORMAT_RAW_JPEG in ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats
        val night = s.night && canNight && !s.video; val raw = s.raw && canRaw && !night && !s.video

        val ratio = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        fun sized(size: Size) = ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
            .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()

        val preview = Preview.Builder().setResolutionSelector(sized(if (s.video) Size(1920, 1440) else Size(1440, 1080)))
            .also { if (!night) { plain(it, info); watch(it) } }.build()
        preview.setSurfaceProvider(main) { request ->
            val r = request.resolution; val sideways = info.sensorRotationDegrees % 180 != 0
            stage.openCamera(r.width, r.height, if (sideways) r.height else r.width, if (sideways) r.width else r.height) { surface, release ->
                request.provideSurface(surface, main) { release() }
            }
        }
        val shot = if (s.video) null else ImageCapture.Builder()
            .setCaptureMode(if (night) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY) // single frame, no multi-shot HDR
            .setJpegQuality(97).setResolutionSelector(sized(Size(4096, 3072)))
            .also { if (raw) it.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG); if (!night) plain(it, info) }.build()
        val codes = if (s.codes && !s.video && !night && !raw) ImageAnalysis.Builder().setResolutionSelector(sized(Size(1280, 960)))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { it.setAnalyzer(reader, ::look) } else null

        p.unbindAll()
        val lens = if (night) ext.getExtensionEnabledCameraSelector(selector, ExtensionMode.NIGHT) else selector
        val uses = listOfNotNull<UseCase>(preview, shot, codes).toTypedArray()
        camera = try { p.bindToLifecycle(owner, lens, *uses) }
            // Some phones can't run three streams at once. Reading codes is the one to give up.
            catch (e: IllegalArgumentException) { if (codes == null) throw e; p.unbindAll(); p.bindToLifecycle(owner, lens, preview, shot) }
        capture = shot; setup = s.copy(night = night, raw = raw); locked = false

        val caps = c2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val manual = !night && caps != null && CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps
        nearest = if (night) 0f else c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val z = info.zoomState.value
        return Abilities(
            zooms = zoomStops(z?.minZoomRatio ?: 1f, z?.maxZoomRatio ?: 1f),
            iso = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.takeIf { manual }?.let { it.lower..it.upper },
            shutter = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.takeIf { manual }?.let { it.lower..minOf(it.upper, LONGEST) },
            focus = nearest > 0f,
            whites = if (night) emptyList() else c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES).orEmpty().filter { it in WHITES }.sortedBy { WHITES.keys.indexOf(it) },
            night = canNight, raw = canRaw, light = info.hasFlashUnit())
    }

    fun stop() { provider?.unbindAll(); camera = null; capture = null }

    /**
     * Turns off the phone's own sharpening, noise smearing and tone curve where it lets us.
     * Those are what make filters on phone photos look like filters on phone photos.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun plain(b: ExtendableBuilder<*>, info: CameraInfo) {
        val c = Camera2CameraInfo.from(info); val x = Camera2Interop.Extender(b)
        fun IntArray?.has(v: Int) = this != null && v in this
        val edge = c.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
        if (edge.has(CameraMetadata.EDGE_MODE_OFF)) x.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
        val nr = c.getCameraCharacteristic(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
        if (nr.has(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)) x.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL)
        else if (nr.has(CameraMetadata.NOISE_REDUCTION_MODE_FAST)) x.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
        val tone = c.getCameraCharacteristic(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
        if (tone.has(CameraMetadata.TONEMAP_MODE_PRESET_CURVE)) {
            x.setCaptureRequestOption(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_PRESET_CURVE)
            x.setCaptureRequestOption(CaptureRequest.TONEMAP_PRESET_CURVE, CameraMetadata.TONEMAP_PRESET_CURVE_SRGB)
        }
    }

    /** Remembers what the phone chose, so taking over one setting starts from the picture on screen. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun watch(b: ExtendableBuilder<*>) {
        Camera2Interop.Extender(b).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, r: TotalCaptureResult) {
                r.get(CaptureResult.SENSOR_SENSITIVITY)?.let { iso = it }; r.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { shutter = it }
            }
        })
    }

    private var lastLook = 0L
    private fun look(frame: ImageProxy) { frame.use {
        val now = System.currentTimeMillis(); val tell = onCode
        if (tell == null || now - lastLook < 400) return
        lastLook = now
        val y = it.planes[0]; val bytes = ByteArray(y.buffer.remaining()).also(y.buffer::get)
        // The last row may stop short of the full stride.
        val rows = if (bytes.size < y.rowStride * it.height) it.height - 1 else it.height
        Codes.read(bytes, y.rowStride, it.width, rows)?.let(tell)
    } }

    /** [x], [y] from 0 to 1 across the whole upright 3:4 frame. [hold] keeps focus and exposure there until released. */
    fun focus(x: Float, y: Float, hold: Boolean = false) {
        val cam = camera ?: return
        if (locked) { locked = false; tune(pro) }
        @Suppress("DEPRECATION")
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val point = DisplayOrientedMeteringPointFactory(display, cam.cameraInfo, 1f, 1f).createPoint(x, y)
        val done = cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).also { if (hold) it.disableAutoCancel() }.build())
        if (hold) done.addListener({ if (camera === cam) { locked = true; tune(pro) } }, main)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun tune(p: Pro) {
        pro = p
        val cam = camera ?: return; if (setup.night) return
        val o = CaptureRequestOptions.Builder()
        if (p.iso != null || p.shutter != null) {
            // Set one and the other follows, keeping the brightness as it was.
            val light = iso.toDouble() * shutter
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            o.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, p.iso ?: (light / p.shutter!!).coerceIn(50.0, 12800.0).toInt())
            o.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, p.shutter ?: (light / p.iso!!).coerceIn(50_000.0, 100_000_000.0).toLong())
        } else if (locked) o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        if (p.white != CameraMetadata.CONTROL_AWB_MODE_AUTO) o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, p.white)
        else if (locked) o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
        if (p.focus != null && nearest > 0f) {
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            o.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, p.focus * p.focus * nearest)
        }
        Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(o.build())
    }

    fun zoomTo(ratio: Float): Float {
        val cam = camera ?: return 1f; val z = cam.cameraInfo.zoomState.value ?: return 1f
        val to = ratio.coerceIn(z.minZoomRatio, z.maxZoomRatio)
        cam.cameraControl.setZoomRatio(to); return to
    }

    fun light(on: Boolean) { camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(on) }

    /** Brightness in stops, before the shutter: real exposure rather than an edit. */
    fun exposure(stops: Float) {
        val cam = camera ?: return; val s = cam.cameraInfo.exposureState
        if (!s.isExposureCompensationSupported) return
        val i = (stops / s.exposureCompensationStep.toFloat()).roundToInt()
        cam.cameraControl.setExposureCompensationIndex(i.coerceIn(s.exposureCompensationRange.lower, s.exposureCompensationRange.upper))
    }

    /** Finds out roughly where the phone is, for photos that should remember it. Needs permission first. */
    @SuppressLint("MissingPermission")
    fun locate(on: Boolean) {
        where = null; if (!on) return
        val lm = context.getSystemService(LocationManager::class.java)
        runCatching {
            where = lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.filter { System.currentTimeMillis() - it.time < 10 * 60_000 }.maxByOrNull { it.time }
            val best = lm.getProviders(true).let { l -> listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { it in l } } ?: return
            androidx.core.location.LocationManagerCompat.getCurrentLocation(lm, best, null as android.os.CancellationSignal?, main) { if (it != null) where = it }
        }.onFailure { Log.w("Shoegaze", "location", it) }
    }

    /** [rotation] is a Surface.ROTATION_* saying how the phone is being held. [dng] also gets the sensor's raw file when that's on. */
    suspend fun take(file: File, flash: Flash, rotation: Int = Surface.ROTATION_0, mirror: Boolean = true, dng: File? = null) = suspendCancellableCoroutine { c ->
        val cap = capture ?: return@suspendCancellableCoroutine c.resumeWithException(IllegalStateException("The camera isn't ready yet"))
        cap.flashMode = when (flash) { Flash.Off, Flash.Torch -> ImageCapture.FLASH_MODE_OFF; Flash.Auto -> ImageCapture.FLASH_MODE_AUTO; Flash.On -> ImageCapture.FLASH_MODE_ON }
        cap.targetRotation = rotation
        // Mirrored selfies match what was on screen.
        val meta = ImageCapture.Metadata().apply { isReversedHorizontal = mirror && setup.front; location = where }
        fun to(f: File) = ImageCapture.OutputFileOptions.Builder(f).setMetadata(meta).build()
        val raw = dng?.takeIf { setup.raw }; var left = if (raw != null) 2 else 1
        val heard = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { if (--left == 0 && c.isActive) c.resume(Unit) }
            override fun onError(e: ImageCaptureException) { if (c.isActive) c.resumeWithException(IllegalStateException("The camera didn't take that photo. Try again.", e)) }
        }
        if (raw != null) cap.takePicture(to(raw), to(file), main, heard) else cap.takePicture(to(file), main, heard)
    }

    companion object {
        private const val LONGEST = 1_000_000_000L // a second; longer would freeze the viewfinder
        val WHITES = linkedMapOf(CameraMetadata.CONTROL_AWB_MODE_AUTO to "Auto", CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT to "Daylight", CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "Cloudy",
            CameraMetadata.CONTROL_AWB_MODE_SHADE to "Shade", CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT to "Bulb", CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT to "Tube")
        /** The widest lens, then the usual steps this camera reaches. */
        fun zoomStops(min: Float, max: Float) = (listOfNotNull(min.takeIf { it < 0.95f }) + listOf(1f, 2f, 5f, 10f).filter { it == 1f || it <= max * 0.6f }).take(5)
        private fun IntArray?.orEmpty() = this ?: IntArray(0)
    }
}

/** How far clockwise a picture framed in portrait has to turn to come out upright. */
fun uprightDegrees(rotation: Int) = when (rotation) { Surface.ROTATION_90 -> 270; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 90; else -> 0 }
