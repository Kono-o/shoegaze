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

/** Films the live picture with the look already on it. */
class Reel(private val context: Context, private val stage: GlStage) {
    private var recorder: MediaRecorder? = null
    private val file = File(context.cacheDir, "film.mp4")

    /** [degrees] turns the film upright when the phone is held sideways. */
    fun start(w: Int, h: Int, degrees: Int, sound: Boolean) {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            if (sound) r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264); r.setVideoSize(w, h); r.setVideoFrameRate(30)
            r.setVideoEncodingBitRate(w * h * 9) // grain needs more room than ordinary video
            if (sound) { r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(48_000); r.setAudioEncodingBitRate(192_000) }
            r.setOrientationHint(degrees); r.setOutputFile(file.path)
            r.prepare(); r.start()
        } catch (e: Exception) { r.release(); throw IllegalStateException("This phone couldn't start recording", e) }
        recorder = r; stage.startFilm(r.surface, w, h)
    }

    /** Null when it was stopped before a single frame arrived. */
    suspend fun stop(): Uri? {
        val r = recorder ?: return null; recorder = null
        stage.stopFilm()
        return withContext(Dispatchers.IO) {
            val ok = runCatching { r.stop() }.isSuccess // throws when nothing was recorded
            r.release()
            try { if (ok && file.length() > 0) Photos.publish(context, file, Photos.nameFor("mp4"), "video/mp4") else null } finally { file.delete() }
        }
    }

    companion object {
        /** Even sizes every phone's encoder takes. */
        fun sizeFor(aspect: Float) = when { aspect > 0.9f -> 1080 to 1080; aspect > 0.65f -> 1080 to 1440; else -> 720 to 1280 }
    }
}
