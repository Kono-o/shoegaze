package app.shoegaze.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Everything done to a photo. The photo itself is never changed, so any part of
 * this can be edited later, including which film was loaded.
 */
data class Recipe(
    val look: String = "clean",
    val strength: Float = 1f,
    val vibes: Map<String, Float> = emptyMap(),
    /** Slider changes on top of the look. */
    val params: Map<String, List<Float>> = emptyMap(),
    val curves: Curves? = null,
    /** Crop, rotation, masks, date, grain seed: stays with this photo. */
    val photo: Map<String, List<Float>> = emptyMap(),
    /** Copy of a home-made look, so the photo survives that look being deleted. */
    val own: Look? = null,
    /** Id of an imported LUT, applied after the look. */
    val lut: String? = null,
    /** Brush strokes for painted areas. */
    val strokes: List<Stroke> = emptyList(),
) {
    fun with(p: Param, v: List<Float>) =
        if (p.photo) copy(photo = photo + (p.id to v)) else copy(params = params + (p.id to v))

    /** Swap the film. Slider changes belonged to the old look, so they go; the crop, masks and LUT stay. */
    fun load(l: Look) = copy(look = l.id, own = l.takeIf { it.mine }, curves = null, lut = l.lut ?: lut,
        params = if (l.lut != null) emptyMap() else params.filterKeys { it.startsWith("lut_") })
}

class Values(private val map: Map<String, FloatArray>, val curves: Curves, val lut: String? = null, val strokes: List<Stroke> = emptyList()) {
    operator fun get(id: String): FloatArray? = map[id]
    fun f(id: String) = map.getValue(id)[0]
    val ids get() = map.keys
    fun with(id: String, vararg v: Float) = Values(map + (id to v), curves, lut, strokes)
}

fun EngineData.lookOf(r: Recipe): Look = r.own?.takeIf { it.id == r.look } ?: look(r.look) ?: looks.first()

/** Mirrors lab/resolve.js. engine/fixtures/resolve.json keeps the two honest. */
fun EngineData.resolve(r: Recipe): Values {
    val look = lookOf(r)
    val out = LinkedHashMap<String, FloatArray>(params.size + 1)
    for (p in params) out[p.id] = (r.photo[p.id] ?: r.params[p.id] ?: look.params[p.id] ?: p.def).let { if (it.size == p.def.size) it else p.def }.toFloatArray()
    for (v in vibes) {
        val amount = r.vibes[v.id] ?: continue
        for ((id, k) in v.add) out.getValue(id)[0] += amount * k
    }
    for (p in params) if (p.scalar) out.getValue(p.id).let { it[0] = it[0].coerceIn(p.min, p.max) }
    out["strength"] = floatArrayOf(r.strength.coerceIn(0f, 1f))
    return Values(out, r.curves ?: look.curves ?: FLAT_CURVES, r.lut, r.strokes)
}

/** Fold a look plus every change made to it into one new look. */
fun EngineData.bake(r: Recipe, id: String, name: String): Look {
    val base = lookOf(r)
    val merged = LinkedHashMap(base.params)
    merged.putAll(r.params)
    for (v in vibes) {
        val amount = r.vibes[v.id] ?: continue
        if (amount == 0f) continue
        for ((pid, k) in v.add) {
            val p = byId.getValue(pid)
            merged[pid] = listOf(((merged[pid] ?: p.def)[0] + amount * k).coerceIn(p.min, p.max))
        }
    }
    return Look(id, name, "mine", base.box, base.ink, "Made from ${base.name}.", merged, r.curves ?: base.curves, r.lut)
}

fun lookFromJson(o: JsonObject): Look {
    val p = o["params"]!!.jsonObject
    return Look(
        id = o.str("id"), name = o.str("name"), cat = o.strOr("cat", "mine"),
        box = colour(o.arr("box")[0]), ink = colour(o.arr("box")[1]), blurb = o.strOr("blurb", ""),
        params = p.filterKeys { it != "curve" }.mapValues { it.value.floats() }, curves = p["curve"]?.curves(),
        lut = o["lut"]?.jsonPrimitive?.content,
    )
}

fun Look.toJson() = JsonObject(buildMap {
    put("id", JsonPrimitive(id)); put("name", JsonPrimitive(name)); put("cat", JsonPrimitive(cat))
    put("box", JsonArray(listOf(hex(box), hex(ink)))); put("blurb", JsonPrimitive(blurb))
    put("params", JsonObject(params.mapValues { it.value.json() } + (curves?.let { mapOf("curve" to it.json()) } ?: emptyMap())))
    lut?.let { put("lut", JsonPrimitive(it)) }
})

fun Recipe.toJson() = JsonObject(buildMap {
    put("v", JsonPrimitive(1)); put("look", JsonPrimitive(look)); put("strength", JsonPrimitive(strength))
    put("vibes", JsonObject(vibes.mapValues { JsonPrimitive(it.value) }))
    put("params", JsonObject(params.mapValues { it.value.json() }))
    put("photo", JsonObject(photo.mapValues { it.value.json() }))
    curves?.let { put("curve", it.json()) }
    own?.let { put("own", it.toJson()) }
    lut?.let { put("lut", JsonPrimitive(it)) }
    if (strokes.isNotEmpty()) put("strokes", JsonArray(strokes.map { s -> JsonObject(mapOf("area" to JsonPrimitive(s.area), "r" to JsonPrimitive(s.r), "erase" to JsonPrimitive(s.erase), "pts" to JsonArray(s.pts.map(::JsonPrimitive)), "flow" to JsonPrimitive(s.flow), "over" to JsonPrimitive(s.over), "soft" to JsonPrimitive(s.soft))) }))
})

fun recipeFromJson(o: JsonObject) = Recipe(
    look = o.strOr("look", "clean"), strength = o.num("strength", 1f),
    vibes = o["vibes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content.toFloat() } ?: emptyMap(),
    params = o["params"]?.jsonObject?.mapValues { it.value.floats() } ?: emptyMap(),
    photo = o["photo"]?.jsonObject?.mapValues { it.value.floats() } ?: emptyMap(),
    curves = o["curve"]?.curves(), own = o["own"]?.jsonObject?.let(::lookFromJson),
    lut = o["lut"]?.jsonPrimitive?.content,
    strokes = o.arr("strokes").map { it.jsonObject }.map { Stroke(it.num("area", 0f).toInt(), it.num("r", 0.05f), it["erase"]?.jsonPrimitive?.content == "true", it.arr("pts").floats(), it.num("flow", 1f), it["over"]?.jsonPrimitive?.content == "true", it.num("soft", 0.45f)) },
)

private fun colour(e: JsonElement) = (0xFF000000 or e.jsonPrimitive.content.removePrefix("#").toLong(16)).toInt()
private fun hex(c: Int) = JsonPrimitive("#%06X".format(c and 0xFFFFFF))
private fun List<Float>.json(): JsonElement =
    if (size == 1) JsonPrimitive(this[0]) else JsonArray(map(::JsonPrimitive))
private fun Curves.json() = JsonArray(map { c -> JsonArray(c.map { JsonArray(listOf(JsonPrimitive(it.x), JsonPrimitive(it.y))) }) })

/** A look as one line of text that can be pasted into any chat. An imported LUT is too big to fit and stays behind. */
object LookCode {
    private const val PREFIX = "SHOEGAZE1."
    private const val MAX_BYTES = 64 * 1024

    fun encode(look: Look): String {
        val d = Deflater(9, true).apply { setInput(look.copy(lut = null).toJson().toString().toByteArray()); finish() }
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    /** Finds a code anywhere in [text]. Returns null when there is none or it is damaged. */
    fun decode(text: String, data: EngineData, newId: String): Look? = runCatching {
        val body = Regex(Regex.escape(PREFIX) + "([A-Za-z0-9_-]+)").find(text)?.groupValues?.get(1) ?: return null
        val inf = Inflater(true).apply { setInput(Base64.getUrlDecoder().decode(body)) }
        val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) return null
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) return null // a stranger's code must not eat the phone's memory
        }
        inf.end()
        val l = lookFromJson(parse(out.toString("UTF-8")))
        // Keep only what this version knows, clamped to safe ranges.
        val safe = l.params.mapNotNull { (id, v) ->
            val p = data.byId[id] ?: return@mapNotNull null
            if (p.photo || v.size != p.def.size || v.any { !it.isFinite() }) return@mapNotNull null
            id to v.map { it.coerceIn(p.min.coerceAtLeast(-10f), p.max.coerceAtMost(10f)) }
        }.toMap()
        val curves = l.curves?.takeIf { c -> c.size == 4 && c.all { it.size in 2..16 } }
            ?.map { c -> c.map { Pt(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) } }
        l.copy(id = newId, cat = "mine", name = l.name.take(40).ifBlank { "Shared look" }, blurb = l.blurb.take(160), params = safe, curves = curves, lut = null)
    }.getOrNull()
}
