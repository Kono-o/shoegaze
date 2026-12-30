package app.shoegaze.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** A vertical drag adjusts the reading directly. The strip still owns horizontal swipes. */
@Composable
internal fun Modifier.quickAdjust(g: Gauge, open: () -> Unit, done: () -> Unit): Modifier {
    if (g.options.isNotEmpty() || g.max <= g.min) return this
    val gauge by rememberUpdatedState(g)
    val select by rememberUpdatedState(open)
    val finish by rememberUpdatedState(done)
    val view = LocalView.current
    return pointerInput(g.id, g.min, g.max) {
        var raw = 0f
        var last = 0f
        var marked = false
        val step = (g.max - g.min) / 260.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = {
                raw = gauge.value
                last = raw
                marked = raw == gauge.rest
                select()
                view.tick()
            },
            onDragCancel = { finish() },
            onDragEnd = { finish(); view.cue() }
        ) { change, dy ->
            change.consume()
            raw = (raw - dy * step).coerceIn(g.min, g.max)
            val atRest = abs(raw - gauge.rest) < (g.max - g.min) * .014f
            val v = if (atRest) gauge.rest else raw
            if (v != last) {
                if ((atRest && !marked) || v == g.min || v == g.max) view.tick()
                gauge.set(v)
                last = v
            }
            marked = atRest
        }
    }
}

internal fun gaugeSymbol(id: String) = when (id) {
    "exposure", "light", "highlights", "whites", "flash" -> Glyphs.Sun
    "shadows", "blacks", "dark" -> Glyphs.Moon
    "contrast", "range", "s_contrast" -> Glyphs.Contrast
    "curve_type", "f_contrast" -> Glyphs.Curves
    "temp", "white", "warmth" -> Glyphs.Drop
    "tint", "vibrance", "hue", "saturation", "much" -> Glyphs.Colour
    "strength", "amount" -> Glyphs.Sliders
    "dream", "mist", "bloom" -> Glyphs.Petal
    "dust", "grit", "texture", "s_noise" -> Glyphs.Grain
    "sharp", "clarity", "focus", "blur" -> Glyphs.Spot
    "speed" -> Glyphs.Timer
    "iso", "s_on", "s_mp" -> Glyphs.Sensor
    "frame", "border" -> Glyphs.Frames
    "date_on" -> Glyphs.Stamp
    "fade", "faded", "leak", "h_amount" -> Glyphs.Effects
    "lut_input", "lut_amount" -> Glyphs.Cube
    "straighten", "lean_v", "lean_h" -> Glyphs.Level
    else -> when {
        id.startsWith("grain") -> Glyphs.Grain
        id.startsWith("f_") -> Glyphs.Reel
        id.startsWith("l_") -> Glyphs.Lens
        id.startsWith("s_") -> Glyphs.Sensor
        id.startsWith("screen_") -> Glyphs.Scan
        else -> null
    }
}
