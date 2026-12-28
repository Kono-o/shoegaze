package app.shoegaze.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.Color
import app.shoegaze.R

enum class Finish(val label: String, val base: Color, val raised: Color, val control: Color) {
    Black("Black", Color.Black, Color(0xFF15151A), Color(0xFF26262D)),
    Ink("Midnight", Color(0xFF080F20), Color(0xFF152039), Color(0xFF233557)),
    Plum("Plum", Color(0xFF170D1A), Color(0xFF281932), Color(0xFF402A47)),
    Pine("Pine", Color(0xFF061412), Color(0xFF102824), Color(0xFF203D36)),
    Cocoa("Espresso", Color(0xFF1B100C), Color(0xFF2E1D16), Color(0xFF493126))
}

enum class Launcher(val label: String, val art: Int) {
    Classic("Classic", R.drawable.ic_fg), Lilac("Lilac", R.drawable.ic_lilac),
    Ice("Ice", R.drawable.ic_ice), Chartreuse("Lime", R.drawable.ic_lime);

}

enum class Shell { Enamel, Alloy, Mesh }
enum class Tilt(val degrees: Float) { Left(0f), Level(10f), Right(22f) }

data class Badge(val colour: Launcher = Launcher.Classic, val shell: Shell = Shell.Enamel,
                 val tilt: Tilt = Tilt.Left, val initials: String = "", val name: String = "") {
    private val base get() = shell == Shell.Enamel && tilt == Tilt.Left
    private val key get() = colour.name + if (base) "" else shell.name + tilt.name
    private fun component(context: Context) = ComponentName(context, "app.shoegaze.Icon$key")

    fun activate(context: Context, old: Badge) {
        if (key == old.key) return
        val pm = context.packageManager
        val on = PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val off = PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val flags = PackageManager.DONT_KILL_APP
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(listOf(
                PackageManager.ComponentEnabledSetting(component(context), on, flags),
                PackageManager.ComponentEnabledSetting(old.component(context), off, flags)))
        } else {
            pm.setComponentEnabledSetting(component(context), on, flags)
            pm.setComponentEnabledSetting(old.component(context), off, flags)
        }
    }

    fun bitmap(context: Context, side: Int = 240, adaptive: Boolean = false): android.graphics.Bitmap {
        val id = if (base) colour.art else context.resources.getIdentifier("sz_" + key.lowercase(), "drawable", context.packageName)
        val b = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        if (adaptive) c.drawColor(0xff101016.toInt())
        c.translate(side / 2f, side / 2f)
        val scale = side / if (adaptive) 108f else 63f
        c.scale(scale, scale)
        c.translate(-54f, -54f)
        context.getDrawable(id)?.apply { setBounds(0,0,108,108); draw(c) }
        if (initials.isNotBlank()) {
            c.rotate(tilt.degrees, 54f,54f)
            c.translate(2f,-4f)
            c.rotate(-10f,52f,60f)
            val ink = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 11f
            }
            for ((i,x) in listOf(36f,64f).withIndex()) {
                ink.color = 0xff181820.toInt()
                c.drawRoundRect(x-5.9f,56.7f,x+5.9f,71f,1.6f,1.6f,ink)
                ink.color = android.graphics.Color.WHITE
                c.drawText(initials.getOrNull(i)?.toString() ?: "·", x,67.7f,ink)
            }
        }
        return b
    }
}
