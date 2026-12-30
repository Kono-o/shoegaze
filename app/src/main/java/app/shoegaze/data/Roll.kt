package app.shoegaze.data

import app.shoegaze.engine.Look
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.lookFromJson
import app.shoegaze.engine.parse
import app.shoegaze.engine.recipeFromJson
import app.shoegaze.engine.toJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One photo: an untouched original plus the recipe for what to do to it. Or one film, which lives in the phone's gallery at [film]. */
data class Shot(val id: String, val dir: File, val recipe: Recipe, val takenAt: Long, val thumbStamp: Long, val film: String? = null, val starred: Boolean = false, val hasMotion: Boolean = false, val output: PhotoOutput = PhotoOutput()) {
    val original get() = File(dir, "original.jpg")
    val thumb get() = File(dir, "thumb.webp")
    /** The other half of a double exposure, when there is one. */
    val second get() = File(dir, "second.jpg")
    /** The finished picture at screen size, for looking through. */
    val view get() = File(dir, "view.jpg")
    /** Where the people are, once something has needed to know. */
    val people get() = File(dir, "people")
    /** The second and a half around the photo, when it was taken with motion on. */
    val motion get() = File(dir, "motion.mp4")
    /** Has a [motion] to play. Known up front so lists needn't ask the disk. */
    val moving get() = hasMotion
    /** Addresses of the copies in the phone's gallery, oldest first. */
    val originalCopies get() = File(dir, "saved-originals").takeIf { it.exists() }?.readLines().orEmpty()
    val copies get() = File(dir, "saved").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()
}

class Roll(private val root: File) {
    private val _shots = MutableStateFlow<List<Shot>>(emptyList())
    val shots: StateFlow<List<Shot>> = _shots

    fun open() {
        root.mkdirs()
        _shots.value = root.listFiles().orEmpty().filter { File(it, "original.jpg").length() > 0 || File(it, "film").exists() }.map { dir ->
            // A damaged recipe costs the edits, never the photo.
            val recipe = runCatching { recipeFromJson(parse(File(dir, "recipe.json").readText())) }.getOrDefault(Recipe())
            val output = runCatching {
                val (format, size, quality) = File(dir, "output").readText().split(',')
                PhotoOutput(PhotoFormat.valueOf(format), PhotoSize.valueOf(size), quality.toInt().coerceIn(1, 100))
            }.getOrDefault(PhotoOutput())
            Shot(dir.name, dir, recipe, File(dir, "taken").takeIf { it.exists() }?.readText()?.toLongOrNull() ?: dir.lastModified(), File(dir, "thumb.webp").lastModified(), File(dir, "film").takeIf { it.exists() }?.readText(), File(dir, "star").exists(), File(dir, "motion.mp4").length() > 0, output)
        }.sortedByDescending { it.id }
    }

    fun newId() = "${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())}-${(100..999).random()}"
    fun dir(id: String) = File(root, id).apply { mkdirs() }

    fun add(id: String, recipe: Recipe, takenAt: Long, output: PhotoOutput = PhotoOutput()): Shot {
        val shot = Shot(id, dir(id), recipe, takenAt, 0, hasMotion = File(dir(id), "motion.mp4").length() > 0, output = output)
        writeSafely(File(shot.dir, "output"), "${output.format.name},${output.size.name},${output.quality}")
        File(shot.dir, "taken").writeText(takenAt.toString()); write(shot)
        _shots.update { listOf(shot) + it }
        return shot
    }

    /** Remembers a film that has just gone to the gallery. */
    fun addFilm(uri: String, still: android.graphics.Bitmap?, takenAt: Long): Shot {
        val id = newId(); val shot = Shot(id, dir(id), Recipe(), takenAt, System.nanoTime(), uri)
        File(shot.dir, "taken").writeText(takenAt.toString()); File(shot.dir, "film").writeText(uri)
        still?.let { b -> shot.thumb.outputStream().use { @Suppress("DEPRECATION") b.compress(android.graphics.Bitmap.CompressFormat.WEBP, 84, it) } }
        _shots.update { listOf(shot) + it }; return shot
    }
    fun star(id: String) { val s = find(id) ?: return; val f = File(s.dir, "star"); if (s.starred) f.delete() else f.createNewFile(); replace(s.copy(starred = !s.starred)) }

    /** The motion around a photo arrives a second after it does. */
    fun moved(id: String) = find(id)?.let { replace(it.copy(hasMotion = it.motion.length() > 0)) }
    fun saved(id: String, uri: String) { find(id)?.let { File(it.dir, "saved").appendText(uri + "\n") } }

    fun update(shot: Shot) { write(shot); replace(shot) }
    /** Prepare large recipes off the UI thread. Commit only if the photo still has the same edits. */
    suspend fun syncRecipe(before: Shot, next: Recipe): Shot? {
        val temp = File(before.dir, "recipe.sync")
        try {
            withContext(Dispatchers.IO) { temp.writeText(next.toJson().toString()) }
            val current = find(before.id)?.takeIf { it.recipe == before.recipe } ?: return null
            if (!temp.renameTo(File(current.dir, "recipe.json"))) throw java.io.IOException("Cannot save edits")
            return current.copy(recipe = next).also(::replace)
        } finally { temp.delete() }
    }

    fun thumbReady(id: String) {
        val stamp = System.nanoTime()
        _shots.update { list -> list.map { if (it.id == id) it.copy(thumbStamp = stamp) else it } }
    }
    fun find(id: String) = _shots.value.firstOrNull { it.id == id }

    fun delete(id: String) {
        val shot = find(id) ?: return
        _shots.update { l -> l.filter { it.id != id } }
        shot.dir.deleteRecursively()
    }

    private fun replace(s: Shot) = _shots.update { l -> l.map { if (it.id == s.id) s else it } }
    private fun write(s: Shot) = writeSafely(File(s.dir, "recipe.json"), s.recipe.toJson().toString())
}

/** Looks the user made or was sent, and the ones they starred. */
class LookBook(private val file: File) {
    private val _stars = MutableStateFlow<Set<String>>(emptySet())
    val stars: StateFlow<Set<String>> = _stars
    private val _mine = MutableStateFlow<List<Look>>(emptyList())
    val mine: StateFlow<List<Look>> = _mine

    fun open() {
        val o = runCatching { parse(file.readText()) }.getOrNull() ?: return
        _mine.value = runCatching { (o["looks"] as JsonArray).map { lookFromJson(it.jsonObject) } }.getOrDefault(emptyList())
        _stars.value = runCatching { (o["stars"] as JsonArray).map { it.jsonPrimitive.content }.toSet() }.getOrDefault(emptySet())
    }
    fun replace(l: Look) { _mine.update { list -> list.map { if (it.id == l.id) l else it } }; save() }
    fun add(l: Look) = addAll(listOf(l))
    fun addAll(looks: List<Look>) {
        val combined = looks + _mine.value
        save(combined)
        _mine.value = combined
    }
    fun remove(id: String) { _mine.update { l -> l.filter { it.id != id } }; _stars.update { it - id }; save() }
    fun star(id: String) { _stars.update { if (id in it) it - id else it + id }; save() }
    private fun save(looks: List<Look> = _mine.value) = writeSafely(file, JsonObject(mapOf("looks" to JsonArray(looks.map { it.toJson() }), "stars" to JsonArray(_stars.value.map(::JsonPrimitive)))).toString())
}

/** Write beside, then swap in, so a crash halfway can't leave half a file. */
private fun writeSafely(f: File, text: String) {
    val t = File(f.parentFile, f.name + ".tmp")
    t.writeText(text)
    if (!t.renameTo(f)) { t.copyTo(f, overwrite = true); t.delete() }
}
