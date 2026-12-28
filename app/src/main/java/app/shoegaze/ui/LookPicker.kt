package app.shoegaze.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.Look
import app.shoegaze.engine.Recipe
import app.shoegaze.engine.lookOf
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.flow.drop

/** The existing GL surface stays visible behind this overlay. Only Apply updates the saved recipe. */
@Composable
fun LookPicker(data: EngineData, looks: List<Look>, recipe: Recipe, stars: Set<String>, onStar: (Look) -> Unit,
               onPreview: (Recipe?) -> Unit, editing: Boolean = false, turn: Int = 0, finish: (Recipe?) -> Unit) {
    val start = remember { recipe }
    val available = remember(looks, start) {
        if (looks.any { it.id == start.look }) looks else listOf(data.lookOf(start)) + looks
    }
    val codes = remember(available) {
        // A look keeps its catalogue number when it moves into Favourites or search.
        available.groupBy { it.cat }.flatMap { (family, items) ->
            items.mapIndexed { i, look -> look.id to family.take(2).uppercase() + (i + 1).toString().padStart(2, '0') }
        }.toMap()
    }
    val pull = remember { mutableFloatStateOf(0f) }
    var byEra by remember { mutableStateOf(false) }
    val standard = rememberShelf(data.categories, available, stars)
    val decades = remember(available) {
        val groups = available.groupBy { it.era }.toSortedMap(compareBy { if (it == "Pre-1950") "0" else it })
        Shelf(groups.flatMap { (era, list) -> list.map { era to it } }, groups.keys.map { it to it })
    }
    val shelf = if (byEra) decades else standard
    var chosen by remember { mutableStateOf(start) }
    var family by remember { mutableStateOf(data.lookOf(start).cat) }
    var search by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    val view = LocalView.current
    val current = data.lookOf(chosen)
    val active = if (byEra) current.era else if (family == STARRED && current.id in stars) STARRED else current.cat
    // A finger can cross a collection boundary without having to reach the tabs.
    val favourites = active == STARRED
    val collection = remember(shelf, favourites) {
        shelf.looks.filter { (it.first == STARRED) == favourites }.map { it.second }
    }
    val index = collection.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
    val preview by rememberUpdatedState(onPreview)
    val sideways = abs(turn) == 90
    val shown = if (comparing) start else chosen
    LaunchedEffect(shown) { preview(shown.takeUnless { it == start }) }
    DisposableEffect(Unit) { onDispose { preview(null) } }

    fun choose(look: Look, category: String = look.cat) {
        family = category
        comparing = false
        chosen = if (look.id == start.look) start else start.load(look)
        view.tick()
    }

    fun finishPicking(accept: Boolean) {
        finish(if (accept) chosen else null)
        preview(null)
        if (accept) view.land()
    }

    BackHandler { if (search) search = false else finishPicking(false) }
    val category: (String) -> Unit = { id ->
        if (id != active) shelf.looks.firstOrNull { it.first == id }?.let { choose(it.second, id) }
    }
    val shuffle = {
        available.filter { it.id != current.id && it.id != "clean" }.randomOrNull()?.let { choose(it) }
        Unit
    }
    @Composable fun header() {
        Row(Modifier.fillMaxWidth().height(56.dp).background(Panel.Black).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Key(Glyphs.Close, "Cancel look", { finishPicking(false) }, Modifier.width(if (sideways) 40.dp else 48.dp))
            if (!sideways) Box(Modifier.weight(1f)) {
                Row(Modifier.clip(PillShape).background(Panel.Raise).clickable(role = Role.Button) {
                    byEra = !byEra
                    family = current.cat
                    view.tick()
                }.semantics { contentDescription = if (byEra) "Browse by category" else "Browse by era" }
                    .height(44.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (byEra) "Era" else "Looks", style = Type.Strong, maxLines = 1)
                    Icon(Glyphs.Down, null, Modifier.size(16.dp))
                }
            }
            Key(Glyphs.Shuffle, "Surprise me", shuffle, Modifier.width(if (sideways) 40.dp else 48.dp))
            Key(Glyphs.Search, "Search looks", { search = true }, Modifier.width(if (sideways) 40.dp else 48.dp))
            if (sideways) Spacer(Modifier.weight(1f))
            Pill(if (sideways) "Use" else "Use look", { finishPicking(true) }, Modifier.height(46.dp)
                .semantics { contentDescription = "Use ${current.name}" }, strong = true)
        }
    }
    @Composable fun tray(modifier: Modifier) {
        Column(modifier.background(Panel.Black), verticalArrangement = Arrangement.SpaceEvenly) {
            ProofLabel(current, sideways, current.id in stars, pull, { onStar(current) })
            Tabs(shelf.families, active, category, colour = Tab::of)
            key(favourites, byEra) {
                FilmRail(collection, index, stars, codes) { choose(it, if (favourites) STARRED else it.cat) }
            }
        }
    }
    @Composable fun window(modifier: Modifier) {
        ComparisonWindow(comparing, pull, { comparing = it }, { delta ->
            if (collection.isNotEmpty()) {
                val look = collection[(index + delta).mod(collection.size)]
                choose(look, if (favourites) STARRED else look.cat)
            }
        }, modifier)
    }
    CompositionLocalProvider(LocalTurn provides 0f) {
        // Catch touches in the margins too, so they never adjust the editor underneath.
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        }.safeDrawingPadding().then(if (sideways) Modifier.turned(turn) else Modifier)) {
            if (search) {
                LookSearch(available, data, { search = false }) {
                    search = false
                    choose(it)
                }
            } else if (sideways) {
                Row(Modifier.fillMaxSize()) {
                    if (turn > 0) window(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(232.dp).fillMaxHeight()) {
                        header()
                        tray(Modifier.weight(1f).fillMaxWidth())
                    }
                    if (turn < 0) window(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    header()
                    window(Modifier.weight(1f).fillMaxWidth())
                    tray(Modifier.fillMaxWidth().height(if (editing) 298.dp else 232.dp))
                }
            }
        }
    }
}

/** A touch anywhere on the picture can compare or advance. Delaying compare keeps swipes flicker-free. */
@Composable
private fun ComparisonWindow(comparing: Boolean, pull: MutableFloatState, compare: (Boolean) -> Unit, advance: (Int) -> Unit, modifier: Modifier) {
    val move by rememberUpdatedState(advance)
    val hold by rememberUpdatedState(compare)
    val before by rememberUpdatedState(comparing)
    var held by remember { mutableStateOf(false) }
    val view = LocalView.current
    Box(modifier.pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown()
            first.consume()
            // Delay the before frame until the finger has settled, then restore on release.
            val point = withTimeoutOrNull(230) {
                var change = first
                while (change.pressed && (change.position - first.position).getDistance() < viewConfiguration.touchSlop) {
                    change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                    change.consume()
                }
                change
            }
            if (point == null) {
                view.tick()
                held = true
                hold(true)
                try { waitForUpOrCancellation() } finally {
                    held = false
                    hold(false)
                }
            } else {
                var end: androidx.compose.ui.input.pointer.PointerInputChange = point
                try {
                    while (end.pressed) {
                        pull.floatValue = ((end.position.x - first.position.x) / (size.width * .32f)).coerceIn(-1f, 1f)
                        end = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        end.consume()
                    }
                } finally { pull.floatValue = 0f }
                val delta = end.position - first.position
                if (abs(delta.x) > maxOf(size.width * 0.1f, abs(delta.y))) {
                    move(if (delta.x < 0f) 1 else -1)
                } else if (delta.getDistance() < viewConfiguration.touchSlop) {
                    view.tick()
                    hold(!before)
                }
            }
        }
    }.semantics {
        role = Role.Button
        contentDescription = "Compare with previous look"
        stateDescription = if (comparing) "Before" else "Preview"
        onClick { compare(!comparing); true }
    }, contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.padding(bottom = 32.dp).clip(PillShape).background(Color.Black.copy(alpha = 0.68f))
            .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Glyphs.Compare, null, Modifier.size(16.dp))
            Text(if (!comparing) "Hold to compare" else if (held) "Before" else "Before · Tap to return", style = Type.Label)
        }
    }
}

/** A film strip that stops on a single frame. Only the settled frame goes to the renderer. */
@Composable
private fun FilmRail(looks: List<Look>, at: Int, stars: Set<String>, codes: Map<String, String>, pick: (Look) -> Unit) {
    if (looks.isEmpty()) return
    val pager = rememberPagerState(initialPage = at) { looks.size }
    val latest by rememberUpdatedState(pick)
    val selectedIndex by rememberUpdatedState(at)
    LaunchedEffect(at, looks) {
        if (abs(pager.currentPage - at) > 5) pager.scrollToPage(at)
        else if (pager.currentPage != at) pager.animateScrollToPage(at)
    }
    LaunchedEffect(pager, looks) {
        snapshotFlow { pager.settledPage }.drop(1).collect { position ->
            if (position != selectedIndex && !pager.isScrollInProgress) looks.getOrNull(position)?.let(latest)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(96.dp)) {
        val width = 81.dp
        val paper = RoundedCornerShape(7.dp)
        HorizontalPager(pager, Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = (maxWidth - width) / 2),
            pageSize = PageSize.Fixed(width), key = { looks[it].id }) { i ->
            val look = looks[i]
            val on = at == i
            val stock = Color(look.box)
            val sheen = remember { Brush.linearGradient(listOf(Color.White.copy(.2f), Color.Transparent, Color.Black.copy(.08f))) }
            Box(Modifier.size(width, 96.dp).clickable(role = Role.RadioButton) { pick(look) }
                .semantics { selected = on; contentDescription = look.name }, contentAlignment = Alignment.Center) {
                Column(Modifier.size(76.dp, 86.dp).graphicsLayer {
                    val offset = i - pager.currentPage - pager.currentPageOffsetFraction
                    val side = offset.coerceIn(-1f, 1f)
                    cameraDistance = 9f
                    rotationY = -23f * side
                    rotationZ = 3f * side
                    scaleY = 1f - .09f * abs(side)
                    translationX = -5.dp.toPx() * offset
                    translationY = 5.dp.toPx() * abs(side)
                }.border(1.6.dp, if (on) Panel.Ink else Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(4.dp).clip(paper).background(stock)) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LookPicture(look, Modifier.fillMaxSize())
                        if (look.id in stars) Icon(Glyphs.StarOn, null, Modifier.align(Alignment.TopEnd)
                            .padding(3.dp).size(18.dp).background(Color.Black.copy(.5f), CircleShape).padding(3.dp))
                    }
                    Row(Modifier.fillMaxWidth().height(22.dp).background(sheen).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        val ink = if (stock.luminance() > .18f) Color.Black else Color.White
                        Text(codes[look.id].orEmpty(), color = ink, style = Type.Meter, maxLines = 1)
                        Box(Modifier.size(6.dp).border(1.dp, ink, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun LookSearch(looks: List<Look>, data: EngineData, back: () -> Unit, select: (Look) -> Unit) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val accent = LocalAccent.current
    val matches = remember(looks, query) {
        val terms = query.lowercase().split(" ").filter { it.isNotBlank() }
        looks.filter { look ->
            val category = data.categories.find { it.first == look.cat }?.second ?: "My looks"
            val text = "${look.name} ${look.era} $category ${look.blurb}".lowercase()
            terms.all { it in text }
        }
    }
    Column(Modifier.fillMaxSize().background(Panel.Black).clickable(remember {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }, null, enabled = false) {}.imePadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Key(Glyphs.Back, "Back to preview", back)
            BasicTextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus)
                .semantics { contentDescription = "Find a look" }, singleLine = true,
                textStyle = Type.Body.copy(color = Panel.Ink), cursorBrush = SolidColor(accent.colour)) { inner ->
                Box(Modifier.fillMaxWidth().clip(CardShape).background(Panel.Raise).padding(14.dp)) {
                    if (query.isEmpty()) Text("Search looks, colours, moods", color = Panel.Dim, style = Type.Small)
                    inner()
                }
            }
            if (query.isNotEmpty()) Key(Glyphs.Close, "Clear search", { query = "" })
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (term in listOf("Warm", "Flash", "2000s", "1990s", "Soft", "Night", "Grain", "Cool")) {
                val selected = query.equals(term, ignoreCase = true)
                Pick(term, selected) { query = if (selected) "" else term }
            }
        }
        Text(if (matches.isEmpty()) "No matches. Try a colour or film name." else if (matches.size == 1) "1 look" else "${matches.size} looks",
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = Type.Small, color = Panel.Dim)
        LazyVerticalGrid(GridCells.Adaptive(98.dp), contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(matches, key = { it.id }) { l ->
                Column(Modifier.clickable(role = Role.Button) { select(l) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    LookPicture(l, Modifier.fillMaxWidth().aspectRatio(1f).border(2.dp, Color(l.box), CircleShape).padding(5.dp).clip(CircleShape))
                    Text(l.name, Modifier.padding(top = 6.dp), style = Type.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** A printed stock label that rocks with a swipe and settles as the new frame loads. */
@Composable
private fun ProofLabel(look: Look, narrow: Boolean, starred: Boolean, pull: MutableFloatState,
                       star: () -> Unit) {
    val ink = Color(0xFF202024)
    val tint = Color(look.box)
    val sheet = remember(tint) {
        Brush.linearGradient(listOf(Color(0xFFFAF9F2), Color(0xFFF0EFE8), lerp(Color(0xFFEEEEE7), tint, .16f)))
    }
    val lift = remember { Animatable(0f) }
    LaunchedEffect(look.id) {
        lift.snapTo(1f)
        lift.animateTo(0f, spring(.68f, 520f))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 6.dp else 12.dp)
        .height(if (narrow) 68.dp else 78.dp).graphicsLayer {
            cameraDistance = 12f
            rotationY = 12f * pull.floatValue
            translationX = 26.dp.toPx() * pull.floatValue
            rotationX = -37f * lift.value
            translationY = 9.dp.toPx() * lift.value
        }.clip(CardShape).background(sheet).drawWithCache {
            val cut = 4.dp.toPx()
            val seam = size.width - 54.dp.toPx()
            val dash = 5.dp.toPx()
            onDrawBehind {
                drawCircle(Color.Black, cut, Offset(seam, 0f))
                drawCircle(Color.Black, cut, Offset(seam, size.height))
                var y = dash * 1.6f
                while (y < size.height - dash) {
                    drawLine(ink.copy(.32f), Offset(seam, y), Offset(seam, y + dash * .47f), .8.dp.toPx())
                    y += dash
                }
            }
        }.padding(start = 10.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!narrow) {
            FlowerPrint(tint, look.cat)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(look.name, color = ink, style = if (narrow) Type.Stock.copy(fontSize = 22.sp, lineHeight = 25.sp) else Type.Stock,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(look.blurb, color = Color(0xFF4C4B4B), style = Type.Small.copy(lineHeight = 16.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        FavouriteKey(starred, "Remove star", "Star this look", ink, ink, star)
    }
}

/** Dot screen printed in the colour of this stock. Each family has its own petal count and angle. */
@Composable
internal fun FlowerPrint(tint: Color, family: String, modifier: Modifier = Modifier.size(52.dp), steps: Int = 12) {
    Spacer(modifier.drawWithCache {
        val petals = 5 + family.hashCode().mod(5)
        val phase = family.hashCode().mod(17) / 3f
        val ink = if (tint.luminance() > .44f) lerp(tint, Panel.Black, .34f) else tint
        val step = size.minDimension / (steps * 2 + 1)
        val dots = buildList {
            for (x in -steps..steps) for (y in -steps..steps) {
                val distance = hypot(x.toFloat(), y.toFloat()) / steps
                val angle = atan2(y.toFloat(), x.toFloat())
                val rim = .74f + .24f * cos(petals * angle + phase + .8f * distance)
                if (distance < rim) {
                    val radius = if (distance < .19f) .32f else .49f * ((rim - distance) * 7f).coerceIn(.46f, 1f)
                    add(Offset(x * step, y * step) to radius * step)
                }
            }
        }
        onDrawBehind {
            for ((offset, radius) in dots) drawCircle(ink, radius, center + offset)
        }
    })
}
