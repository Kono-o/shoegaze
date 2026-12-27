package app.shoegaze.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun glyph(name: String, vararg strokes: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    for (s in strokes) addPath(addPathNodes(s), stroke = SolidColor(Color.Black), strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
}.build()

object Glyphs {
    val Bolt = glyph("bolt", "M13 3 L6 13.5 H11.5 L10.5 21 L18 10 H12.5 Z")
    val BoltOff = glyph("bolt-off", "M13 3 L6 13.5 H11.5 L10.5 21 L18 10 H12.5 Z", "M4 4 L20 20")
    val Light = glyph("light", "M9 21 H15 M9.5 18 H14.5", "M9.5 18 C9.5 15 6.5 13.5 6.5 9.5 A5.5 5.5 0 0 1 17.5 9.5 C17.5 13.5 14.5 15 14.5 18")
    val Aperture = glyph("aperture", "M12 21 A9 9 0 1 0 12 3 A9 9 0 1 0 12 21 Z", "M12 3 L16.5 11 M19.8 7.5 L15 15 M19.8 16.5 L10.5 16.2 M12 21 L7.5 13 M4.2 16.5 L9 9 M4.2 7.5 L13.5 7.8")
    val More = glyph("more", "M5 12 H5.01 M12 12 H12.01 M19 12 H19.01", "M5 5.5 H5.01 M12 5.5 H12.01 M19 5.5 H19.01", "M5 18.5 H5.01 M12 18.5 H12.01 M19 18.5 H19.01")
    val Star = glyph("star", "M12 3.5 L14.6 9.2 L20.8 9.9 L16.2 14.1 L17.5 20.2 L12 17.1 L6.5 20.2 L7.8 14.1 L3.2 9.9 L9.4 9.2 Z")
    val Timer = glyph("timer", "M12 21 A7.5 7.5 0 1 0 12 6 A7.5 7.5 0 1 0 12 21 Z", "M12 10 V14", "M9.5 3 H14.5")
    val Grid = glyph("grid", "M4 4 H20 V20 H4 Z", "M9.33 4 V20 M14.66 4 V20 M4 9.33 H20 M4 14.66 H20")
    val Flip = glyph("flip", "M4 11 A8 8 0 0 1 18.5 7", "M19 3 V7.5 H14.5", "M20 13 A8 8 0 0 1 5.5 17", "M5 21 V16.5 H9.5")
    val Tune = glyph("tune", "M4 7 H12 M18 7 H20 M15 4.5 V9.5", "M4 17 H7 M12 17 H20 M9.5 14.5 V19.5")
    val Back = glyph("back", "M15 5 L8 12 L15 19")
    val Undo = glyph("undo", "M8 5 L4 9 L8 13", "M4 9 H14 A5.5 5.5 0 0 1 14 20 H9")
    val Redo = glyph("redo", "M16 5 L20 9 L16 13", "M20 9 H10 A5.5 5.5 0 0 0 10 20 H15")
    val Compare = glyph("compare", "M12 3 V21", "M9 6 H4 V18 H9", "M15 6 H20 V18 H15")
    val Share = glyph("share", "M12 15 V4 M8 7.5 L12 3.5 L16 7.5", "M6 12 H5 V20.5 H19 V12 H18")
    val Bin = glyph("bin", "M4 7 H20 M9 7 V4 H15 V7", "M6 7 L7 20.5 H17 L18 7")
    val Add = glyph("add", "M12 5 V19 M5 12 H19")
    val Turn = glyph("turn", "M19 8 A8 8 0 1 0 20 13", "M20 3.5 V8.5 H15")
    val Mirror = glyph("mirror", "M12 3 V21", "M9 7 L3.5 17 H9 Z", "M15 7 L20.5 17 H15 Z")
    val Camera = glyph("camera", "M4 7.5 H8 L9.5 5 H14.5 L16 7.5 H20 V19 H4 Z", "M12 16.5 A3.5 3.5 0 1 0 12 9.5 A3.5 3.5 0 1 0 12 16.5 Z")
}
