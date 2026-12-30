package app.shoegaze.ui

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import app.shoegaze.MainActivity
import app.shoegaze.data.Settings

internal fun creditInitials(name: String) = name.split(' ')
    .mapNotNull { it.firstOrNull(Char::isLetterOrDigit) }.take(2).joinToString("").uppercase().take(2)

val LocalBadge = compositionLocalOf { Badge() }

@Composable
fun CharmArt(b: Badge, modifier: Modifier, description: String? = null) {
    val ctx = LocalContext.current
    val art = remember(b.copy(name = "")) { b.bitmap(ctx).asImageBitmap() }
    Image(art, description, modifier, contentScale = ContentScale.Fit)
}

@Composable
fun SignatureField(label: String, value: String, hint: String = "Optional", update: (String) -> Unit) {
    Text(label, style = Type.Small, color = Panel.Dim)
    Gap(5.dp)
    BasicTextField(value, update, Modifier.fillMaxWidth().semantics { contentDescription = label }.clip(PrintShape).background(Panel.Lift)
        .padding(horizontal = 14.dp, vertical = 14.dp), singleLine = true,
        textStyle = Type.Body.copy(color = Panel.Ink), cursorBrush = SolidColor(LocalAccent.current.colour),
        decorationBox = { field -> Box { if (value.isEmpty()) Text(hint, color = Panel.Dim, maxLines = 1); field() } })
}

@Composable
fun SignaturePreview(b: Badge, modifier: Modifier) {
    Box(modifier.clip(CardShape).background(Panel.Black)) {
        Sample("lake", "clean", Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.33f)))))
        Row(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CharmArt(b, Modifier.size(25.dp))
            Text(if (b.name.isBlank()) "SHOEGAZE" else "Shoegaze  /  " + b.name.trim(), Modifier.padding(start = 5.dp),
                color = Color.White.copy(.88f), style = Type.Meter, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun SignatureSettings(s: Settings, change: (Settings) -> Unit, fromCamera: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(fromCamera != null) }
    val view = LocalView.current
    val ctx = LocalContext.current
    val manager = remember { ctx.getSystemService(ShortcutManager::class.java) }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(CardShape).background(Panel.Raise)
        .clickable(role = Role.Button) { open = true; view.tick() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CharmArt(s.badge, Modifier.size(60.dp))
        Column(Modifier.weight(1f)) {
            Text("Camera & signature", style = Type.Strong)
            Text(s.author.ifBlank { s.launcher.label + " · " + s.shell.name }, color = Panel.Dim, style = Type.Small, maxLines = 1)
        }
        Text("Edit", style = Type.Label, color = LocalAccent.current.colour)
    }
    if (!open) return
    var draft by remember { mutableStateOf(s) }
    val b = draft.badge
    fun close() { open = false; fromCamera?.invoke() }
    androidx.compose.ui.window.Dialog(::close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            TopBar("Camera & signature", "Cancel", ::close, Glyphs.Close) {
                Pill("Apply", {
                    change(draft.copy(author = draft.author.trim()))
                    view.land(); view.cue(true); close()
                }, strong = true)
            }
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CharmStudio(draft) { draft = it }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.width(86.dp)) {
                        SignatureField("Initials", draft.initials, "S Z") { draft = draft.copy(initials = it.uppercase().filter(Char::isLetterOrDigit).take(2)) }
                    }
                    Column(Modifier.weight(1f)) {
                        SignatureField("Photo credit", draft.author) { draft = draft.copy(author = it.filterNot(Char::isISOControl).take(32)) }
                    }
                }
                Switch("Shoegaze watermark", "New exports only. Originals stay clean.", draft.watermark, leading = Glyphs.Edit) { draft = draft.copy(watermark = it) }
                if (draft.watermark) SignaturePreview(b, Modifier.fillMaxWidth().height(105.dp))
                Text("The app drawer uses S Z. Your initials appear inside Shoegaze, on signed photos and on a pinned shortcut.", style = Type.Small, color = Panel.Dim)
                if (manager.isRequestPinShortcutSupported) Pill("Pin this design", {
                    val ok = runCatching {
                        val shortcut = ShortcutInfo.Builder(ctx, "charm-" + b.copy(name = "").hashCode())
                            .setShortLabel("Shoegaze").setIcon(Icon.createWithAdaptiveBitmap(b.bitmap(ctx, 288, true)))
                            .setIntent(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_MAIN)).build()
                        manager.requestPinShortcut(shortcut, null)
                    }.getOrDefault(false)
                    if (!ok) android.widget.Toast.makeText(ctx, "This launcher couldn’t add the shortcut.", android.widget.Toast.LENGTH_SHORT).show()
                }, icon = Glyphs.Pin)
                Gap(16.dp)
            }
        }
    }
}

/** A contact print resolves from a field of characters, once per scene. */
@Composable
fun GrainReveal(scene: String) {
    val assets = LocalContext.current.assets
    val rows by produceState<List<String>>(emptyList(), scene) {
        value = emptyList()
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
            val image = assets.open("prints/$scene/clean.webp").use { android.graphics.BitmapFactory.decodeStream(it, null, opts) } ?: return@withContext emptyList()
            val ramp = "  .:;+=*#%@"
            val chars = List(32) { y -> buildString {
                for (x in 0 until 48) {
                    val pixel = image.getPixel(x * image.width / 48, ((y + 4) * image.height / 40))
                    val lum = (android.graphics.Color.red(pixel) * 3 + android.graphics.Color.green(pixel) * 6 + android.graphics.Color.blue(pixel)) / 10
                    append(ramp[lum * ramp.length / 256])
                }
            } }
            image.recycle()
            chars
        }
    }
    if (rows.isEmpty()) return
    val sweep = remember(scene) { Animatable(0f) }
    LaunchedEffect(scene) { sweep.animateTo(1f, tween(540, easing = LinearOutSlowInEasing)) }
    val pen = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        color = android.graphics.Color.rgb(229, 223, 251)
    } }
    Canvas(Modifier.fillMaxSize()) {
        val edge = sweep.value
        if (edge >= 1f) return@Canvas
        val line = size.height / 32
        pen.textSize = size.width / 29f
        drawContext.canvas.nativeCanvas.let { c ->
            rows.forEachIndexed { i, row ->
                val fade = (1f + i / 32f - edge * 2f).coerceIn(0f, 1f)
                if (fade > 0) {
                    drawRect(Color.Black.copy(alpha = .92f * fade), androidx.compose.ui.geometry.Offset(0f, i * line), androidx.compose.ui.geometry.Size(size.width, line))
                    pen.alpha = (255 * fade).toInt()
                    c.drawText(row, 0f, (i + .86f) * line, pen)
                }
            }
        }
    }
}
