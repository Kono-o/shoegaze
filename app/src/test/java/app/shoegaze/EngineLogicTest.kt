package app.shoegaze

import app.shoegaze.data.Photos
import app.shoegaze.data.Roll
import app.shoegaze.data.stampDigits
import app.shoegaze.engine.*
import app.shoegaze.ui.Edit
import app.shoegaze.ui.Geometry
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Calendar

val engineDir = File(System.getProperty("shoegaze.root")!!, "engine")
val testData by lazy { EngineData.load { File(engineDir, it).readText() } }

class EngineLogicTest {
    private val data = testData

    @Test fun portablePacks() {
        val input = data.looks.map { it.copy(lut = "local-only") }
        val text = LookPack.encode(input)
        assertFalse(text.contains("local-only"))
        val decoded = LookPack.decode(text, data)!!
        assertEquals(input.map { it.name }, decoded.map { it.name })
        assertEquals(input.map { it.params }, decoded.map { it.params })
        assertEquals(input.size, decoded.map { it.id }.distinct().size)
        assertTrue(decoded.all { it.mine && it.lut == null })
        assertNull(LookPack.decode(text.replaceFirst("shoegaze.looks", "other"), data))
        assertNull(LookPack.decode(text.replaceFirst("[", "[{},"), data))
    }

    @Test fun selectiveGradeTransfer() {
        val first = Recipe("shoegaze", strength = .65f, vibes = mapOf(data.vibes.first().id to .4f),
            photo = mapOf("rot90" to listOf(1f)), lut = "private")
        val second = Recipe("party-2003", params = mapOf("grain" to listOf(.95f), "exposure" to listOf(.4f)))
        val mix = GradeMix(data, first, second)
        assertEquals(first, mix.preview(GradePart.all, 0f))
        assertEquals(second.copy(photo = first.photo), mix.preview(GradePart.all))
        val a = data.resolve(first)
        val b = data.resolve(second)
        for (part in GradePart.entries) {
            val result = mix.preview(setOf(part))
            val values = data.resolve(result)
            for (p in data.params) {
                if (!p.photo) assertNotNull(p.id, p.gradePart())
                val expected = if (p.gradePart() == part) b else a
                assertArrayEquals("$part / ${p.id}", expected[p.id]!!, values[p.id]!!, 1e-5f)
            }
            assertEquals(first.photo, result.photo)
            assertEquals(if (part == GradePart.Lut) null else "private", result.lut)
        }
        val midpoint = data.resolve(mix.preview(setOf(GradePart.Grain), .5f))
        assertEquals((a.f("grain") + b.f("grain")) / 2, midpoint.f("grain"), .0001f)
    }

    @Test fun mixedLookRoundTrip() {
        val first = Recipe("shoegaze")
        val second = Recipe("neon-800t", curves = List(4) { listOf(Pt(0f, .15f), Pt(.6f, .75f), Pt(1f, 1f)) })
        val mixed = GradeMix(data, first, second).preview(GradePart.creative, .35f)
        val file = LookCode.file(data.bake(mixed, "shared", "Blue hour"))
        val imported = Recipe().load(LookCode.decode(file, data, "my-1")!!)
        val a = data.resolve(mixed)
        val b = data.resolve(imported)
        assertEquals(a.curves, b.curves)
        for (id in a.ids) assertArrayEquals(id, a[id]!!, b[id]!!, .0001f)
    }

    @Test fun presetFileAndCodeMatch() {
        for (look in data.looks) {
            val mix = look.copy(mix = .63f)
            val parsed = LookCode.decode(LookCode.file(mix), data, "my-1")!!
            assertEquals(look.id, parsed, LookCode.decode(LookCode.encode(mix), data, "my-1"))
            assertEquals(look.era, parsed.era)
            assertEquals(.63f, Recipe().load(parsed).strength, 0f)
            assertEquals(look.id, look.params, parsed.params)
        }
    }

    @Test fun `resolves recipes exactly like the browser lab`() {
        val cases = parse(File(engineDir, "fixtures/resolve.json").readText())
        for (c in cases["resolve"]!!.jsonArray) {
            val o = c.jsonObject["recipe"]!!.jsonObject; val want = c.jsonObject["values"]!!.jsonObject
            val got = data.resolve(recipeFromJson(o))
            for ((k, v) in want) if (k != "curve") assertArrayEquals("${o["look"]} $k", v.floats().toFloatArray(), got[k], 1e-4f)
            assertEquals(want.keys - "curve", got.ids)
        }
        val curves = cases["curves"]!!.jsonObject
        assertArrayEquals(curves["baked"]!!.floats().toFloatArray(), bakeCurves(curves["points"]!!.curves()), 1e-4f)
    }

    private val busy = Recipe("neon-800t", 0.7f, mapOf("dream" to 0.5f), mapOf("exposure" to listOf(0.3f), "grade" to List(9) { 0.1f }),
        FLAT_CURVES.toMutableList().apply { this[0] = listOf(Pt(0f, 0.1f), Pt(0.5f, 0.6f), Pt(1f, 1f)) }, mapOf("crop" to listOf(0.1f, 0.2f, 0.5f, 0.6f)))

    @Test fun `recipes survive being saved`() {
        assertEquals(busy, recipeFromJson(parse(busy.toJson().toString())))
        val mine = data.bake(busy, "my-1", "Night bus")
        val r = Recipe().load(mine); assertEquals(r, recipeFromJson(parse(r.toJson().toString())))
    }

    @Test fun `a baked look renders the same as the edits it came from`() {
        val a = data.resolve(busy.copy(photo = emptyMap())); val b = data.resolve(Recipe(strength = 0.7f).load(data.bake(busy, "my-1", "x")))
        for (id in a.ids) assertArrayEquals(id, a[id], b[id], 1e-5f)
        assertEquals(a.curves, b.curves)
    }

    @Test fun `look codes round trip through a chat message`() {
        val look = data.bake(busy, "x", "Night bus"); val got = LookCode.decode("try this!!\n${LookCode.encode(look)}\nxx", data, "my-9")!!
        assertEquals("Night bus", got.name); assertEquals("my-9", got.id); assertEquals(look.curves, got.curves)
        for ((k, v) in look.params) assertArrayEquals(k, v.toFloatArray(), got.params[k]!!.toFloatArray(), 1e-5f)
    }

    @Test fun `bad look codes are refused, unknown and wild values are dropped`() {
        assertNull(LookCode.decode("hello", data, "a")); assertNull(LookCode.decode("SHOEGAZE1.AAAA", data, "a"))
        val code = LookCode.encode(data.looks[1]); assertNull(LookCode.decode(code.dropLast(20), data, "a"))
        val odd = data.looks[1].copy(params = mapOf("grain" to listOf(99f), "nope" to listOf(1f), "crop" to listOf(0f, 0f, 0f, 0f), "f_gamma" to listOf(1f)))
        assertEquals(mapOf("grain" to listOf(1f)), LookCode.decode(LookCode.encode(odd), data, "a")!!.params)
        assertNull("must not unpack a bomb", LookCode.decode(LookCode.encode(data.looks[1].copy(blurb = "a".repeat(500_000))), data, "a"))
    }

    @Test fun `loading another film keeps the crop and drops the old film's slider changes`() {
        val r = busy.load(data.look("postcard-100")!!)
        assertEquals(busy.photo, r.photo); assertTrue(r.params.isEmpty()); assertNull(r.curves); assertEquals(busy.vibes, r.vibes)
    }

    @Test fun `four turns or two mirrors change nothing`() {
        val mask = List(160) { 0f }.toMutableList().apply { listOf(1f, .2f, .1f, .3f, .6f).forEachIndexed { i, v -> this[i] = v }; listOf(2f, .7f, .4f, .2f, .1f).forEachIndexed { i, v -> this[Geometry.STRIDE + i] = v } }
        val r = Recipe(photo = mapOf("crop" to listOf(.1f, .2f, .5f, .6f), "rot90" to listOf(0f), "flip" to listOf(0f), "straighten" to listOf(3f), "lean_v" to listOf(.2f), "lean_h" to listOf(-.3f), "mask" to mask))
        fun same(a: Recipe, b: Recipe) = a.photo.forEach { (k, v) -> assertArrayEquals(k, v.toFloatArray(), b.photo[k]!!.toFloatArray(), 1e-5f) }
        same(r, (1..4).fold(r) { a, _ -> Geometry.turn(a) }); same(r, Geometry.mirror(Geometry.mirror(r)))
        assertArrayEquals(floatArrayOf(.2f, .1f, .6f, .5f), Geometry.turn(r).photo["crop"]!!.toFloatArray(), 1e-5f)
    }

    @Test fun `crop drags stay inside the picture and hold a locked shape`() {
        var c = Geometry.FULL
        repeat(50) { i -> c = Geometry.drag(c, i % 5 - 1, if (i % 2 == 0) 0.3f else -0.17f, if (i % 3 == 0) -0.4f else 0.2f, 0.8f)
            val (l, t, w, h) = c; assertTrue("$c", l >= -1e-4 && t >= -1e-4 && l + w <= 1.0001f && t + h <= 1.0001f && w > 0 && h > 0)
            if (i > 5) assertEquals(0.8f, w / h, 1e-3f) }
    }

    @Test fun `camera shapes fit upright and sideways photos`() {
        fun aspect(a: Float, w: Int, h: Int) = Photos.cropFor(a, w, h).let { it[2] * w / (it[3] * h) }
        assertEquals(9f / 16, aspect(9f / 16, 3000, 4000), 1e-3f); assertEquals(16f / 9, aspect(9f / 16, 4000, 3000), 1e-3f); assertEquals(1f, aspect(1f, 3000, 4000), 1e-3f)
    }

    @Test fun `one drag is one undo`() {
        val e = Edit(data, Recipe(), 1.5f); for (i in 1..9) e.put("exposure", listOf(i / 10f)); e.keep(); e.put("temp", listOf(.5f)); e.keep()
        e.undo(); assertEquals(.9f, e.list("exposure")[0]); assertEquals(0f, e.list("temp")[0]); e.undo(); assertEquals(Recipe(), e.recipe); assertFalse(e.canUndo)
        e.redo(); assertEquals(.9f, e.list("exposure")[0]); e.step(Recipe("clean", .5f)); assertFalse(e.canRedo)
    }

    @Test fun `a damaged recipe costs the edits, not the photo`() {
        val root = Files.createTempDirectory("roll").toFile(); val roll = Roll(root); roll.open()
        for (id in listOf("a", "b")) { File(roll.dir(id), "original.jpg").writeText("x"); roll.add(id, busy, 1000) }
        File(root, "a/recipe.json").writeText("{oops"); val again = Roll(root).also { it.open() }
        assertEquals(listOf("b", "a"), again.shots.value.map { it.id }); assertEquals(busy, again.find("b")!!.recipe); assertEquals(Recipe(), again.find("a")!!.recipe); assertEquals(1000L, again.find("a")!!.takenAt)
        again.delete("b"); assertFalse(File(root, "b").exists()); root.deleteRecursively()
    }

    @Test fun `date stamp spells the day the photo was taken`() {
        val t = Calendar.getInstance().apply { set(2004, 6, 18, 12, 0) }.timeInMillis
        assertEquals(listOf(10f, 0f, 4f, 0f, 7f, 1f, 8f, -1f), stampDigits(t))
    }

    private fun cube(n: Int, f: (Float, Float, Float) -> List<Float>) = buildString {
        append("TITLE \"x\"\n# note\nLUT_3D_SIZE $n\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1 1\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) append(f(r / (n - 1f), g / (n - 1f), b / (n - 1f)).joinToString(" ", postfix = "\n"))
    }

    @Test fun `cube files load red first and broken ones are refused`() {
        val l = parseCube(cube(3) { r, g, b -> listOf(r, g, b) }.reader().buffered())
        assertEquals(3, l.size); assertArrayEquals(floatArrayOf(.5f, 0f, 0f), l.rgb.copyOfRange(3, 6), 0f)
        for (bad in listOf("", "LUT_1D_SIZE 4\n0 0 0", "LUT_3D_SIZE 900", "LUT_3D_SIZE 2\n0 0 0", "0 0 0\nLUT_3D_SIZE 2", "LUT_3D_SIZE 2\nDOMAIN_MAX 4 4 4", cube(2) { _, _, _ -> listOf(Float.NaN, 0f, 0f) }, cube(2) { _, _, _ -> listOf(0f, 0f) }))
            assertThrows(bad.take(30), CubeError::class.java) { parseCube(bad.reader().buffered()) }
    }

    @Test fun `imported LUTs are stored, reloaded and deleted, and ids cannot escape the folder`() {
        val root = Files.createTempDirectory("luts").toFile(); val box = app.shoegaze.data.LutBox(root).also { it.open() }
        val info = box.import(cube(4) { r, g, b -> listOf(1 - r, g, b * .5f) }.byteInputStream(), "Teal Night.cube"); assertEquals("Teal Night", info.name)
        val again = app.shoegaze.data.LutBox(root).also { it.open() }; assertEquals(listOf(info), again.all.value)
        val l = again.load(info.id)!!; assertEquals(4, l.size); assertEquals(1f, l.rgb[0]); assertEquals(.5f, l.rgb.last(), 1e-6f)
        assertNull(again.load("../${root.name}/${info.id}")); again.remove(info.id); assertNull(again.load(info.id)); root.deleteRecursively()
    }

    @Test fun `a LUT stays on through a film change, travels in my looks, and is left out of codes`() {
        val r = busy.copy(lut = "lut-1", params = busy.params + ("lut_amount" to listOf(.4f)))
        assertEquals(r, recipeFromJson(parse(r.toJson().toString())))
        val next = r.load(data.look("postcard-100")!!); assertEquals("lut-1", next.lut); assertEquals(mapOf("lut_amount" to listOf(.4f)), next.params)
        val mine = data.bake(r, "my-1", "x"); val used = Recipe().load(mine); assertEquals("lut-1", used.lut); assertEquals(.4f, data.resolve(used).f("lut_amount"))
        assertNull(LookCode.decode(LookCode.encode(mine), data, "my-2")!!.lut)
    }

    @Test fun `auto correct fixes a cast and lifts a dark photo, and leaves a good one nearly alone`() {
        fun ramp(f: (Int) -> Triple<Int, Int, Int>) = IntArray(256) { val (r, g, b) = f(it); (255 shl 24) or (r shl 16) or (g shl 8) or b }
        val warm = autoCorrect(ramp { Triple(it, (it * .92f).toInt(), (it * .75f).toInt()) }); assertTrue("$warm", warm.getValue("temp") < -.15f)
        val dark = autoCorrect(ramp { Triple(it / 4, it / 4, it / 4) }); assertTrue("$dark", dark.getValue("exposure") > .5f); assertNull(dark["temp"])
        val fine = autoCorrect(ramp { Triple(it, it, it) }); assertTrue("$fine", fine.values.all { kotlin.math.abs(it) < .25f })
        for (m in listOf(warm, dark, fine)) for (id in m.keys) assertNotNull(id, data.byId[id])
    }
}
