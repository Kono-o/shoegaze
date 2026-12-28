package app.shoegaze.data

import android.content.SharedPreferences
import androidx.core.content.edit
import app.shoegaze.camera.VideoSize
import app.shoegaze.ui.AccentChoice

enum class Grid(val label: String) { Off("Off"), Thirds("Thirds"), Golden("Golden"), Square("Square"), Middle("Middle") }
/** What the volume keys do while the camera is open. */
enum class Keys(val label: String) { Shutter("Take photos"), Zoom("Zoom"), Volume("Volume") }

/** How the camera behaves. Everything here is remembered between visits. */
data class Settings(
    val sound: Boolean = true, val keys: Keys = Keys.Shutter, val mirror: Boolean = true, val raw: Boolean = false, val place: Boolean = false,
    val level: Boolean = false, val tones: Boolean = false, val codes: Boolean = true, val updates: Boolean = true, val grid: Grid = Grid.Off,
    val zebra: Boolean = false, val peak: Boolean = false, val motion: Boolean = false, val phone: Boolean = false,
    val size: VideoSize = VideoSize.Full, val fps: Int = 30, val steady: Boolean = true, val small: Boolean = false, val accent: AccentChoice = AccentChoice.Lime,
) {
    fun store(p: SharedPreferences) = p.edit {
        for ((k, v) in mapOf("sound" to sound, "mirror" to mirror, "raw" to raw, "place" to place, "level" to level, "tones" to tones, "codes" to codes, "updates" to updates,
            "zebra" to zebra, "peak" to peak, "motion" to motion, "phone" to phone, "steady" to steady, "small" to small)) putBoolean(k, v)
        for ((k, v) in mapOf("grid" to grid, "keys" to keys, "size" to size, "accent" to accent)) putString(k, v.name)
        putInt("fps", fps)
    }
    companion object {
        private inline fun <reified T : Enum<T>> SharedPreferences.pick(k: String, d: T) = enumValues<T>().firstOrNull { it.name == getString(k, null) } ?: d
        fun from(p: SharedPreferences) = Settings().let { d -> Settings(
            p.getBoolean("sound", d.sound), p.pick("keys", d.keys), p.getBoolean("mirror", d.mirror), p.getBoolean("raw", d.raw), p.getBoolean("place", d.place),
            p.getBoolean("level", d.level), p.getBoolean("tones", d.tones), p.getBoolean("codes", d.codes), p.getBoolean("updates", d.updates), p.pick("grid", d.grid),
            p.getBoolean("zebra", d.zebra), p.getBoolean("peak", d.peak), p.getBoolean("motion", d.motion), p.getBoolean("phone", d.phone),
            p.pick("size", d.size), p.getInt("fps", d.fps), p.getBoolean("steady", d.steady), p.getBoolean("small", d.small), p.pick("accent", d.accent)) }
    }
}
