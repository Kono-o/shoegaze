package app.shoegaze.camera

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import app.shoegaze.data.Photos
import app.shoegaze.engine.GlStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How one film is to be made. [slower] stretches time, [faster] skips through it. Only film at normal speed has sound. */
data class FilmPlan(val aspect: Float, val short: Int = 1080, val fps: Int = 30, val degrees: Int = 0, val sound: Boolean = true, val slower: Float = 1f, val faster: Int = 1, val small: Boolean = false, val longest: Long = 0) {
    val encodedSize get() = Reel.sizeFor(aspect, short).let { (w, h) ->
        if (degrees % 180 == 0) w to h else h to w
    }
    val plain get() = slower == 1f && faster == 1
}

/** Decides which live frames go into a film and when each is shown. Times are in nanoseconds. */
class FilmClock(private val plan: FilmPlan) {
    private var start = -1L; private var last = 0L; private var lost = 0L; private var pausedAt = -1L; private var frames = 0L
    @Volatile var paused = false

    /** When the frame seen at [t] belongs in the film, or null to leave it out. */
    fun at(t: Long): Long? {
        if (paused) { if (pausedAt < 0) pausedAt = t; return null }
        if (pausedAt >= 0) { lost += t - pausedAt; pausedAt = -1 }
        if (start < 0) start = t
        val run = t - start - lost
        if (plan.plain) return t // the recorder takes pauses out by itself, from the sound as well
        if (plan.faster > 1) { if (run < frames * 1_000_000_000L * plan.faster / 30) return null; return start + frames++ * 1_000_000_000L / 30 }
        last = maxOf(last + 1000, (run * plan.slower.toDouble()).toLong()); return start + last
    }
    /** Seconds of finished film so far. */
    fun length(t: Long) = if (start < 0) 0f else if (plan.faster > 1) frames / 30f else (((if (pausedAt >= 0) pausedAt else t) - start - lost) * plan.slower / 1e9f)
}

/** Films the live picture with the look already on it. */
class Reel(private val context: Context, private val stage: GlStage) {
    private var recorder: MediaRecorder? = null
    private var plan = FilmPlan(0.75f)
    private var clock = FilmClock(plan)
    private val file = File(context.cacheDir, "film.mp4")
    /** Told when the film has reached [FilmPlan.longest]. */
    var onFull: () -> Unit = {}

    val degrees get() = plan.degrees

    fun start(p: FilmPlan) {
        val (w, h) = p.encodedSize
        // The smaller format isn't on every phone, so fall back to the one that is.
        val r = (if (p.small) runCatching { ready(p, w, h, MediaRecorder.VideoEncoder.HEVC) }.getOrNull() else null)
            ?: try { ready(p, w, h, MediaRecorder.VideoEncoder.H264) } catch (e: Exception) { throw IllegalStateException("This phone couldn't start recording. Try a smaller video size.", e) }
        recorder = r; plan = p; clock = FilmClock(p); stage.startFilm(r.surface, w, h, degrees = p.degrees) { clock.at(it) }
    }

    private fun ready(p: FilmPlan, w: Int, h: Int, codec: Int): MediaRecorder {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            val sound = p.sound && p.plain
            if (sound) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setVideoEncoder(codec); r.setVideoSize(w, h); r.setVideoFrameRate(if (p.plain) p.fps else 30)
            // Grain needs more room than ordinary video.
            r.setVideoEncodingBitRate((w * h * 9f * sqrt(p.fps / 30f) * if (codec == MediaRecorder.VideoEncoder.HEVC) 0.6f else 1f).roundToInt().coerceAtMost(90_000_000))
            if (sound) { r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(48_000); r.setAudioEncodingBitRate(192_000) }
            if (p.longest > 0) { r.setMaxDuration(p.longest.toInt()); r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onFull() } }
            // GlStage writes upright pixels, including for players that ignore MP4 rotation metadata.
            r.setOutputFile(file.path)
            r.prepare(); r.start(); return r
        } catch (e: Exception) { r.release(); throw e }
    }

    val seconds get() = clock.length(System.nanoTime())
    fun pause(on: Boolean) {
        clock.paused = on; val r = recorder ?: return
        if (plan.plain) runCatching { if (on) r.pause() else r.resume() }
    }

    /** Null when it was stopped before a single frame arrived. [to] gets the finished film instead of the gallery. */
    suspend fun stop(to: Uri? = null): Uri? {
        val r = recorder ?: return null; recorder = null
        stage.stopFilm()
        return withContext(Dispatchers.IO) {
            if (clock.paused && plan.plain) runCatching { r.resume() }
            val ok = runCatching { r.stop() }.isSuccess // throws when nothing was recorded
            r.release()
            try {
                if (!ok || file.length() == 0L) null
                else if (to != null) { checkNotNull(context.contentResolver.openOutputStream(to)).use { o -> file.inputStream().use { it.copyTo(o) } }; to }
                else Photos.publish(context, file, Photos.nameFor("mp4"), "video/mp4")
            } finally { file.delete() }
        }
    }

    companion object {
        /** Even sizes every phone's encoder takes, no longer than 16:9 of that size. */
        fun sizeFor(aspect: Float, short: Int = 1080): Pair<Int, Int> {
            val longest = short * 16 / 9; val h = minOf(short / aspect, longest.toFloat())
            fun even(v: Float) = (v / 16).roundToInt() * 16
            // 16:9 itself keeps its usual 1080; only longer shapes are narrowed.
            return if (h < longest) short to even(h) else (if (longest * aspect > short - 2) short else even(longest * aspect)) to longest
        }
    }
}
