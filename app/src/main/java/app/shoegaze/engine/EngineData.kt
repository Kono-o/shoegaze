package app.shoegaze.engine

import android.content.res.AssetManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class Pt(val x: Float, val y: Float)

/** Master, red, green, blue. */
typealias Curves = List<List<Pt>>

val FLAT_CURVES: Curves = List(4) { listOf(Pt(0f, 0f), Pt(1f, 1f)) }

data class Param(
    val id: String, val group: String?, val label: String, val min: Float, val max: Float,
    val def: List<Float>, val type: String, val options: List<String>, val unit: String?,
    val hidden: Boolean, val photo: Boolean, val filmOnly: Boolean, val digicamOnly: Boolean,
) {
    val scalar get() = def.size == 1
}

data class Look(
    val id: String, val name: String, val cat: String, val box: Int, val ink: Int, val blurb: String,
    val params: Map<String, List<Float>>, val curves: Curves? = null, val lut: String? = null,
    val era: String = "Today", val mix: Float = 1f,
) {
    val mine get() = id.startsWith("my-")
}

data class Vibe(val id: String, val label: String, val lo: String, val hi: String, val add: Map<String, Float>)

data class Pass(
    val id: String, val shader: String, val inputs: List<String>, val short: Int, val sensor: Boolean,
    val framed: Boolean, val whenOn: List<String>, val whenAny: List<String>, val set: Map<String, List<Float>>, val bind: Map<String, String>,
)

/** What a gauge of film changes: grain, glow, sharpness and how steady it runs. */
data class Gauge(val label: String, val set: Map<String, Float>)

class EngineData(
    val params: List<Param>, val groups: List<Pair<String, String>>, val frames: List<List<Float>>,
    val vibes: List<Vibe>, val categories: List<Pair<String, String>>, val looks: List<Look>,
    val passes: List<Pass>, val shaders: Map<String, String>, val gauges: List<Gauge>,
) {
    val byId = params.associateBy { it.id }
    private val looksById = looks.associateBy { it.id }
    fun look(id: String) = looksById[id]

    companion object {
        fun load(assets: AssetManager) = load { assets.open(it).bufferedReader().use { r -> r.readText() } }

        fun load(read: (String) -> String): EngineData {
            val p = parse(read("params.json"))
            val l = parse(read("looks.json"))
            val passes = parse(read("pipeline.json")).arr("passes").map { it.jsonObject.toPass() }
            return EngineData(
                params = p.arr("params").mapNotNull { it.jsonObject.toParam() },
                groups = p.arr("groups").map { it.jsonObject.str("id") to it.jsonObject.str("label") },
                frames = p.arr("frames").map { it.floats() },
                vibes = parse(read("vibes.json")).arr("vibes").map { v ->
                    val o = v.jsonObject
                    Vibe(o.str("id"), o.str("label"), o.str("lo"), o.str("hi"),
                        o["add"]!!.jsonObject.mapValues { it.value.jsonPrimitive.float })
                },
                categories = l.arr("categories").map { it.jsonObject.str("id") to it.jsonObject.str("label") },
                looks = l.arr("looks").map { lookFromJson(it.jsonObject) },
                passes = passes,
                shaders = (passes.map { it.shader } + listOf("common", "peek", "present")).distinct()
                    .associateWith { read("shaders/$it.glsl") },
                gauges = p.arr("gauges").map { g -> Gauge(g.jsonObject.str("label"), g.jsonObject["set"]!!.jsonObject.mapValues { it.value.jsonPrimitive.float }) },
            )
        }
    }
}

internal fun parse(s: String) = Json.parseToJsonElement(s).jsonObject
internal fun JsonObject.arr(k: String) = this[k]?.jsonArray ?: JsonArray(emptyList())
internal fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content
internal fun JsonObject.strOr(k: String, d: String) = this[k]?.jsonPrimitive?.content ?: d
internal fun JsonObject.num(k: String, d: Float) = this[k]?.jsonPrimitive?.float ?: d
private fun JsonObject.flag(k: String) = this[k]?.jsonPrimitive?.booleanOrNull ?: false

internal fun JsonElement.floats(): List<Float> =
    if (this is JsonPrimitive) listOf(float) else jsonArray.map { it.jsonPrimitive.float }

internal fun JsonElement.curves(): Curves =
    jsonArray.map { c -> c.jsonArray.map { Pt(it.jsonArray[0].jsonPrimitive.float, it.jsonArray[1].jsonPrimitive.float) } }

private fun JsonObject.toParam(): Param? {
    if (strOr("type", "") == "curve") return null // curves travel separately, see Recipe
    return Param(
        id = str("id"), group = this["group"]?.jsonPrimitive?.content, label = strOr("label", str("id")),
        min = num("min", Float.NEGATIVE_INFINITY), max = num("max", Float.POSITIVE_INFINITY),
        def = this["def"]!!.floats(), type = strOr("type", "slider"),
        options = arr("options").map { it.jsonPrimitive.content }, unit = this["unit"]?.jsonPrimitive?.content,
        hidden = flag("hidden"), photo = flag("photo"), filmOnly = flag("film"), digicamOnly = flag("digi"),
    )
}

private fun JsonObject.toPass() = Pass(
    id = str("id"), shader = str("shader"), inputs = arr("in").map { it.jsonPrimitive.content },
    short = this["short"]?.jsonPrimitive?.int ?: 0, sensor = flag("sensor"), framed = flag("framed"),
    whenOn = arr("when").map { it.jsonPrimitive.content }, whenAny = arr("whenAny").map { it.jsonPrimitive.content },
    set = this["set"]?.jsonObject?.mapValues { it.value.floats() } ?: emptyMap(),
    bind = this["bind"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap(),
)
