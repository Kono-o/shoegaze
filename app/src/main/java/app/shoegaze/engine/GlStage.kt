package app.shoegaze.engine

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A thread that owns one GL context and the engine in it. It can show a live camera
 * or a still in a view, and render a still to a bitmap. Safe to call from any thread.
 */
class GlStage(private val data: EngineData, name: String, private val luts: (String) -> Lut? = { null }, private val onError: (Throwable) -> Unit) {
    private val thread = HandlerThread("gl-$name").apply { start() }
    private val handler = Handler(thread.looper)
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var context = EGL14.EGL_NO_CONTEXT
    private lateinit var config: EGLConfig
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var owner: Surface? = null
    private var film: EGLSurface = EGL14.EGL_NO_SURFACE // the video encoder, while recording
    private var filmW = 0
    private var filmH = 0
    private var engine: GlEngine? = null

    private var viewW = 0
    private var viewH = 0
    private var fill = false
    private var clear = floatArrayOf(0f, 0f, 0f)
    private var camera: SurfaceTexture? = null
    private var hasPicture = false
    private var frames = 0
    private var slow = 0f
    private var liveLong = LIVE_MAX
    @Volatile private var values: Values? = null
    /** Set to be told the live picture's histogram a few times a second. Called on the render thread. */
    @Volatile var onTones: ((FloatArray) -> Unit)? = null

    init { post { start() } }

    private fun post(block: () -> Unit) {
        handler.post { runCatching(block).onFailure { Log.e("Shoegaze", "render thread", it); onError(it) } }
    }

    private fun start() {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "No EGL display" }
        val configs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        val want = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT)
        // A recordable config lets the same context feed the video encoder. Photos work without one.
        EGL14.eglChooseConfig(display, want + intArrayOf(EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE), 0, configs, 0, 1, n, 0)
        if (configs[0] == null) EGL14.eglChooseConfig(display, want + EGL14.EGL_NONE, 0, configs, 0, 1, n, 0)
        config = checkNotNull(configs[0]) { "No OpenGL ES 3 on this phone" }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "Could not start OpenGL ES 3" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        engine = GlEngine(data, luts)
    }

    private fun current(s: EGLSurface) { check(EGL14.eglMakeCurrent(display, s, s, context)) { "Lost the graphics context" } }

    fun attach(surface: Surface, w: Int, h: Int, fill: Boolean, clear: FloatArray) = post {
        dropWindow()
        owner = surface
        this.fill = fill; this.clear = clear; viewW = w; viewH = h
        window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(window != EGL14.EGL_NO_SURFACE) { "Could not draw to the screen" }
        draw()
    }

    fun resize(w: Int, h: Int) = post { viewW = w; viewH = h; draw() }

    /** Blocks until the thread has let go of [surface], which the caller is about to destroy. A newer one stays put. */
    fun detach(surface: Surface) {
        val done = java.util.concurrent.CountDownLatch(1)
        if (handler.post { runCatching { if (owner === surface) dropWindow() }; done.countDown() }) done.await(1, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun dropWindow() {
        if (window == EGL14.EGL_NO_SURFACE) return
        current(idle); EGL14.eglDestroySurface(display, window); window = EGL14.EGL_NO_SURFACE; owner = null
    }

    fun show(v: Values) { values = v; handler.removeCallbacks(redraw); handler.post(redraw) }
    private val redraw = Runnable { runCatching { if (camera == null) draw() }.onFailure(onError) }

    /** Takes over [b] and frees it once the GPU has its own copy. */
    fun setBitmap(b: Bitmap) = post { dropCamera(); try { engine!!.setBitmap(b) } finally { b.recycle() }; hasPicture = true; draw() }

    /** First frame of a double exposure; null clears it. Takes over the bitmap. */
    fun setSecond(b: Bitmap?) = post { try { engine!!.setSecond(b) } finally { b?.recycle() }; if (camera == null) draw() }

    /** Sends every live frame to [surface] too, until [stopFilm]. */
    fun startFilm(surface: Surface, w: Int, h: Int) = post {
        endFilm()
        film = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(film != EGL14.EGL_NO_SURFACE) { "This phone can't record with looks" }
        filmW = w; filmH = h; liveLong = minOf(maxOf(w, h), FILM_MAX); slow = 0f
    }
    /** Returns once the last frame has been handed over, so the encoder can be closed. */
    suspend fun stopFilm() = suspendCancellableCoroutine { c -> if (!handler.post { runCatching { endFilm() }; c.resume(Unit) }) c.resume(Unit) }
    private fun endFilm() {
        if (film == EGL14.EGL_NO_SURFACE) return
        current(idle); EGL14.eglDestroySurface(display, film); film = EGL14.EGL_NO_SURFACE; liveLong = minOf(liveLong, LIVE_MAX)
    }

    /** Asks for a surface the camera can write into. [upW] x [upH] is the frame once turned upright. */
    fun openCamera(bufW: Int, bufH: Int, upW: Int, upH: Int, ready: (Surface, release: () -> Unit) -> Unit) = post {
        dropCamera()
        val st = SurfaceTexture(engine!!.createCameraTexture(upW, upH))
        st.setDefaultBufferSize(bufW, bufH)
        camera = st; hasPicture = false; liveLong = LIVE_MAX; slow = 0f
        st.setOnFrameAvailableListener({ runCatching { cameraFrame(it) }.onFailure(onError) }, handler)
        val surface = Surface(st)
        ready(surface) { post { surface.release(); if (camera === st) { camera = null; hasPicture = false }; st.release() } }
    }

    /** Forget the picture, so the next screen can't flash it. */
    fun blank() = post { dropCamera(); hasPicture = false }

    private fun dropCamera() { camera?.setOnFrameAvailableListener(null); camera = null }

    private fun cameraFrame(st: SurfaceTexture) {
        if (camera !== st) return
        st.updateTexImage()
        val m = FloatArray(16); st.getTransformMatrix(m); engine!!.setCameraMatrix(m)
        hasPicture = true; frames++
        val t0 = System.nanoTime()
        draw()
        // Slower phones get a smaller live picture instead of a stuttering one. Photos are unaffected.
        val ms = (System.nanoTime() - t0) / 1e6f
        slow = if (slow == 0f) ms else slow * 0.9f + ms * 0.1f
        if (frames % 20 == 0 && slow > 38f && liveLong > LIVE_MIN) { liveLong = (liveLong * 0.8f).toInt(); slow = 0f }
    }

    private fun draw() {
        val v = values ?: return
        val e = engine ?: return
        val seen = window != EGL14.EGL_NO_SURFACE && viewW > 0; val filming = film != EGL14.EGL_NO_SURFACE && camera != null
        if (!hasPicture || !(seen || filming)) return
        current(if (seen) window else film)
        val long = if (camera != null) liveLong else STILL_MAX
        val t = e.render(v, long, if (camera != null) frames % 997 else 0)
        if (camera != null && frames % 8 == 0) onTones?.invoke(e.tones(t))
        if (seen) { e.present(t, viewW, viewH, fill, clear); EGL14.eglSwapBuffers(display, window) }
        if (filming) {
            current(film); e.present(t, filmW, filmH, true, BLACK)
            EGLExt.eglPresentationTimeANDROID(display, film, System.nanoTime()); EGL14.eglSwapBuffers(display, film)
        }
    }

    /** Full-quality render of the loaded still. */
    suspend fun export(v: Values, maxLong: Int): Bitmap = suspendCancellableCoroutine { c ->
        val queued = handler.post {
            val r = runCatching {
                val e = checkNotNull(engine) { "The film engine did not start on this phone" }
                try { e.read(e.render(v, maxLong)) } finally { if (maxLong > STILL_MAX) e.trim() }
            }
            r.fold({ c.resume(it) }, { c.resumeWithException(it) })
        }
        if (!queued) c.resumeWithException(IllegalStateException("The renderer is closed"))
    }

    fun close() {
        handler.post {
            dropCamera(); runCatching { endFilm() }; runCatching { dropWindow() }
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (idle != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, idle)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        }
        thread.quitSafely()
    }

    private companion object { const val LIVE_MAX = 1280; const val FILM_MAX = 1440; const val LIVE_MIN = 560; const val STILL_MAX = 1600; val BLACK = floatArrayOf(0f, 0f, 0f) }
}
