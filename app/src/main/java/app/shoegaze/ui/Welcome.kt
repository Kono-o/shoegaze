package app.shoegaze.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.zIndex
import kotlin.math.pow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shoegaze.R
import app.shoegaze.engine.EngineData
import app.shoegaze.engine.Look
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop

/** The tour uses only local prints. Nobody has to grant access just to try the gestures. */
@Composable
fun Welcome(data: EngineData, skip: () -> Unit, start: (Look) -> Unit, editPhoto: () -> Unit, sign: (String, Boolean) -> Unit = { _, _ -> }) {
    val stock = remember(data) {
        listOf("newsprint-400", "party-2003", "shoegaze", "neon-800t", "instant-600", "clean").map { data.look(it)!! }
    }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var scene by rememberSaveable { mutableStateOf("portrait") }
    var author by rememberSaveable { mutableStateOf("") }
    var watermark by rememberSaveable { mutableStateOf(true) }
    val scenes = remember { listOf("portrait" to "Selfie", "macro" to "Macro", "taxi" to "City", "lake" to "Alpine",
        "petals" to "Beauty", "cloud" to "Pop", "rally" to "Sport", "citrus" to "Food", "chrome" to "Form", "wash" to "Dive") }
    val pager = rememberPagerState(initialPage = 2) { stock.size }
    val view = LocalView.current
    val selected = stock[pager.currentPage]
    val source = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { view.tick() }
    }
    BackHandler(page > 0) { page-- }
    Box(Modifier.fillMaxSize().background(Panel.Black).safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 510.dp).fillMaxSize().padding(horizontal = 20.dp)) {
            Box(Modifier.height(60.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (page > 0) Key(Glyphs.Back, "Previous step", { page-- }, Modifier.align(Alignment.CenterStart))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.semantics {
                    contentDescription = "Step ${page + 1} of 4"
                }) {
                    repeat(4) { i ->
                        val width by animateDpAsState(if (i == page) 23.dp else 6.dp, spring(.76f, 530f), label = "step")
                        Spacer(Modifier.size(width, 5.dp).background(if (i == page) LocalAccent.current.colour else Panel.Line, PillShape))
                    }
                }
                if (page < 3) Text("Skip", Modifier.align(Alignment.CenterEnd).clip(PillShape)
                    .clickable(role = Role.Button, onClick = skip).padding(14.dp), color = Panel.Dim, style = Type.Strong)
            }
            AnimatedContent(page, Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(220, 60)) + slideInVertically(spring(.88f, 480f)) { direction * it / 12 }) togetherWith
                        (fadeOut(tween(130)) + slideOutVertically(tween(150)) { -direction * it / 14 })
                }, label = "tour") { step ->
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val compact = maxHeight < 470.dp
                    val height = maxHeight
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 175.dp), contentAlignment = Alignment.Center) {
                            when (step) {
                                0 -> CameraBloom()
                                1 -> BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val width = minOf(maxWidth * .73f, (maxHeight - 36.dp) * .79f, 300.dp)
                                    HorizontalPager(pager, Modifier.fillMaxSize(), pageSize = PageSize.Fixed(width),
                                        contentPadding = PaddingValues(horizontal = (maxWidth - width) / 2)) { i ->
                                        val look = stock[i]
                                        Column(Modifier.fillMaxWidth().zIndex(if (pager.currentPage == i) 1f else 0f).graphicsLayer {
                                            val d = (i - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                            rotationZ = d * 6f
                                            rotationY = -d * 11f
                                            translationX = -size.width * .15f * d
                                            translationY = 10.dp.toPx() * abs(d)
                                            scaleX = .96f - abs(d) * .10f
                                            scaleY = scaleX
                                        }.clip(PrintShape).background(Panel.Ink).clickable(role = Role.RadioButton) {
                                            scope.launch { pager.animateScrollToPage(i) }
                                        }.semantics { this.selected = pager.currentPage == i }.padding(9.dp)) {
                                            Box(Modifier.fillMaxWidth().aspectRatio(.81f).clip(PrintShape)) {
                                                Sample(scene, look.id, Modifier.fillMaxSize())
                                                if (i == pager.settledPage) GrainReveal(scene)
                                            }
                                            Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(10.dp).background(Color(look.box), PillShape))
                                                Text(look.name, Modifier.padding(start = 8.dp).weight(1f), color = Panel.Black,
                                                    style = if (width > 200.dp) Type.Stock.copy(fontSize = 22.sp, lineHeight = 24.sp) else Type.Label, maxLines = 1)
                                                if (width > 200.dp) Text("0${i + 1} / 06", style = Type.Meter, color = Panel.Black)
                                            }
                                        }
                                    }
                                }
                                2 -> PracticeFocus(scene, selected)
                                else -> Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                                    if (watermark) SignaturePreview(LocalBadge.current.copy(name = author, initials = creditInitials(author)), Modifier.fillMaxWidth().height(if (compact) 110.dp else 186.dp))
                                    Gap(14.dp)
                                    SignatureField("Your name or handle", author) { author = it.filterNot(Char::isISOControl).take(32) }
                                    Switch("Sign exported photos", null, watermark) { watermark = it }
                                }
                            }
                        }
                        if (step == 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = if (compact) 4.dp else 16.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly) {
                            for ((id, title) in scenes) {
                                val on = scene == id
                                Column(Modifier.width(66.dp).clip(PrintShape).clickable(role = Role.RadioButton) {
                                    if (!on) { scene = id; view.tick(); view.cue() }
                                }.semantics { this.selected = on }.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Sample(id, "clean", Modifier.size(40.dp).border(2.dp, if (on) LocalAccent.current.colour else Color.Transparent, PillShape).padding(4.dp).clip(PillShape), miniature = true)
                                    Text(title, color = if (on) LocalAccent.current.colour else Panel.Dim, style = Type.Small)
                                }
                            }
                        }
                        Text(when (step) {
                            0 -> "Shoegaze"
                            1 -> "Pick a look"
                            2 -> "Find your light"
                            else -> "Sign your shots"
                        }, Modifier.semantics { heading() }, textAlign = TextAlign.Center,
                            style = Type.Stock.copy(fontSize = if (compact) 42.sp else if (step == 0) 67.sp else 52.sp,
                                lineHeight = if (compact) 48.sp else if (step == 0) 73.sp else 60.sp))
                        Text(when (step) {
                            0 -> "Shoot with film or a pocket digicam.\nMake it yours in the darkroom."
                            1 -> "Swipe to try looks. Switch scenes to see\nhow they handle different light."
                            2 -> "Tap to focus. Slide up or down to change the brightness."
                            else -> "Signed photos show your name and camera. Change both anytime in Settings."
                        }, Modifier.widthIn(max = 340.dp).padding(top = 10.dp, bottom = if (compact) 16.dp else 34.dp),
                            color = Panel.Dim, textAlign = TextAlign.Center, style = Type.Body)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(56.dp).gives(source, .97f).clip(PillShape).background(Color.White)
                .clickable(source, null, role = Role.Button) {
                    view.tick()
                    view.cue(true)
                    if (page < 3) page++ else { sign(author.trim(), watermark); start(selected) }
                }, contentAlignment = Alignment.Center) {
                Text(when (page) {
                    0 -> "Get started"
                    1 -> "Use ${selected.name}"
                    2 -> "Continue"
                    else -> "Allow camera access"
                }, color = Color.Black, style = Type.Strong)
            }
            Box(Modifier.fillMaxWidth().height(60.dp), contentAlignment = Alignment.Center) {
                if (page != 1) Text("Edit a photo instead", Modifier.clip(PillShape).clickable(role = Role.Button, onClick = { if (page == 3) sign(author.trim(), watermark); editPhoto() })
                    .padding(14.dp), style = Type.Strong, color = Panel.Ink)
            }
        }
    }
}

@Composable
internal fun Sample(scene: String, id: String, modifier: Modifier, ev: Float = 0f, miniature: Boolean = false) {
    val assets = LocalContext.current.assets
    val path = "prints/$scene/$id.webp"
    val print = rememberPicture(if (miniature) "mini/$path" else path, cached = true) {
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = if (miniature) 4 else 1 }
        assets.open(path).use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }
    val filter = remember(ev) {
        val gain = 2f.pow(ev / 2.2f)
        ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(gain, gain, gain, 1f) })
    }
    if (print != null) Image(print, null, modifier, contentScale = ContentScale.Crop, colorFilter = filter)
    else Box(modifier.background(Panel.Lift))
}

@Composable
private fun CameraBloom() {
    val bodies = remember { listOf(null, Body.Chrome, Body.Toy, Body.Instant, Body.Dream) }
    var body by remember { mutableIntStateOf(0) }
    val enter = remember { Animatable(0f) }
    val tilt = remember { Animatable(0f) }
    val view = LocalView.current
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(.74f, 110f)) }
    LaunchedEffect(body) {
        tilt.snapTo(1f)
        tilt.animateTo(0f, spring(.64f, 245f))
    }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, role = Role.Button,
        onClickLabel = "Change camera illustration") {
        view.tick()
        body = (body + 1) % bodies.size
    }, contentAlignment = Alignment.Center) {
        FlowerPrint(LocalAccent.current.colour, "dream", Modifier.fillMaxSize(.96f).graphicsLayer {
            rotationZ = -34 * (1 - enter.value) - tilt.value * 15
            scaleX = .35f + .65f * enter.value
            scaleY = scaleX
            alpha = enter.value.coerceIn(0f, 1f)
        }, steps = 34)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val printWidth = minOf(maxWidth * .56f, maxHeight * .48f)
            repeat(2) { i ->
                val side = if (i == 0) -1 else 1
                Column(Modifier.width(printWidth).graphicsLayer {
                    val progress = enter.value
                    translationX = size.width * side * .22f * progress
                    translationY = size.height * ((1 - progress) * .45f + side * .065f - .04f)
                    rotationZ = side * (progress * 11f + tilt.value * 6f)
                    rotationY = side * (1f - progress) * 55f
                    alpha = progress.coerceIn(0f, 1f)
                    shape = PrintShape
                    shadowElevation = 14.dp.toPx()
                }.background(Panel.Ink, PrintShape).padding(6.dp)) {
                    Sample(if (i == 0) "taxi" else "portrait", if (i == 0) "party-2003" else "clean",
                        Modifier.fillMaxWidth().aspectRatio(.78f))
                    Gap(12.dp)
                }
            }
        }
        val charm = Modifier.fillMaxSize(.38f).graphicsLayer {
            scaleX = if (body == 0) 1.95f else 1f
            scaleY = scaleX
            rotationY = 58f * tilt.value
            rotationZ = (if (body == 0) 0f else -11f) + tilt.value * 26f
            translationX = -size.width * .52f
            translationY = size.height * (.56f + .3f * (1 - enter.value))
            alpha = enter.value.coerceIn(0f, 1f)
        }
        val model = bodies[body]
        if (model == null) Image(painterResource(R.drawable.ic_fg), "S Z camera keychain", charm, contentScale = ContentScale.Fit)
        else CameraBody(model, charm.semantics { contentDescription = "Vintage camera" })
    }
}

/** Practise on a sample. The real exposure and focus are left on auto. */
@Composable
private fun PracticeFocus(scene: String, look: Look) {
    var point by remember { mutableStateOf(Offset(.5f, .5f)) }
    var ev by remember { mutableFloatStateOf(0f) }
    val ring = remember { Animatable(1f) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    fun aim(at: Offset) {
        point = at
        view.tick()
        scope.launch {
            ring.snapTo(1.55f)
            ring.animateTo(1f, spring(.66f, 490f))
        }
    }
    Box(Modifier.aspectRatio(.82f).fillMaxSize().padding(14.dp).clip(CardShape)
        .pointerInput(Unit) { detectTapGestures { aim(Offset(it.x / size.width, it.y / size.height)) } }
        .pointerInput(Unit) {
            detectVerticalDragGestures { change, dy ->
                change.consume()
                val next = (ev - dy / size.height * 4).coerceIn(-2f, 2f)
                if ((next * 3).roundToInt() != (ev * 3).roundToInt()) view.tick()
                ev = next
            }
        }.semantics {
            contentDescription = "Try focus and brightness"
            onClick { aim(Offset(.5f, .5f)); true }
            setProgress { ev = it.coerceIn(-2f, 2f); true }
            progressBarRangeInfo = ProgressBarRangeInfo(ev, -2f..2f)
        }) {
        Sample(scene, look.id, Modifier.fillMaxSize(), ev)
        Box(Modifier.align(Alignment.TopStart).padding(12.dp).background(Color.Black.copy(.68f), PillShape)
            .padding(horizontal = 11.dp, vertical = 7.dp)) {
            Text("EV  ${stops(ev)}", style = Type.Label)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Spacer(Modifier.fillMaxSize().graphicsLayer {
                val margin = 24.dp.toPx()
                val edge = (size.minDimension / 2 - margin).coerceAtLeast(0f)
                translationX = ((point.x - .5f) * size.width).coerceIn(-edge, edge)
                translationY = ((point.y - .5f) * size.height).coerceIn(-edge, edge)
                scaleX = ring.value
                scaleY = scaleX
            }.wrapContentSize().size(44.dp).border(1.5.dp, Color.White, PrintShape))
        }
    }
}
