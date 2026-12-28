package app.shoegaze.camera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import app.shoegaze.engine.GlStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** Keeps the last moment of the live picture, already filmed, so a photo can bring its second and a half along. */
class Moment(private val stage: GlStage) {
    private class Piece(val bytes: ByteArray, val at: Long, val key: Boolean)
    private val thread = HandlerThread("moment").apply { start() }
    private val handler = Handler(thread.looper)
    private var codec: MediaCodec? = null
    private var format: MediaFormat? = null
    private val pieces = ArrayDeque<Piece>()
    private var keepFrom = Long.MAX_VALUE

    fun start(aspect: Float) {
        stop(); val (w, h) = Reel.sizeFor(aspect, 720)
        val c = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { c ->
                c.setCallback(object : MediaCodec.Callback() {
                    override fun onInputBufferAvailable(m: MediaCodec, i: Int) {}
                    override fun onError(m: MediaCodec, e: MediaCodec.CodecException) { synchronized(pieces) { pieces.clear() } }
                    override fun onOutputFormatChanged(m: MediaCodec, f: MediaFormat) { format = f }
                    override fun onOutputBufferAvailable(m: MediaCodec, i: Int, info: MediaCodec.BufferInfo) {
                        runCatching {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) m.getOutputBuffer(i)?.let { b ->
                                val bytes = ByteArray(info.size); b.position(info.offset); b.get(bytes)
                                synchronized(pieces) {
                                    pieces += Piece(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
                                    // Drop whole runs, so what is left always starts with a frame that stands alone.
                                    val old = minOf(info.presentationTimeUs - BEFORE, keepFrom)
                                    while (true) { val second = (1 until pieces.size).firstOrNull { pieces[it].key } ?: break; if (pieces[second].at > old) break; repeat(second) { pieces.removeFirst() } }
                                }
                            }
                            m.releaseOutputBuffer(i, false)
                        }
                    }
                }, handler)
                c.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 30); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
        } catch (_: Exception) { return } // the photo matters more
        val surface = c.createInputSurface(); c.start(); codec = c
        stage.startFilm(surface, w, h, live = false) { it }
    }

    fun stop() {
        val c = codec ?: return; codec = null; format = null
        stage.dropFilm { handler.post { runCatching { c.stop() }; c.release(); synchronized(pieces) { pieces.clear() } } }
    }

    /** Waits for the moment after the shutter as well, then writes both halves to [to]. Answers where in the film the photo was, in microseconds. */
    suspend fun keep(to: File, degrees: Int): Long? {
        if (codec == null) return null
        val shot = System.nanoTime() / 1000; keepFrom = shot - BEFORE
        delay(AFTER / 1000)
        return withContext(Dispatchers.IO) {
            val all = synchronized(pieces) { keepFrom = Long.MAX_VALUE; pieces.filter { it.at <= shot + AFTER } }; val f = format
            if (f == null || all.size < 5) return@withContext null
            runCatching {
                val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); m.setOrientationHint(degrees); val track = m.addTrack(f); m.start(); val start = all[0].at
                for (p in all) m.writeSampleData(track, ByteBuffer.wrap(p.bytes), MediaCodec.BufferInfo().apply { set(0, p.bytes.size, p.at - start, if (p.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) })
                m.stop(); m.release(); (shot - start).coerceAtLeast(0)
            }.getOrNull()
        }
    }
    fun close() { stop(); thread.quitSafely() }

    private companion object { const val BEFORE = 1_500_000L; const val AFTER = 900_000L }
}
