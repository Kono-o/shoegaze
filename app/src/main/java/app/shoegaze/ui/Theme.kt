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

/**
 * The app is an instrument: a true black panel ruled into cells, each a small label over a large light reading.
 * Tap a cell and one ruler sets it. That is the whole grammar, in the camera and in the editor alike.
 *
 * Black is real black, so OLED screens switch those pixels off and the viewfinder has no glow around it.
 */
object Panel {
    val Black = Color(0xFF000000)
    val Raise = Color(0xFF18191B)
    val Lift = Color(0xFF26282B)
    val Line = Color(0xFF2B2D30)
    val Ink = Color(0xFFF3F4F1)
    val Dim = Color(0xFF9A9D9F)
    /** For ticks and marks. Too faint for words. */
    val Faint = Color(0xFF55585B)
    val Red = Color(0xFFFF5042)
}

/** Muted colours that sort things into families: groups of looks, and sections of the editor. */
object Tab {
    val Slate = Color(0xFF51677F); val Bronze = Color(0xFF8F7148); val Moss = Color(0xFF5C7150); val Plum = Color(0xFF75546D)
    val Brick = Color(0xFF94493D); val Teal = Color(0xFF3F716F); val Grey = Color(0xFF55585C)
    private val looks = mapOf("feed" to Grey, "colour" to Bronze, "cine" to Slate, "camera" to Moss, "digicam" to Teal, "toy" to Brick, "instant" to Plum,
        "dream" to Color(0xFF6A5F92), "mono" to Color(0xFF6D6F70), "odd" to Color(0xFF7D7A3C), "art" to Color(0xFF9A5B33))
    fun of(category: String) = looks[category] ?: Grey
}

/** The one bright colour. It marks what is live: the shutter, the needle, a setting that has been changed. */
@Immutable data class Accent(val colour: Color, val on: Color)
enum class AccentChoice(val label: String, val accent: Accent) {
    Lime("Lime", Accent(Color(0xFFC5F04A), Color(0xFF12170A))), Orange("Orange", Accent(Color(0xFFFF8A3D), Color(0xFF1C0D02))),
    Pink("Pink", Accent(Color(0xFFFF8FB4), Color(0xFF21060F))), Sky("Sky", Accent(Color(0xFF8AD0FF), Color(0xFF04131E))), White("White", Accent(Color(0xFFF3F4F1), Color(0xFF0A0A0A)))
}
val LocalAccent = staticCompositionLocalOf { AccentChoice.Lime.accent }
/** How far icons should turn to stay upright, in degrees. */
val LocalTurn = staticCompositionLocalOf { 0f }

// One family, two voices. Straight and exact for readings; a little casual where the app is talking to you.
@OptIn(ExperimentalTextApi::class)
private fun recursive(casual: Float, vararg weights: Int) = FontFamily(weights.map {
    Font(R.font.recursive, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.Setting("CASL", casual), FontVariation.weight(it)))
})
private val Exact = recursive(0f, 300, 400, 600, 700)
private val Warm = recursive(0.7f, 400, 600, 700)

object Type {
    val Label = TextStyle(fontFamily = Exact, fontSize = 11.5.sp, lineHeight = 14.sp, letterSpacing = 0.01.em, fontWeight = FontWeight(600))
    val Reading = TextStyle(fontFamily = Exact, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight(300))
    val Big = TextStyle(fontFamily = Exact, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight(300))
    val Count = TextStyle(fontFamily = Exact, fontSize = 148.sp, lineHeight = 148.sp, fontWeight = FontWeight(300))
    val Small = TextStyle(fontFamily = Exact, fontSize = 13.sp, lineHeight = 17.sp)
    val Body = TextStyle(fontFamily = Warm, fontSize = 15.sp, lineHeight = 21.sp)
    val Strong = Body.copy(fontWeight = FontWeight(600))
    val Title = TextStyle(fontFamily = Warm, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight(600))
    val Hero = TextStyle(fontFamily = Warm, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight(700))
}

val PillShape = RoundedCornerShape(50)
val CardShape = RoundedCornerShape(22.dp)
val PrintShape = RoundedCornerShape(5.dp)

@Composable
fun ShoegazeTheme(accent: AccentChoice = AccentChoice.Lime, content: @Composable () -> Unit) {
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
fun View.tick() { performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK) }
fun View.land() { performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY) }
