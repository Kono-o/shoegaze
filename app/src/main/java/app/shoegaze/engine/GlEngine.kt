package app.shoegaze.engine

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.opengl.GLES11Ext
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Runs engine/pipeline.json on OpenGL ES 3. The browser lab's engine.js is the same
 * interpreter, so a look tuned there comes out the same here.
 * Every method must be called on the thread that owns the GL context.
 */
class GlEngine(private val data: EngineData, private val luts: (String) -> Lut? = { null }) {
    class Target(val tex: Int, val fbo: Int, val w: Int, val h: Int) { var busy = false; var stamp = 0 }
    /** [slot] is the input number for u_tex0 and friends. Sliders can start with "tex" too, so only a lone digit counts. */
    private class Uniform(val loc: Int, val type: Int, val size: Int, val slot: Int)
    private class Program(val id: Int, val uniforms: Map<String, Uniform>)
    private data class Size(val w: Int, val h: Int, val outW: Int, val outH: Int, val srcAspect: Float, val inset: FloatArray)

    private val programs = HashMap<String, Program>()
    private val pool = ArrayList<Target>()
    private var frame = 0
    private val curveTex: Int
    private var bakedCurves: Curves? = null
    private val curveBuf = ByteBuffer.allocateDirect(256 * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private var lutTex = 0
    private var lutSize = 2
    private var lutId: String? = null
    private var lutOn = false
    /** The loaded photo is Display P3. The whole pipeline then works in P3 and only viewing converts. */
    private var wide = false

    private val blackTex: Int
    private var secondTex = 0
    private val brushTex = IntArray(2)
    private var peopleTex = 0
    private val brush = BrushRaster()
    private var drawn: Pair<List<Stroke>, Float>? = null
    private val smalls = HashMap<Int, Pair<Target, ByteBuffer>>()
    /** Stripes over blown highlights, and lime on whatever is sharp. Only ever drawn on the screen. */
    var zebra = false
    var peak = false

    private var srcTex = 0
    private var srcExternal = false
    private var srcW = 1
    private var srcH = 1
    private val srcMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    init {
        val ext = glGetString(GL_EXTENSIONS).orEmpty()
        val v = IntArray(2); glGetIntegerv(GL_MAJOR_VERSION, v, 0); glGetIntegerv(GL_MINOR_VERSION, v, 1)
        check(v[0] * 10 + v[1] >= 32 || "color_buffer_half_float" in ext || "color_buffer_float" in ext) {
            "This phone's graphics chip can't run the film engine."
        }
        val vao = IntArray(1); glGenVertexArrays(1, vao, 0); glBindVertexArray(vao[0])
        curveTex = texture(256, 1, GL_RGBA16F)
        loadLut(null)
        blackTex = texture(1, 1, GL_RGBA8)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(4))
    }

    /** The first frame of a double exposure, or null for an ordinary photo. */
    fun setSecond(b: Bitmap?) {
        if (secondTex != 0) glDeleteTextures(1, intArrayOf(secondTex), 0)
        secondTex = 0; if (b == null) return
        val t = IntArray(1); glGenTextures(1, t, 0); secondTex = t[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, secondTex); params(GL_TEXTURE_2D)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0)
    }

    private fun paint(strokes: List<Stroke>, aspect: Float) {
        if (drawn == strokes to aspect) return
        drawn = strokes to aspect
        for (i in 0..1) if (brushTex[i] != 0) { glDeleteTextures(1, brushTex, i); brushTex[i] = 0 }
        if (strokes.isEmpty()) return
        brush.draw(strokes, aspect).forEachIndexed { i, px ->
            if (px == null) return@forEachIndexed
            brushTex[i] = texture(brush.w, brush.h, GL_RGBA8); glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, brush.w, brush.h, GL_RGBA, GL_UNSIGNED_BYTE, px)
        }
    }

    /** Where the people are, as [n] x [n] bytes over the photo as taken. Null forgets them. */
    fun setPeople(mask: ByteArray?, n: Int) {
        if (mask == null) { if (peopleTex != 0) glDeleteTextures(1, intArrayOf(peopleTex), 0); peopleTex = 0; return }
        if (peopleTex == 0) peopleTex = texture(n, n, GL_R8) else { glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, peopleTex) }
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, n, n, GL_RED, GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(n * n).put(mask).also { it.flip() })
    }

    private fun loadLut(id: String?) {
        val lut = id?.let(luts); val n = lut?.size ?: 2
        if (lutTex != 0) glDeleteTextures(1, intArrayOf(lutTex), 0)
        val t = IntArray(1); glGenTextures(1, t, 0); lutTex = t[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_3D, lutTex); params(GL_TEXTURE_3D)
        glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
        glTexStorage3D(GL_TEXTURE_3D, 1, GL_RGBA16F, n, n, n)
        if (lut != null) {
            // One slice at a time keeps the copy small. RGBA because RGB half-floats are optional to filter.
            val slice = ByteBuffer.allocateDirect(n * n * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (z in 0 until n) {
                slice.clear()
                for (i in 0 until n * n) { slice.put(lut.rgb, (z * n * n + i) * 3, 3); slice.put(1f) }
                slice.flip(); glTexSubImage3D(GL_TEXTURE_3D, 0, 0, 0, z, n, n, 1, GL_RGBA, GL_FLOAT, slice)
            }
        }
        lutSize = n; lutId = id; lutOn = lut != null
    }

    fun setBitmap(b: Bitmap) {
        releaseSource()
        val t = IntArray(1); glGenTextures(1, t, 0); srcTex = t[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, srcTex); params(GL_TEXTURE_2D)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0)
        srcExternal = false; srcW = b.width; srcH = b.height; wide = b.isP3
        Matrix.setIdentityM(srcMatrix, 0)
        checkGl("upload photo")
    }

    /** Makes the external texture a camera SurfaceTexture writes into. [w] x [h] is the upright size. */
    fun createCameraTexture(w: Int, h: Int): Int {
        releaseSource()
        val t = IntArray(1); glGenTextures(1, t, 0); srcTex = t[0]
        glActiveTexture(GL_TEXTURE0); glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, srcTex); params(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        srcExternal = true; srcW = w; srcH = h; wide = false
        return srcTex
    }

    /** SurfaceTexture matrices count y upwards; the engine counts it downwards. */
    fun setCameraMatrix(m: FloatArray) {
        val flip = FloatArray(16); Matrix.setIdentityM(flip, 0); flip[5] = -1f; flip[13] = 1f
        Matrix.multiplyMM(srcMatrix, 0, m, 0, flip, 0)
    }

    val textureLimit: Int by lazy {
        val size = IntArray(1)
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, size, 0)
        size[0]
    }

    fun releaseSource() { if (srcTex != 0) glDeleteTextures(1, intArrayOf(srcTex), 0); srcTex = 0 }

    private fun sizeFor(v: Values, maxLong: Int): Size {
        val turned = v.f("rot90").roundToInt() % 2 == 1
        val sw = if (turned) srcH else srcW; val sh = if (turned) srcW else srcH
        val crop = v["crop"]!!
        val w = sw * crop[2]; val h = sh * crop[3]
        val s = min(1f, maxLong / max(w, h))
        val iw = max(16, (w * s).roundToInt()); val ih = max(16, (h * s).roundToInt())
        val (l, t, r, b) = data.frames[v.f("frame").roundToInt()].map { (it * min(iw, ih)).roundToInt() }
        val ow = iw + l + r; val oh = ih + t + b
        return Size(iw, ih, ow, oh, sw.toFloat() / sh,
            floatArrayOf(l.toFloat() / ow, t.toFloat() / oh, r.toFloat() / ow, b.toFloat() / oh))
    }

    /** Renders and returns the finished picture. It stays valid until the next call. */
    fun render(v: Values, maxLong: Int, tick: Int = 0): Target {
        check(srcTex != 0) { "No picture loaded" }
        frame++
        val s = sizeFor(v, maxLong); val aspect = s.w.toFloat() / s.h
        if (bakedCurves != v.curves) {
            curveBuf.clear(); curveBuf.put(bakeCurves(v.curves)).flip()
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, curveTex)
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, 256, 1, GL_RGBA, GL_FLOAT, curveBuf)
            bakedCurves = v.curves
        }
        if (v.lut != lutId) loadLut(v.lut)
        paint(v.strokes, s.srcAspect)
        val on = data.passes.filter { p -> p.whenOn.all { v.f(it) > 0.001f } && (p.whenAny.isEmpty() || p.whenAny.any { v.f(it) > 0.001f }) }
        val alias = HashMap<String, String>() // a skipped pass hands on its first input
        for (p in data.passes) alias[p.id] = if (p in on) p.id else alias[p.inputs[0]] ?: p.inputs[0]
        val lastUse = HashMap<String, Int>()
        on.forEachIndexed { i, p -> p.inputs.forEach { lastUse[alias[it] ?: it] = i } }

        val sensorW = sqrt(v.f("s_mp") * 1e6f * aspect)
        val live = HashMap<String, Target>()
        var result: Target? = null
        glDisable(GL_BLEND); glDisable(GL_DEPTH_TEST); glDisable(GL_SCISSOR_TEST)
        on.forEachIndexed { i, p ->
            var w = s.w; var h = s.h
            if (p.short > 0) { val k = min(1f, p.short.toFloat() / min(w, h)); w = max(1, (w * k).roundToInt()); h = max(1, (h * k).roundToInt()) }
            if (p.sensor) { val k = min(1f, sensorW / w); w = max(16, (w * k / 16).roundToInt() * 16); h = max(16, (h * k / 16).roundToInt() * 16) }
            if (p.framed) { w = s.outW; h = s.outH }
            val target = acquire(w, h)
            val external = p.inputs[0] == "@src" && srcExternal
            val prog = program(p.shader, external)
            glUseProgram(prog.id)
            glBindFramebuffer(GL_FRAMEBUFFER, target.fbo)
            glViewport(0, 0, w, h)
            p.inputs.forEachIndexed { n, id ->
                val key = alias[id] ?: id
                glActiveTexture(GL_TEXTURE0 + n)
                when (key) {
                    "@src" -> glBindTexture(if (srcExternal) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D, srcTex)
                    "@curve" -> glBindTexture(GL_TEXTURE_2D, curveTex)
                    "@lut" -> glBindTexture(GL_TEXTURE_3D, lutTex)
                    "@second" -> glBindTexture(GL_TEXTURE_2D, if (secondTex != 0) secondTex else blackTex)
                    "@brush", "@brush2" -> brushTex[if (key == "@brush") 0 else 1].let { t -> glBindTexture(GL_TEXTURE_2D, if (t != 0) t else blackTex) }
                    "@people" -> glBindTexture(GL_TEXTURE_2D, if (peopleTex != 0) peopleTex else blackTex)
                    else -> glBindTexture(GL_TEXTURE_2D, live.getValue(key).tex)
                }
            }
            for ((name, u) in prog.uniforms) {
                if (u.slot >= 0) { glUniform1i(u.loc, u.slot); continue }
                val value = when (name) {
                    "u_px" -> floatArrayOf(1f / w, 1f / h)
                    "u_res" -> floatArrayOf(w.toFloat(), h.toFloat())
                    "u_aspect" -> floatArrayOf(aspect)
                    "u_short" -> floatArrayOf(min(w, h).toFloat())
                    "u_srcMatrix" -> srcMatrix
                    "u_srcAspect" -> floatArrayOf(s.srcAspect)
                    "u_inset" -> s.inset
                    "u_lut_size" -> floatArrayOf(lutSize.toFloat())
                    "u_lut_amount" -> floatArrayOf(if (lutOn) v.f("lut_amount") else 0f)
                    "u_wide" -> floatArrayOf(if (wide) 1f else 0f)
                    "u_tick" -> floatArrayOf(tick.toFloat())
                    "u_jpegScale" -> min(1f, s.w / sensorW).let { floatArrayOf(it * it) }
                    else -> p.set[name]?.toFloatArray() ?: v[p.bind[name] ?: name.removePrefix("u_")]
                        ?: error("${p.shader}: nothing supplies $name")
                }
                set(u, value)
            }
            glDrawArrays(GL_TRIANGLES, 0, 3)
            live[p.id] = target; result = target
            for ((id, t) in live) if (lastUse[id] == i) t.busy = false
        }
        val out = result!!
        out.busy = false
        pool.removeAll { t ->
            (t.stamp < frame - 2).also { if (it) { glDeleteTextures(1, intArrayOf(t.tex), 0); glDeleteFramebuffers(1, intArrayOf(t.fbo), 0) } }
        }
        checkGl("render")
        return out
    }

    /** Draws a finished picture into the current window surface, centred. */
    fun present(t: Target, viewW: Int, viewH: Int, fill: Boolean, clear: FloatArray, aids: Boolean = false, degrees: Int = 0) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, viewW, viewH)
        glClearColor(clear[0], clear[1], clear[2], 1f); glClear(GL_COLOR_BUFFER_BIT)
        val sideways = degrees % 180 != 0
        val srcWidth = if (sideways) t.h else t.w
        val srcHeight = if (sideways) t.w else t.h
        val a = viewW.toFloat() / srcWidth; val b = viewH.toFloat() / srcHeight
        val s = if (fill) max(a, b) else min(a, b)
        val w = (srcWidth * s).roundToInt(); val h = (srcHeight * s).roundToInt()
        glViewport((viewW - w) / 2, (viewH - h) / 2, w, h)
        copy(t, flip = true, toSrgb = wide, argb = false, aids = aids, degrees = degrees)
    }

    private fun copy(t: Target, flip: Boolean, toSrgb: Boolean, argb: Boolean, aids: Boolean = false, degrees: Int = 0) {
        val p = program("present", false)
        fun flag(name: String, on: Boolean) = glUniform1f(p.uniforms.getValue(name).loc, if (on) 1f else 0f)
        glUseProgram(p.id); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t.tex)
        glUniform1i(p.uniforms.getValue("u_tex0").loc, 0)
        glUniform1i(p.uniforms.getValue("u_turn").loc, degrees / 90)
        flag("u_flipY", flip); flag("u_wide", toSrgb); flag("u_argb", argb); flag("u_zebra", aids && zebra); flag("u_peak", aids && peak)
        glUniform1f(p.uniforms.getValue("u_time").loc, frame % 60 / 60f)
        glDrawArrays(GL_TRIANGLES, 0, 3)
    }

    /** Copies a finished picture off the GPU, a strip at a time so there is never a second full copy in memory. */
    fun read(t: Target): Bitmap {
        val out = Bitmap.createBitmap(t.w, t.h, Bitmap.Config.ARGB_8888, false)
        // Convert half-float to bytes one strip at a time. Moving the viewport
        // keeps sampling at the original pixel centres, including the last strip.
        val rows = min(256, t.h)
        val tex = texture(t.w, rows, GL_RGBA8)
        val f = IntArray(1)
        try {
            glGenFramebuffers(1, f, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, f[0])
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
            checkGl("prepare readback")
            val row = IntArray(t.w * rows)
            val buf = ByteBuffer.allocateDirect(t.w * rows * 4).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            glPixelStorei(GL_PACK_ALIGNMENT, 4)
            for (y in 0 until t.h step rows) {
                val n = min(rows, t.h - y)
                glViewport(0, -y, t.w, t.h)
                copy(t, flip = false, toSrgb = false, argb = true)
                buf.clear()
                glReadPixels(0, 0, t.w, n, GL_RGBA, GL_UNSIGNED_BYTE, buf)
                buf.get(row, 0, t.w * n)
                out.setPixels(row, 0, t.w, 0, y, t.w, n)
            }
            checkGl("read back")
        } catch (e: Throwable) {
            out.recycle()
            throw e
        } finally {
            glDeleteFramebuffers(1, f, 0)
            glDeleteTextures(1, intArrayOf(tex), 0)
        }
        // Label after filling: setPixels would otherwise convert the numbers.
        if (wide && Build.VERSION.SDK_INT >= 29) out.setColorSpace(ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
        return out
    }

    /** A tiny square copy, drawn by [paint] and read back as RGBA. The buffer is reused, so finish with it before the next call. */
    private fun small(n: Int, paint: () -> Unit): ByteBuffer {
        val (t, buf) = smalls.getOrPut(n) {
            val tex = texture(n, n, GL_RGBA8); val f = IntArray(1); glGenFramebuffers(1, f, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, f[0]); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
            Target(tex, f[0], n, n) to ByteBuffer.allocateDirect(n * n * 4)
        }
        glBindFramebuffer(GL_FRAMEBUFFER, t.fbo); glViewport(0, 0, n, n); paint()
        buf.clear(); glPixelStorei(GL_PACK_ALIGNMENT, 4); glReadPixels(0, 0, n, n, GL_RGBA, GL_UNSIGNED_BYTE, buf)
        return buf
    }

    /** Brightness histogram of a finished picture, 0 to 1 per bin. Reads a tiny copy, so it's cheap enough to run live. */
    fun tones(t: Target): FloatArray {
        val px = small(64) { copy(t, flip = false, toSrgb = wide, argb = false) }
        val out = FloatArray(BINS)
        val c = { k: Int -> px.get(k).toInt() and 255 }
        for (i in 0 until 64 * 64) { out[((c(i * 4) * 54 + c(i * 4 + 1) * 183 + c(i * 4 + 2) * 19) shr 8) * BINS / 256] += 1f }
        val top = maxOf(out.max(), 1f); return FloatArray(BINS) { sqrt(out[it] / top) }
    }

    /** The source before any look, squeezed into [n] x [n] packed RGB. */
    fun peek(n: Int): IntArray {
        val px = small(n) {
            val p = program("peek", srcExternal); glUseProgram(p.id); glActiveTexture(GL_TEXTURE0)
            glBindTexture(if (srcExternal) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GL_TEXTURE_2D, srcTex)
            glUniform1i(p.uniforms.getValue("u_tex0").loc, 0); glUniformMatrix4fv(p.uniforms.getValue("u_srcMatrix").loc, 1, false, srcMatrix, 0)
            glDisable(GL_BLEND); glDrawArrays(GL_TRIANGLES, 0, 3)
        }
        return IntArray(n * n) { i -> (px.get(i * 4).toInt() and 255 shl 16) or (px.get(i * 4 + 1).toInt() and 255 shl 8) or (px.get(i * 4 + 2).toInt() and 255) }
    }

    /** Frees the large textures an export leaves behind. */
    fun trim(keep: Target? = null) {
        pool.removeAll { t ->
            if (t === keep) false else {
                glDeleteTextures(1, intArrayOf(t.tex), 0)
                glDeleteFramebuffers(1, intArrayOf(t.fbo), 0)
                true
            }
        }
    }

    private fun acquire(w: Int, h: Int): Target {
        val t = pool.firstOrNull { !it.busy && it.w == w && it.h == h } ?: run {
            val tex = texture(w, h, GL_RGBA16F); val f = IntArray(1)
            glGenFramebuffers(1, f, 0); glBindFramebuffer(GL_FRAMEBUFFER, f[0])
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
                glDeleteTextures(1, intArrayOf(tex), 0); glDeleteFramebuffers(1, f, 0)
                while (glGetError() != GL_NO_ERROR) Unit // leave a clean slate for the smaller retry
                error("Out of graphics memory at $w x $h")
            }
            Target(tex, f[0], w, h).also(pool::add)
        }
        t.busy = true; t.stamp = frame
        return t
    }

    private fun texture(w: Int, h: Int, format: Int): Int {
        val t = IntArray(1); glGenTextures(1, t, 0)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t[0])
        glTexStorage2D(GL_TEXTURE_2D, 1, format, w, h); params(GL_TEXTURE_2D)
        return t[0]
    }

    private fun params(target: Int) {
        glTexParameteri(target, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    private fun set(u: Uniform, v: FloatArray) = when (u.type) {
        GL_FLOAT -> glUniform1fv(u.loc, min(u.size, v.size), v, 0)
        GL_FLOAT_VEC2 -> glUniform2fv(u.loc, 1, v, 0)
        GL_FLOAT_VEC3 -> glUniform3fv(u.loc, 1, v, 0)
        GL_FLOAT_VEC4 -> glUniform4fv(u.loc, min(u.size, v.size / 4), v, 0)
        GL_FLOAT_MAT4 -> glUniformMatrix4fv(u.loc, 1, false, v, 0)
        else -> error("Unhandled uniform type ${u.type}")
    }

    private fun program(name: String, external: Boolean) = programs.getOrPut(if (external) "$name@oes" else name) {
        val head = buildString {
            append("#version 300 es\n")
            if (external) append("#extension GL_OES_EGL_image_external_essl3 : require\n")
            append("precision highp float;\nprecision highp int;\nprecision highp sampler2D;\nprecision highp sampler3D;\n")
            if (external) append("precision highp samplerExternalOES;\n#define SRC_SAMPLER samplerExternalOES\n")
            else append("#define SRC_SAMPLER sampler2D\n")
            append("in vec2 v_uv;\nout vec4 o_color;\nuniform vec2 u_px;\nuniform vec2 u_res;\nuniform float u_aspect;\nuniform float u_short;\n")
        }
        val id = glCreateProgram()
        for ((type, src) in listOf(GL_VERTEX_SHADER to VERTEX, GL_FRAGMENT_SHADER to head + data.shaders["common"] + data.shaders[name])) {
            val sh = glCreateShader(type)
            glShaderSource(sh, src); glCompileShader(sh)
            val ok = IntArray(1); glGetShaderiv(sh, GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "$name: ${glGetShaderInfoLog(sh)}" }
            glAttachShader(id, sh); glDeleteShader(sh)
        }
        glLinkProgram(id)
        val n = IntArray(1); glGetProgramiv(id, GL_LINK_STATUS, n, 0)
        check(n[0] != 0) { "$name: ${glGetProgramInfoLog(id)}" }
        glGetProgramiv(id, GL_ACTIVE_UNIFORMS, n, 0)
        val size = IntArray(1); val type = IntArray(1)
        Program(id, (0 until n[0]).associate { i ->
            val raw = glGetActiveUniform(id, i, size, 0, type, 0)
            raw.removeSuffix("[0]") to Uniform(glGetUniformLocation(id, raw), type[0], size[0], raw.removePrefix("u_tex").singleOrNull()?.digitToIntOrNull() ?: -1)
        })
    }

    private fun checkGl(what: String) {
        val e = glGetError()
        check(e == GL_NO_ERROR) { if (e == GL_OUT_OF_MEMORY) "Out of graphics memory" else "$what failed (GL $e)" }
    }

    companion object {
        const val BINS = 48
        private const val VERTEX = """#version 300 es
out vec2 v_uv;
void main() {
  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
  v_uv = p; gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}"""
    }
}

private val Bitmap.isP3 get() = Build.VERSION.SDK_INT >= 29 && colorSpace == ColorSpace.get(ColorSpace.Named.DISPLAY_P3)
