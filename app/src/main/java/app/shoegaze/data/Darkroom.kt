package app.shoegaze.data

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.GlStage
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/** Renders finished photos in the background, one at a time so memory stays bounded. */
class Darkroom(private val context: Context, val data: EngineData, val roll: Roll, private val luts: LutBox, private val keepPlace: () -> Boolean = { false }) {
    /** Full size, unless the phone is short of memory. */
    private val full = if (ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem < 5_000_000_000) 3072 else 4096
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Ids still being developed. */
    val busy = MutableStateFlow<Set<String>>(emptySet())
    val errors = MutableStateFlow<String?>(null)
    private val lock = Mutex()
    private val stage by lazy { GlStage(data, "darkroom", luts::load) { errors.value = it.message } }

    fun develop(shot: Shot, toGallery: Boolean) = scope.launch {
        busy.update { it + shot.id }
        try { render(shot, toGallery) }
        catch (e: Exception) { errors.value = e.message ?: "That photo couldn't be developed" }
        catch (e: OutOfMemoryError) { errors.value = "The phone ran out of memory. Close other apps and try again." }
        finally { busy.update { it - shot.id } }
    }

    /** Renders at full size, saves it to the gallery, returns its address. */
    suspend fun export(shot: Shot): Uri = withContext(Dispatchers.IO) {
        try { checkNotNull(render(shot, true)) }
        catch (e: OutOfMemoryError) { throw IllegalStateException("The phone ran out of memory. Close other apps and try again.", e) }
    }

    /** The finished picture itself, for laying out a post. */
    suspend fun picture(shot: Shot, long: Int): Bitmap = withContext(Dispatchers.IO) {
        try { lock.withLock { load(shot, long); stage.export(data.resolve(shot.recipe), long) } }
        catch (e: OutOfMemoryError) { throw IllegalStateException("The phone ran out of memory. Close other apps and try again.", e) }
    }

    private fun load(shot: Shot, long: Int) {
        stage.setBitmap(Photos.decode(shot.original, long))
        stage.setSecond(if (shot.second.exists()) Photos.decode(shot.second, minOf(long, 2048)) else null)
    }

    private suspend fun render(shot: Shot, toGallery: Boolean): Uri? = lock.withLock {
        val values = data.resolve(shot.recipe)
        var uri: Uri? = null
        load(shot, if (toGallery) full else THUMB_SOURCE)
        if (toGallery) {
            var out: Bitmap? = null; var size = full; var last: Throwable? = null
            // Big photos can exceed a small GPU. A slightly smaller photo beats none.
            while (out == null && size >= 2048) {
                try { out = stage.export(values, size) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: IllegalStateException) { last = e; size = size * 3 / 4 }
            }
            uri = Photos.saveToGallery(context, checkNotNull(out) { last?.message ?: "The photo couldn't be rendered" }, shot.takenAt, shot.original, keepPlace())
            out.recycle()
        }
        val small = stage.export(values, 480)
        val temp = File(shot.dir, "thumb.tmp")
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        temp.outputStream().use { small.compress(format, 84, it) }
        temp.renameTo(shot.thumb); small.recycle()
        roll.thumbReady(shot.id)
        uri
    }

    private companion object { const val THUMB_SOURCE = 1200 }
}

/** Date-stamp digits in the order the shader wants: ' Y Y M M D D blank. */
fun stampDigits(time: Long): List<Float> {
    val c = Calendar.getInstance().apply { timeInMillis = time }
    val y = c.get(Calendar.YEAR) % 100; val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
    return listOf(10, y / 10, y % 10, m / 10, m % 10, d / 10, d % 10, -1).map { it.toFloat() }
}

fun newSeed() = (1..9999).random()
fun Recipe.forPhoto(time: Long, crop: List<Float>? = null, seed: Int = newSeed()) = copy(photo = photo +
    mapOf("seed" to listOf(seed.toFloat()), "date" to stampDigits(time)) + (crop?.let { mapOf("crop" to it) } ?: emptyMap()))
