package app.shoegaze.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Settings

@Composable
internal fun MetadataSettings(s: Settings, change: (Settings) -> Unit) {
    val m = s.metadata
    var open by remember { mutableStateOf(false) }
    Group("Photo metadata", Glyphs.FileTags) {
        Switch("Embed metadata", "For new photo exports. Originals, RAW, video and the visible watermark are separate.",
            m.enabled, leading = Glyphs.FileTags) { change(s.copy(metadata = m.copy(enabled = it))) }
        if (m.enabled) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }
            .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolBadge(Glyphs.Adjust)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Choose fields", style = Type.Strong)
                Text(if (m.location && s.place) "Includes location when available" else "Location excluded",
                    style = Type.Small, color = Panel.Dim)
            }
            Text("Edit", color = LocalAccent.current.colour, style = Type.Label)
        }
    }
    if (!open) return
    var d by remember { mutableStateOf(m) }
    Card("Export fields", { open = false }, {
        CardKey("Cancel") { open = false }
        Pill("Apply", { change(s.copy(metadata = d)); open = false }, strong = true)
    }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Switch("Date & time", null, d.date, leading = Glyphs.Calendar) { d = d.copy(date = it) }
            Switch("Camera & lens", null, d.device, leading = Glyphs.Camera) { d = d.copy(device = it) }
            Switch("Exposure", "ISO, shutter, aperture and flash", d.exposure, leading = Glyphs.Sun) { d = d.copy(exposure = it) }
            Switch("GPS coordinates", "Requires Location tags at capture.", d.location, leading = Glyphs.Pin) { d = d.copy(location = it) }
            Switch("Software", "Shoegaze", d.software, leading = Glyphs.Gear) { d = d.copy(software = it) }
            Switch("Look name", null, d.look, leading = Glyphs.Looks) { d = d.copy(look = it) }
            Switch("Credit & copyright", s.author.ifBlank { "Add a name in Camera & signature." }, d.credit,
                leading = Glyphs.Person) { d = d.copy(credit = it) }
            if (d.credit) Column(Modifier.padding(16.dp)) {
                SignatureField("Copyright", d.rights) { d = d.copy(rights = it.filterNot(Char::isISOControl).take(100)) }
            }
        }
    }
}
