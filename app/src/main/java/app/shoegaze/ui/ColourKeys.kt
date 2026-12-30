package app.shoegaze.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Keep each tool's colour consistent in the dial, settings and photo information. */
internal fun toolInk(icon: ImageVector): Color = when (icon) {
    Glyphs.Reel, Glyphs.Heal, Glyphs.Grain, Glyphs.Pin, Glyphs.Bin, Glyphs.Film, Glyphs.Motion, Glyphs.Stripes -> Color(0xFFFF8B79)
    Glyphs.Timer, Glyphs.Sun, Glyphs.Bolt, Glyphs.BoltOff, Glyphs.Sensor, Glyphs.Speaker, Glyphs.Star -> Color(0xFFFFCB70)
    Glyphs.Sliders, Glyphs.Curves, Glyphs.Level, Glyphs.Lock, Glyphs.Eye, Glyphs.Check, Glyphs.Histogram, Glyphs.Share, Glyphs.Refresh -> Color(0xFF76E6BF)
    Glyphs.Petal, Glyphs.Colour, Glyphs.Smile, Glyphs.Person, Glyphs.Brush, Glyphs.Looks, Glyphs.Vibrate, Glyphs.Retouch -> Color(0xFFFF98BE)
    Glyphs.Prism, Glyphs.Moon, Glyphs.Cube, Glyphs.Dial, Glyphs.Spot, Glyphs.Gear, Glyphs.Effects, Glyphs.Iris -> Color(0xFFC4A5FF)
    else -> Panel.Ice
}

@Composable
internal fun ToolBadge(icon: ImageVector) {
    val ink = toolInk(icon)
    Box(Modifier.size(34.dp).background(ink.copy(.14f), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = ink)
    }
}

internal fun tabSymbol(id: String): ImageVector = when (id) {
    "light", "Lighten" -> Glyphs.Sun
    "colour" -> Glyphs.Colour
    "curve" -> Glyphs.Curves
    "mix" -> Glyphs.Sliders
    "grade" -> Glyphs.Drop
    "detail" -> Glyphs.Spot
    "luts" -> Glyphs.Cube
    "film", "colour-film" -> Glyphs.Film
    "darkroom" -> Glyphs.Iris
    "glow", "Smooth" -> Glyphs.Petal
    "digicam" -> Glyphs.Sensor
    "lens" -> Glyphs.Lens
    "focus" -> Glyphs.Spot
    "filters" -> Glyphs.Prism
    "effects" -> Glyphs.Grain
    "Darken" -> Glyphs.Moon
    "Teeth" -> Glyphs.Smile
    "Eyes" -> Glyphs.Eye
    "Shine" -> Glyphs.Star
    "Drain", "mono" -> Glyphs.Contrast
    "heal" -> Glyphs.Heal
    "feed" -> Glyphs.Frames
    "cine" -> Glyphs.Reel
    "camera" -> Glyphs.Camera
    "toy" -> Glyphs.Dice
    "instant" -> Glyphs.Picture
    "dream" -> Glyphs.Moon
    "odd" -> Glyphs.Effects
    "art" -> Glyphs.Brush
    "mine" -> Glyphs.Person
    STARRED -> Glyphs.StarOn
    else -> Glyphs.Calendar
}
