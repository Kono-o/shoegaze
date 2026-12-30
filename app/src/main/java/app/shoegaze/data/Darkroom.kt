package app.shoegaze.data

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.GlStage
import app.shoegaze.engine.People
import app.shoegaze.ui.Geometry
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.resolve
import app.shoegaze.engine.lookOf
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
class Darkroom(private val context: Context, val data: EngineData, val roll: Roll, private val luts: LutBox, private val people: () -> People, private val keepPlace: () -> Boolean = { false }) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Ids still being developed. */
    val busy = MutableStateFlow<Set<String>>(emptySet())
    val errors = MutableStateFlow<String?>(null)
    private val lock = Mutex()
    private val stage by lazy { GlStage(data, "darkroom", luts::load) { errors.value = it.message } }

    fun develop(shot: Shot, toGallery: Boolean, to: Uri? = null, then: (Uri?) -> Unit = {}) = scope.launch {
        busy.update { it + shot.id }
        try { val u = render(shot, toGallery, to); withContext(Dispatchers.Main) { then(u) } }
        catch (e: Exception) { errors.value = e.message ?: "That photo couldn't be developed" }
        catch (e: OutOfMemoryError) { errors.value = "The phone ran out of memory. Close other apps and try again." }
        finally { busy.update { it - shot.id } }
    }

    /** Renders at full size, saves it to the gallery, returns its address. */
    suspend fun export(shot: Shot, to: Uri? = null): Uri = withContext(Dispatchers.IO) {
        try { checkNotNull(render(shot, true, to)) }
        catch (e: OutOfMemoryError) { throw IllegalStateException("The phone ran out of memory. Close other apps and try again.", e) }
    }

    /** The finished picture itself, for laying out a post. */
    suspend fun picture(shot: Shot, long: Int): Bitmap = withContext(Dispatchers.IO) {
        try { lock.withLock { load(shot, long); stage.export(data.resolve(shot.recipe), long) } }
        catch (e: OutOfMemoryError) { throw IllegalStateException("The phone ran out of memory. Close other apps and try again.", e) }
    }

    /** Makes sure anything that needs to know where the people are can find out. Slow the first time for each photo. */
    fun peopleIn(shot: Shot, picture: Bitmap? = null): ByteArray {
        if (shot.people.length() == 0L) {
            val b = picture ?: Photos.decode(shot.original, 512); val n = People.SIZE; val small = Bitmap.createScaledBitmap(b, n, n, true)
            val px = IntArray(n * n); small.getPixels(px, 0, n, 0, 0, n, n); if (small !== b) small.recycle(); if (picture == null) b.recycle()
            shot.people.writeBytes(bytes(people().find(px)))
        }
        return shot.people.readBytes()
    }

    private fun load(shot: Shot, long: Int) {
        val b = Photos.decode(shot.original, long)
        stage.setPeople(if (shot.recipe.wantsPeople) peopleIn(shot, b) else null)
        stage.setBitmap(b)
        stage.setSecond(if (shot.second.exists()) Photos.decode(shot.second, minOf(long, 2048)) else null)
    }

    private suspend fun print(shot: Shot): Bitmap {
        val native = shot.output.size == PhotoSize.Full
        val bounds = Photos.bounds(shot.original)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val device = stage.stillLimit()
        if (native) {
            check(longest <= device) { FULL_FAILED }
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            // One RGBA source plus up to three full-sized half-float render targets.
            val need = bounds.outWidth.toLong() * bounds.outHeight * 28L
            check(need < memory.availMem - memory.threshold) { FULL_FAILED }
        }
        val values = data.resolve(shot.recipe)
        var sourceEdge = if (native) longest else minOf(device, PhotoSize.Max.edge)
        val mask = if (shot.recipe.wantsPeople) peopleIn(shot) else null
        while (true) {
            try {
                val source = Photos.decode(shot.original, sourceEdge)
                val second = if (shot.second.exists()) Photos.decode(shot.second, 2048) else null
                return stage.develop(source, second, mask, values, minOf(sourceEdge, shot.output.size.edge))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (failure !is IllegalStateException && failure !is OutOfMemoryError) throw failure
                // Never pass a smaller print off as a full-resolution export.
                if (native) throw IllegalStateException(FULL_FAILED, failure)
                sourceEdge = minOf(sourceEdge, shot.output.size.edge) * 3 / 4
                if (sourceEdge < 1024) throw failure
            }
        }
    }

    private suspend fun render(shot: Shot, toGallery: Boolean, to: Uri? = null): Uri? = lock.withLock {
        // A newer edit or an Undo can arrive before a queued preview gets the GPU.
        if (!toGallery && roll.find(shot.id)?.recipe != shot.recipe) return@withLock null
        val values = data.resolve(shot.recipe)
        // The roll stays usable even if this GPU cannot develop a native print.
        load(shot, THUMB_SOURCE)
        val seen = stage.export(values, VIEW); val half = File(shot.dir, "view.tmp")
        // Downsample the developed view instead of running every GL pass and reading back twice.
        val small = try {
            half.outputStream().use { seen.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            half.renameTo(shot.view)
            val scale = 480f / maxOf(seen.width, seen.height)
            if (scale >= 1f) seen else Bitmap.createScaledBitmap(seen,
                (seen.width * scale + .5f).toInt().coerceAtLeast(1),
                (seen.height * scale + .5f).toInt().coerceAtLeast(1), true).also {
                    if (it !== seen) seen.recycle()
                }
        } catch (e: Throwable) { seen.recycle(); throw e }
        val temp = File(shot.dir, "thumb.tmp")
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        try { temp.outputStream().use { small.compress(format, 84, it) } }
        finally { small.recycle() }
        temp.renameTo(shot.thumb)
        roll.thumbReady(shot.id)
        if (!toGallery) return@withLock null

        val out = print(shot)
        try {
            val at = File(shot.dir, "motion.at").takeIf { it.exists() }?.readText()?.toLongOrNull() ?: 0
            val uri = Photos.saveToGallery(context, out, shot.takenAt, shot.original, keepPlace(), shot.motion, at, to, shot.output, data.lookOf(shot.recipe).name)
            if (to == null) roll.saved(shot.id, uri.toString())
            uri
        } finally { out.recycle() }
    }

    private companion object {
        const val THUMB_SOURCE = 1600
        const val VIEW = 1600
        const val FULL_FAILED = "Full-size processing unavailable. Save the original from Details or choose a smaller export."
    }
}

fun bytes(m: FloatArray) = ByteArray(m.size) { (m[it] * 255f + 0.5f).toInt().toByte() }
/** Blur that spares people, or an area made of them. */
val Recipe.wantsPeople get() = params["blur_shape"]?.get(0) == 3f || photo["mask"]?.let { m -> m.indices.any { it % Geometry.STRIDE == 0 && m[it] == 6f } } == true

/** Date-stamp digits in the order the shader wants: ' Y Y M M D D blank. */
fun stampDigits(time: Long): List<Float> {
    val c = Calendar.getInstance().apply { timeInMillis = time }
    val y = c.get(Calendar.YEAR) % 100; val m = c.get(Calendar.MONTH) + 1; val d = c.get(Calendar.DAY_OF_MONTH)
    return listOf(10, y / 10, y % 10, m / 10, m % 10, d / 10, d % 10, -1).map { it.toFloat() }
}

fun newSeed() = (1..9999).random()
fun Recipe.forPhoto(time: Long, crop: List<Float>? = null, seed: Int = newSeed()) = copy(photo = photo +
    mapOf("seed" to listOf(seed.toFloat()), "date" to stampDigits(time)) + (crop?.let { mapOf("crop" to it) } ?: emptyMap()))
