package app.shoegaze.engine

import kotlinx.serialization.json.*
import java.util.UUID

/** A portable collection never references device-local IDs or LUT files. */
object LookPack {
    const val LIMIT = 256
    const val BYTES = 4 * 1024 * 1024
    private const val KIND = "shoegaze.looks"

    fun encode(looks: List<Look>): String {
        require(looks.size in 1..LIMIT)
        return buildJsonObject {
            put("v", 1)
            put("kind", KIND)
            put("looks", JsonArray(looks.map { it.copy(id = "shared", cat = "mine", lut = null).toJson() }))
        }.toString().also { require(it.toByteArray().size <= BYTES) }
    }

    fun decode(text: String, data: EngineData): List<Look>? = runCatching {
        require(text.length <= BYTES && text.toByteArray().size <= BYTES)
        val pack = parse(text)
        require(pack.str("kind") == KIND && pack["v"]?.jsonPrimitive?.int == 1)
        val items = pack.arr("looks")
        require(items.size in 1..LIMIT)
        val batch = UUID.randomUUID()
        items.mapIndexed { i, item ->
            val json = item.toString()
            require(json.toByteArray().size <= 131072)
            requireNotNull(LookCode.decode(json, data, "my-$batch-$i"))
        }
    }.getOrNull()
}
