package app.shoegaze.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shoegaze.engine.*
import kotlin.math.roundToInt

private val GradePart.symbol get() = when (this) {
    GradePart.Light -> Glyphs.Sun
    GradePart.Colour -> Glyphs.Colour
    GradePart.Curves -> Glyphs.Slope
    GradePart.Detail -> Glyphs.Spot
    GradePart.Grain -> Glyphs.Stripes
    GradePart.Film -> Glyphs.Film
    GradePart.Print -> Glyphs.Dial
    GradePart.Glow -> Glyphs.Star
    GradePart.Sensor -> Glyphs.Sensor
    GradePart.Lens -> Glyphs.Lens
    GradePart.Focus -> Glyphs.Iris
    GradePart.Filters -> Glyphs.Looks
    GradePart.Effects -> Glyphs.Effects
    GradePart.Lut -> Glyphs.Picture
    GradePart.Strength -> Glyphs.Adjust
}

private fun Set<GradePart>.toggle(part: GradePart) = if (part in this) this - part else this + part

@Composable
internal fun PartChooser(selected: Set<GradePart>, options: Set<GradePart>, change: (Set<GradePart>) -> Unit, close: () -> Unit) {
    var draft by remember { mutableStateOf(selected) }
    Card("Choose adjustments", close, {
        CardKey("Cancel", close)
        Pill("Done", { change(draft); close() }, strong = true, enabled = draft.isNotEmpty())
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${draft.size} of ${options.size}", color = Panel.Dim, style = Type.Small)
            CardKey(if (draft == options) "Clear all" else "Select all") {
                draft = if (draft == options) emptySet() else options
            }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            for (part in options) Switch(part.label, null, part in draft, leading = part.symbol) { draft = draft.toggle(part) }
        }
    }
}

@Composable
internal fun PastePanel(count: Int, close: () -> Unit, paste: (Set<GradePart>) -> Unit) {
    var parts by remember { mutableStateOf(GradePart.all) }
    var custom by remember { mutableStateOf(false) }
    Card("Paste edits", close, {
        CardKey("Cancel", close)
        Pill("Apply to $count", { paste(parts) }, strong = true)
    }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("Each photo keeps its crop, masks, repairs and capture date.", color = Panel.Dim, style = Type.Small)
            Gap(12.dp)
            val choices = listOf("Full look" to GradePart.all,
                "Colour & curves" to setOf(GradePart.Colour, GradePart.Curves),
                "Grain & glow" to setOf(GradePart.Grain, GradePart.Glow),
                "Light only" to setOf(GradePart.Light))
            for ((title, set) in choices) {
                val on = set == parts
                Row(Modifier.fillMaxWidth().clip(PrintShape).clickable(role = Role.RadioButton) { parts = set }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolBadge(if (set == GradePart.all) Glyphs.Looks else set.first().symbol)
                    Text(title, Modifier.weight(1f).padding(start = 12.dp))
                    if (on) Icon(Glyphs.Check, "Selected", tint = LocalAccent.current.colour)
                }
            }
            Pill("Customize · ${parts.size} selected", { custom = true }, Modifier.fillMaxWidth(), icon = Glyphs.Adjust)
        }
    }
    if (custom) PartChooser(parts, GradePart.all, { parts = it }) { custom = false }
}

@Composable
internal fun MixDrawer(looks: List<Look>, data: EngineData, stars: Set<String>, actions: EditActions,
    donor: Look, pick: (Look) -> Unit, parts: Set<GradePart>, select: (Set<GradePart>) -> Unit,
    amount: Float, adjust: (Float) -> Unit) {
    val shelf = rememberShelf(data.categories, looks, stars)
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().ruled().height(48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(donor.name, Modifier.weight(1f), style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${(amount * 100).roundToInt()}%", style = Type.Reading, color = LocalAccent.current.colour)
        CardKey("Customize") { choosing = true }

    }
    LookStrip(shelf, donor.id, stars, pick, actions.star, Modifier.padding(top = 8.dp))
    Ruler("Blend", amount, 0f, 1f, .5f, adjust)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Pick("All styles", parts == GradePart.creative, icon = Glyphs.Looks) { select(GradePart.creative) }
        for (p in GradePart.creative) Pick(p.label, parts == setOf(p), icon = p.symbol) { select(setOf(p)) }
    }
    if (choosing) PartChooser(parts, GradePart.creative, select) { choosing = false }
}
