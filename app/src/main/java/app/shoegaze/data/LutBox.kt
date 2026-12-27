package app.shoegaze.data

import app.shoegaze.engine.CubeError
import app.shoegaze.engine.Lut
import app.shoegaze.engine.parseCube
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer

data class LutInfo(val id: String, val name: String)

/** LUT files the user imported, kept in a compact binary form: name, size, then the colours. */
class LutBox(private val dir: File) {
    private val _all = MutableStateFlow<List<LutInfo>>(emptyList())
    val all: StateFlow<List<LutInfo>> = _all

    fun open() {
        dir.mkdirs()
        _all.value = dir.listFiles { f -> f.extension == "lut" }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
            runCatching { LutInfo(f.nameWithoutExtension, DataInputStream(f.inputStream()).use { it.readUTF() }) }.getOrNull()
        }
    }

    fun import(from: InputStream, fileName: String): LutInfo {
        val lut = parseCube(Limited(from, MAX_FILE).bufferedReader())
        val info = LutInfo("lut-${System.currentTimeMillis()}-${(100..999).random()}", fileName.removeSuffix(".cube").removeSuffix(".CUBE").take(60).ifBlank { "LUT" })
        val temp = File(dir, "${info.id}.tmp")
        val bytes = ByteBuffer.allocate(lut.rgb.size * 4).apply { asFloatBuffer().put(lut.rgb) }.array()
        DataOutputStream(temp.outputStream()).use { it.writeUTF(info.name); it.writeByte(lut.size); it.write(bytes) }
        check(temp.renameTo(File(dir, "${info.id}.lut"))) { "Couldn't store that LUT" }
        open()
        return info
    }

    fun remove(id: String) { File(dir, "$id.lut").delete(); open() }

    /** Null when it has been deleted; the photo then shows without it. */
    fun load(id: String): Lut? = runCatching {
        // Ids come from recipes, so never let one point outside this folder.
        require(_all.value.any { it.id == id })
        DataInputStream(File(dir, "$id.lut").inputStream().buffered()).use {
            it.readUTF(); val n = it.readByte().toInt()
            val bytes = ByteArray(n * n * n * 12); it.readFully(bytes)
            Lut(n, FloatArray(n * n * n * 3).also { f -> ByteBuffer.wrap(bytes).asFloatBuffer().get(f) })
        }
    }.getOrNull()

    private class Limited(private val s: InputStream, private var left: Long) : InputStream() {
        private fun spend(n: Int): Int { if (n > 0) { left -= n; if (left < 0) throw CubeError("That file is too big to be a LUT") }; return n }
        override fun read(): Int = s.read().also { if (it >= 0) spend(1) }
        override fun read(b: ByteArray, off: Int, len: Int) = spend(s.read(b, off, len))
    }
    private companion object { const val MAX_FILE = 24L * 1024 * 1024 }
}
