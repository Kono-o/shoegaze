package app.shoegaze.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Settings
import kotlin.math.*

private val Launcher.paint get() = when (this) {
    Launcher.Classic -> Color(0xffff503c)
    Launcher.Lilac -> Color(0xffbf9bff)
    Launcher.Ice -> Color(0xff8cdfff)
    Launcher.Chartreuse -> Color(0xffc9ef56)
}

/** Scrub a fixed row with tactile stops. Commit only on release for costly camera changes. */
@Composable
internal fun Modifier.scrubStops(count: Int, hover: (Int?) -> Unit, commit: (Int) -> Unit): Modifier {
    val preview by rememberUpdatedState(hover)
    val finish by rememberUpdatedState(commit)
    val view = LocalView.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    return pointerInput(count, rtl) {
        if (count < 2) return@pointerInput
        var index = -1
        fun move(x: Float) {
            val i = ((if (rtl) size.width - x else x) * count / size.width).toInt().coerceIn(0, count - 1)
            if (i != index) { index = i; preview(i); view.tick() }
        }
        detectHorizontalDragGestures(
            onDragStart = { index = -1; move(it.x) },
            onDragCancel = { preview(null) },
            onDragEnd = { preview(null); if (index >= 0) finish(index) }
        ) { change, _ -> change.consume(); move(change.position.x) }
    }
}

@Composable
internal fun CharmStudio(draft: Settings, edit: (Settings) -> Unit) {
    val view = LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val latest by rememberUpdatedState(draft)
    val history = remember { mutableStateListOf<Badge>() }
    fun set(b: Badge, record: Boolean = true) {
        val old = latest
        if (old.launcher == b.colour && old.shell == b.shell && old.tilt == b.tilt) return
        if (record) {
            if (history.size >= 36) history.removeAt(0)
            history.add(old.badge)
        }
        edit(old.copy(launcher = b.colour, shell = b.shell, tilt = b.tilt))
        view.land(); view.cue()
    }
    var hoverPaint by remember { mutableStateOf<Int?>(null) }
    var hoverFinish by remember { mutableStateOf<Int?>(null) }
    val b = draft.badge.copy(colour = hoverPaint?.let { Launcher.entries[it] } ?: draft.launcher,
        shell = hoverFinish?.let { Shell.entries[it] } ?: draft.shell)
    val paint by animateColorAsState(b.colour.paint, tween(190), label = "paint")
    var drag by remember { mutableStateOf<Float?>(null) }
    val angle = drag ?: b.tilt.degrees
    val stop = Tilt.entries.minBy { abs(it.degrees - angle) }
    val turn by animateFloatAsState(angle, if (drag == null) spring(.48f, 320f) else snap(), label = "pendulum")
    val bounce = remember { Animatable(0f) }
    LaunchedEffect(b.colour, b.shell) {
        bounce.snapTo(1f)
        bounce.animateTo(0f, spring(.54f, 245f))
    }
    Box(Modifier.fillMaxWidth().height(251.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xff0b0b10)).dots()) {
        Canvas(Modifier.fillMaxSize()) {
            val axis = Offset(size.width / 2, size.height * .40f)
            val radius = 109.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(paint.copy(.35f), Color.Transparent), axis, radius * 1.36f), radius * 1.36f, axis)
            for (i in -20..20) {
                val a = Math.toRadians((i * 3).toDouble())
                val direction = Offset(sin(a).toFloat(), cos(a).toFloat())
                val lit = abs(i - (turn - 10f) * 1.3f) < 1
                drawLine(if (lit) paint else Panel.Faint.copy(.65f), axis + direction * (radius - (if (i % 5 == 0) 10 else 5).dp.toPx()),
                    axis + direction * radius, if (lit) 2.dp.toPx() else 1.dp.toPx(), StrokeCap.Round)
            }
        }
        Box(Modifier.fillMaxWidth().height(193.dp).semantics {
            contentDescription = "Camera charm"
            stateDescription = "${b.colour.label}, ${b.shell}, ${stop.name}"
        }.pointerInput(Unit) {
            var start = 0f
            var dx = 0f
            var last = Tilt.Left
            detectHorizontalDragGestures(
                onDragStart = { last = latest.tilt; start = last.degrees; dx = 0f },
                onDragCancel = { drag = null },
                onDragEnd = { set(latest.badge.copy(tilt = last)); drag = null }
            ) { change, delta ->
                change.consume()
                dx += delta
                val value = (start + dx / 5.dp.toPx()).coerceIn(-6f, 28f)
                drag = value
                val next = Tilt.entries.minBy { abs(it.degrees - value) }
                if (last != next) { view.tick(); last = next }
            }
        }.clickable(onClickLabel = "Cycle finish", role = Role.Button) {
            set(b.copy(shell = Shell.entries[(b.shell.ordinal + 1) % Shell.entries.size]))
        }, contentAlignment = Alignment.Center) {
            CharmArt(b.copy(tilt = Tilt.Left), Modifier.size(182.dp).graphicsLayer {
                val kick = bounce.value
                rotationZ = turn + kick * 6f
                rotationY = 48f * kick
                rotationX = -14f * kick
                translationY = -8.dp.toPx() * kick
                cameraDistance = 11 * density
            })
        }
        Key(Glyphs.Undo, "Undo design change", { if (history.isNotEmpty()) set(history.removeAt(history.lastIndex), record = false) }, Modifier.align(Alignment.TopStart), enabled = history.isNotEmpty())
        Key(Glyphs.Dice, "Shuffle camera", {
            val combos = Launcher.entries.flatMap { c -> Shell.entries.flatMap { s -> Tilt.entries.map { b.copy(colour = c, shell = s, tilt = it) } } }
            set((combos - b).random())
        }, Modifier.align(Alignment.TopEnd), tint = paint)
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            for (tilt in Tilt.entries) {
                val active = stop == tilt
                Row(Modifier.weight(1f).fillMaxHeight().selectable(active, role = Role.RadioButton) { set(b.copy(tilt = tilt)) },
                    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Icon(Glyphs.Camera, null, Modifier.size(18.dp).rotate(tilt.degrees - 10), tint = if (active) paint else Panel.Dim)
                    Text(tilt.name, style = Type.Label, color = if (active) Panel.Ink else Panel.Dim)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Icon(Glyphs.Swipe, null, Modifier.size(18.dp), tint = paint)
        Text("Drag to tilt  ·  Tap to change finish", style = Type.Small, color = Panel.Dim)
    }
    Row(Modifier.fillMaxWidth().scrubStops(Launcher.entries.size, { hoverPaint = it }, { set(latest.badge.copy(colour = Launcher.entries[it])) })) {
        for (c in Launcher.entries) {
            val on = b.colour == c
            val lift by animateFloatAsState(if (on) 1f else 0f, spring(.52f, 500f), label = "paint well")
            Column(Modifier.weight(1f).clip(PrintShape).selectable(on, role = Role.RadioButton) { set(b.copy(colour = c)) }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(47.dp).graphicsLayer { scaleX = .84f + .16f * lift; scaleY = scaleX }
                    .border(1.5.dp, if (on) c.paint else Color.Transparent, CircleShape).padding(4.dp)
                    .background(Brush.radialGradient(listOf(lerp(c.paint, Color.White, .65f), c.paint, lerp(c.paint, Color.Black, .38f)),
                        Offset(13f * density, 8f * density),
                        38f * density), CircleShape), contentAlignment = Alignment.Center) {
                    if (on) Icon(Glyphs.Check, null, Modifier.size(20.dp), tint = Color.Black)
                }
                Text(c.label, style = Type.Label, color = if (on) Panel.Ink else Panel.Dim)
            }
        }
    }
    Row(Modifier.fillMaxWidth().scrubStops(Shell.entries.size, { hoverFinish = it }, { set(latest.badge.copy(shell = Shell.entries[it])) }),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (shell in Shell.entries) {
            val on = b.shell == shell
            Column(Modifier.weight(1f).clip(PrintShape).background(if (on) paint.copy(.12f) else Panel.Lift)
                .border(1.dp, if (on) paint else Color.Transparent, PrintShape)
                .selectable(on, role = Role.RadioButton) { set(b.copy(shell = shell)) }.padding(7.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                MaterialSample(shell, paint)
                Gap(5.dp)
                Text(shell.name, style = Type.Label, color = if (on) Panel.Ink else Panel.Dim)
            }
        }
    }
}

@Composable
private fun MaterialSample(shell: Shell, tone: Color) {
    Canvas(Modifier.fillMaxWidth().height(31.dp).clip(RoundedCornerShape(6.dp))) {
        val shine = lerp(tone, Color.White, .7f)
        val shade = lerp(tone, Color.Black, .54f)
        when (shell) {
            Shell.Enamel -> drawRect(Brush.verticalGradient(0f to shine, .28f to tone, .55f to tone, 1f to shade))
            Shell.Alloy -> {
                drawRect(Brush.linearGradient(listOf(shade, tone, shine, shade, tone, shine, tone)))
                for (y in 0..size.height.toInt() step 3) drawLine(Color.White.copy(.13f), Offset(0f, y.toFloat()), Offset(size.width, y.toFloat()))
            }
            Shell.Mesh -> {
                drawRect(Brush.linearGradient(listOf(tone, shade)))
                val step = 4.dp.toPx()
                for (y in 0..(size.height / step).toInt()) for (x in 0..(size.width / step).toInt()) {
                    drawCircle(Color.Black.copy(.66f), step * .32f, Offset((x + (y % 2) * .5f) * step, y * step))
                }
            }
        }
    }
}
