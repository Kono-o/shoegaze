package app.shoegaze.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.animation.core.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.shoegaze.camera.Mode
import app.shoegaze.camera.Shape
import app.shoegaze.camera.Reel
import kotlin.math.roundToInt
import app.shoegaze.camera.VideoSize
import app.shoegaze.data.*

private val CameraState.motionPrint get() = mode == Mode.Photo && settings.motion && twice == Twice.Off
val CameraState.photoOutput get() = if (asked || motionPrint) settings.output.copy(format = PhotoFormat.Jpeg) else settings.output
val CameraState.movieSizes get() = if (mode == Mode.Slow) can.sizes.filter { it.short <= 1080 } else can.sizes
val CameraState.movieSize get() = when {
    smallVideo -> VideoSize.Small
    mode == Mode.Slow && settings.size == VideoSize.Most -> VideoSize.Full
    else -> settings.size.takeIf { it in can.sizes } ?: can.sizes.lastOrNull() ?: VideoSize.Full
}
val CameraState.movieRate get() = if (mode == Mode.Video) settings.fps.takeIf { it in can.rates } ?: can.rates.firstOrNull() ?: 30 else 30

@Composable
fun CaptureBadge(s: CameraState, meters: Meters, modifier: Modifier, open: () -> Unit) {
    val view = LocalView.current
    val raw = s.mode == Mode.Photo && !s.asked && s.settings.raw && s.can.raw
    val label = if (s.mode.films) {
        val rate = if (s.mode == Mode.Slow) s.can.slow else s.movieRate
        "${s.movieSize.label} · $rate"
    } else (if (raw) "DNG+" else "") + "${s.photoOutput.format.label} · ${s.photoOutput.size.label}"
    Box(modifier.heightIn(min = 48.dp).clip(PillShape).clickable(role = Role.Button) {
        view.tick()
        open()
    }.semantics { contentDescription = "Capture settings"; stateDescription = label }, contentAlignment = Alignment.Center) {
        Row(Modifier.background(Color.Black.copy(.69f), PillShape).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.compose.material3.Icon(if (s.mode.films) Glyphs.Film else Glyphs.Sensor, null, Modifier.size(15.dp), tint = LocalAccent.current.colour)
            Column(horizontalAlignment = Alignment.End) {
                AnimatedContent(label, label = "output") { Text(it, style = Type.Meter, color = Color.White, maxLines = 1) }
                if (s.settings.readings) {
                    val lens = s.lens?.takeIf { it.physical != null }
                        ?: s.can.lenses.find { it.id == meters.activeId } ?: s.can.currentLens
                    if (lens != null) {
                        val f = if (lens.physical != null) lens.aperture else meters.aperture ?: lens.aperture
                        Text(lens.label + (f?.let { "  ƒ%.1f".format(it) } ?: ""), style = Type.Meter,
                            color = Color.White.copy(alpha = .82f), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> OutputRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, options: List<Pair<T, String>>, current: T, choose: (T) -> Unit) {
    val view = LocalView.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        val tone = toolInk(icon)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            androidx.compose.material3.Icon(icon, null, Modifier.size(18.dp), tint = tone)
            Text(title, style = Type.Small, color = Panel.Ink)
        }
        if (options.isEmpty()) return@Column
        var hover by remember(options) { mutableStateOf<Int?>(null) }
        val active = hover ?: options.indexOfFirst { it.first == current }
        fun select(i: Int) {
            if (options[i].first == current) return
            view.land(); view.cue()
            choose(options[i].first)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 5.dp).clip(RoundedCornerShape(12.dp))
            .background(Panel.Lift).padding(3.dp).scrubStops(options.size, { hover = it }, ::select)) {
            val width = maxWidth / options.size
            val offset by animateDpAsState(width * active, spring(.79f, 650f), label = "capture slider")
            if (active >= 0) Box(Modifier.matchParentSize()) {
                Box(Modifier.offset(x = offset).width(width).fillMaxHeight().padding(horizontal = 1.dp)
                    .background(tone, RoundedCornerShape(9.dp)))
            }
            Row(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (_, name) ->
                    Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(9.dp))
                        .selectable(i == active, role = Role.RadioButton) { select(i) }, contentAlignment = Alignment.Center) {
                        Text(name, style = Type.Label, color = if (i == active) Panel.Black else Panel.Ink)
                    }
                }
            }
        }
    }
}

@Composable
fun PrintControls(output: PhotoOutput, jpegReason: String? = null, fixedSize: String? = null, compact: Boolean = false, change: (PhotoOutput) -> Unit) {
    Column(Modifier.animateContentSize()) {
        if (jpegReason == null) {
            OutputRow(Glyphs.FileTags, "File format", PhotoFormat.entries.map { it to it.label }, output.format) { change(output.copy(format = it)) }
        } else Text(jpegReason, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = Type.Body)
        if (fixedSize == null) OutputRow(Glyphs.Sensor, "Long edge · pixels", PhotoSize.entries.map { it to it.label }, output.size) { change(output.copy(size = it)) }
        if (output.format != PhotoFormat.Png) {
            OutputRow(Glyphs.Iris, "Quality", listOf(80 to "80%", 90 to "90%", 96 to "96%", 100 to "100%"), output.quality) { change(output.copy(quality = it)) }
        }
        val note = when (output.format) {
            PhotoFormat.Png -> "Lossless print. Larger files."
            PhotoFormat.WebP -> "Compact files for sharing online."
            PhotoFormat.Jpeg -> "Compatible with most apps."
        }
        if (!compact) {
            val sizeNote = when {
                fixedSize != null -> "Each slide is $fixedSize px."
                output.size == PhotoSize.Full -> "Full res keeps every pixel in your crop."
                else -> "Up to ${output.size.edge} px. Smaller crops stay at their original size."
            }
            Text("$note $sizeNote", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = Panel.Dim, style = Type.Small)
        }
    }
}

/** Size of the selected crop before any decorative border. */
internal fun Shape.labelFor(sideways: Boolean) =
    if (sideways && ':' in label) label.substringAfter(':') + ":" + label.substringBefore(':') else label

private fun CameraState.dimensions(sideways: Boolean): String {
    fun pixels(w: Int, h: Int) = if (sideways) "$h × $w px" else "$w × $h px"
    if (mode.films) {
        val (w, h) = Reel.sizeFor(shape.aspect, movieSize.short)
        return pixels(w, h)
    }
    val native = photoOutput.size == PhotoSize.Full
    val limit = photoOutput.size.edge
    if (mode == Mode.Pano) return if (native) "Full panorama" else "Up to $limit px"
    val sensor = can.captureSize ?: return if (native) "Full resolution" else "Up to $limit px"
    val long = minOf(limit, maxOf(sensor.width, sensor.height),
        (minOf(sensor.width, sensor.height) / shape.aspect).roundToInt())
    return "Up to " + pixels((long * shape.aspect).roundToInt(), long)
}

@Composable
fun CapturePanel(s: CameraState, a: CameraActions, close: () -> Unit, sideways: Boolean = false) {
    val g = s.settings
    fun update(settings: Settings) = a.set(s.copy(settings = settings))
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(20.dp))
        .background(Panel.Raise.copy(alpha = .95f)).padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(if (s.mode.films) "Video · MP4" else "Gallery copy", Modifier.semantics { heading() }, style = Type.Strong)
                AnimatedContent(s.dimensions(sideways), label = "resolution") {
                    Text(it, style = Type.Meter, color = Panel.Dim)
                }
            }
            Text("Done", Modifier.clip(PillShape).clickable(role = Role.Button, onClick = close).padding(14.dp), style = Type.Strong, color = LocalAccent.current.colour)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (s.can.lenses.isNotEmpty()) {
                val current = s.can.currentLens
                Text("Lens  ·  " + (current?.label ?: "Auto") + (current?.closeCm?.let { "  ·  Focus from ~$it cm" } ?: ""),
                    Modifier.padding(horizontal = 16.dp, vertical = 5.dp), style = Type.Small, color = Panel.Dim)
                Picks(listOf(null to "Auto") + s.can.lenses.map { it to it.choice }, s.lens, { lens ->
                    a.set(s.copy(lens = lens, front = lens?.front ?: s.front))
                }, symbol = { when {
                    it == null -> Glyphs.Iris
                    it.front -> Glyphs.Person
                    it.diopters >= 10f -> Glyphs.Petal
                    else -> Glyphs.Lens
                } })
                if (s.lens?.physical != null) Text("Use Auto for RAW, phone processing and QR scanning.",
                    Modifier.padding(horizontal = 16.dp, vertical = 5.dp), style = Type.Small, color = Panel.Dim)
                if (s.can.focus && current != null && current.diopters >= 10f) {
                    Switch("Macro focus", "Lock at the nearest focus distance.", s.pro.focus == 1f, leading = Glyphs.Petal) {
                        a.set(s.copy(pro = s.pro.copy(focus = if (it) 1f else null)))
                    }
                }
                Gap(6.dp)
            }
            if (s.mode != Mode.Pano) {
                Picks(Shape.entries.map { it to it.labelFor(sideways) }, s.shape, { a.set(s.copy(shape = it)) })
                Gap(6.dp)
            }
            if (s.mode.films) {
                val sizes = s.movieSizes
                if (!s.smallVideo) OutputRow(Glyphs.Sensor, "Resolution", sizes.map { it to it.label }, s.movieSize) { update(g.copy(size = it)) }
                else Text("The requesting app selected 720p.", Modifier.padding(16.dp), style = Type.Small)
                if (s.mode == Mode.Video) OutputRow(Glyphs.Motion, "Frames per second", s.can.rates.map { it to "$it" }, s.movieRate) { update(g.copy(fps = it)) }
                OutputRow(Glyphs.Film, "Codec", listOf(false to "H.264", true to "HEVC"), g.small) { update(g.copy(small = it)) }
                if (s.can.steady && s.mode == Mode.Video) Switch("Stabilisation", "Crops slightly to reduce shake.", g.steady, leading = Glyphs.Level) { update(g.copy(steady = it)) }
            } else {
                val reason = when {
                    s.asked -> "The requesting app receives JPEG."
                    s.motionPrint -> "Motion photos use JPEG. Turn off Motion for WebP or PNG."
                    else -> null
                }
                PrintControls(s.photoOutput, reason, compact = true) {
                    update(g.copy(output = if (reason == null) it else it.copy(format = g.output.format)))
                }
                if (s.photoOutput.size == PhotoSize.Full && s.mode != Mode.Pano) {
                    Text("Highest available resolution. Shooting may be slower." +
                        (if (s.mode == Mode.Photo && g.codes && !s.asked) " QR scanning pauses." else ""),
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Panel.Dim, style = Type.Small)
                }
                if (s.mode == Mode.Photo && !s.asked) {
                    Row(Modifier.fillMaxWidth()) {
                        Box(Modifier.weight(1f)) { Switch("Motion", null, g.motion) { update(g.copy(motion = it)) } }
                        if (s.can.raw) Box(Modifier.weight(1f)) {
                            Switch("+ RAW", null, g.raw) { update(g.copy(raw = it, phone = g.phone && !it)) }
                        }
                    }
                }
            }
        }
    }
}
