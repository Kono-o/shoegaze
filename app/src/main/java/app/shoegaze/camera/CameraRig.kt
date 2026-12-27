package app.shoegaze.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import app.shoegaze.engine.GlStage
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

enum class Flash(val label: String) { Off("Flash off"), Auto("Flash auto"), On("Flash on") }

/** CameraX, set up to hand over the plainest picture the phone can give. */
class CameraRig(private val context: Context, private val stage: GlStage) {
    private val main = ContextCompat.getMainExecutor(context)
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null

    suspend fun start(owner: LifecycleOwner, front: Boolean) {
        val p = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
        val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val selector = if (p.hasCamera(wanted)) wanted
            else p.availableCameraInfos.firstOrNull()?.cameraSelector ?: error("This phone has no camera Shoegaze can use")
        val info = p.getCameraInfo(selector)
        val ratio = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)

        val preview = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                .setResolutionStrategy(ResolutionStrategy(Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
            .also { plain(it, info) }.build()
        preview.setSurfaceProvider(main) { request ->
            val s = request.resolution
            val sideways = info.sensorRotationDegrees % 180 != 0
            stage.openCamera(s.width, s.height, if (sideways) s.height else s.width, if (sideways) s.width else s.height) { surface, release ->
                request.provideSurface(surface, main) { release() }
            }
        }
        val shot = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY) // single frame, no multi-shot HDR
            .setJpegQuality(97)
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                .setResolutionStrategy(ResolutionStrategy(Size(4096, 3072), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
            .also { plain(it, info) }.build()
        p.unbindAll()
        camera = p.bindToLifecycle(owner, selector, preview, shot)
        capture = shot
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

    /** [x], [y] from 0 to 1 across the whole upright 3:4 frame. */
    fun focus(x: Float, y: Float) {
        val cam = camera ?: return
        @Suppress("DEPRECATION")
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val point = DisplayOrientedMeteringPointFactory(display, cam.cameraInfo, 1f, 1f).createPoint(x, y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    fun zoomBy(k: Float): Float {
        val cam = camera ?: return 1f; val z = cam.cameraInfo.zoomState.value ?: return 1f
        val to = (z.zoomRatio * k).coerceIn(z.minZoomRatio, z.maxZoomRatio)
        cam.cameraControl.setZoomRatio(to); return to
    }

    /** Brightness in stops, before the shutter: real exposure rather than an edit. */
    fun exposure(stops: Float) {
        val cam = camera ?: return; val s = cam.cameraInfo.exposureState
        if (!s.isExposureCompensationSupported) return
        val i = (stops / s.exposureCompensationStep.toFloat()).roundToInt()
        cam.cameraControl.setExposureCompensationIndex(i.coerceIn(s.exposureCompensationRange.lower, s.exposureCompensationRange.upper))
    }

    /** [rotation] is a Surface.ROTATION_* saying how the phone is being held. */
    suspend fun take(file: File, flash: Flash, rotation: Int = Surface.ROTATION_0) = suspendCancellableCoroutine { c ->
        val cap = capture ?: return@suspendCancellableCoroutine c.resumeWithException(IllegalStateException("The camera isn't ready yet"))
        cap.flashMode = when (flash) { Flash.Off -> ImageCapture.FLASH_MODE_OFF; Flash.Auto -> ImageCapture.FLASH_MODE_AUTO; Flash.On -> ImageCapture.FLASH_MODE_ON }
        cap.targetRotation = rotation
        // Mirror selfies so they match what was on screen.
        val meta = ImageCapture.Metadata().apply { isReversedHorizontal = camera?.cameraInfo?.lensFacing == CameraSelector.LENS_FACING_FRONT }
        cap.takePicture(ImageCapture.OutputFileOptions.Builder(file).setMetadata(meta).build(), main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { if (c.isActive) c.resume(Unit) }
            override fun onError(e: ImageCaptureException) { if (c.isActive) c.resumeWithException(e) }
        })
    }
}
