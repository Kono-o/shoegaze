package app.shoegaze.ui

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.camera.Abilities
import app.shoegaze.data.Grid
import app.shoegaze.data.Keys
import app.shoegaze.data.Settings

class SettingsActions(val back: () -> Unit = {}, val set: (Settings) -> Unit = {}, val check: () -> Unit = {}, val source: () -> Unit = {}, val choose: () -> Unit = {},
    val closeCharm: (() -> Unit)? = null, val lookCount: Int = 0, val importLooks: () -> Unit = {}, val exportLooks: () -> Unit = {})

@Composable
fun SettingsScreen(s: Settings, version: String, can: Abilities, a: SettingsActions) {
    val view = LocalView.current
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        TopBar("Settings", "Back to camera", a.back) {
            CameraCharm(Modifier.size(48.dp), "Shoegaze")
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SignatureSettings(s, a.set, a.closeCharm)
            Group("Photos", Glyphs.Camera) {
                PrintControls(s.output) { a.set(s.copy(output = it)) }
                Switch("Motion photos", "Add a short clip in Photo mode. Uses JPEG while enabled.", s.motion, leading = Glyphs.Motion) { a.set(s.copy(motion = it)) }
                Switch("Mirror selfies", "Match the front camera preview.", s.mirror, leading = Glyphs.Mirror) { a.set(s.copy(mirror = it)) }
                if (can.phone) Switch("Camera processing", "Apply your phone’s HDR and sharpening before the look.", s.phone, leading = Glyphs.Iris) { a.set(s.copy(phone = it, raw = s.raw && !it)) }
                Switch("Keep RAW in Photo mode", if (can.raw) "Keep a DNG for editing. Uses more storage." else "RAW capture is unavailable on this camera.", s.raw && can.raw, can.raw, leading = Glyphs.Sensor) { a.set(s.copy(raw = it, phone = s.phone && !it)) }
                Switch("Location tags", "Shared photos can reveal where you took them.", s.place, leading = Glyphs.Pin) { a.set(s.copy(place = it)) }
            }
            MetadataSettings(s, a.set)
            Group("Video", Glyphs.Film) {
                Line("Size", Glyphs.Sensor) { Picks(can.sizes.map { it to it.label }, s.size, { a.set(s.copy(size = it)) }) }
                if (can.rates.size > 1) Line("Frame rate (fps)", Glyphs.Motion) { Picks(can.rates.map { it to "$it" }, s.fps, { a.set(s.copy(fps = it)) }) }
                if (can.steady) Switch("Video stabilisation", "Reduce shake with a slight crop.", s.steady, leading = Glyphs.Level) { a.set(s.copy(steady = it)) }
                Switch("HEVC video", "Smaller files. Some older devices may not play them.", s.small, leading = Glyphs.Film) { a.set(s.copy(small = it)) }
            }
            Group("Viewfinder", Glyphs.Eye) {
                Switch("Camera readings", "Lens, focal length and exposure in the viewfinder.", s.readings, leading = Glyphs.Dial) { a.set(s.copy(readings = it)) }
                Switch("Live look previews", "Turn off to use sample prints and save power.", s.liveTiles, leading = Glyphs.Looks) { a.set(s.copy(liveTiles = it)) }
                Line("Grid", Glyphs.Mesh) { Picks(Grid.entries.map { it to it.label }, s.grid, { a.set(s.copy(grid = it)) }) }
                Switch("Level", null, s.level, leading = Glyphs.Level) { a.set(s.copy(level = it)) }
                Switch("Histogram", null, s.tones, leading = Glyphs.Histogram) { a.set(s.copy(tones = it)) }
                Switch("Highlight warnings", "Show stripes over clipped highlights.", s.zebra, leading = Glyphs.Stripes) { a.set(s.copy(zebra = it)) }
                Switch("Focus peaking", "Outline sharp edges in the viewfinder.", s.peak, leading = Glyphs.Spot) { a.set(s.copy(peak = it)) }
                Switch("Read QR codes", "Point the camera at one to open its link or add a look.", s.codes, leading = Glyphs.QR) { a.set(s.copy(codes = it)) }
            }
            Group("Controls", Glyphs.Dial) {
                Line("Volume keys", Glyphs.Speaker) { Picks(Keys.entries.map { it to it.label }, s.keys, { a.set(s.copy(keys = it)) }, symbol = { when (it) { Keys.Shutter -> Glyphs.Camera; Keys.Zoom -> Glyphs.Search; Keys.Volume -> Glyphs.Speaker } }) }
                Switch("Haptics", "Light clicks on dials and controls.", s.haptics, leading = Glyphs.Vibrate) { a.set(s.copy(haptics = it)) }
                Switch("Interface sounds", "Soft clicks for selections and confirmations.", s.cues, leading = Glyphs.Speaker) { a.set(s.copy(cues = it)) }
                Switch("Shutter sound", "Photo and recording sounds.", s.sound, leading = Glyphs.Camera) { a.set(s.copy(sound = it)) }
            }
            Group("Appearance", Glyphs.Colour) {
                Line("Surface", Glyphs.Layers) { Picks(Finish.entries.map { it to it.label }, s.theme, { a.set(s.copy(theme = it)) }) }
                Line("Accent colour", Glyphs.Drop) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceEvenly) { for (c in AccentChoice.entries) Box(Modifier.weight(1f).height(52.dp).clip(CircleShape).selectable(c == s.accent, role = Role.RadioButton) { view.tick(); a.set(s.copy(accent = c)) }.semantics { contentDescription = c.label }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(c.accent.colour), contentAlignment = Alignment.Center) { if (c == s.accent) Icon(Glyphs.Check, null, tint = c.accent.on) }
                    } }
                }
            }
            Group("My looks", Glyphs.Looks) {
                Text("${a.lookCount} saved · Move looks between devices as a preset pack.",
                    Modifier.padding(horizontal = 16.dp), color = Panel.Dim, style = Type.Small)
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Import", a.importLooks, Modifier.weight(1f), icon = Glyphs.Add)
                    Pill("Export", a.exportLooks, Modifier.weight(1f), enabled = a.lookCount > 0, icon = Glyphs.Share)
                }
            }
            Group("Default camera", Glyphs.Phone) {
                Text("Android asks which camera to open when you double-press the power button or use a shortcut. Pick Shoegaze there, then Always.", Modifier.padding(horizontal = 16.dp), color = Panel.Dim)
                Pill("Choose now", a.choose, Modifier.padding(16.dp), strong = true, icon = Glyphs.Camera)
            }
            Group("Updates", Glyphs.Refresh) {
                Switch("Look for updates when Shoegaze opens", "Asks GitHub for the newest version. Nothing about you or your photos is sent.", s.updates, leading = Glyphs.Refresh) { a.set(s.copy(updates = it)) }
                Pill("Check now", a.check, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), strong = true, icon = Glyphs.Refresh)
            }
            Group("About", Glyphs.Info) {
                Text("Shoegaze $version", Modifier.padding(horizontal = 16.dp)); Text("Free and open source under the Mozilla Public License 2.0.", Modifier.padding(horizontal = 16.dp), color = Panel.Dim, style = Type.Small)
                Pill("Source code", a.source, Modifier.padding(16.dp), strong = true)
            }
            Gap(28.dp)
        }
    }
}
@Composable
internal fun Group(t: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = toolInk(icon)
            Icon(icon, null, Modifier.size(21.dp), tint = ink)
            Text(t, Modifier.semantics { heading() }.padding(horizontal = 10.dp), color = ink, style = Type.Reading)
            Spacer(Modifier.weight(1f).height(1.dp).background(ink.copy(.25f)))
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), content = content)
    }
}
@Composable private fun Line(label: String, symbol: ImageVector, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(symbol, null, Modifier.size(20.dp), tint = toolInk(symbol))
            Text(label, style = Type.Strong)
        }
        Gap(8.dp)
        content()
    }
}
