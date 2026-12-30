package app.shoegaze.engine

/** Shared by live mixing and selective sync. Geometry and local work never cross photos. */
enum class GradePart(val label: String) {
    Light("Light"), Colour("Colour"), Curves("Curves"), Detail("Detail"), Grain("Grain"),
    Film("Film stock"), Print("Darkroom"), Glow("Glow"), Sensor("Digicam"), Lens("Lens"),
    Focus("Focus"), Filters("Filters"), Effects("Effects"), Lut("LUT"), Strength("Strength");

    companion object {
        val all = entries.toSet()
        // Imported LUTs and global strength are independent of the stock being auditioned.
        val creative = all - Lut - Strength
    }
}

internal fun Param.gradePart(): GradePart? {
    if (photo) return null
    return when {
        id.startsWith("grain") -> GradePart.Grain
        id.startsWith("lut_") -> GradePart.Lut
        id.startsWith("f_") -> GradePart.Film
        id.startsWith("s_") -> GradePart.Sensor
        id == "h_color" -> GradePart.Glow
        id.startsWith("duo_") -> GradePart.Filters
        id == "date_color" -> GradePart.Effects
        id == "curve_type" -> GradePart.Curves
        else -> when (group) {
            "light" -> GradePart.Light
            "colour", null -> GradePart.Colour
            "detail" -> GradePart.Detail
            "film" -> GradePart.Film
            "darkroom" -> GradePart.Print
            "glow" -> GradePart.Glow
            "digicam" -> GradePart.Sensor
            "lens" -> GradePart.Lens
            "focus" -> GradePart.Focus
            "filters" -> GradePart.Filters
            "effects" -> GradePart.Effects
            else -> null
        }
    }
}

/** Resolve moods once at each endpoint. Every preview is computed from the same two grades. */
class GradeMix(data: EngineData, private val base: Recipe, private val donor: Recipe) {
    private val a = data.resolve(base)
    private val b = data.resolve(donor)
    private val stock = data.lookOf(base)
    private val controls = data.params.mapNotNull { p -> p.gradePart()?.let { p to it } }
    private val curves by lazy {
        a.curves.zip(b.curves).map { (left, right) ->
            val l = CurveSampler(left)
            val r = CurveSampler(right)
            // Keep authored knots when possible, within the portable preset limit.
            val xs = (left + right).map { it.x }.distinct().sorted()
            val points = if (xs.size <= 16) xs else List(16) { it / 15f }
            points.map { Triple(it, l(it), r(it)) }
        }
    }

    fun preview(parts: Set<GradePart>, amount: Float = 1f): Recipe {
        val t = amount.coerceIn(0f, 1f)
        if (t == 0f || parts.isEmpty()) return base
        if (parts == GradePart.all && t == 1f) return donor.copy(photo = base.photo, strokes = base.strokes)
        fun blend(x: Float, y: Float) = if (t == 1f) y else x + (y - x) * t
        val params = buildMap {
            for ((p, part) in controls) {
                val left = a[p.id]!!
                val right = b[p.id]!!
                val discrete = p.id == "f_mode" || p.type == "choice" || p.type == "switch" || part == GradePart.Lut
                val values = when {
                    part !in parts || left.contentEquals(right) -> left.toList()
                    discrete -> if (t >= .5f) right.toList() else left.toList()
                    else -> List(left.size) { blend(left[it], right[it]) }
                }
                if (values != (stock.params[p.id] ?: p.def)) put(p.id, values)
            }
        }
        val curve = when {
            GradePart.Curves !in parts || a.curves == b.curves -> a.curves
            t == 1f -> b.curves
            else -> curves.map { channel -> channel.map { (x, y, z) -> Pt(x, blend(y, z)) } }
        }
        return base.copy(params = params, vibes = emptyMap(),
            curves = curve.takeUnless { it == (stock.curves ?: FLAT_CURVES) },
            lut = if (GradePart.Lut in parts && t >= .5f) donor.lut else base.lut,
            strength = if (GradePart.Strength in parts) blend(base.strength, donor.strength) else base.strength)
    }
}
