package app.shoegaze.engine

import java.io.BufferedReader

/** A 3D colour table: size x size x size RGB floats, red changing fastest. */
class Lut(val size: Int, val rgb: FloatArray)

class CubeError(message: String) : Exception(message)

/** Reads an Adobe .cube file. lab/resolve.js parseCube accepts and refuses the same files. */
fun parseCube(from: BufferedReader): Lut {
    var size = 0; var out = FloatArray(0); var n = 0
    while (true) {
        val line = from.readLine()?.trim() ?: break
        if (line.isEmpty() || line[0] == '#' || line.startsWith("TITLE")) continue
        val w = line.split(' ', '\t').filter { it.isNotEmpty() }
        fun numbers() = w.drop(1).map { it.toFloatOrNull() ?: Float.NaN }
        when {
            w[0] == "LUT_3D_SIZE" -> {
                size = w.getOrNull(1)?.toIntOrNull() ?: 0
                if (size !in 2..65) throw CubeError("LUT size must be 2 to 65")
                out = FloatArray(size * size * size * 3)
            }
            w[0] == "LUT_1D_SIZE" -> throw CubeError("That is a 1D LUT. Shoegaze needs a 3D one.")
            (w[0] == "DOMAIN_MIN" && numbers().any { it != 0f }) || (w[0] == "DOMAIN_MAX" && numbers().any { it != 1f }) -> throw CubeError("That LUT uses an unusual input range")
            w[0][0].let { it.isDigit() || it in "+-." } -> for (i in 0..2) {
                val v = w.getOrNull(i)?.toFloatOrNull()
                if (v == null || !v.isFinite() || n >= out.size) throw CubeError("That LUT file is incomplete")
                out[n++] = v
            }
        }
    }
    if (size == 0 || n != out.size) throw CubeError("That LUT file is incomplete")
    return Lut(size, out)
}
