package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Photo video templates: the user picks photos and gets a finished video. Every picture in the
 * video is one of theirs: the sharp framed photos in front, and the blurred photos scattered behind
 * and passing in front of the camera. The first template, «ألبوم الذكريات», is a slideshow of
 * framed prints on a table: one, two or three prints a scene with a handwritten caption, a camera
 * that drifts over each scene and whips to the next with a flash of light, a title at the start and
 * an end title.
 *
 * Everything is drawn with android.graphics on a software canvas, so the preview and the exported
 * video are the same drawing.
 */

/** One of the user's photos: its copy in the cache, its shape as shown, and a small picture of it. */
class PvPhoto(val file: File, val aspect: Float, val thumb: Bitmap)

enum class PvRatio(val label: String, val w: Int, val h: Int) {
    Wide("16:9", 1920, 1080),
    Tall("9:16", 1080, 1920),
    Square("1:1", 1080, 1080),
}

/** A music file chosen for the video. */
class PvMusic(val uri: Uri, val name: String)

/** Everything the user chose; the video is drawn from this alone. */
data class PvProject(
    val photos: List<PvPhoto>,
    val style: PvStyle = PvStyles.Memories,
    val ratio: PvRatio = PvRatio.Wide,
    val title: String = "ذكرياتنا",
    val subtitle: String = "أجمل اللحظات",
    val endTitle: String = "ذكريات لا تُنسى",
    /** One caption a scene, in scene order; missing ones fall back to the style's. */
    val captions: List<String> = emptyList(),
    /** The titles' and captions' font; empty for the style's own. */
    val font: String = "",
    val music: PvMusic? = null,
) {
    val scenes: List<List<Int>> by lazy { PhotoVideo.plan(photos.map { it.aspect }, ratio, style.maxGroup) }

    val fontId: String get() = font.ifEmpty { style.font }

    fun caption(scene: Int): String = captions.getOrNull(scene) ?: style.caption(scene)
}

object PhotoVideo {
    const val INTRO = 4f
    const val OUTRO = 3.6f
    const val TRANS = 0.8f
    const val MAX_PHOTOS = 60

    /** Seconds a scene with [count] prints stays on screen (without the move to the next). */
    fun hold(count: Int) = 3.0f + 0.6f * count

    /**
     * Groups the photos into scenes, in order. A photo whose shape runs across the frame's (a
     * portrait photo in a wide video) shares its scene with the ones after it of the same shape,
     * two at a time and now and then three (never more than [maxGroup]); any other photo gets a
     * scene to itself.
     */
    fun plan(aspects: List<Float>, ratio: PvRatio, maxGroup: Int = 3): List<List<Int>> {
        fun groups(a: Float) = when (ratio) {
            PvRatio.Wide, PvRatio.Square -> a < 0.92f
            PvRatio.Tall -> a > 1.08f
        }
        val out = ArrayList<List<Int>>()
        var i = 0
        while (i < aspects.size) {
            val run = min(maxGroup, (i until aspects.size).takeWhile { groups(aspects[it]) }.size)
            val take = when {
                run >= 3 && out.size % 3 == 2 -> 3
                run >= 2 -> 2
                else -> 1
            }
            out.add((i until i + take).toList())
            i += take
        }
        return out
    }

    /** Copies the photo at [uri] into [dir] and reads its shape. */
    fun import(context: Context, dir: File, uri: Uri): PvPhoto {
        dir.mkdirs()
        val out = File(dir, "pv_${System.nanoTime()}.img")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
            input.use { i -> FileOutputStream(out).use { o -> i.copyTo(o, 1 shl 16) } }
            val thumb = decode(out, 320)
            return PvPhoto(out, thumb.width / thumb.height.toFloat(), thumb)
        } catch (e: Throwable) {
            out.delete()
            throw e
        }
    }

    /** The photo turned the way it is shown, its longest side at most [maxSide], drawable on a software canvas. */
    fun decode(file: File, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = max(w, h)
            if (longest > maxSide) {
                val f = maxSide / longest.toFloat()
                dec.setTargetSize(max(1, (w * f).roundToInt()), max(1, (h * f).roundToInt()))
            }
        }

    fun easeInOut(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return if (t < 0.5f) 4f * t * t * t else 1f - ((-2f * t + 2f).let { it * it * it }) / 2f
    }

    fun easeOut(x: Float): Float {
        val t = 1f - x.coerceIn(0f, 1f)
        return 1f - t * t * t
    }

    fun clamp01(x: Float) = x.coerceIn(0f, 1f)
}

/** When each scene arrives and leaves, and the length of the whole video. */
class PvTimeline(scenes: List<List<Int>>) {
    /** The time the camera settles on scene k. */
    val arrive: FloatArray
    /** The time the camera starts leaving scene k. */
    val leave: FloatArray
    val total: Float

    init {
        val n = scenes.size
        arrive = FloatArray(n)
        leave = FloatArray(n)
        var t = PhotoVideo.INTRO
        for (k in 0 until n) {
            arrive[k] = t
            leave[k] = t + PhotoVideo.hold(scenes[k].size)
            t = leave[k] + PhotoVideo.TRANS
        }
        total = if (n == 0) PhotoVideo.INTRO + PhotoVideo.OUTRO else leave[n - 1] + PhotoVideo.OUTRO
    }
}

/**
 * The pictures the drawing needs at one output size: small blurred prints of every photo (always
 * in memory), and the sharp photos (decoded when a scene needs them, a few kept).
 */
class PvAssets(private val context: Context, private val project: PvProject, outW: Int, outH: Int, preview: Boolean) {
    private val focusMax = if (preview) 560 else (max(outW, outH) * 0.8f).roundToInt().coerceIn(640, 2048)
    private val focus = object : LinkedHashMap<Int, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean = size > 8
    }

    /** Each photo as a small framed print with room around it, blurred; drawn large it is out of focus. */
    val blurred: List<Bitmap> = project.photos.map { blurredPrint(it.thumb) }

    /** A soft dark shadow to stretch under a print. */
    val shadow: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).drawRect(14f, 14f, 50f, 50f, Paint().apply { color = Color.BLACK })
        boxBlur(b, 6, 3)
    }

    /** Fine film grain, tiled over the frame. */
    val grain: Bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also { b ->
        val r = Random(7)
        val px = IntArray(160 * 160) {
            val v = r.nextInt(256)
            Color.argb(r.nextInt(22), v, v, v)
        }
        b.setPixels(px, 0, 160, 0, 0, 160, 160)
    }

    val captionFace: Typeface = Fonts.typeface(context, project.fontId, project.style.captionBold)
    val titleFace: Typeface = Fonts.typeface(context, project.fontId, project.style.titleBold)
    val bodyFace: Typeface = Fonts.typeface(context, "tajawal", false)

    /** The sharp photo [i]. */
    @Synchronized
    fun photo(i: Int): Bitmap = focus[i] ?: runCatching { PhotoVideo.decode(project.photos[i].file, focusMax) }
        .getOrElse { project.photos[i].thumb }
        .also { focus[i] = it }

    private fun blurredPrint(thumb: Bitmap): Bitmap {
        val a = thumb.width / thumb.height.toFloat()
        val cw = if (a >= 1f) 120f else 120f * a
        val ch = if (a >= 1f) 120f / a else 120f
        val pad = 26f
        val b = Bitmap.createBitmap((cw + pad * 2).roundToInt(), (ch + pad * 2).roundToInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val style = project.style
        val border = if (style.border > 0f) min(cw, ch) * max(0.035f, style.border * 1.4f) else 0f
        if (border > 0f) c.drawRect(pad, pad, pad + cw, pad + ch, Paint().apply { color = style.paper })
        c.drawBitmap(thumb, null, RectF(pad + border, pad + border, pad + cw - border, pad + ch - border), Paint(Paint.FILTER_BITMAP_FLAG))
        boxBlur(b, style.tableBlur, style.tableBlurPasses)
        return b
    }

    companion object {
        /** Blurs [b] in place: [passes] box blurs of [radius], with the colours weighted by their alpha. */
        fun boxBlur(b: Bitmap, radius: Int, passes: Int) {
            val w = b.width
            val h = b.height
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            val ch = Array(4) { FloatArray(w * h) }
            for (i in px.indices) {
                val c = px[i]
                val al = (c ushr 24) / 255f
                ch[0][i] = al
                ch[1][i] = ((c shr 16) and 0xFF) * al
                ch[2][i] = ((c shr 8) and 0xFF) * al
                ch[3][i] = (c and 0xFF) * al
            }
            val tmp = FloatArray(max(w, h))
            repeat(passes) {
                for (plane in ch) {
                    for (y in 0 until h) blurLine(plane, y * w, 1, w, radius, tmp)
                    for (x in 0 until w) blurLine(plane, x, w, h, radius, tmp)
                }
            }
            for (i in px.indices) {
                val al = ch[0][i]
                px[i] = if (al <= 0.001f) 0 else Color.argb(
                    (al * 255f).roundToInt().coerceIn(0, 255),
                    (ch[1][i] / al).roundToInt().coerceIn(0, 255),
                    (ch[2][i] / al).roundToInt().coerceIn(0, 255),
                    (ch[3][i] / al).roundToInt().coerceIn(0, 255),
                )
            }
            b.setPixels(px, 0, w, 0, 0, w, h)
        }

        private fun blurLine(p: FloatArray, start: Int, step: Int, n: Int, r: Int, tmp: FloatArray) {
            var sum = 0f
            for (i in -r..r) sum += p[start + i.coerceIn(0, n - 1) * step]
            val div = 2 * r + 1f
            for (i in 0 until n) {
                tmp[i] = sum / div
                sum += p[start + (i + r + 1).coerceAtMost(n - 1) * step] - p[start + (i - r).coerceAtLeast(0) * step]
            }
            for (i in 0 until n) p[start + i * step] = tmp[i]
        }
    }
}

/** Draws the video's frame at any time onto a canvas of the output size. */
class PvRenderer(private val project: PvProject, private val assets: PvAssets, private val w: Int, private val h: Int) {
    companion object {
        private const val FG_DEPTH = 1.6f
    }

    private val style = project.style
    private val bgDepth = style.tableDepth
    val timeline = PvTimeline(project.scenes)
    private val scenes = project.scenes
    private val n = project.photos.size
    private val wide = w >= h
    private val u = min(w, h) / 1080f
    private val spacing = w * 1.25f
    private val drift = w * 0.025f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        // a little faded and warm, like old prints
        val m = ColorMatrix().apply { setSaturation(project.style.saturation) }
        val tn = project.style.tone
        m.postConcat(ColorMatrix(floatArrayOf(
            tn[0], 0f, 0f, 0f, tn[3],
            0f, tn[1], 0f, 0f, tn[4],
            0f, 0f, tn[2], 0f, tn[5],
            0f, 0f, 0f, 1f, 0f,
        )))
        colorFilter = ColorMatrixColorFilter(m)
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val grainPaint = Paint().apply { shader = BitmapShader(assets.grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val vignette = Paint().apply {
        shader = RadialGradient(
            w / 2f, h / 2f, sqrt((w * w + h * h).toFloat()) * 0.62f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(project.style.vignette, 10, 6, 2)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
    }
    private val warm = Paint().apply { color = project.style.warm; blendMode = BlendMode.OVERLAY }
    private var scratch: Bitmap? = null

    private fun sceneX(k: Int) = k * spacing
    private fun sceneY(k: Int) = floatArrayOf(0f, 0.05f, -0.04f, 0.03f)[((k % 4) + 4) % 4] * h * style.camRise

    private class Cam(val x: Float, val y: Float, val scale: Float, val rot: Float, val moving: Boolean, val flash: Float)

    private fun cam(t: Float): Cam {
        val last = scenes.size - 1
        if (last < 0) return Cam(0f, 0f, 1f, 0f, false, 0f)
        val tl = timeline
        // from the title to the first scene
        if (t < tl.arrive[0]) {
            val q = PhotoVideo.clamp01((t - (tl.arrive[0] - PhotoVideo.TRANS)) / PhotoVideo.TRANS)
            val e = PhotoVideo.easeInOut(q)
            val s = sin(PI.toFloat() * q)
            return Cam(lerp(sceneX(-1), sceneX(0) - drift, e), lerp(0f, sceneY(0), e), 1f - 0.08f * s, 2f * s, q in 0.02f..0.98f, if (style.flashEvery > 0) s * s * s * s else 0f)
        }
        for (k in 0..last) {
            if (t <= tl.leave[k]) {
                val p = (t - tl.arrive[k]) / (tl.leave[k] - tl.arrive[k])
                return Cam(sceneX(k) - drift + 2 * drift * p, sceneY(k), 1f + 0.04f * p, 0f, false, 0f)
            }
            if (k < last && t < tl.arrive[k + 1]) {
                val q = (t - tl.leave[k]) / PhotoVideo.TRANS
                val e = PhotoVideo.easeInOut(q)
                val s = sin(PI.toFloat() * q)
                val sign = if (k % 2 == 0) 1f else -1f
                return Cam(
                    lerp(sceneX(k) + drift, sceneX(k + 1) - drift, e),
                    lerp(sceneY(k), sceneY(k + 1), e),
                    lerp(1.04f, 1f, e) - 0.08f * s,
                    2.5f * s * sign,
                    true,
                    if (style.flashEvery == 1 || (style.flashEvery == 2 && k % 2 == 1)) s * s * s * s else 0f,
                )
            }
        }
        // the end: the camera slowly pulls back from the last scene
        val o = t - tl.leave[last]
        return Cam(sceneX(last) + drift + o * w * 0.01f, sceneY(last), 1.04f - 0.14f * PhotoVideo.easeInOut(o / 2.2f), 0f, false, 0f)
    }

    /** Draws the frame at [t] seconds on [canvas], which is [w] × [h]. [motionBlur] smears the fast moves. */
    fun draw(canvas: Canvas, t: Float, motionBlur: Boolean = true) {
        val c = cam(t)
        if (motionBlur && c.moving) {
            val buf = scratch?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { scratch = it }
            val sc = Canvas(buf)
            val samples = 6
            val shutter = 1.25f / VideoExporter.FPS
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            for (j in 0 until samples) {
                drawScene(sc, t - shutter * j / samples)
                p.alpha = (255f / (j + 1)).roundToInt()
                canvas.drawBitmap(buf, 0f, 0f, p)
            }
        } else {
            drawScene(canvas, t)
        }
        drawFinish(canvas, t, c)
    }

    /** The camera's view at [t]: the table, the prints, the title and the end. */
    private fun drawScene(canvas: Canvas, t: Float) {
        val c = cam(t)
        canvas.drawColor(style.tableBase)
        val tl = timeline
        val introOut = scenes.isEmpty() || t >= tl.arrive[0] - PhotoVideo.TRANS
        if (introOut && n > 0) {
            drawTable(canvas, c)
            val center = ((c.x / spacing).roundToInt()).coerceIn(0, scenes.size - 1)
            for (k in max(0, center - 1)..min(scenes.size - 1, center + 1)) drawPrints(canvas, c, k, t)
            if (style.near) drawNear(canvas, c, center)
        }
        if (scenes.isEmpty() || t < tl.arrive[0]) drawTitle(canvas, t, c)
        if (scenes.isNotEmpty() && t > tl.leave[scenes.size - 1]) drawEnd(canvas, t - tl.leave[scenes.size - 1])
    }

    /** Moves [canvas] into a layer at [depth]: 1 the prints, less further back, more nearer the camera. */
    private fun enter(canvas: Canvas, c: Cam, depth: Float) {
        canvas.translate(w / 2f, h / 2f)
        canvas.rotate(c.rot * depth)
        val s = 1f + (c.scale - 1f) * depth
        canvas.scale(s, s)
        canvas.translate(-c.x * depth, -c.y * depth)
    }

    /** The table far behind, covered with blurred prints of the photos, darkened. */
    private fun drawTable(canvas: Canvas, c: Cam) {
        val save = canvas.save()
        enter(canvas, c, bgDepth)
        // a tall frame gets about as many prints across its height as a wide one across its width
        val cell = if (wide) w * style.tableCell else w * style.tableCell * 1.85f
        val rows = if (wide) style.tableRows else (style.tableRows * 1.7f).roundToInt()
        val rowGap = h * (if (wide) style.tableGap else style.tableGap * 0.62f)
        val cx = c.x * bgDepth
        val reach = w * 0.9f / (1f + (c.scale - 1f) * bgDepth)
        // rows enough to cover the camera's rise and fall too
        val extra = ((abs(c.y) * bgDepth) / rowGap).toInt() + 1
        val first = floor((cx - reach) / cell).toInt() - 1
        val lastCol = floor((cx + reach) / cell).toInt() + 1
        for (col in first..lastCol) {
            for (row in -extra until rows + extra) {
                val r = Random(col * 7919L + row * 104729L + 17)
                val idx = ((r.nextInt(1 shl 20) + col * 3 + row) % n + n) % n
                val bx = col * cell + (r.nextFloat() - 0.5f) * cell * 0.5f
                val by = (row - (rows - 1) / 2f) * rowGap + (r.nextFloat() - 0.5f) * rowGap * 0.4f
                val size = h * (if (wide) style.tableSize else style.tableSize * 0.6f) * (0.9f + r.nextFloat() * 0.3f)
                drawBlurred(canvas, idx, bx, by, size, (r.nextFloat() - 0.5f) * style.tableLean, 255)
            }
        }
        canvas.restoreToCount(save)
        fill.color = style.tableVeil
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
    }

    /** Big out-of-focus prints close to the camera at the frame's edges, around scene [center]. */
    private fun drawNear(canvas: Canvas, c: Cam, center: Int) {
        val save = canvas.save()
        enter(canvas, c, FG_DEPTH)
        for (k in max(0, center - 1)..min(scenes.size - 1, center + 1)) {
            val r = Random(k * 31L + 5)
            val base = sceneX(k) * FG_DEPTH
            val by = sceneY(k) * FG_DEPTH
            val size = h * (if (wide) 0.62f else 0.4f)
            val a = (k * 5 + 1) % n
            val b = (k * 5 + 3) % n
            if (wide) {
                drawBlurred(canvas, a, base - w * 0.62f, by - h * (0.42f + r.nextFloat() * 0.1f), size, -14f + r.nextFloat() * 10f, 235)
                drawBlurred(canvas, b, base + w * 0.6f, by + h * (0.38f + r.nextFloat() * 0.12f), size * 0.9f, 8f + r.nextFloat() * 10f, 235)
            } else {
                drawBlurred(canvas, a, base - w * 0.55f, by - h * 0.46f, size, -12f, 235)
                drawBlurred(canvas, b, base + w * 0.55f, by + h * 0.47f, size * 0.9f, 10f, 235)
            }
        }
        canvas.restoreToCount(save)
    }

    /** The blurred print of photo [i], its frame [size] tall, centred on ([x], [y]). */
    private fun drawBlurred(canvas: Canvas, i: Int, x: Float, y: Float, size: Float, rot: Float, alpha: Int) {
        val b = assets.blurred[i]
        // the bitmap has 26 px of room around the print on each side
        val printH = b.height - 52f
        val k = size / printH
        val hw = b.width * k / 2f
        val hh = b.height * k / 2f
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot)
        bitmapPaint.alpha = alpha
        canvas.drawBitmap(b, null, RectF(-hw, -hh, hw, hh), bitmapPaint)
        bitmapPaint.alpha = 255
        canvas.restoreToCount(save)
    }

    private class Slot(val x: Float, val y: Float, val boxW: Float, val boxH: Float, val rot: Float)

    /** Where the prints of a scene with [count] of them go, around the scene's centre. */
    private fun layout(count: Int, k: Int): List<Slot> {
        val r = Random(k * 131L + 9)
        fun jit(a: Float) = (r.nextFloat() - 0.5f) * 2f * a
        val fw = w.toFloat()
        val fh = h.toFloat()
        val square = abs(w - h) < min(w, h) * 0.2f
        // the style's single print against the base one, for the square and tall frames
        val k1 = style.singleW / 0.62f
        val slots = when {
            wide && !square -> when (count) {
                1 -> listOf(Slot(jit(0.02f * fw), jit(0.02f * fh), style.singleW * fw, style.singleH * fh, jit(2.5f)))
                2 -> listOf(
                    Slot(-style.pairOffset * fw, -0.02f * fh + jit(0.02f * fh), style.pairW * fw, style.pairH * fh, -3f + jit(1.5f)),
                    Slot(style.pairOffset * fw, 0.03f * fh + jit(0.02f * fh), style.pairW * fw, style.pairH * fh, 3f + jit(1.5f)),
                )
                else -> listOf(
                    Slot(-0.3f * fw, 0.04f * fh, 0.27f * fw, 0.62f * fh, -4f + jit(1f)),
                    Slot(0f, -0.04f * fh, 0.27f * fw, 0.62f * fh, 1.5f + jit(1f)),
                    Slot(0.3f * fw, 0.05f * fh, 0.27f * fw, 0.62f * fh, -2f + jit(1f)),
                )
            }
            square -> when (count) {
                1 -> listOf(Slot(0f, 0f, min(0.92f, 0.76f * k1) * fw, min(0.92f, 0.76f * k1) * fh, jit(2.5f)))
                2 -> listOf(
                    Slot(-0.23f * fw, -0.03f * fh, 0.44f * fw, 0.72f * fh, -3f),
                    Slot(0.23f * fw, 0.04f * fh, 0.44f * fw, 0.72f * fh, 3f),
                )
                else -> listOf(
                    Slot(-0.31f * fw, 0.04f * fh, 0.31f * fw, 0.6f * fh, -4f),
                    Slot(0f, -0.04f * fh, 0.31f * fw, 0.6f * fh, 2f),
                    Slot(0.31f * fw, 0.05f * fh, 0.31f * fw, 0.6f * fh, -2f),
                )
            }
            else -> when (count) {
                1 -> listOf(Slot(jit(0.015f * fw), jit(0.02f * fh), min(0.96f, 0.94f * k1) * fw, min(0.8f, 0.64f * k1) * fh, jit(2.5f)))
                2 -> listOf(
                    Slot(-0.06f * fw, -0.215f * fh, 0.8f * fw, 0.4f * fh, -2.5f),
                    Slot(0.06f * fw, 0.215f * fh, 0.8f * fw, 0.4f * fh, 2.5f),
                )
                else -> listOf(
                    Slot(-0.07f * fw, -0.3f * fh, 0.72f * fw, 0.28f * fh, -3f),
                    Slot(0.06f * fw, 0f, 0.72f * fw, 0.28f * fh, 2f),
                    Slot(-0.05f * fw, 0.3f * fh, 0.72f * fw, 0.28f * fh, -1.5f),
                )
            }
        }
        return slots.map { Slot(it.x, it.y, it.boxW, it.boxH, it.rot * style.lean) }
    }

    /** The sharp prints of scene [k], settling as the camera arrives, with the caption on the first. */
    private fun drawPrints(canvas: Canvas, c: Cam, k: Int, t: Float) {
        val photos = scenes[k]
        val slots = layout(photos.size, k)
        val save = canvas.save()
        enter(canvas, c, 1f)
        val arrive = timeline.arrive[k]
        for ((j, i) in photos.withIndex()) {
            val s = slots[j]
            val settle = PhotoVideo.easeOut((t - (arrive - PhotoVideo.TRANS * 0.7f) - j * 0.14f) / 1.1f)
            val sign = if ((k + j) % 2 == 0) 1f else -1f
            val captionAlpha = if (j == 0) PhotoVideo.clamp01((t - arrive - 0.15f) / 0.7f) else 0f
            drawPrint(
                canvas, i,
                sceneX(k) + s.x + (1f - settle) * w * 0.05f * sign,
                sceneY(k) + s.y + (1f - settle) * h * 0.03f,
                s.boxW, s.boxH,
                s.rot + (1f - settle) * 7f * sign,
                1f + (1f - settle) * 0.07f,
                if (j == 0) project.caption(k) else null,
                captionAlpha,
                if (k % 2 == 0) 1f else -1f,
            )
        }
        canvas.restoreToCount(save)
    }

    private fun drawPrint(
        canvas: Canvas, i: Int, x: Float, y: Float, boxW: Float, boxH: Float, rot: Float, scale: Float,
        caption: String?, captionAlpha: Float, captionSide: Float,
    ) {
        val a = project.photos[i].aspect.coerceIn(0.62f, 1.7f)
        val border = min(boxW, boxH) * style.border
        val ph = min(boxH - 2 * border, (boxW - 2 * border) / a)
        val pw = ph * a
        val cw = pw + 2 * border
        val ch = ph + 2 * border
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot)
        canvas.scale(scale, scale)
        // shadow, card, photo
        val m = min(cw, ch)
        bitmapPaint.alpha = style.shadowAlpha
        canvas.drawBitmap(
            assets.shadow, null,
            RectF(-cw / 2 - m * 0.16f + m * 0.025f, -ch / 2 - m * 0.16f + m * 0.045f, cw / 2 + m * 0.16f + m * 0.025f, ch / 2 + m * 0.16f + m * 0.045f),
            bitmapPaint,
        )
        bitmapPaint.alpha = 255
        if (border > 0f) {
            fill.color = style.paper
            canvas.drawRoundRect(-cw / 2, -ch / 2, cw / 2, ch / 2, m * style.corner, m * style.corner, fill)
        }
        val photo = assets.photo(i)
        canvas.drawBitmap(photo, cropFor(photo, a), RectF(-pw / 2, -ph / 2, pw / 2, ph / 2), photoPaint)
        fill.color = Color.argb(30, 0, 0, 0)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = max(1f, u * 1.2f)
        canvas.drawRect(-pw / 2, -ph / 2, pw / 2, ph / 2, fill)
        fill.style = Paint.Style.FILL

        if (caption != null && caption.isNotBlank() && captionAlpha > 0f) {
            text.typeface = assets.captionFace
            val corner = style.captionPlace == PvCaptionPlace.Corner
            text.textSize = min(pw * style.captionSize, ph * (if (corner) 0.085f else 0.11f))
            val room = if (corner) 0.7f else 0.86f
            val width = text.measureText(caption)
            if (width > pw * room) text.textSize *= pw * room / width
            val cc = style.captionColor
            text.color = Color.argb((captionAlpha * 245).roundToInt(), Color.red(cc), Color.green(cc), Color.blue(cc))
            text.setShadowLayer(text.textSize * 0.18f, 0f, text.textSize * 0.04f, Color.argb((captionAlpha * 150).roundToInt(), 0, 0, 0))
            val rise = (1f - captionAlpha) * ph * 0.03f
            if (corner) {
                // slides in from the photo's edge
                val margin = pw * 0.06f
                text.textAlign = if (captionSide > 0f) Paint.Align.RIGHT else Paint.Align.LEFT
                val slide = (1f - PhotoVideo.easeOut(captionAlpha)) * pw * 0.04f * captionSide
                canvas.drawText(caption, captionSide * (pw / 2 - margin) + slide, ph / 2 - ph * 0.08f, text)
                text.textAlign = Paint.Align.CENTER
            } else {
                canvas.drawText(caption, 0f, ph / 2 - ph * 0.1f + rise, text)
            }
            text.clearShadowLayer()
        }
        canvas.restoreToCount(save)
    }

    /** The middle part of [b] with the shape [a]. */
    private fun cropFor(b: Bitmap, a: Float): Rect {
        val ba = b.width / b.height.toFloat()
        return if (ba > a) {
            val cw = (b.height * a).roundToInt()
            val x = (b.width - cw) / 2
            Rect(x, 0, x + cw, b.height)
        } else {
            val ch = (b.width / a).roundToInt()
            val y = (b.height - ch) / 2
            Rect(0, y, b.width, y + ch)
        }
    }

    /** The opening: a dark backdrop with soft lights and the title, carried away by the first move. */
    private fun drawTitle(canvas: Canvas, t: Float, c: Cam) {
        val save = canvas.save()
        // it sits one scene before the first, so the first move slides it out
        val off = if (scenes.isEmpty()) 0f else (sceneX(-1) - c.x) * c.scale
        canvas.translate(off, 0f)
        fill.shader = RadialGradient(w * 0.5f, h * 0.45f, max(w, h) * 0.75f, style.introFrom, style.introTo, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        val r = Random(3)
        for (i in 0 until 9) {
            val bx = r.nextFloat() * w + sin(t * 0.3f + i) * w * 0.03f
            val by = r.nextFloat() * h + sin(t * 0.25f + i * 2) * h * 0.03f
            val rad = min(w, h) * (0.12f + r.nextFloat() * 0.22f)
            val al = (14 + r.nextInt(24)) * PhotoVideo.clamp01(t / 1.2f)
            fill.shader = RadialGradient(bx, by, rad, Color.argb(al.roundToInt(), 255, 236, 210), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawCircle(bx, by, rad, fill)
        }
        fill.shader = null
        val ta = PhotoVideo.clamp01((t - 0.4f) / 1.1f)
        if (ta > 0f && project.title.isNotBlank()) {
            text.typeface = assets.titleFace
            text.textSize = min(w, h) * 0.16f
            fitText(project.title, w * 0.86f)
            text.color = withAlpha(style.titleColor, ta)
            text.setShadowLayer(text.textSize * 0.12f, 0f, 0f, Color.argb((ta * 60).roundToInt(), 0, 0, 0))
            val s = 1.08f - 0.08f * PhotoVideo.easeOut(ta)
            val save2 = canvas.save()
            canvas.scale(s, s, w / 2f, h * 0.47f)
            canvas.drawText(project.title, w / 2f, h * 0.5f, text)
            canvas.restoreToCount(save2)
            text.clearShadowLayer()
        }
        val sa = PhotoVideo.clamp01((t - 1.3f) / 0.9f)
        if (sa > 0f && project.subtitle.isNotBlank()) {
            text.typeface = assets.bodyFace
            text.textSize = min(w, h) * 0.04f
            fitText(project.subtitle, w * 0.8f)
            text.color = withAlpha(style.subtitleColor, sa * 0.86f)
            canvas.drawText(project.subtitle, w / 2f, h * 0.5f + min(w, h) * 0.12f + (1f - sa) * 10f * u, text)
        }
        canvas.restoreToCount(save)
    }

    /** The close: the table darkens behind the end title, then everything fades out. */
    private fun drawEnd(canvas: Canvas, o: Float) {
        val dark = PhotoVideo.clamp01((o - 0.3f) / 1.4f)
        fill.color = withAlpha(style.endVeil, dark * Color.alpha(style.endVeil) / 255f)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        val ta = PhotoVideo.clamp01((o - 0.9f) / 1f)
        if (ta > 0f && project.endTitle.isNotBlank()) {
            text.typeface = assets.titleFace
            text.textSize = min(w, h) * 0.13f
            fitText(project.endTitle, w * 0.86f)
            text.color = withAlpha(style.endTitleColor, ta)
            canvas.drawText(project.endTitle, w / 2f, h * 0.52f + (1f - ta) * 14f * u, text)
        }
    }

    private fun withAlpha(color: Int, a: Float) =
        Color.argb((a.coerceIn(0f, 1f) * 255).roundToInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun fitText(s: String, maxW: Float) {
        val width = text.measureText(s)
        if (width > maxW) text.textSize *= maxW / width
    }

    /** What lies over the whole picture: light leaking in on some moves, warmth, vignette, grain, the last fade. */
    private fun drawFinish(canvas: Canvas, t: Float, c: Cam) {
        val fw = w.toFloat()
        val fh = h.toFloat()
        if (c.flash > 0.01f) {
            val f = c.flash
            val lx = fw * (0.85f - 0.4f * f)
            val white = style.flashWhite
            fill.shader = RadialGradient(
                lx, fh * 0.3f, max(w, h) * 0.9f,
                intArrayOf(
                    Color.argb((f * 190).roundToInt(), 255, if (white) 255 else 244, if (white) 255 else 225),
                    Color.argb((f * 90).roundToInt(), 255, if (white) 250 else 200, if (white) 245 else 140),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            fill.blendMode = BlendMode.SCREEN
            canvas.drawRect(0f, 0f, fw, fh, fill)
            fill.shader = null
            fill.blendMode = null
            fill.color = Color.argb((f * (if (white) 120 else 40)).roundToInt(), 255, 252, if (white) 250 else 236)
            canvas.drawRect(0f, 0f, fw, fh, fill)
        }
        canvas.drawRect(0f, 0f, fw, fh, warm)
        canvas.drawRect(0f, 0f, fw, fh, vignette)
        val save = canvas.save()
        val r = Random((t * 30f).toLong())
        canvas.translate(-r.nextInt(160).toFloat(), -r.nextInt(160).toFloat())
        canvas.scale(max(1f, u), max(1f, u))
        canvas.drawRect(0f, 0f, fw + 320f, fh + 320f, grainPaint)
        canvas.restoreToCount(save)
        // fade in from black at the start, out to black at the end
        val inA = 1f - PhotoVideo.clamp01(t / 0.6f)
        val outA = PhotoVideo.clamp01((t - (timeline.total - 0.7f)) / 0.7f)
        val black = max(inA, outA)
        if (black > 0f) {
            fill.color = Color.argb((black * 255).roundToInt(), 0, 0, 0)
            canvas.drawRect(0f, 0f, fw, fh, fill)
        }
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
