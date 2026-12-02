package io.github.artcraftandroid.capcraft.ui.designer

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/*
 * The photo designer's model: a design is a canvas of a fixed size in pixels with a background and
 * a stack of layers (text, image, shape), bottom first. Everything is immutable, so undo is a list of
 * earlier designs. Positions and sizes are in design pixels.
 */

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(16)

/** Where a layer sits: its centre, its scale and its rotation in degrees. */
data class Transform(val cx: Float, val cy: Float, val scale: Float = 1f, val rotation: Float = 0f)

enum class TextAlignX { Start, Center, End }

enum class ShapeKind { Rect, Circle, Triangle, Star, Heart, Hexagon, Diamond }

enum class FilterKind { None, Mono, Sepia, Warm, Cool, Vivid, Fade, Noir, Vintage }

/** How a layer mixes with what is under it. */
enum class BlendKind { Normal, Multiply, Screen, Overlay, Darken, Lighten, ColorDodge, ColorBurn, HardLight, SoftLight, Difference, Exclusion, Hue, Saturation, Color, Luminosity }

/** How a layer comes in (and, played backwards, goes out). The typewriters are for text only. */
enum class AnimIn { None, Fade, SlideUp, SlideDown, SlideRight, SlideLeft, Zoom, ZoomFade, Pop, Bounce, Rotate, Wipe, Typewriter, TypeWords }

/** What a layer keeps doing while it is shown. */
enum class AnimLoop { None, Pulse, Shake, Wiggle, Float, Flicker, Spin, Swing }

/**
 * A layer's animation in a video design: shown from [start] to [end] seconds (null: to the end),
 * coming in with [inType] over [inDur] seconds, going out with [outType] over [outDur], and doing
 * [loop] in between at [loopSpeed].
 */
data class Motion(
    val inType: AnimIn = AnimIn.None,
    val inDur: Float = 0.6f,
    val outType: AnimIn = AnimIn.None,
    val outDur: Float = 0.6f,
    val loop: AnimLoop = AnimLoop.None,
    val loopSpeed: Float = 1f,
    val start: Float = 0f,
    val end: Float? = null,
) {
    val active: Boolean
        get() = inType != AnimIn.None || outType != AnimIn.None || loop != AnimLoop.None || start > 0f || end != null
}

sealed class Layer {
    abstract val id: String
    abstract val t: Transform
    abstract val opacity: Float
    abstract val locked: Boolean
    abstract val hidden: Boolean
    abstract val motion: Motion
    abstract val blend: BlendKind

    abstract fun withBase(
        t: Transform = this.t,
        opacity: Float = this.opacity,
        locked: Boolean = this.locked,
        hidden: Boolean = this.hidden,
        motion: Motion = this.motion,
        blend: BlendKind = this.blend,
    ): Layer

    abstract fun withId(id: String): Layer
}

data class TextLayer(
    override val id: String,
    override val t: Transform,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val motion: Motion = Motion(),
    override val blend: BlendKind = BlendKind.Normal,
    val text: String,
    val fontId: String = "cairo",
    val bold: Boolean = false,
    /** Font size in design pixels, before the layer's scale. */
    val size: Float = 96f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val align: TextAlignX = TextAlignX.Center,
    /** The width the text wraps at, in design pixels. */
    val boxWidth: Float = 900f,
    /** In ems. */
    val letterSpacing: Float = 0f,
    /** A multiple of the font's line height. */
    val lineSpacing: Float = 1f,
    val strokeColor: Int = 0xFF000000.toInt(),
    /** A fraction of the font size; 0 for none. */
    val strokeWidth: Float = 0f,
    val shadow: Boolean = false,
    val shadowColor: Int = 0x99000000.toInt(),
    /** Blur and offset, as fractions of the font size. */
    val shadowBlur: Float = 0.12f,
    val shadowDistance: Float = 0.06f,
    val bg: Boolean = false,
    val bgColor: Int = 0xFF000000.toInt(),
    /** Padding and corner radius of the text's plate, as fractions of the font size. */
    val bgPadding: Float = 0.3f,
    val bgRadius: Float = 0.25f,
    /** -100 (bowl) … 100 (arch); 0 for straight text. */
    val curve: Float = 0f,
    /** A gradient from [color] to this, at [gradAngle] degrees; null for a plain colour. */
    val gradTo: Int? = null,
    val gradAngle: Float = 0f,
) : Layer() {
    override fun withBase(t: Transform, opacity: Float, locked: Boolean, hidden: Boolean, motion: Motion, blend: BlendKind): Layer =
        copy(t = t, opacity = opacity, locked = locked, hidden = hidden, motion = motion, blend = blend)
    override fun withId(id: String): Layer = copy(id = id)
}

data class ImageLayer(
    override val id: String,
    override val t: Transform,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val motion: Motion = Motion(),
    override val blend: BlendKind = BlendKind.Normal,
    /** A file in the design's folder. */
    val file: String,
    val w: Float,
    val h: Float,
    val filter: FilterKind = FilterKind.None,
    val filterAmount: Float = 1f,
    /** -1 … 1, 0 for unchanged. */
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    /** A fraction of the shorter side, 0 … 0.5. */
    val corner: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val borderColor: Int = 0xFFFFFFFF.toInt(),
    /** A fraction of the shorter side; 0 for none. */
    val borderWidth: Float = 0f,
    /**
     * A grey PNG in the design's folder covering the whole picture: white shows, black is cut away
     * (the background removal and the eraser write it). Null for none.
     */
    val mask: String? = null,
    /** A shape the picture is cut to, or null for its rectangle. */
    val shape: ShapeKind? = null,
    /**
     * The picture fills the w × h frame, cropped to cover it; [zoom] (1 … 4) crops further and
     * [panX], [panY] (-1 … 1) choose which part shows.
     */
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    /** 0 … 1. */
    val blur: Float = 0f,
    /** An imported look (a .cube file in the design's folder) and how strongly it shows, 0 … 1. */
    val lut: String? = null,
    val lutAmount: Float = 1f,
) : Layer() {
    override fun withBase(t: Transform, opacity: Float, locked: Boolean, hidden: Boolean, motion: Motion, blend: BlendKind): Layer =
        copy(t = t, opacity = opacity, locked = locked, hidden = hidden, motion = motion, blend = blend)
    override fun withId(id: String): Layer = copy(id = id)
}

data class ShapeLayer(
    override val id: String,
    override val t: Transform,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val motion: Motion = Motion(),
    override val blend: BlendKind = BlendKind.Normal,
    val kind: ShapeKind,
    val w: Float,
    val h: Float,
    val fill: Int = 0xFF3B82F6.toInt(),
    val fillOn: Boolean = true,
    val strokeColor: Int = 0xFFFFFFFF.toInt(),
    /** A fraction of the shorter side; 0 for none. */
    val strokeWidth: Float = 0f,
    /** Rectangles only: a fraction of the shorter side. */
    val corner: Float = 0f,
    /** A gradient from [fill] to this, at [gradAngle] degrees; null for a plain colour. */
    val gradTo: Int? = null,
    val gradAngle: Float = 90f,
) : Layer() {
    override fun withBase(t: Transform, opacity: Float, locked: Boolean, hidden: Boolean, motion: Motion, blend: BlendKind): Layer =
        copy(t = t, opacity = opacity, locked = locked, hidden = hidden, motion = motion, blend = blend)
    override fun withId(id: String): Layer = copy(id = id)
}

data class Background(
    val color: Int = 0xFFFFFFFF.toInt(),
    /** The gradient's second colour, or null for a plain colour. */
    val gradTo: Int? = null,
    /** Degrees; 90 runs top to bottom. */
    val gradAngle: Float = 90f,
    /** A picture filling the canvas (cropped to cover), a file in the design's folder. */
    val image: String? = null,
    val imageFilter: FilterKind = FilterKind.None,
    /** No background at all: exported as a transparent PNG. */
    val transparent: Boolean = false,
    /** A video filling the canvas (cropped to cover), a file in the design's folder. */
    val video: String? = null,
    /** The video's length and where in it the design starts, in seconds. */
    val videoLength: Float = 0f,
    val videoStart: Float = 0f,
    val muted: Boolean = false,
    /** An imported look for the background picture, and its strength. */
    val imageLut: String? = null,
    val imageLutAmount: Float = 1f,
)

data class Design(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val bg: Background = Background(),
    val layers: List<Layer> = emptyList(),
    val updated: Long = 0L,
    /** Seconds, for a video design without a background video. */
    val duration: Float = 5f,
) {
    /** How long the design plays: its background video's length from its start, or [duration]. */
    val length: Float
        get() = if (bg.video != null) (bg.videoLength - bg.videoStart).coerceIn(0.5f, MAX_VIDEO_SECONDS) else duration.coerceIn(0.5f, MAX_VIDEO_SECONDS)

    /** Whether the design moves: a background video or any animated layer. */
    val animated: Boolean
        get() = bg.video != null || layers.any { it.motion.active }

    fun layer(id: String?): Layer? = if (id == null) null else layers.firstOrNull { it.id == id }

    /** The design at another size: positions follow the canvas, sizes keep their proportions. */
    fun resized(w: Int, h: Int): Design {
        val sx = w / width.toFloat()
        val sy = h / height.toFloat()
        val s = minOf(sx, sy)
        return copy(
            width = w,
            height = h,
            layers = layers.map { it.withBase(t = it.t.copy(cx = it.t.cx * sx, cy = it.t.cy * sy, scale = it.t.scale * s)) },
        )
    }
}

const val MAX_VIDEO_SECONDS = 60f

data class DesignSummary(
    val id: String,
    val name: String,
    val width: Int,
    val height: Int,
    val updated: Long,
    val thumb: java.io.File,
)

data class SizePreset(val label: String, val w: Int, val h: Int)

val SIZE_PRESETS = listOf(
    SizePreset("منشور مربع", 1080, 1080),
    SizePreset("منشور طولي", 1080, 1350),
    SizePreset("قصة / ريلز", 1080, 1920),
    SizePreset("منشور عرضي", 1080, 566),
    SizePreset("يوتيوب", 1280, 720),
    SizePreset("غلاف فيسبوك", 1640, 624),
    SizePreset("رأس X", 1500, 500),
    SizePreset("A4", 2480, 3508),
    SizePreset("A5", 1748, 2480),
)

fun layerName(l: Layer): String = when (l) {
    is TextLayer -> l.text.replace('\n', ' ').trim().take(24).ifEmpty { "نص" }
    is ImageLayer -> "صورة"
    is ShapeLayer -> "شكل"
}

// ---------------------------------------------------------------------------------------------
// JSON

private fun JSONObject.f(key: String, def: Float) = optDouble(key, def.toDouble()).toFloat()

private inline fun <reified E : Enum<E>> JSONObject.enumOr(key: String, def: E): E =
    runCatching { enumValueOf<E>(getString(key)) }.getOrDefault(def)

private fun Transform.toJson() = JSONObject().apply {
    put("cx", cx.toDouble()); put("cy", cy.toDouble()); put("s", scale.toDouble()); put("r", rotation.toDouble())
}

private fun transformFrom(o: JSONObject?) = Transform(
    cx = o?.f("cx", 0f) ?: 0f,
    cy = o?.f("cy", 0f) ?: 0f,
    scale = o?.f("s", 1f) ?: 1f,
    rotation = o?.f("r", 0f) ?: 0f,
)

private fun Motion.toJson() = JSONObject().apply {
    put("in", inType.name); put("inDur", inDur.toDouble()); put("out", outType.name); put("outDur", outDur.toDouble())
    put("loop", loop.name); put("loopSpeed", loopSpeed.toDouble()); put("start", start.toDouble())
    end?.let { put("end", it.toDouble()) }
}

private fun motionFrom(o: JSONObject?): Motion {
    o ?: return Motion()
    return Motion(
        inType = o.enumOr("in", AnimIn.None),
        inDur = o.f("inDur", 0.6f),
        outType = o.enumOr("out", AnimIn.None),
        outDur = o.f("outDur", 0.6f),
        loop = o.enumOr("loop", AnimLoop.None),
        loopSpeed = o.f("loopSpeed", 1f),
        start = o.f("start", 0f),
        end = if (o.has("end")) o.f("end", 0f) else null,
    )
}

fun Layer.toJson(): JSONObject = JSONObject().apply {
    put("id", id); put("t", t.toJson()); put("opacity", opacity.toDouble()); put("locked", locked); put("hidden", hidden)
    if (motion.active) put("motion", motion.toJson())
    if (blend != BlendKind.Normal) put("blend", blend.name)
    when (val l = this@toJson) {
        is TextLayer -> {
            put("type", "text"); put("text", l.text); put("font", l.fontId); put("bold", l.bold)
            put("size", l.size.toDouble()); put("color", l.color); put("align", l.align.name)
            put("box", l.boxWidth.toDouble()); put("ls", l.letterSpacing.toDouble()); put("lh", l.lineSpacing.toDouble())
            put("strokeColor", l.strokeColor); put("strokeWidth", l.strokeWidth.toDouble())
            put("shadow", l.shadow); put("shadowColor", l.shadowColor)
            put("shadowBlur", l.shadowBlur.toDouble()); put("shadowDistance", l.shadowDistance.toDouble())
            put("bg", l.bg); put("bgColor", l.bgColor); put("bgPadding", l.bgPadding.toDouble()); put("bgRadius", l.bgRadius.toDouble())
            put("curve", l.curve.toDouble())
            l.gradTo?.let { put("gradTo", it) }
            put("gradAngle", l.gradAngle.toDouble())
        }
        is ImageLayer -> {
            put("type", "image"); put("file", l.file); put("w", l.w.toDouble()); put("h", l.h.toDouble())
            put("filter", l.filter.name); put("filterAmount", l.filterAmount.toDouble())
            put("brightness", l.brightness.toDouble()); put("contrast", l.contrast.toDouble()); put("saturation", l.saturation.toDouble())
            put("corner", l.corner.toDouble()); put("flipH", l.flipH); put("flipV", l.flipV)
            put("borderColor", l.borderColor); put("borderWidth", l.borderWidth.toDouble())
            l.mask?.let { put("mask", it) }
            l.shape?.let { put("shape", it.name) }
            put("zoom", l.zoom.toDouble()); put("panX", l.panX.toDouble()); put("panY", l.panY.toDouble())
            put("blur", l.blur.toDouble())
            l.lut?.let { put("lut", it) }
            put("lutAmount", l.lutAmount.toDouble())
        }
        is ShapeLayer -> {
            put("type", "shape"); put("kind", l.kind.name); put("w", l.w.toDouble()); put("h", l.h.toDouble())
            put("fill", l.fill); put("fillOn", l.fillOn); put("strokeColor", l.strokeColor)
            put("strokeWidth", l.strokeWidth.toDouble()); put("corner", l.corner.toDouble())
            l.gradTo?.let { put("gradTo", it) }
            put("gradAngle", l.gradAngle.toDouble())
        }
    }
}

fun layerFrom(o: JSONObject): Layer? {
    val id = o.optString("id").ifEmpty { newId() }
    val t = transformFrom(o.optJSONObject("t"))
    val opacity = o.f("opacity", 1f)
    val locked = o.optBoolean("locked")
    val hidden = o.optBoolean("hidden")
    val motion = motionFrom(o.optJSONObject("motion"))
    val blend = o.enumOr("blend", BlendKind.Normal)
    val gradTo = if (o.has("gradTo")) o.optInt("gradTo") else null
    return when (o.optString("type")) {
        "text" -> TextLayer(
            id, t, opacity, locked, hidden, motion, blend,
            text = o.optString("text"),
            fontId = o.optString("font", "cairo"),
            bold = o.optBoolean("bold"),
            size = o.f("size", 96f),
            color = o.optInt("color", 0xFFFFFFFF.toInt()),
            align = o.enumOr("align", TextAlignX.Center),
            boxWidth = o.f("box", 900f),
            letterSpacing = o.f("ls", 0f),
            lineSpacing = o.f("lh", 1f),
            strokeColor = o.optInt("strokeColor", 0xFF000000.toInt()),
            strokeWidth = o.f("strokeWidth", 0f),
            shadow = o.optBoolean("shadow"),
            shadowColor = o.optInt("shadowColor", 0x99000000.toInt()),
            shadowBlur = o.f("shadowBlur", 0.12f),
            shadowDistance = o.f("shadowDistance", 0.06f),
            bg = o.optBoolean("bg"),
            bgColor = o.optInt("bgColor", 0xFF000000.toInt()),
            bgPadding = o.f("bgPadding", 0.3f),
            bgRadius = o.f("bgRadius", 0.25f),
            curve = o.f("curve", 0f),
            gradTo = gradTo,
            gradAngle = o.f("gradAngle", 0f),
        )
        "image" -> ImageLayer(
            id, t, opacity, locked, hidden, motion, blend,
            file = o.optString("file"),
            w = o.f("w", 100f),
            h = o.f("h", 100f),
            filter = o.enumOr("filter", FilterKind.None),
            filterAmount = o.f("filterAmount", 1f),
            brightness = o.f("brightness", 0f),
            contrast = o.f("contrast", 0f),
            saturation = o.f("saturation", 0f),
            corner = o.f("corner", 0f),
            flipH = o.optBoolean("flipH"),
            flipV = o.optBoolean("flipV"),
            borderColor = o.optInt("borderColor", 0xFFFFFFFF.toInt()),
            borderWidth = o.f("borderWidth", 0f),
            mask = o.optString("mask").ifEmpty { null },
            shape = if (o.has("shape")) runCatching { ShapeKind.valueOf(o.getString("shape")) }.getOrNull() else null,
            zoom = o.f("zoom", 1f),
            panX = o.f("panX", 0f),
            panY = o.f("panY", 0f),
            blur = o.f("blur", 0f),
            lut = o.optString("lut").ifEmpty { null },
            lutAmount = o.f("lutAmount", 1f),
        )
        "shape" -> ShapeLayer(
            id, t, opacity, locked, hidden, motion, blend,
            kind = o.enumOr("kind", ShapeKind.Rect),
            w = o.f("w", 100f),
            h = o.f("h", 100f),
            fill = o.optInt("fill", 0xFF3B82F6.toInt()),
            fillOn = o.optBoolean("fillOn", true),
            strokeColor = o.optInt("strokeColor", 0xFFFFFFFF.toInt()),
            strokeWidth = o.f("strokeWidth", 0f),
            corner = o.f("corner", 0f),
            gradTo = gradTo,
            gradAngle = o.f("gradAngle", 90f),
        )
        else -> null
    }
}

fun Background.toJson(): JSONObject = JSONObject().apply {
    put("color", color)
    gradTo?.let { put("gradTo", it) }
    put("gradAngle", gradAngle.toDouble())
    image?.let { put("image", it) }
    put("imageFilter", imageFilter.name)
    put("transparent", transparent)
    video?.let { put("video", it) }
    put("videoLength", videoLength.toDouble()); put("videoStart", videoStart.toDouble()); put("muted", muted)
    imageLut?.let { put("imageLut", it) }
    put("imageLutAmount", imageLutAmount.toDouble())
}

fun backgroundFrom(o: JSONObject?): Background {
    o ?: return Background()
    return Background(
        color = o.optInt("color", 0xFFFFFFFF.toInt()),
        gradTo = if (o.has("gradTo")) o.optInt("gradTo") else null,
        gradAngle = o.f("gradAngle", 90f),
        image = o.optString("image").ifEmpty { null },
        imageFilter = o.enumOr("imageFilter", FilterKind.None),
        transparent = o.optBoolean("transparent"),
        video = o.optString("video").ifEmpty { null },
        videoLength = o.f("videoLength", 0f),
        videoStart = o.f("videoStart", 0f),
        muted = o.optBoolean("muted"),
        imageLut = o.optString("imageLut").ifEmpty { null },
        imageLutAmount = o.f("imageLutAmount", 1f),
    )
}

fun Design.toJson(): JSONObject = JSONObject().apply {
    put("v", 1)
    put("id", id); put("name", name); put("width", width); put("height", height); put("updated", updated)
    put("duration", duration.toDouble())
    put("bg", bg.toJson())
    put("layers", JSONArray().apply { layers.forEach { put(it.toJson()) } })
}

fun designFrom(o: JSONObject): Design {
    val arr = o.optJSONArray("layers") ?: JSONArray()
    val layers = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::layerFrom) }
    return Design(
        id = o.getString("id"),
        name = o.optString("name", "تصميم"),
        width = o.optInt("width", 1080).coerceAtLeast(16),
        height = o.optInt("height", 1080).coerceAtLeast(16),
        bg = backgroundFrom(o.optJSONObject("bg")),
        layers = layers,
        updated = o.optLong("updated"),
        duration = o.f("duration", 5f),
    )
}
