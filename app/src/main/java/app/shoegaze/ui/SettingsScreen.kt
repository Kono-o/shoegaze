package app.shoegaze.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.data.Settings

class SettingsActions(val back: () -> Unit = {}, val set: (Settings) -> Unit = {}, val check: () -> Unit = {}, val source: () -> Unit = {})

@Composable
fun SettingsScreen(s: Settings, version: String, canRaw: Boolean, a: SettingsActions) {
    val b = LocalBody.current
    Column(Modifier.fillMaxSize().background(b.shell).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphKey(Glyphs.Back, "Back to camera", a.back); Text("Settings", Modifier.padding(start = 6.dp), style = Badge.copy(fontSize = 20.sp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Heading("Taking photos")
            Switch("Shutter sound", null, s.sound) { a.set(s.copy(sound = it)) }
            Switch("Volume keys take photos", null, s.volumeKeys) { a.set(s.copy(volumeKeys = it)) }
            Switch("Mirror selfies", "Keep them the way you saw them on screen.", s.mirror) { a.set(s.copy(mirror = it)) }
            Switch("Read QR codes", "Point the camera at one to open its link or add a look.", s.codes) { a.set(s.copy(codes = it)) }
            Heading("What gets saved")
            Switch("RAW file too", if (canRaw) "Saves a DNG beside every photo, for editing in other apps. These are big." else "This phone's camera doesn't give RAW files.", s.raw && canRaw, canRaw) { a.set(s.copy(raw = it)) }
            Switch("Remember where photos were taken", "Adds the place to photos you save. Anyone you send them to can see it.", s.place) { a.set(s.copy(place = it)) }
            Heading("Updates")
            Switch("Look for updates when Shoegaze opens", "Asks GitHub for the newest version. Nothing about you or your photos is sent.", s.updates) { a.set(s.copy(updates = it)) }
            Gap(8.dp); TextKey("Check now", a.check)
            Heading("About")
            Text("Shoegaze $version", style = Text16); Text("Free and open source under the Mozilla Public License 2.0.", color = b.soft)
            Gap(12.dp); TextKey("Source code", a.source); Gap(28.dp)
        }
    }
}
@Composable private fun Heading(t: String) { Gap(22.dp); Text(t, fontFamily = BadgeFont, fontSize = 14.sp, color = LocalBody.current.ink); Gap(4.dp) }
