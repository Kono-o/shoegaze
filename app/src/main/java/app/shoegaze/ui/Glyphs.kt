package app.shoegaze.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One pen for every icon: 1.5 wide with round ends, on a 24 grid. */
private fun glyph(name: String, vararg strokes: String, solid: String? = null) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    if (solid != null) addPath(addPathNodes(solid), fill = SolidColor(Color.Black))
    for (s in strokes) addPath(addPathNodes(s), stroke = SolidColor(Color.Black), strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
}.build()
private fun ring(x: Float, y: Float, r: Float) = "M${x - r} $y A$r $r 0 1 0 ${x + r} $y A$r $r 0 1 0 ${x - r} $y Z"

object Glyphs {
    val Speaker = glyph("speaker", "M3 9H7L12 5V19L7 15H3Z M15 9Q18 12 15 15 M18 6Q24 12 18 18")
    val Vibrate = glyph("vibrate", "M8 5H16V19H8Z M5 7V17 M19 7V17 M2 10V14 M22 10V14")
    val Refresh = glyph("refresh", "M20 10A8 8 0 1 0 19 16 M20 4V10H14 M12 8V16 M9 13L12 16L15 13")
    val FileTags = glyph("metadata", "M5 3H14L19 8V21H5Z M14 3V8H19 M8 12H16 M8 16H13")
    val QR = glyph("scan", "M3 3H10V10H3Z M14 3H21V10H14Z M3 14H10V21H3Z M14 14H17V17H21V21 M14 20V21 M21 13V14")
    val Calendar = glyph("date", "M4 6H20V20H4Z M4 10H20 M8 3V8 M16 3V8 M8 14H10 M14 14H16 M8 17H10")
    val Colour = glyph("palette", ring(9f,9f,6f), ring(15f,9f,6f), ring(12f,15f,6f))

    val Level = glyph("level", "M2 12H8 M16 12H22 M12 5V8 M12 16V19", ring(12f,12f,2f))
    val Histogram = glyph("histogram", "M3 20V14H7V8H10V4H13V13H16V10H19V17H21V20Z")
    val Stripes = glyph("zebra", "M3 5H21V19H3Z M3 13L11 5 M4 19L18 5 M11 19L21 9 M18 19L21 16")
    val Search = glyph("search", ring(10.5f, 10.5f, 6.8f), "M15.4 15.4 L21 21")
    val Shuffle = glyph("shuffle", "M3 6 H6 C11 6 13 18 18 18 H21 M18 15 L21 18 L18 21", "M3 18 H6 Q8 18 10 15 M14 9 Q16 6 18 6 H21 M18 3 L21 6 L18 9")
    val Iris = glyph("aperture", ring(12f, 12f, 9.5f), "M3.2 8.5 H14 L18.9 18.5 M20.8 15.5 H10 L5.1 5.5 M8 12 L13.4 2.6 M16 12 L10.6 21.4")
    val Sensor = glyph("sensitivity", "M5 5 H19 V19 H5 Z M8 8 H16 V16 H8 Z",
        "M8 2 V4 M12 2 V4 M16 2 V4 M8 20 V22 M12 20 V22 M16 20 V22 M2 8 H4 M2 12 H4 M2 16 H4 M20 8 H22 M20 12 H22 M20 16 H22")
    val Phone = glyph("device", "M7 2 H17 Q19 2 19 4 V20 Q19 22 17 22 H7 Q5 22 5 20 V4 Q5 2 7 2 Z M10 5 H14 M11 19 H13")

    val Bolt = glyph("bolt", "M13 3 L6 13.5 H11.5 L10.5 21 L18 10 H12.5 Z")
    val BoltOff = glyph("bolt-off", "M10 7.5 L13 3 L12.5 10 H18 L15.6 13.3 M13.4 16.7 L10.5 21 L11.5 13.5 H6 L7.8 10.8", "M4 4 L20 20")
    val Light = glyph("light", "M9.5 21 H14.5 M9.5 18 H14.5", "M9.5 18 C9.5 15 6.5 13.5 6.5 9.5 A5.5 5.5 0 0 1 17.5 9.5 C17.5 13.5 14.5 15 14.5 18")
    val Timer = glyph("timer", ring(12f, 13.5f, 7f), "M12 10 V13.5 L14.3 15", "M10 3 H14")
    val Motion = glyph("motion", ring(12f, 12f, 3f), ring(12f, 12f, 6f), "M12 3 V3.01 M16.5 4.2 V4.21 M19.8 7.5 V7.51 M21 12 V12.01 M19.8 16.5 V16.51 M16.5 19.8 V19.81 M12 21 V21.01 M7.5 19.8 V19.81 M4.2 16.5 V16.51 M3 12 V12.01 M4.2 7.5 V7.51 M7.5 4.2 V4.21")
    val Dial = glyph("dial", ring(12f, 12f, 8.5f), "M12 12 L15.5 7.5", "M12 3.5 V5.5 M3.5 12 H5.5 M20.5 12 H18.5")
    val Tools = glyph("tools", "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z", ring(17f, 17f, 3f))
    val Flip = glyph("flip", "M4 11 A8 8 0 0 1 18.5 7", "M19 3 V7.5 H14.5", "M20 13 A8 8 0 0 1 5.5 17", "M5 21 V16.5 H9.5")
    val Star = glyph("star", "M12 3.5 L14.6 9.2 L20.8 9.9 L16.2 14.1 L17.5 20.2 L12 17.1 L6.5 20.2 L7.8 14.1 L3.2 9.9 L9.4 9.2 Z")
    val StarOn = glyph("star-on", solid = "M12 3.5 L14.6 9.2 L20.8 9.9 L16.2 14.1 L17.5 20.2 L12 17.1 L6.5 20.2 L7.8 14.1 L3.2 9.9 L9.4 9.2 Z")
    val Back = glyph("back", "M15 5 L8 12 L15 19")
    val Down = glyph("down", "M5 9 L12 16 L19 9")
    val Up = glyph("up", "M5 15 L12 8 L19 15")
    val Close = glyph("close", "M6 6 L18 18 M18 6 L6 18")
    val Check = glyph("check", "M5 12.5 L10 17.5 L19.5 7")
    val Undo = glyph("undo", "M8 5 L4 9 L8 13", "M4 9 H14 A5.5 5.5 0 0 1 14 20 H9")
    val Redo = glyph("redo", "M16 5 L20 9 L16 13", "M20 9 H10 A5.5 5.5 0 0 0 10 20 H15")
    val Compare = glyph("compare", "M12 3 V21", "M9 6 H4 V18 H9", "M15 6 H20 V18 H15")
    val Share = glyph("share", "M12 15 V4 M8 7.5 L12 3.5 L16 7.5", "M7 11.5 H5 V20.5 H19 V11.5 H17")
    val Bin = glyph("bin", "M4 7 H20 M9 7 V4 H15 V7", "M6 7 L7 20.5 H17 L18 7", "M10 11 V16.5 M14 11 V16.5")
    val More = glyph("more", solid = "M4.5 12 A1.5 1.5 0 1 0 7.5 12 A1.5 1.5 0 1 0 4.5 12 Z M10.5 12 A1.5 1.5 0 1 0 13.5 12 A1.5 1.5 0 1 0 10.5 12 Z M16.5 12 A1.5 1.5 0 1 0 19.5 12 A1.5 1.5 0 1 0 16.5 12 Z")
    val Brush = glyph("brush", "M5 19 C5 16 7 15 9 17 C10.5 19 8.5 20.5 5 19 Z", "M9 15.5 L18 5 L20 7 L10.8 17")
    val Eraser = glyph("eraser", "M8 19 L4 15 L14 5 L20 11 L12 19 Z M9 10 L15 16", "M12 19 H20")
    val Invert = glyph("invert", ring(12f, 12f, 8.5f), "M12 3.5 V20.5 M12 8 H16.5 M12 12 H20 M12 16 H16.5")
    val Eye = glyph("eye", "M3 12 C6 7 9 5.5 12 5.5 C15 5.5 18 7 21 12 C18 17 15 18.5 12 18.5 C9 18.5 6 17 3 12 Z", ring(12f, 12f, 2.8f))
    val Add = glyph("add", "M12 5 V19 M5 12 H19")
    val Turn = glyph("turn", "M19 8 A8 8 0 1 0 20 13", "M20 3.5 V8.5 H15")
    val Mirror = glyph("mirror", "M12 3 V21", "M9 7 L3.5 17 H9 Z", "M15 7 L20.5 17 H15 Z")
    val Camera = glyph("camera", "M4 7.5 H8 L9.5 5 H14.5 L16 7.5 H20 V19 H4 Z", ring(12f, 13f, 3.5f))
    val Info = glyph("info", ring(12f, 12f, 8.5f), "M12 11 V16 M12 8 V8.01")
    val Edit = glyph("edit", "M4 20 L5 15.5 L16 4.5 L19.5 8 L8.5 19 Z", "M13.5 7 L17 10.5")
    val Play = glyph("play", solid = "M8 5 L19 12 L8 19 Z")
    val Pause = glyph("pause", solid = "M7 5 H10 V19 H7 Z M14 5 H17 V19 H14 Z")
    val Gear = glyph("gear", ring(12f, 12f, 3f), "M12 3 V6 M12 18 V21 M3 12 H6 M18 12 H21 M5.6 5.6 L7.8 7.8 M16.2 16.2 L18.4 18.4 M5.6 18.4 L7.8 16.2 M16.2 7.8 L18.4 5.6")
    val Looks = glyph("looks", "M4 7 H16 V20 H4 Z", "M8 7 V4 H20 V17 H16")
    val Adjust = glyph("adjust", "M4 7 H12 M18 7 H20 M4 17 H7 M13 17 H20", ring(15f, 7f, 2.6f), ring(10f, 17f, 2.6f))
    val Retouch = glyph("retouch", "M4 20 C4 16 6 15.5 8 16 C10 16.5 10.5 19.5 8 20 Z", "M9.5 15 L18.5 4.5 L20 6 L10.5 16.5")
    val Areas = glyph("areas", "M4 4 H20 V20 H4 Z", ring(12f, 12f, 4.5f))
    val Film = glyph("film", "M4 5 H20 V19 H4 Z M4 9 H20 M4 15 H20", "M8 5 V9 M12 5 V9 M16 5 V9 M8 15 V19 M12 15 V19 M16 15 V19")
    val Effects = glyph("effects", "M12 3 L13.8 10.2 L21 12 L13.8 13.8 L12 21 L10.2 13.8 L3 12 L10.2 10.2 Z")
    val Crop = glyph("crop", "M7 3 V17 H21", "M3 7 H17 V21")
    val Person = glyph("person", ring(12f, 8f, 4f), "M4.5 20.5 C5 16 8 14.5 12 14.5 C16 14.5 19 16 19.5 20.5")
    val Dropper = glyph("dropper", "M13 7 L17 11", "M14.5 9.5 L7 17 L4 20 L5 15.5 L12.5 8", "M15 5.5 L16.5 4 A2.5 2.5 0 0 1 20 7.5 L18.5 9 Z")
    val Sun = glyph("sun", ring(12f, 12f, 3.8f), "M12 3 V5 M12 19 V21 M3 12 H5 M19 12 H21 M5.6 5.6 L7 7 M17 17 L18.4 18.4 M5.6 18.4 L7 17 M17 7 L18.4 5.6")
    val Slope = glyph("slope", "M4 6 H20 M4 10 H20", "M4 14.5 H5.5 M9 14.5 H10.5 M14 14.5 H15.5 M19 14.5 H20 M6.5 19 H8 M11.5 19 H13 M16.5 19 H18")
    val Spot = glyph("spot", ring(12f, 12f, 8f), ring(12f, 12f, 2.5f))
    val Whole = glyph("whole", "M4 4 H20 V20 H4 Z", "M4 12 L12 4 M4 20 L20 4 M12 20 L20 12")
    val Dice = glyph("dice", "M5 5 H19 V19 H5 Z", "M9 9 V9.01 M15 9 V9.01 M12 12 V12.01 M9 15 V15.01 M15 15 V15.01")
    val Pin = glyph("pin", "M12 21 C8 16.5 6 13 6 10 A6 6 0 0 1 18 10 C18 13 16 16.5 12 21 Z", ring(12f, 10f, 2.2f))
    val Lens = glyph("lens", ring(12f, 12f, 8.5f), ring(12f, 12f, 4.5f), "M9.8 12 A2.2 2.2 0 0 1 12 9.8")
    val Picture = glyph("picture", "M4 5 H20 V19 H4 Z", "M4 16 L9 11 L13 15 L16 12.5 L20 16", ring(15.5f, 8.8f, 1.2f))
    val Lock = glyph("lock", "M6 11 H18 V20 H6 Z", "M8.5 11 V8 A3.5 3.5 0 0 1 15.5 8 V11")
}
