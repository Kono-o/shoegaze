package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.data.Codes
import app.shoegaze.data.Release
import app.shoegaze.data.UpdateStep
import app.shoegaze.engine.Look

class UpdateActions(val go: (Release) -> Unit = {}, val later: () -> Unit = {}, val skip: (Release) -> Unit = {}, val allow: () -> Unit = {})

@Composable
fun UpdatePrompt(step: UpdateStep, a: UpdateActions) {
    when (step) {
        UpdateStep.Idle -> {}
        is UpdateStep.Offer -> Card("Shoegaze ${step.release.version} is out", a.later, { CardKey("Skip") { a.skip(step.release) }; CardKey("Later", a.later); Pill("Update", { a.go(step.release) }, strong = true) }) {
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text(plain(step.release.notes).ifBlank { "A newer version is ready." }); Gap(10.dp)
                Text("${tenths(step.release.size / 1_000_000f)} MB. Your photos, looks and settings stay.", color = Panel.Dim)
            }
        }
        is UpdateStep.NeedsPermission -> Card("One switch first", a.later, { CardKey("Not now", a.later); Pill("Open settings", a.allow, strong = true) }) { Text("Android only lets Shoegaze update itself once you turn on \"Allow from this source\" for it. You only do this once.", color = Panel.Dim) }
        is UpdateStep.Fetching -> Card("Downloading ${step.release.version}", {}, { CardKey("Cancel", a.later) }, solid = true) { Bar(step.part) }
        is UpdateStep.Installing -> Card("Installing ${step.release.version}", {}, { CardKey("Hide", a.later) }, solid = true) { Text("Android may ask you to confirm. Shoegaze closes while it updates.", color = Panel.Dim) }
        is UpdateStep.Failed -> Card("The update didn't go in", a.later, { CardKey("Later", a.later); Pill("Try again", { a.go(step.release) }, strong = true) }) { Text(step.why, color = Panel.Dim) }
    }
}

/** Release notes are written in Markdown for GitHub. This keeps the words and drops the marks. */
internal fun plain(md: String) = md.lines().joinToString("\n") { it.replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[*-]\\s+"), "• ").replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace(Regex("[*_`]{1,3}([^*_`]+)[*_`]{1,3}"), "$1") }.trim()

@Composable
private fun Bar(part: Float) {
    val accent = LocalAccent.current.colour
    Column {
        Text("${(part * 100).toInt()}%", style = Type.Big); Gap(8.dp)
        Canvas(Modifier.fillMaxWidth().height(4.dp).semantics { contentDescription = "Downloaded" }) { val r = CornerRadius(size.height / 2); drawRoundRect(Panel.Lift, cornerRadius = r); drawRoundRect(accent, size = Size(size.width * part, size.height), cornerRadius = r) }
    }
}

/** Another phone can point its camera at this and have the look. */
@Composable
fun LookCard(look: Look, code: String, onSend: () -> Unit, onClose: () -> Unit) {
    val grid = remember(code) { runCatching { Codes.make(code) }.getOrNull() }
    Card(look.name, onClose, { CardKey("Close", onClose); Pill("Send as text", onSend, strong = true) }) {
        if (grid != null) Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(PrintShape).background(Color.White).semantics { contentDescription = "QR code for ${look.name}" }) {
            val n = grid.width; val k = size.width / n
            // Slightly oversized squares, so no hairlines show between them.
            for (y in 0 until n) for (x in 0 until n) if (grid[x, y]) drawRect(Color.Black, Offset(x * k, y * k), Size(k + 0.6f, k + 0.6f))
        }
        Gap(12.dp); Text(if (grid != null) "Point another phone's Shoegaze camera at this, or send it as text." else "This look is too detailed for a QR code. Send it as text instead.", color = Panel.Dim)
    }
}
