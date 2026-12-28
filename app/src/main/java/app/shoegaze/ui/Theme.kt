package app.shoegaze.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.shoegaze.R

/** Dark neutral surfaces keep casts out of the photograph. */
object Panel {
    var finish by mutableStateOf(Finish.Black)
    val Black get() = finish.base
    val Raise get() = finish.raised
    val Lift get() = finish.control
    val Line = Color(0xFF323238)
    val Ink = Color(0xFFF6F6F2)
    val Dim = Color(0xFFADB0B5)
    /** For ticks and marks. Too faint for words. */
    val Faint = Color(0xFF71747B)
    val Coral = Color(0xFFFFA582)
    val Ice = Color(0xFF8ADCEB)
    val Red = Color(0xFFFF5042)
}

/** Muted colours that sort things into families: groups of looks, and sections of the editor. */
object Tab {
    val Slate = Color(0xFF98B5DE); val Bronze = Color(0xFFE4B17B); val Moss = Color(0xFFABCB95); val Plum = Color(0xFFDBA0BC)
    val Brick = Color(0xFFFA9377); val Teal = Color(0xFF81D5C5); val Grey = Color(0xFFBDC1C5)
    private val looks = mapOf("feed" to Grey, "colour" to Bronze, "cine" to Slate, "camera" to Moss, "digicam" to Teal, "toy" to Brick, "instant" to Plum,
        "dream" to Color(0xFFB7A8F4), "mono" to Color(0xFFCED0D4), "odd" to Color(0xFFDDCD7F), "art" to Color(0xFFF2AC80))
    fun of(category: String) = looks[category] ?: Grey
}

/** Highlights the current mode, the needle and adjusted settings. */
@Immutable data class Accent(val colour: Color, val on: Color)
enum class AccentChoice(val label: String, val accent: Accent) {
    Iris("Iris", Accent(Color(0xFFC9B7FF), Color(0xFF18102F))),
    Lime("Lime", Accent(Color(0xFFC4EB54), Color(0xFF12170A))), Orange("Orange", Accent(Color(0xFFFF8A3D), Color(0xFF1C0D02))),
    Pink("Pink", Accent(Color(0xFFFF8FB4), Color(0xFF21060F))), Sky("Sky", Accent(Color(0xFF8AD0FF), Color(0xFF04131E))), White("White", Accent(Color(0xFFF6F6F2), Color(0xFF0A0A0A)))
}
val LocalAccent = staticCompositionLocalOf { AccentChoice.Iris.accent }
/** How far icons should turn to stay upright, in degrees. */
val LocalTurn = staticCompositionLocalOf { 0f }

// Light display lettering and tabular figures share the same geometry.
@OptIn(ExperimentalTextApi::class)
private val Grotesk = FontFamily(listOf(300, 400, 500, 600).map {
    Font(R.font.space_grotesk, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

object Type {
    val Stock = TextStyle(fontFamily = FontFamily(Font(R.font.instrument_serif)), fontSize = 29.sp, lineHeight = 32.sp)
    val Body = TextStyle(fontFamily = Grotesk, fontSize = 15.sp, lineHeight = 21.sp)
    val Strong = Body.copy(fontWeight = FontWeight.Medium)
    val Small = Body.copy(fontSize = 13.sp, lineHeight = 18.sp)
    val Label = Strong.copy(fontSize = 12.sp, lineHeight = 16.sp)
    val Meter = Label.copy(fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.062.em, fontFeatureSettings = "tnum")
    val Reading = Body.copy(fontSize = 20.sp, lineHeight = 24.sp, letterSpacing = (-0.025).em, fontFeatureSettings = "tnum")
    val Big = Reading.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Light)
    val Count = Big.copy(fontSize = 144.sp, lineHeight = 148.sp)
    val Title = Big.copy(fontSize = 26.sp, lineHeight = 31.sp)
    val Hero = Big.copy(fontSize = 36.sp, lineHeight = 42.sp)
}

val PillShape = RoundedCornerShape(50)
val CardShape = RoundedCornerShape(14.dp)
val PrintShape = RoundedCornerShape(4.dp)

@Composable
fun ShoegazeTheme(accent: AccentChoice = AccentChoice.Iris, content: @Composable () -> Unit) {
    val a = accent.accent
    MaterialTheme(darkColorScheme(primary = a.colour, onPrimary = a.on, surface = Panel.Raise, onSurface = Panel.Ink, background = Panel.Black, onBackground = Panel.Ink,
        surfaceContainerHigh = Panel.Raise, onSurfaceVariant = Panel.Dim, outline = Panel.Line)) {
        CompositionLocalProvider(LocalAccent provides a, LocalContentColor provides Panel.Ink, LocalTextStyle provides Type.Body, content = content)
    }
}

/** A faint grid of dots, for screens that are about choosing rather than looking. */
fun Modifier.dots() = drawBehind {
    val step = 22.dp.toPx(); val r = 0.9.dp.toPx(); var y = step / 2
    while (y < size.height) { var x = size.width / 2 % step; while (x < size.width) { drawCircle(Panel.Line, r, Offset(x, y)); x += step }; y += step }
}

/** Small clicks under the finger: one as each mark passes, a firmer one when something lands. */
fun View.tick() {
    if (!Feedback.haptics) return
    performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK) }
fun View.cue(confirm: Boolean = false) {
    Feedback.play(confirm)
}
fun View.land() {
    if (!Feedback.haptics) return
    performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY) }
