package app.shoegaze.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.R

/**
 * The app is a camera body. By day it's a silver compact, by night a black one, and the
 * only saturated things on it are the film boxes and the shutter.
 */
@Immutable
data class Body(val shell: Color, val lift: Color, val groove: Color, val ink: Color, val soft: Color, val bloom: Color, val onBloom: Color, val dark: Boolean)

val Silver = Body(Color(0xFFCFCED6), Color(0xFFE2E1E8), Color(0xFFABA8B8), Color(0xFF241C2B), Color(0xFF524A5E), Color(0xFFC81E5B), Color.White, false)
val Black = Body(Color(0xFF34313A), Color(0xFF45414D), Color(0xFF6B6677), Color(0xFFF3F0F7), Color(0xFFBDB7C9), Color(0xFFFF6B9A), Color(0xFF3A0A1E), true)
val LocalBody = staticCompositionLocalOf { Silver }

@OptIn(ExperimentalTextApi::class)
private fun anybody(width: Float, weight: Int) = FontFamily(Font(R.font.anybody, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.width(width), FontVariation.weight(weight))))
/** Film-box lettering. */
val BoxFont = anybody(74f, 800)
/** Badge lettering, like the model name moulded into a camera. */
val BadgeFont = anybody(135f, 800)

@OptIn(ExperimentalTextApi::class)
val TextFont = FontFamily(listOf(400, 600, 700).map {
    Font(R.font.schibsted, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
val Text14 = TextStyle(fontFamily = TextFont, fontSize = 14.sp, lineHeight = 19.sp)
val Text16 = TextStyle(fontFamily = TextFont, fontSize = 16.sp, lineHeight = 22.sp)
val Badge = TextStyle(fontFamily = BadgeFont, fontSize = 24.sp, lineHeight = 28.sp)

val LcdShape = RoundedCornerShape(14.dp)
val BoxShape = RoundedCornerShape(4.dp)
val KeyShape = RoundedCornerShape(9.dp)

@Composable
fun ShoegazeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val b = if (dark) Black else Silver
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(base.copy(primary = b.bloom, onPrimary = b.onBloom, surface = b.lift, onSurface = b.ink, background = b.shell, onBackground = b.ink,
        surfaceContainerHigh = b.lift, onSurfaceVariant = b.soft, outline = b.groove)) {
        CompositionLocalProvider(LocalBody provides b, LocalContentColor provides b.ink, LocalTextStyle provides Text14, content = content)
    }
}
