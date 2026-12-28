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
    Glyphs.Pin, Glyphs.Bin, Glyphs.Film, Glyphs.Motion, Glyphs.Stripes -> Color(0xFFFF8B79)
    Glyphs.Timer, Glyphs.Sun, Glyphs.Bolt, Glyphs.BoltOff, Glyphs.Sensor, Glyphs.Speaker, Glyphs.Star -> Color(0xFFFFCB70)
    Glyphs.Level, Glyphs.Lock, Glyphs.Eye, Glyphs.Check, Glyphs.Histogram, Glyphs.Share, Glyphs.Refresh -> Color(0xFF76E6BF)
    Glyphs.Person, Glyphs.Brush, Glyphs.Looks, Glyphs.Vibrate, Glyphs.Retouch -> Color(0xFFFF98BE)
    Glyphs.Dial, Glyphs.Spot, Glyphs.Gear, Glyphs.Effects, Glyphs.Iris -> Color(0xFFC4A5FF)
    else -> Panel.Ice
}

@Composable
internal fun ToolBadge(icon: ImageVector) {
    val ink = toolInk(icon)
    Box(Modifier.size(34.dp).background(ink.copy(.14f), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = ink)
    }
}
