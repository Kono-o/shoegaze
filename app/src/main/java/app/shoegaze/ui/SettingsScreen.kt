package app.shoegaze.ui

import androidx.compose.foundation.background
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

class SettingsActions(val back: () -> Unit = {}, val set: (Settings) -> Unit = {}, val check: () -> Unit = {}, val source: () -> Unit = {}, val choose: () -> Unit = {})

@Composable
fun SettingsScreen(s: Settings, version: String, can: Abilities, a: SettingsActions) {
    val view = LocalView.current
    Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding()) {
        TopBar("Settings", "Back to camera", a.back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Group("Photos") {
                Switch("Motion photos", "Keeps the second and a half around each photo.", s.motion) { a.set(s.copy(motion = it)) }
                Switch("Mirror selfies", "Keeps them the way you saw them on screen.", s.mirror) { a.set(s.copy(mirror = it)) }
                if (can.phone) Switch("Use the phone's own processing", "Its HDR and clean-up go on before the look. Sharper, but less like film.", s.phone) { a.set(s.copy(phone = it)) }
                Switch("RAW file too", if (can.raw) "Saves a DNG beside every photo for other editors. These are big." else "This phone's camera doesn't give RAW files.", s.raw && can.raw, can.raw) { a.set(s.copy(raw = it)) }
                Switch("Remember where photos were taken", "Anyone you send a photo to can see the place.", s.place) { a.set(s.copy(place = it)) }
            }
            Group("Video") {
                Line("Size") { Picks(can.sizes.map { it to it.label }, s.size, { a.set(s.copy(size = it)) }) }
                if (can.rates.size > 1) Line("Frames a second") { Picks(can.rates.map { it to "$it" }, s.fps, { a.set(s.copy(fps = it)) }) }
                if (can.steady) Switch("Steady video", "Evens out shaky hands. Crops in a little.", s.steady) { a.set(s.copy(steady = it)) }
                Switch("Smaller files", "Uses HEVC. Very old computers may not play it.", s.small) { a.set(s.copy(small = it)) }
            }
            Group("Viewfinder") {
                Line("Grid") { Picks(Grid.entries.map { it to it.label }, s.grid, { a.set(s.copy(grid = it)) }) }
                Switch("Level", null, s.level) { a.set(s.copy(level = it)) }
                Switch("Histogram", null, s.tones) { a.set(s.copy(tones = it)) }
                Switch("Stripes where it's too bright", null, s.zebra) { a.set(s.copy(zebra = it)) }
                Switch("Outline what's in focus", null, s.peak) { a.set(s.copy(peak = it)) }
                Switch("Read QR codes", "Point the camera at one to open its link or add a look.", s.codes) { a.set(s.copy(codes = it)) }
            }
            Group("Controls") {
                Line("Volume keys") { Picks(Keys.entries.map { it to it.label }, s.keys, { a.set(s.copy(keys = it)) }) }
                Switch("Shutter sound", null, s.sound) { a.set(s.copy(sound = it)) }
                Line("Colour") {
                    Row(Modifier.padding(horizontal = 10.dp)) { for (c in AccentChoice.entries) Box(Modifier.size(52.dp).clip(CircleShape).selectable(c == s.accent, role = Role.RadioButton) { view.tick(); a.set(s.copy(accent = c)) }.semantics { contentDescription = c.label }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(c.accent.colour), contentAlignment = Alignment.Center) { if (c == s.accent) Icon(Glyphs.Check, null, tint = c.accent.on) }
                    } }
                }
            }
            Group("Your phone's camera") {
                Text("Android asks which camera to open when you double-press the power button or use a shortcut. Pick Shoegaze there, then Always.", Modifier.padding(horizontal = 16.dp), color = Panel.Dim)
                Pill("Choose now", a.choose, Modifier.padding(16.dp))
            }
            Group("Updates") {
                Switch("Look for updates when Shoegaze opens", "Asks GitHub for the newest version. Nothing about you or your photos is sent.", s.updates) { a.set(s.copy(updates = it)) }
                Pill("Check now", a.check, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Group("About") {
                Text("Shoegaze $version", Modifier.padding(horizontal = 16.dp)); Text("Free and open source under the Mozilla Public License 2.0.", Modifier.padding(horizontal = 16.dp), color = Panel.Dim, style = Type.Small)
                Pill("Source code", a.source, Modifier.padding(16.dp)); Gap(20.dp)
            }
        }
    }
}
@Composable private fun Group(t: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().ruled(top = false)) { Text(t, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 6.dp).semantics { heading() }, color = LocalAccent.current.colour, style = Type.Strong); content(); Gap(12.dp) }
@Composable private fun Line(label: String, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { Text(label, Modifier.padding(horizontal = 16.dp)); Gap(8.dp); content() }
