package app.shoegaze.data

import app.shoegaze.engine.Look
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.lookFromJson
import app.shoegaze.engine.parse
import app.shoegaze.engine.recipeFromJson
import app.shoegaze.engine.toJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One photo: an untouched original plus the recipe for what to do to it. */
data class Shot(val id: String, val dir: File, val recipe: Recipe, val takenAt: Long, val thumbStamp: Long) {
    val original get() = File(dir, "original.jpg")
    val thumb get() = File(dir, "thumb.webp")
}

class Roll(private val root: File) {
    private val _shots = MutableStateFlow<List<Shot>>(emptyList())
    val shots: StateFlow<List<Shot>> = _shots

    fun open() {
        root.mkdirs()
        _shots.value = root.listFiles().orEmpty().filter { File(it, "original.jpg").length() > 0 }.map { dir ->
            // A damaged recipe costs the edits, never the photo.
            val recipe = runCatching { recipeFromJson(parse(File(dir, "recipe.json").readText())) }.getOrDefault(Recipe())
            Shot(dir.name, dir, recipe, File(dir, "taken").takeIf { it.exists() }?.readText()?.toLongOrNull() ?: dir.lastModified(), File(dir, "thumb.webp").lastModified())
        }.sortedByDescending { it.id }
    }

    fun newId() = "${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())}-${(100..999).random()}"
    fun dir(id: String) = File(root, id).apply { mkdirs() }

    fun add(id: String, recipe: Recipe, takenAt: Long): Shot {
        val shot = Shot(id, dir(id), recipe, takenAt, 0)
        File(shot.dir, "taken").writeText(takenAt.toString()); write(shot)
        _shots.update { listOf(shot) + it }
        return shot
    }

    fun update(shot: Shot) { write(shot); replace(shot) }
    fun thumbReady(id: String) = _shots.value.firstOrNull { it.id == id }?.let { replace(it.copy(thumbStamp = System.nanoTime())) }
    fun find(id: String) = _shots.value.firstOrNull { it.id == id }

    fun delete(id: String) {
        val shot = find(id) ?: return
        _shots.update { l -> l.filter { it.id != id } }
        shot.dir.deleteRecursively()
    }

    private fun replace(s: Shot) = _shots.update { l -> l.map { if (it.id == s.id) s else it } }
    private fun write(s: Shot) = writeSafely(File(s.dir, "recipe.json"), s.recipe.toJson().toString())
}

/** Looks the user made or was sent. */
class LookBook(private val file: File) {
    private val _mine = MutableStateFlow<List<Look>>(emptyList())
    val mine: StateFlow<List<Look>> = _mine

    fun open() {
        _mine.value = runCatching { (parse(file.readText())["looks"] as JsonArray).map { lookFromJson(it.jsonObject) } }.getOrDefault(emptyList())
    }
    fun add(l: Look) { _mine.update { listOf(l) + it }; save() }
    fun remove(id: String) { _mine.update { l -> l.filter { it.id != id } }; save() }
    private fun save() = writeSafely(file, JsonObject(mapOf("looks" to JsonArray(_mine.value.map { it.toJson() }))).toString())
}

/** Write beside, then swap in, so a crash halfway can't leave half a file. */
private fun writeSafely(f: File, text: String) {
    val t = File(f.parentFile, f.name + ".tmp")
    t.writeText(text)
    if (!t.renameTo(f)) { t.copyTo(f, overwrite = true); t.delete() }
}
