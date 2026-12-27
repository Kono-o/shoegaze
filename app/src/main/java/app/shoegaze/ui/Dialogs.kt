package app.shoegaze.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
    @Composable fun title(t: String) = Text(t, style = Badge.copy(fontSize = 20.sp))
    when (step) {
        UpdateStep.Idle -> {}
        is UpdateStep.Offer -> AlertDialog(a.later, title = { title("Shoegaze ${step.release.version} is out") },
            text = { Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text(plain(step.release.notes).ifBlank { "A newer version is ready." }, style = Text16); Gap(10.dp)
                Text("${tenths(step.release.size / 1_000_000f)} MB. Your photos, looks and settings stay.", color = LocalBody.current.soft)
            } },
            confirmButton = { TextKey("Update", { a.go(step.release) }, strong = true) }, dismissButton = { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { TextKey("Skip", { a.skip(step.release) }); TextKey("Later", a.later) } })
        is UpdateStep.NeedsPermission -> AlertDialog(a.later, title = { title("One switch first") },
            text = { Text("Android only lets Shoegaze update itself once you turn on \"Allow from this source\" for it. You only do this once.", style = Text16) },
            confirmButton = { TextKey("Open settings", a.allow, strong = true) }, dismissButton = { TextKey("Not now", a.later) })
        is UpdateStep.Fetching -> AlertDialog({}, title = { title("Downloading ${step.release.version}") }, text = { Bar(step.part) }, confirmButton = { TextKey("Cancel", a.later) })
        is UpdateStep.Installing -> AlertDialog({}, title = { title("Installing ${step.release.version}") }, text = { Text("Android may ask you to confirm. Shoegaze closes while it updates.", style = Text16) }, confirmButton = { TextKey("Hide", a.later) })
        is UpdateStep.Failed -> AlertDialog(a.later, title = { title("The update didn't go in") }, text = { Text(step.why, style = Text16) },
            confirmButton = { TextKey("Try again", { a.go(step.release) }, strong = true) }, dismissButton = { TextKey("Later", a.later) })
    }
}

/** Release notes are written in Markdown for GitHub. This keeps the words and drops the marks. */
internal fun plain(md: String) = md.lines().joinToString("\n") { it.replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[*-]\\s+"), "• ").replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace(Regex("[*_`]{1,3}([^*_`]+)[*_`]{1,3}"), "$1") }.trim()

@Composable
private fun Bar(part: Float) {
    val b = LocalBody.current
    Column {
        Text("${(part * 100).toInt()}%", style = Text16); Gap(8.dp)
        Canvas(Modifier.fillMaxWidth().height(8.dp).semantics { contentDescription = "Downloaded" }) { val r = CornerRadius(size.height / 2); drawRoundRect(b.groove, cornerRadius = r); drawRoundRect(b.bloom, size = Size(size.width * part, size.height), cornerRadius = r) }
    }
}

/** Another phone can point its camera at this and have the look. */
@Composable
fun LookCard(look: Look, code: String, onSend: () -> Unit, onClose: () -> Unit) {
    val grid = remember(code) { runCatching { Codes.make(code) }.getOrNull() }
    AlertDialog(onClose, title = { Text(look.name, style = Badge.copy(fontSize = 20.sp)) }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (grid != null) Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(BoxShape).background(Color.White).semantics { contentDescription = "QR code for ${look.name}" }) {
                val n = grid.width; val k = size.width / n
                // Slightly oversized squares, so no hairlines show between them.
                for (y in 0 until n) for (x in 0 until n) if (grid[x, y]) drawRect(Color.Black, Offset(x * k, y * k), Size(k + 0.6f, k + 0.6f))
            }
            Gap(12.dp); Text(if (grid != null) "Point another phone's Shoegaze camera at this, or send it as text." else "This look is too detailed for a QR code. Send it as text instead.", style = Text16)
        }
    }, confirmButton = { TextKey("Send as text", onSend, strong = true) }, dismissButton = { TextKey("Close", onClose) })
}
