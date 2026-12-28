package app.shoegaze.data

import app.shoegaze.ui.Badge
import app.shoegaze.ui.Shell
import app.shoegaze.ui.Tilt

import android.content.SharedPreferences
import androidx.core.content.edit
import app.shoegaze.camera.VideoSize
import app.shoegaze.ui.AccentChoice

enum class Grid(val label: String) { Off("Off"), Thirds("Thirds"), Golden("Golden"), Square("Square"), Middle("Middle") }
/** What the volume keys do while the camera is open. */
enum class Keys(val label: String) { Shutter("Take photos"), Zoom("Zoom"), Volume("Volume") }

enum class PhotoFormat(val label: String, val extension: String, val mime: String) {
    Jpeg("JPEG", "jpg", "image/jpeg"), WebP("WebP", "webp", "image/webp"), Png("PNG", "png", "image/png")
}

/** Long edge of the finished print. A crop can be smaller, never enlarged. */
enum class PhotoSize(val label: String, val edge: Int) {
    // Preserve the previous Max preference as the fast, bounded 4096 preset.
    Full("Full res", Int.MAX_VALUE), Max("4096", 4096), Large("3072", 3072), Medium("2048", 2048), Small("1080", 1080)
}

data class PhotoOutput(val format: PhotoFormat = PhotoFormat.Jpeg, val size: PhotoSize = PhotoSize.Max, val quality: Int = 96)

/** How the camera behaves. Everything here is remembered between visits. */
/** Fields written to new rendered photographs. Raw files and originals retain their own tags. */
data class Metadata(
    val enabled: Boolean = true, val date: Boolean = true, val device: Boolean = true,
    val exposure: Boolean = true, val software: Boolean = true, val look: Boolean = false,
    val credit: Boolean = false, val rights: String = "", val location: Boolean = true,
)

data class Settings(
    val sound: Boolean = true, val keys: Keys = Keys.Shutter, val mirror: Boolean = true, val raw: Boolean = false, val place: Boolean = false,
    val level: Boolean = false, val tones: Boolean = false, val codes: Boolean = true, val updates: Boolean = true, val grid: Grid = Grid.Off,
    val zebra: Boolean = false, val peak: Boolean = false, val motion: Boolean = false, val phone: Boolean = false,
    val size: VideoSize = VideoSize.Full, val fps: Int = 30, val steady: Boolean = true, val small: Boolean = false, val accent: AccentChoice = AccentChoice.Iris,
    val output: PhotoOutput = PhotoOutput(),
    val watermark: Boolean = true, val readings: Boolean = true,
    val theme: app.shoegaze.ui.Finish = app.shoegaze.ui.Finish.Black,
    val launcher: app.shoegaze.ui.Launcher = app.shoegaze.ui.Launcher.Classic,
    val liveTiles: Boolean = true,
    val author: String = "", val initials: String = "", val shell: Shell = Shell.Enamel, val tilt: Tilt = Tilt.Left,
    val haptics: Boolean = true, val cues: Boolean = false,
    val metadata: Metadata = Metadata(),
) {
    val badge get() = Badge(launcher, shell, tilt, initials, author)
    fun store(p: SharedPreferences) = p.edit {
        for ((k, v) in mapOf("sound" to sound, "mirror" to mirror, "raw" to raw, "place" to place, "level" to level, "tones" to tones, "codes" to codes, "updates" to updates,
            "zebra" to zebra, "peak" to peak, "motion" to motion, "phone" to phone, "steady" to steady, "small" to small)) putBoolean(k, v)
        for ((k, v) in mapOf("grid" to grid, "keys" to keys, "size" to size, "accent" to accent)) putString(k, v.name)
        with(metadata) {
            putBoolean("meta", enabled)
            putBoolean("metaDate", date)
            putBoolean("metaDevice", device)
            putBoolean("metaExposure", exposure)
            putBoolean("metaSoftware", software)
            putBoolean("metaLook", look)
            putBoolean("metaCredit", credit)
            putString("metaRights", rights)
            putBoolean("metaLocation", location)
        }
        putBoolean("watermark", watermark)
        putString("author", author)
        putString("initials", initials)
        putString("shell", shell.name)
        putString("tilt", tilt.name)
        putBoolean("haptics", haptics)
        putBoolean("cues", cues)
        putBoolean("readings", readings)
        putBoolean("liveTiles", liveTiles)
        putString("finish", theme.name)
        putString("launcher", launcher.name)
        putInt("fps", fps)
        putString("photoFormat", output.format.name)
        putString("photoSize", output.size.name)
        putInt("photoQuality", output.quality)
    }
    companion object {
        private inline fun <reified T : Enum<T>> SharedPreferences.pick(k: String, d: T) = enumValues<T>().firstOrNull { it.name == getString(k, null) } ?: d
        fun from(p: SharedPreferences) = Settings().let { d -> Settings(
            p.getBoolean("sound", d.sound), p.pick("keys", d.keys), p.getBoolean("mirror", d.mirror), p.getBoolean("raw", d.raw), p.getBoolean("place", d.place),
            p.getBoolean("level", d.level), p.getBoolean("tones", d.tones), p.getBoolean("codes", d.codes), p.getBoolean("updates", d.updates), p.pick("grid", d.grid),
            p.getBoolean("zebra", d.zebra), p.getBoolean("peak", d.peak), p.getBoolean("motion", d.motion), p.getBoolean("phone", d.phone),
            p.pick("size", d.size), p.getInt("fps", d.fps), p.getBoolean("steady", d.steady), p.getBoolean("small", d.small), p.pick("accent", d.accent),
            PhotoOutput(p.pick("photoFormat", d.output.format), p.pick("photoSize", d.output.size), p.getInt("photoQuality", d.output.quality).coerceIn(1, 100)),
            p.getBoolean("watermark", true), p.getBoolean("readings", true),
            p.pick("finish", d.theme), p.pick("launcher", d.launcher), p.getBoolean("liveTiles", true),
            p.getString("author", "").orEmpty(), p.getString("initials", "").orEmpty(), p.pick("shell", d.shell),
            p.pick("tilt", d.tilt), p.getBoolean("haptics", true), p.getBoolean("cues", false),
            Metadata(p.getBoolean("meta", true), p.getBoolean("metaDate", true), p.getBoolean("metaDevice", true),
                p.getBoolean("metaExposure", true), p.getBoolean("metaSoftware", true), p.getBoolean("metaLook", false),
                p.getBoolean("metaCredit", false), p.getString("metaRights", "").orEmpty(), p.getBoolean("metaLocation", true))) }
    }
}
