package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.shoegaze.camera.Shape
import app.shoegaze.data.Grid
import app.shoegaze.data.PostShape

/** The symbol is a miniature of the actual setting, including landscape framing. */
internal fun choiceArt(id: Any?, label: String): (@Composable (Color) -> Unit)? {
    if (id is Finish) return { ink ->
        Box(Modifier.size(19.dp).background(Brush.linearGradient(listOf(id.control, id.base)), CircleShape)
            .border(1.dp, ink.copy(.64f), CircleShape))
    }
    if (id is Grid) return { ink ->
        Canvas(Modifier.size(19.dp)) {
            val d = size.width
            drawRoundRect(ink, cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(1.3.dp.toPx()))
            val marks = when (id) {
                Grid.Off -> emptyList()
                Grid.Thirds -> listOf(.333f, .667f)
                Grid.Golden -> listOf(.382f, .618f)
                Grid.Square -> listOf(.25f, .5f, .75f)
                Grid.Middle -> listOf(.5f)
            }
            for (f in marks) {
                drawLine(ink, Offset(d*f, 0f), Offset(d*f, d), 1.dp.toPx())
                drawLine(ink, Offset(0f, d*f), Offset(d, d*f), 1.dp.toPx())
            }
            if (id == Grid.Off) drawLine(ink, Offset(0f, d), Offset(d, 0f), 1.5.dp.toPx())
        }
    }
    val aspect = when (id) {
        is Shape -> if (label == id.label) id.aspect else 1f / id.aspect
        is PostShape -> if (id.h > 0) id.w.toFloat() / id.h else 1.25f
        is Float -> id
        else -> return null
    }
    if (!aspect.isFinite() || aspect <= 0f) return null
    return { ink ->
        Canvas(Modifier.size(18.dp)) {
            val rect = Size(size.width * minOf(1f, aspect), size.height * minOf(1f, 1f / aspect))
            val start = Offset((size.width - rect.width) / 2, (size.height - rect.height) / 2)
            drawRoundRect(ink.copy(.14f), start, rect, CornerRadius(3f))
            drawRoundRect(ink, start, rect, CornerRadius(3f), Stroke(1.4.dp.toPx()))
        }
    }
}
