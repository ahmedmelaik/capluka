package io.github.artcraftandroid.capcraft.ui.designer

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * Colour looks as 3D lookup tables, with no Android in them (so they can be tested anywhere):
 * reading and writing .cube files, running a table over pixels, and turning a Lightroom preset
 * (.xmp, .lrtemplate, or the XMP inside a .dng) into a table by working its sliders out at every
 * point of the table.
 */

/**
 * A 3D lookup table: [size]³ output colours (0 … 1), red changing fastest, then green, then blue,
 * as .cube files lay them out. Inputs run from [domainMin] to [domainMax] on each channel.
 */
class Lut(
    val size: Int,
    val data: FloatArray,
    val title: String = "",
    val domainMin: FloatArray = floatArrayOf(0f, 0f, 0f),
    val domainMax: FloatArray = floatArrayOf(1f, 1f, 1f),
) {
    init {
        require(size in 2..256) { "LUT size $size" }
        require(data.size == size * size * size * 3) { "LUT data ${data.size} for size $size" }
    }
}

object LutMath {
    /** The size tables made from presets get: the usual for .cube files, fine for smooth looks. */
    const val PRESET_SIZE = 33

    // -----------------------------------------------------------------------------------------
    // .cube

    fun parseCube(text: String): Lut {
        var title = ""
        var size3 = 0
        var size1 = 0
        val dmin = floatArrayOf(0f, 0f, 0f)
        val dmax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>(35937 * 3)
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val first = line[0]
            if (first.isLetter()) {
                val parts = line.split(Regex("\\s+"))
                when (parts[0].uppercase()) {
                    "TITLE" -> title = line.substringAfter(' ').trim().trim('"')
                    "LUT_3D_SIZE" -> size3 = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    "LUT_1D_SIZE" -> size1 = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    "DOMAIN_MIN" -> for (i in 0..2) parts.getOrNull(i + 1)?.toFloatOrNull()?.let { dmin[i] = it }
                    "DOMAIN_MAX" -> for (i in 0..2) parts.getOrNull(i + 1)?.toFloatOrNull()?.let { dmax[i] = it }
                    "LUT_3D_INPUT_RANGE", "LUT_1D_INPUT_RANGE" -> {
                        val a = parts.getOrNull(1)?.toFloatOrNull()
                        val b = parts.getOrNull(2)?.toFloatOrNull()
                        if (a != null && b != null) for (i in 0..2) { dmin[i] = a; dmax[i] = b }
                    }
                }
                continue
            }
            for (p in line.split(Regex("[\\s,]+"))) p.toFloatOrNull()?.let(values::add)
        }
        if (size3 > 0) {
            require(values.size >= size3 * size3 * size3 * 3) { "ملف LUT ناقص" }
            return Lut(size3, FloatArray(size3 * size3 * size3 * 3) { values[it] }, title, dmin, dmax)
        }
        require(size1 > 1 && values.size >= size1 * 3) { "ملف LUT غير مدعوم" }
        // a 1D table: a curve per channel, made into a 3D table
        val n = PRESET_SIZE
        fun curve(ch: Int, x: Float): Float {
            val t = ((x - dmin[ch]) / (dmax[ch] - dmin[ch])).coerceIn(0f, 1f) * (size1 - 1)
            val i = floor(t).toInt().coerceAtMost(size1 - 2)
            val f = t - i
            return values[i * 3 + ch] * (1 - f) + values[(i + 1) * 3 + ch] * f
        }
        val data = FloatArray(n * n * n * 3)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            val o = ((b * n + g) * n + r) * 3
            data[o] = curve(0, r / (n - 1f))
            data[o + 1] = curve(1, g / (n - 1f))
            data[o + 2] = curve(2, b / (n - 1f))
        }
        return Lut(n, data, title)
    }

    fun writeCube(lut: Lut): String {
        val sb = StringBuilder(lut.data.size * 9 + 100)
        sb.append("# Capluka\n")
        if (lut.title.isNotBlank()) sb.append("TITLE \"").append(lut.title.replace('"', '\'')).append("\"\n")
        sb.append("LUT_3D_SIZE ").append(lut.size).append('\n')
        sb.append("DOMAIN_MIN ${lut.domainMin[0]} ${lut.domainMin[1]} ${lut.domainMin[2]}\n")
        sb.append("DOMAIN_MAX ${lut.domainMax[0]} ${lut.domainMax[1]} ${lut.domainMax[2]}\n")
        var i = 0
        while (i < lut.data.size) {
            sb.append(fmt(lut.data[i])).append(' ').append(fmt(lut.data[i + 1])).append(' ').append(fmt(lut.data[i + 2])).append('\n')
            i += 3
        }
        return sb.toString()
    }

    private fun fmt(v: Float): String {
        val r = (v.coerceIn(-4f, 4f) * 1_000_000).roundToInt() / 1_000_000.0
        return r.toString()
    }

    // -----------------------------------------------------------------------------------------
    // Running a table

    /**
     * [lut] over ARGB [pixels] (straight alpha) in place, rows [from] until [to] of a [width]-wide
     * picture, by trilinear interpolation. Alpha is kept.
     */
    fun apply(lut: Lut, pixels: IntArray, width: Int, from: Int, to: Int) {
        val n = lut.size
        val n1 = n - 1
        val d = lut.data
        // where each 8-bit value falls in the table, per channel
        val idx = Array(3) { IntArray(256) }
        val frac = Array(3) { FloatArray(256) }
        for (c in 0..2) {
            val lo = lut.domainMin[c]
            val span = (lut.domainMax[c] - lo).takeIf { abs(it) > 1e-6f } ?: 1f
            for (v in 0..255) {
                val t = (((v / 255f) - lo) / span).coerceIn(0f, 1f) * n1
                val i = floor(t).toInt().coerceAtMost(n1 - 1).coerceAtLeast(0)
                idx[c][v] = i
                frac[c][v] = t - i
            }
        }
        val ir = idx[0]; val ig = idx[1]; val ib = idx[2]
        val fr = frac[0]; val fg = frac[1]; val fb = frac[2]
        val sg = n * 3
        val sb = n * n * 3
        for (p in from * width until to * width) {
            val c = pixels[p]
            val a = c ushr 24
            if (a == 0) continue
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val x = fr[r]; val y = fg[g]; val z = fb[b]
            val o000 = ib[b] * sb + ig[g] * sg + ir[r] * 3
            val o100 = o000 + 3
            val o010 = o000 + sg
            val o110 = o010 + 3
            val o001 = o000 + sb
            val o101 = o001 + 3
            val o011 = o001 + sg
            val o111 = o011 + 3
            val w000 = (1 - x) * (1 - y) * (1 - z)
            val w100 = x * (1 - y) * (1 - z)
            val w010 = (1 - x) * y * (1 - z)
            val w110 = x * y * (1 - z)
            val w001 = (1 - x) * (1 - y) * z
            val w101 = x * (1 - y) * z
            val w011 = (1 - x) * y * z
            val w111 = x * y * z
            var out = a shl 24
            for (ch in 0..2) {
                val v = d[o000 + ch] * w000 + d[o100 + ch] * w100 + d[o010 + ch] * w010 + d[o110 + ch] * w110 +
                    d[o001 + ch] * w001 + d[o101 + ch] * w101 + d[o011 + ch] * w011 + d[o111 + ch] * w111
                val q = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
                out = out or (q shl (16 - ch * 8))
            }
            pixels[p] = out
        }
    }

    // -----------------------------------------------------------------------------------------
    // Lightroom presets

    /** A preset's sliders by their Camera Raw names, and its point curves (0 … 255 pairs). */
    class Preset(val name: String, val values: Map<String, Float>, val curves: Map<String, List<Pair<Float, Float>>>)

    private val ATTR = Regex("crs:([A-Za-z0-9]+)\\s*=\\s*\"([^\"]*)\"")
    private val ELEM = Regex("<crs:([A-Za-z0-9]+)>([^<]*)</crs:\\1>")
    private val CURVE = Regex("<crs:(ToneCurvePV2012(?:Red|Green|Blue)?|ToneCurve(?:Red|Green|Blue)?)>\\s*<rdf:Seq>(.*?)</rdf:Seq>", RegexOption.DOT_MATCHES_ALL)
    private val LI = Regex("<rdf:li>\\s*(-?[\\d.]+)\\s*,\\s*(-?[\\d.]+)\\s*</rdf:li>")
    private val NAME_ALT = Regex("<crs:Name>\\s*<rdf:Alt>\\s*<rdf:li[^>]*>([^<]*)</rdf:li>", RegexOption.DOT_MATCHES_ALL)

    /** An Adobe XMP preset, or the XMP packet out of a DNG or any file carrying one. */
    fun parseXmp(text: String, fallbackName: String): Preset {
        val values = HashMap<String, Float>()
        for (m in ATTR.findAll(text)) number(m.groupValues[2])?.let { values[m.groupValues[1]] = it }
        for (m in ELEM.findAll(text)) number(m.groupValues[2])?.let { values[m.groupValues[1]] = it }
        val curves = HashMap<String, List<Pair<Float, Float>>>()
        for (m in CURVE.findAll(text)) {
            val pts = LI.findAll(m.groupValues[2]).mapNotNull { li ->
                val x = li.groupValues[1].toFloatOrNull()
                val y = li.groupValues[2].toFloatOrNull()
                if (x != null && y != null) x to y else null
            }.toList()
            if (pts.size >= 2) curves[m.groupValues[1]] = pts
        }
        require(values.isNotEmpty() || curves.isNotEmpty()) { "لا توجد إعدادات Lightroom في هذا الملف" }
        val name = NAME_ALT.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            ?: Regex("crs:Name\\s*=\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
            ?: fallbackName
        return Preset(name, values, curves)
    }

    /** The XMP packet in a file's bytes (a DNG preset carries one), as text. */
    fun xmpIn(bytes: ByteArray): String? {
        val s = String(bytes, Charsets.ISO_8859_1)
        val a = s.indexOf("<x:xmpmeta")
        if (a < 0) return null
        val b = s.indexOf("</x:xmpmeta>", a)
        if (b < 0) return null
        return String(bytes, a, b + 12 - a, Charsets.UTF_8)
    }

    /** An old Lightroom .lrtemplate: a Lua table of settings. */
    fun parseLrTemplate(text: String, fallbackName: String): Preset {
        val settings = text.substringAfter("settings", text)
        val values = HashMap<String, Float>()
        for (m in Regex("([A-Za-z][A-Za-z0-9]*)\\s*=\\s*(-?[\\d.]+)\\s*,").findAll(settings)) {
            m.groupValues[2].toFloatOrNull()?.let { values[m.groupValues[1]] = it }
        }
        val curves = HashMap<String, List<Pair<Float, Float>>>()
        for (m in Regex("(ToneCurvePV2012(?:Red|Green|Blue)?|ToneCurve(?:Red|Green|Blue)?)\\s*=\\s*\\{([^}]*)\\}").findAll(settings)) {
            val nums = Regex("-?[\\d.]+").findAll(m.groupValues[2]).mapNotNull { it.value.toFloatOrNull() }.toList()
            val pts = nums.chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
            if (pts.size >= 2) curves[m.groupValues[1]] = pts
        }
        require(values.isNotEmpty() || curves.isNotEmpty()) { "لا توجد إعدادات في هذا القالب" }
        val name = Regex("title\\s*=\\s*(?:ZSTR\\s*)?\\(?\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1) ?: fallbackName
        return Preset(name, values, curves)
    }

    private fun number(s: String): Float? = s.trim().removePrefix("+").toFloatOrNull()

    /** The preset worked out at every point of a [PRESET_SIZE]³ table. */
    fun presetToLut(p: Preset): Lut {
        val look = PresetLook(p)
        val n = PRESET_SIZE
        val data = FloatArray(n * n * n * 3)
        val rgb = FloatArray(3)
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            rgb[0] = r / (n - 1f); rgb[1] = g / (n - 1f); rgb[2] = b / (n - 1f)
            look.apply(rgb)
            val o = ((b * n + g) * n + r) * 3
            data[o] = rgb[0]; data[o + 1] = rgb[1]; data[o + 2] = rgb[2]
        }
        return Lut(n, data, p.name)
    }

    /**
     * Lightroom's sliders approximated on one colour: white balance, exposure, tone (highlights,
     * shadows, whites, blacks, parametric regions, contrast), the point curves, HSL by colour band,
     * vibrance and saturation, then split toning / colour grading. Not Camera Raw itself: what a
     * preset does to an image's colours, close enough to carry its look (effects that depend on
     * where a pixel is, such as clarity, texture, vignette and grain, are not colour, and are left out).
     */
    private class PresetLook(private val p: Preset) {
        private fun v(vararg keys: String): Float {
            for (k in keys) p.values[k]?.let { return it }
            return 0f
        }

        private val temp: Float
        private val tint: Float
        private val exposure = v("Exposure2012", "Exposure")
        private val contrast = v("Contrast2012", "Contrast") / 100f
        private val highlights = v("Highlights2012", "HighlightRecovery") / 100f
        private val shadows = v("Shadows2012", "FillLight") / 100f
        private val whites = v("Whites2012") / 100f
        private val blacks = v("Blacks2012", "Shadows") / 100f
        private val pShadows = v("ParametricShadows") / 100f
        private val pDarks = v("ParametricDarks") / 100f
        private val pLights = v("ParametricLights") / 100f
        private val pHighlights = v("ParametricHighlights") / 100f
        private val split1 = (p.values["ParametricShadowSplit"] ?: 25f) / 100f
        private val split2 = (p.values["ParametricMidtoneSplit"] ?: 50f) / 100f
        private val split3 = (p.values["ParametricHighlightSplit"] ?: 75f) / 100f
        private val saturation = v("Saturation") / 100f
        private val vibrance = v("Vibrance") / 100f
        private val curve = Curve.of(p.curves["ToneCurvePV2012"] ?: p.curves["ToneCurve"])
        private val curveR = Curve.of(p.curves["ToneCurvePV2012Red"] ?: p.curves["ToneCurveRed"])
        private val curveG = Curve.of(p.curves["ToneCurvePV2012Green"] ?: p.curves["ToneCurveGreen"])
        private val curveB = Curve.of(p.curves["ToneCurvePV2012Blue"] ?: p.curves["ToneCurveBlue"])
        private val bands = listOf("Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta")
        private val centers = floatArrayOf(0f, 30f, 60f, 120f, 180f, 240f, 270f, 300f)
        private val hueAdj = FloatArray(8) { v("HueAdjustment" + bands[it]) / 100f }
        private val satAdj = FloatArray(8) { v("SaturationAdjustment" + bands[it]) / 100f }
        private val lumAdj = FloatArray(8) { v("LuminanceAdjustment" + bands[it]) / 100f }
        private val hsl = hueAdj.any { it != 0f } || satAdj.any { it != 0f } || lumAdj.any { it != 0f }
        // split toning, and colour grading (which replaced it), as tints for regions of brightness
        private val shadowTint = tintOf(v("SplitToningShadowHue", "ColorGradeShadowHue"), v("SplitToningShadowSaturation", "ColorGradeShadowSat"))
        private val highlightTint = tintOf(v("SplitToningHighlightHue", "ColorGradeHighlightHue"), v("SplitToningHighlightSaturation", "ColorGradeHighlightSat"))
        private val midTint = tintOf(v("ColorGradeMidtoneHue"), v("ColorGradeMidtoneSat"))
        private val globalTint = tintOf(v("ColorGradeGlobalHue"), v("ColorGradeGlobalSat"))
        private val balance = v("SplitToningBalance", "ColorGradeBlending").let { if (p.values.containsKey("ColorGradeBlending")) 0f else it / 100f }
        private val shadowLum = v("ColorGradeShadowLum") / 100f
        private val midLum = v("ColorGradeMidtoneLum") / 100f
        private val highlightLum = v("ColorGradeHighlightLum") / 100f

        init {
            // a raw preset's white balance is in kelvin; a JPEG one's is a -100 … 100 step
            val kelvin = p.values["Temperature"]
            temp = when {
                p.values.containsKey("IncrementalTemperature") -> v("IncrementalTemperature") / 100f
                kelvin != null && kelvin > 1000f -> ((kelvin - 5500f) / 3000f).coerceIn(-1f, 1f)
                else -> 0f
            }
            val t = p.values["IncrementalTint"] ?: p.values["Tint"]
            tint = ((t ?: 0f) / (if (p.values.containsKey("IncrementalTint")) 100f else 150f)).coerceIn(-1f, 1f)
        }

        /** A tint as an offset from grey: [sat] 0 … 100 of [hue] degrees. */
        private fun tintOf(hue: Float, sat: Float): FloatArray? {
            if (sat <= 0f) return null
            val c = FloatArray(3)
            hslToRgb(hue, 1f, 0.5f, c)
            val k = sat / 100f * 0.22f
            return floatArrayOf((c[0] - 0.5f) * k, (c[1] - 0.5f) * k, (c[2] - 0.5f) * k)
        }

        private val tmp = FloatArray(3)

        fun apply(c: FloatArray) {
            var r = c[0]; var g = c[1]; var b = c[2]
            // white balance
            if (temp != 0f) { r *= 1f + 0.2f * temp; b *= 1f - 0.2f * temp }
            if (tint != 0f) { g *= 1f - 0.12f * tint; r *= 1f + 0.03f * tint; b *= 1f + 0.03f * tint }
            // exposure, in linear light
            if (exposure != 0f) {
                val k = 2f.pow(exposure)
                r = toSrgb(toLinear(r) * k); g = toSrgb(toLinear(g) * k); b = toSrgb(toLinear(b) * k)
            }
            // tone: brightness by region, then contrast, carried to the colour as a ratio
            val l0 = luma(r, g, b)
            var l = l0
            l += highlights * 0.22f * smooth(0.45f, 1f, l0)
            l += shadows * 0.22f * (1f - smooth(0f, 0.55f, l0))
            l += whites * 0.14f * smooth(0.7f, 1f, l0)
            l += blacks * 0.14f * (1f - smooth(0f, 0.3f, l0))
            l += pShadows * 0.16f * band(l0, 0f, split1)
            l += pDarks * 0.16f * band(l0, split1, split2)
            l += pLights * 0.16f * band(l0, split2, split3)
            l += pHighlights * 0.16f * band(l0, split3, 1f)
            if (contrast != 0f) l += contrast * (l - 0.5f) * 4f * l.coerceIn(0f, 1f) * (1f - l.coerceIn(0f, 1f)) * 0.5f
            l = l.coerceIn(0f, 1f)
            if (l != l0) {
                if (l0 > 0.004f) {
                    val k = l / l0
                    r *= k; g *= k; b *= k
                } else {
                    r += l - l0; g += l - l0; b += l - l0
                }
            }
            r = r.coerceIn(0f, 1f); g = g.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)
            // point curves
            curve?.let { r = it.at(r); g = it.at(g); b = it.at(b) }
            curveR?.let { r = it.at(r) }
            curveG?.let { g = it.at(g) }
            curveB?.let { b = it.at(b) }
            // colour: HSL bands, vibrance, saturation
            if (hsl || saturation != 0f || vibrance != 0f) {
                rgbToHsl(r, g, b, tmp)
                var h = tmp[0]; var s = tmp[1]; var li = tmp[2]
                if (hsl && s > 0.001f) {
                    var dh = 0f; var ds = 0f; var dl = 0f
                    bandWeights(h) { i, w -> dh += w * hueAdj[i]; ds += w * satAdj[i]; dl += w * lumAdj[i] }
                    h += dh * 30f
                    li += dl * 0.25f * s
                    s *= 1f + ds
                }
                if (vibrance != 0f) s *= 1f + vibrance * (1f - s) * 0.9f
                if (saturation != 0f) s *= 1f + saturation
                hslToRgb(h, s.coerceIn(0f, 1f), li.coerceIn(0f, 1f), tmp)
                r = tmp[0]; g = tmp[1]; b = tmp[2]
            }
            // grading: tints and brightness for shadows, midtones and highlights
            val lg = luma(r, g, b)
            val ws = (1f - smooth(0f, 0.6f + balance * 0.3f, lg)).coerceIn(0f, 1f)
            val wh = smooth(0.4f + balance * 0.3f, 1f, lg)
            val wm = (1f - ws - wh).coerceAtLeast(0f)
            shadowTint?.let { r += it[0] * ws; g += it[1] * ws; b += it[2] * ws }
            highlightTint?.let { r += it[0] * wh; g += it[1] * wh; b += it[2] * wh }
            midTint?.let { r += it[0] * wm; g += it[1] * wm; b += it[2] * wm }
            globalTint?.let { r += it[0]; g += it[1]; b += it[2] }
            val dl = shadowLum * 0.15f * ws + midLum * 0.15f * wm + highlightLum * 0.15f * wh
            if (dl != 0f) { r += dl; g += dl; b += dl }
            c[0] = r.coerceIn(0f, 1f); c[1] = g.coerceIn(0f, 1f); c[2] = b.coerceIn(0f, 1f)
        }

        /** Shares a hue between the two colour bands either side of it. */
        private inline fun bandWeights(h: Float, add: (Int, Float) -> Unit) {
            val hue = ((h % 360f) + 360f) % 360f
            for (i in 0 until 8) {
                val a = centers[i]
                val bNext = if (i == 7) 360f else centers[i + 1]
                if (hue >= a && hue < bNext) {
                    val t = (hue - a) / (bNext - a)
                    add(i, 1f - t)
                    add(if (i == 7) 0 else i + 1, t)
                    return
                }
            }
        }
    }

    /** A Lightroom point curve (0 … 255 both ways), smooth and never turning back. */
    private class Curve(private val xs: FloatArray, private val ys: FloatArray, private val m: FloatArray) {
        fun at(v: Float): Float {
            val x = v * 255f
            if (x <= xs[0]) return ys[0] / 255f
            if (x >= xs.last()) return ys.last() / 255f
            var i = 0
            while (i < xs.size - 2 && x > xs[i + 1]) i++
            val h = xs[i + 1] - xs[i]
            val t = (x - xs[i]) / h
            val t2 = t * t
            val t3 = t2 * t
            val y = (2 * t3 - 3 * t2 + 1) * ys[i] + (t3 - 2 * t2 + t) * h * m[i] + (-2 * t3 + 3 * t2) * ys[i + 1] + (t3 - t2) * h * m[i + 1]
            return (y / 255f).coerceIn(0f, 1f)
        }

        companion object {
            /** Null for none, or for the straight line that does nothing. */
            fun of(points: List<Pair<Float, Float>>?): Curve? {
                val pts = points?.sortedBy { it.first }?.distinctBy { it.first } ?: return null
                if (pts.size < 2) return null
                if (pts.all { abs(it.first - it.second) < 0.5f }) return null
                val n = pts.size
                val xs = FloatArray(n) { pts[it].first }
                val ys = FloatArray(n) { pts[it].second }
                // Fritsch–Carlson slopes
                val d = FloatArray(n - 1) { (ys[it + 1] - ys[it]) / max(xs[it + 1] - xs[it], 1e-3f) }
                val m = FloatArray(n)
                m[0] = d[0]
                m[n - 1] = d[n - 2]
                for (i in 1 until n - 1) m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f
                for (i in 0 until n - 1) {
                    if (d[i] == 0f) { m[i] = 0f; m[i + 1] = 0f; continue }
                    val a = m[i] / d[i]
                    val b = m[i + 1] / d[i]
                    val s = a * a + b * b
                    if (s > 9f) {
                        val t = 3f / kotlin.math.sqrt(s)
                        m[i] = t * a * d[i]
                        m[i + 1] = t * b * d[i]
                    }
                }
                return Curve(xs, ys, m)
            }
        }
    }

    // -----------------------------------------------------------------------------------------
    // Colour helpers

    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }
    /** 1 in the middle of [a, b], falling to 0 at its ends. */
    private fun band(x: Float, a: Float, b: Float): Float {
        if (x < a || x > b || b <= a) return 0f
        val t = (x - a) / (b - a)
        return 1f - abs(2f * t - 1f)
    }
    private fun toLinear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    private fun toSrgb(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
    }

    fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        if (mx - mn < 1e-6f) { out[0] = 0f; out[1] = 0f; out[2] = l; return }
        val d = mx - mn
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } * 60f
        out[0] = h; out[1] = s; out[2] = l
    }

    fun hslToRgb(h: Float, s: Float, l: Float, out: FloatArray) {
        if (s <= 0f) { out[0] = l; out[1] = l; out[2] = l; return }
        val hue = (((h % 360f) + 360f) % 360f) / 360f
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        fun ch(t0: Float): Float {
            var t = t0
            if (t < 0) t += 1f
            if (t > 1) t -= 1f
            return when {
                t < 1f / 6 -> p + (q - p) * 6 * t
                t < 1f / 2 -> q
                t < 2f / 3 -> p + (q - p) * (2f / 3 - t) * 6
                else -> p
            }
        }
        out[0] = ch(hue + 1f / 3); out[1] = ch(hue); out[2] = ch(hue - 1f / 3)
    }
}
