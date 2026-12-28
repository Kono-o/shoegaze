package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import app.shoegaze.engine.Look

/** Vector controls for the film selector. The body follows the film family. */
internal enum class Body(val enamel: Color) {
    Chrome(Color(0xFFCED1CB)), Pocket(Color(0xFFADC3DE)), Mono(Color(0xFF525463)),
    Dream(Color(0xFFACA1E8)), Instant(Color(0xFFF4EBD3)), Cinema(Color(0xFF537770)),
    Blush(Color(0xFFFCA5B1)), Toy(Color(0xFFFFB431)), Mint(Color(0xFF95DABC))
}

internal fun cameraArt(l: Look): Body = when (l.cat) {
    "instant" -> Body.Instant
    "digicam" -> Body.Pocket
    "cine" -> Body.Cinema
    "toy" -> Body.Toy
    "mono" -> Body.Mono
    "camera" -> Body.Chrome
    "dream", "odd", "art" -> Body.Dream
    else -> if (l.id.hashCode() % 2 == 0) Body.Blush else Body.Mint
}

@Composable
internal fun CameraBody(body: Body, modifier: Modifier) = Canvas(modifier) {
    val k = minOf(size.width / 100f, size.height / 80f)
    withTransform({
        translate(center.x - 50f * k, center.y - 40f * k)
        scale(k, k, Offset.Zero)
    }) {
        val ink = Color(0xFF191922)
        val metal = Color(0xFFDBDCE2)
        val hot = Color(0xFFFF5039)
        val paint = body.enamel
        fun panel(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) =
            drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r))
        val instant = body == Body.Instant
        val compact = body == Body.Pocket || body == Body.Dream || body == Body.Blush || body == Body.Mint
        val left = if (instant) 13f else 3f
        val width = 100f - left * 2
        val top = if (instant) 7f else 14f
        val round = if (body == Body.Toy) 15f else 7f
        panel(left + 10, top - 5, 15f, 7f, 2f, if (compact) metal else hot)
        if (!instant && !compact) panel(61f, 7f, 22f, 12f, 3f, metal)
        panel(left, top + 4, width, 54f, round, paint.copy(alpha = .55f))
        drawRoundRect(Brush.verticalGradient(listOf(Color.White, paint, paint, paint.copy(alpha = .78f)), top - 3, top + 57),
            Offset(left, top), Size(width, 54f), CornerRadius(round))
        if (instant) {
            panel(10f, 55f, 80f, 19f, 5f, metal)
            panel(15f, 60f, 70f, 8f, 3f, ink)
            listOf(hot, Color.Yellow, Color.Cyan).forEachIndexed { i, c -> panel(65f + 4 * i, 35f, 4f, 21f, 0f, c) }
        } else if (!compact) {
            panel(left, 31f, width, 32f, 3f, ink)
            for (i in 0..5) panel(7f + 3 * i, 36f, 1f, 22f, .5f, Color(0xFF52535D))
        } else {
            panel(9f, 37f, 7f, 24f, 3f, Color.Black.copy(.2f))
            panel(9f, 37f, 3f, 23f, 1f, Color.White.copy(.48f))
        }
        panel(left + 6, top + 6, 18f, 8f, 2f, ink)
        panel(left + 8, top + 7, 14f, 5f, 1f, Color(0xFFFFF5BD))
        panel(100 - left - 21, top + 5, 14f, 10f, 2f, ink)
        panel(100 - left - 19, top + 7, 8f, 3f, 1f, Color(0xFF768FA8))
        drawCircle(hot, 3f, Offset(left + 30, top + 10))
        val p = Offset(if (compact) 60f else 50f, if (instant) 34f else 44f)
        val radius = if (instant) 18f else 22f
        drawCircle(Color.Black.copy(.38f), radius, p + Offset(1f, 3f))
        drawCircle(metal, radius, p)
        drawCircle(ink, radius - 2f, p)
        drawCircle(Color(0xFF595864), radius - 5f, p)
        drawCircle(Color(0xFF0B0C14), radius - 6.5f, p)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF88DEE4), Color(0xFF393056), ink), p + Offset(3f, 6f), 14f), 10f, p)
        drawCircle(Color.Black, 5f, p)
        drawCircle(Color.White, 2.8f, p - Offset(4f, 4f))
    }
}
