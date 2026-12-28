package app.shoegaze.camera

import android.hardware.camera2.CameraCharacteristics as C
import android.hardware.camera2.CameraManager
import android.os.Build
import kotlin.math.hypot
import kotlin.math.roundToInt

data class Lens(
    val logical: String, val physical: String?, val facing: String, val mm: Int?,
    val aperture: Float?, val diopters: Float
) {
    val front get() = facing == "Selfie"
    val id get() = physical ?: logical
    val closeCm get() = if (diopters > 0) (100f / diopters).roundToInt() else null
    val label get() = when {
        front || facing != "Rear" -> facing
        mm != null && mm < 20 -> "Ultra-wide"
        mm != null && mm >= 45 -> "Tele"
        else -> facing
    } + (mm?.let { " ${it}mm" } ?: " #$id")
    val choice get() = label + (if (diopters >= 10f) " · Macro" else "") + if (mm != null) "  #$id" else ""
}

internal fun CameraManager.inventory(ids: List<String>): List<Lens> = buildList {
    fun describe(parent: String, physical: String?, c: C): Lens {
        val side = when (c[C.LENS_FACING]) {
            C.LENS_FACING_FRONT -> "Selfie"
            C.LENS_FACING_BACK -> "Rear"
            else -> "External"
        }
        val sensor = c[C.SENSOR_INFO_PHYSICAL_SIZE]
        val focal = c[C.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull()
        val mm = if (sensor != null && sensor.width > 0 && focal != null)
            (43.27f * focal / hypot(sensor.width, sensor.height)).roundToInt() else null
        return Lens(parent, physical, side, mm, c[C.LENS_INFO_AVAILABLE_APERTURES]?.firstOrNull(),
            c[C.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f)
    }
    for (id in ids) {
        val c = runCatching { getCameraCharacteristics(id) }.getOrNull() ?: continue
        add(describe(id, null, c))
        if (Build.VERSION.SDK_INT >= 28) for (child in c.physicalCameraIds.sorted()) {
            if (child in ids) continue
            val part = runCatching { getCameraCharacteristics(child) }.getOrNull() ?: continue
            val caps = part[C.REQUEST_AVAILABLE_CAPABILITIES]
            if (caps != null && C.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE !in caps) continue
            add(describe(id, child, part))
        }
    }
}
