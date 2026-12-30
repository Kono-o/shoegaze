package app.shoegaze.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.shoegaze.engine.Look
import app.shoegaze.engine.LookPack

@Composable
internal fun PackPicker(looks: List<Look>, importing: Boolean, close: () -> Unit, submit: (List<Look>) -> Unit) {
    val ids = remember(looks) { looks.take(LookPack.LIMIT).map { it.id }.toSet() }
    var selected by remember(looks) { mutableStateOf(ids) }
    val action = if (importing) "Import" else "Export"
    Card("$action looks", close, {
        CardKey("Cancel", close)
        Pill("$action ${selected.size}", { submit(looks.filter { it.id in selected }) },
            strong = true, enabled = selected.isNotEmpty())
    }) {
        Text(if (importing) "Adds copies to My looks. Existing looks stay unchanged."
            else "Choose up to 256 looks. External LUT files stay on this device.", style = Type.Small, color = Panel.Dim)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("${selected.size} of ${looks.size}", style = Type.Label)
            CardKey(if (selected.isNotEmpty()) "Clear" else if (looks.size > ids.size) "First 256" else "Select all") {
                selected = if (selected.isNotEmpty()) emptySet() else ids
            }
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(looks, key = { it.id }) { look ->
                val on = look.id in selected
                Row(Modifier.fillMaxWidth().toggleable(on, enabled = on || selected.size < LookPack.LIMIT,
                    role = Role.Checkbox, onValueChange = { selected = if (it) selected + look.id else selected - look.id })
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(34.dp).background(Color(look.box), PrintShape))
                    Column(Modifier.weight(1f)) {
                        Text(look.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(look.era, style = Type.Small, color = Panel.Dim)
                    }
                    Box(Modifier.size(26.dp).background(if (on) LocalAccent.current.colour else Panel.Lift, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (on) Icon(Glyphs.Check, null, Modifier.size(18.dp), tint = LocalAccent.current.on)
                    }
                }
            }
        }
    }
}
