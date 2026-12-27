package app.shoegaze.data

import android.content.SharedPreferences
import androidx.core.content.edit

enum class Grid(val label: String) { Off("No grid"), Thirds("Thirds"), Golden("Golden"), Square("Square"), Middle("Middle") }

/** How the camera behaves. Everything here is remembered between visits. */
data class Settings(
    val sound: Boolean = true, val volumeKeys: Boolean = true, val mirror: Boolean = true, val raw: Boolean = false, val place: Boolean = false,
    val level: Boolean = false, val tones: Boolean = false, val codes: Boolean = true, val updates: Boolean = true, val grid: Grid = Grid.Off,
) {
    fun store(p: SharedPreferences) = p.edit {
        putBoolean("sound", sound); putBoolean("volumeKeys", volumeKeys); putBoolean("mirror", mirror); putBoolean("raw", raw); putBoolean("place", place)
        putBoolean("level", level); putBoolean("tones", tones); putBoolean("codes", codes); putBoolean("updates", updates); putString("grid", grid.name)
    }
    companion object {
        fun from(p: SharedPreferences) = Settings().let { d -> Settings(
            p.getBoolean("sound", d.sound), p.getBoolean("volumeKeys", d.volumeKeys), p.getBoolean("mirror", d.mirror), p.getBoolean("raw", d.raw), p.getBoolean("place", d.place),
            p.getBoolean("level", d.level), p.getBoolean("tones", d.tones), p.getBoolean("codes", d.codes), p.getBoolean("updates", d.updates),
            Grid.entries.firstOrNull { it.name == p.getString("grid", null) } ?: d.grid) }
    }
}
