package app.shoegaze.ui

import androidx.compose.animation.core.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.shoegaze.data.Codes
import app.shoegaze.data.Release
import app.shoegaze.data.UpdateStep
import app.shoegaze.engine.Look

class UpdateActions(val go: (Release) -> Unit = {}, val later: () -> Unit = {}, val skip: (Release) -> Unit = {}, val allow: () -> Unit = {})

@Composable
fun UpdatePrompt(step: UpdateStep, a: UpdateActions) {
    when (step) {
        UpdateStep.Idle -> {}
        UpdateStep.Checking -> Card("Checking for updates", a.later, { CardKey("Cancel", a.later) }) {
            FilmProgress(null)
        }
        is UpdateStep.Offer -> Card("Update available", a.later, {
            CardKey("Skip", { a.skip(step.release) })
            CardKey("Later", a.later)
            Pill("Update", { a.go(step.release) }, strong = true)
        }) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(124.dp).clip(PrintShape)) {
                    Sample("rally", "clean", Modifier.fillMaxSize())
                    GrainReveal("rally")
                    Row(Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color.Black.copy(.78f), PillShape)
                        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("v" + step.release.version.removePrefix("v") + "   /   " + tenths(step.release.size / 1_000_000f) + " MB",
                            style = Type.Label, color = Color.White)
                    }
                }
                Gap(16.dp)
                Text("What’s new", style = Type.Strong)
                Gap(6.dp)
                val notes = plain(step.release.notes).lines().dropWhile {
                    it.isBlank() || it.trim().replace('’', '\'').trimEnd(':').equals("What's new", ignoreCase = true)
                }.joinToString("\n")
                Text(notes.ifBlank { "Improvements to Shoegaze." }, color = Panel.Dim)
                Gap(12.dp)
                Text("Your photos, looks and settings stay on this device.", style = Type.Small, color = Panel.Dim)
            }
        }
        is UpdateStep.NeedsPermission -> Card("Allow installation", a.later, { CardKey("Later", a.later); Pill("Open settings", a.allow, strong = true) }) {
            Text("Turn on “Allow from this source” for Shoegaze, then come back to finish the update.", color = Panel.Dim)
        }
        is UpdateStep.Fetching -> Card("Downloading " + step.release.version, {}, { CardKey("Cancel", a.later) }, solid = true) {
            val part = step.part.coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${(part * 100).toInt()}%", Modifier.weight(1f), style = Type.Stock)
                Text(tenths(step.release.size * part / 1_000_000f) + " / " + tenths(step.release.size / 1_000_000f) + " MB", style = Type.Label, color = Panel.Dim)
            }
            FilmProgress(part)
        }
        is UpdateStep.Installing -> Card("Finishing the update", {}, { CardKey("Hide", a.later) }, solid = true) {
            FilmProgress(null)
            Text("Confirm installation if Android asks. Shoegaze closes briefly during installation.", color = Panel.Dim)
        }
        is UpdateStep.Failed -> Card("Update interrupted", a.later, { CardKey("Later", a.later); Pill("Try again", { a.go(step.release) }, strong = true) }) { Text(step.why, color = Panel.Dim) }
    }
}

/** Release notes are written in Markdown for GitHub. This keeps the words and drops the marks. */
internal fun plain(md: String) = md.lines().joinToString("\n") { it.replace(Regex("^#+\\s*"), "").replace(Regex("^\\s*[*-]\\s+"), "• ").replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1").replace(Regex("[*_`]{1,3}([^*_`]+)[*_`]{1,3}"), "$1") }.trim()

@Composable
private fun FilmProgress(part: Float?) {
    val accent = LocalAccent.current.colour
    val progress by if (part == null) rememberInfiniteTransition(label = "checking").animateFloat(
        -0.18f, 1.18f, infiniteRepeatable(tween(1350, easing = LinearEasing)), label = "scan")
    else animateFloatAsState(part, tween(180), label = "download")
    Canvas(Modifier.fillMaxWidth().height(60.dp).semantics {
        contentDescription = if (part == null) "Working" else "Downloaded"
        progressBarRangeInfo = if (part == null) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(part, 0f..1f)
    }) {
        val dx = size.width / 40
        val edge = progress
        repeat(40) { i ->
            val x = (i + .5f) / 40
            val k = (1f - kotlin.math.abs(edge - x) * 7).coerceAtLeast(0f)
            val height = (if (i % 5 == 0) 17 else 10).dp.toPx() + 13.dp.toPx() * k
            drawRoundRect(if (part != null && x <= edge) accent else androidx.compose.ui.graphics.lerp(Panel.Line, accent, k),
                Offset(i * dx, center.y - height / 2), Size(dx * .54f, height), CornerRadius(dx / 4))
        }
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
