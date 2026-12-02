package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws designs on an android.graphics.Canvas: the editor's preview, thumbnails and exports all go
 * through here, so what is seen is what is saved. Not thread-safe: one renderer per thread.
 *
 * [maxImageSide] caps the size pictures are decoded at (the preview needs less than an export).
 */
class DesignRenderer(
    context: Context,
    private val dir: File,
    private val maxImageSide: Int = 2048,
) {
    private val context = context.applicationContext

    private val bitmaps = object : LinkedHashMap<String, Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap?>?) = size > 12
    }

    /** What a text's layout depends on; colours and effects are applied when drawing. */
    private data class TextKey(
        val text: String,
        val fontId: String,
        val bold: Boolean,
        val size: Float,
        val align: TextAlignX,
        val boxWidth: Float,
        val letterSpacing: Float,
        val lineSpacing: Float,
        val curve: Float,
        /** Whether the box hugs the text; a typed part of a text keeps the whole text's width. */
        val hug: Boolean = true,
    )

    private sealed class TextShape(val w: Float, val h: Float) {
        class Flat(val layout: StaticLayout, w: Float, h: Float) : TextShape(w, h)
        /** Text along [path]; drawn after moving by ([dx], [dy]) so its box is centred. */
        class Curved(val line: String, val path: Path, val paint: TextPaint, val dx: Float, val dy: Float, w: Float, h: Float) : TextShape(w, h)
    }

    private val texts = object : LinkedHashMap<TextKey, TextShape>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TextKey, TextShape>?) = size > 96
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blendPaint = Paint()
    /** Keeps what is under it where the mask (read from its red) is white. */
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        colorFilter = ColorMatrixColorFilter(
            floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f),
        )
    }
    /** Keeps what is under it inside the path it draws. */
    private val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt()
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    fun bitmap(file: String): Bitmap? {
        if (bitmaps.containsKey(file)) return bitmaps[file]
        val b = decode(File(dir, file), maxImageSide)
        bitmaps[file] = b
        return b
    }

    // -----------------------------------------------------------------------------------------
    // Drawing

    private val anim = AnimState()

    /**
     * Draws [d] with its top-left at the canvas origin, [scale] screen pixels per design pixel.
     * With a [time] (seconds), layers are drawn where their animation has them then; without one,
     * all of them in place. A background video is drawn from [videoFrame], or not at all (the
     * editor shows the video under the canvas).
     */
    fun draw(canvas: Canvas, d: Design, scale: Float, time: Float? = null, videoFrame: Bitmap? = null) {
        val count = canvas.save()
        canvas.scale(scale, scale)
        drawBackground(canvas, d, videoFrame)
        for (l in d.layers) {
            if (l.hidden) continue
            if (time == null) {
                drawLayer(canvas, l, null)
            } else {
                val st = Animator.at(l, d, time, anim) ?: continue
                drawLayer(canvas, l, st)
            }
        }
        canvas.restoreToCount(count)
    }

    /** The whole design as a bitmap [outW] pixels wide. */
    fun render(d: Design, outW: Int, time: Float? = null, videoFrame: Bitmap? = null): Bitmap {
        val scale = outW / d.width.toFloat()
        val outH = (d.height * scale).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(outW.coerceAtLeast(1), outH, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), d, scale, time, videoFrame)
        return bmp
    }

    private fun drawBackground(c: Canvas, d: Design, videoFrame: Bitmap?) {
        val bg = d.bg
        val w = d.width.toFloat()
        val h = d.height.toFloat()
        if (bg.video != null) {
            if (videoFrame != null) cover(c, videoFrame, w, h, bg.imageFilter)
            return
        }
        if (bg.transparent) return
        fill.reset(); fill.isAntiAlias = true
        val to = bg.gradTo
        if (to != null) {
            val a = Math.toRadians(bg.gradAngle.toDouble())
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            val half = (abs(w * dx) + abs(h * dy)) / 2f
            fill.shader = LinearGradient(w / 2 - dx * half, h / 2 - dy * half, w / 2 + dx * half, h / 2 + dy * half, bg.color, to, Shader.TileMode.CLAMP)
        } else {
            fill.color = bg.color
        }
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        val file = bg.image ?: return
        val bmp = bitmap(file) ?: return
        val lutFile = bg.imageLut
        val looked = if (lutFile != null && bg.imageLutAmount > 0.01f) lutted(file, bmp, lutFile) else null
        if (looked == null || bg.imageLutAmount < 0.99f) cover(c, bmp, w, h, bg.imageFilter)
        if (looked != null) cover(c, looked, w, h, bg.imageFilter, (bg.imageLutAmount.coerceIn(0f, 1f) * 255).roundToInt())
    }

    private val luts = HashMap<String, Lut?>()
    private val lookedBitmaps = object : LinkedHashMap<String, Bitmap?>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap?>?) = size > 8
    }

    /** [bmp] (the picture [file]) through the look [lutFile], worked out once and kept. */
    private fun lutted(file: String, bmp: Bitmap, lutFile: String): Bitmap? {
        val key = "$file|$lutFile|${bmp.width}"
        if (lookedBitmaps.containsKey(key)) return lookedBitmaps[key]
        val lut = luts.getOrPut(lutFile) { Luts.load(File(dir, lutFile)) }
        val out = lut?.let { runCatching { Luts.apply(bmp, it) }.getOrNull() }
        lookedBitmaps[key] = out
        return out
    }

    /** [bmp] filling w × h, cropped to cover it. */
    private fun cover(c: Canvas, bmp: Bitmap, w: Float, h: Float, filter: FilterKind, alpha: Int = 255) {
        val s = max(w / bmp.width, h / bmp.height)
        val bw = bmp.width * s
        val bh = bmp.height * s
        val count = c.save()
        c.clipRect(0f, 0f, w, h)
        image.alpha = alpha
        image.colorFilter = colorFilter(filter, 1f, 0f, 0f, 0f)
        c.drawBitmap(bmp, null, RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), image)
        image.colorFilter = null
        image.alpha = 255
        c.restoreToCount(count)
    }

    private fun drawLayer(c: Canvas, l: Layer, st: AnimState?) {
        val (w, h) = localSize(l)
        val count = c.save()
        c.translate(l.t.cx + (st?.dx ?: 0f), l.t.cy + (st?.dy ?: 0f))
        c.rotate(l.t.rotation + (st?.rotation ?: 0f))
        val sc = l.t.scale * (st?.scale ?: 1f)
        c.scale(sc, sc)
        val alpha = (l.opacity.coerceIn(0f, 1f) * (st?.alpha ?: 1f).coerceIn(0f, 1f) * 255).roundToInt()
        if (alpha <= 0) {
            c.restoreToCount(count)
            return
        }
        if (l.blend != BlendKind.Normal) {
            // the layer is drawn on its own, then mixed onto what is under it
            blendPaint.alpha = alpha
            blendPaint.blendMode = blendModeOf(l.blend)
            c.saveLayer(-w * 1.5f, -h * 1.5f, w * 1.5f, h * 1.5f, blendPaint)
        } else if (alpha < 255) {
            c.saveLayerAlpha(-w * 1.5f, -h * 1.5f, w * 1.5f, h * 1.5f, alpha)
        }
        val wipe = st?.wipe ?: 1f
        if (wipe < 1f) {
            // revealed from the right edge leftwards, with room above and below for shadows
            c.clipRect(w / 2 - w * wipe, -h * 1.5f, w * 1.5f, h * 1.5f)
        }
        when (l) {
            is TextLayer -> drawText(c, l, st)
            is ImageLayer -> drawImage(c, l, w, h)
            is ShapeLayer -> drawShape(c, l)
        }
        c.restoreToCount(count)
    }

    private fun drawText(c: Canvas, l: TextLayer, st: AnimState?) {
        val full = textShape(l)
        val w = full.w
        val h = full.h
        val typed = st?.typed ?: 1f
        // a typewriter draws the typed part in the whole text's box, so lines stay where they end up
        val s: TextShape = if (typed < 1f && full is TextShape.Flat) {
            val part = Animator.typedText(l.text, typed, st?.byWords == true)
            if (part.isEmpty()) {
                if (l.bg) drawPlate(c, l, w, h)
                return
            }
            partial(l, part, w)
        } else {
            full
        }
        if (l.bg) drawPlate(c, l, w, h)
        val paint: TextPaint = when (s) {
            is TextShape.Flat -> s.layout.paint
            is TextShape.Curved -> s.paint
        }
        fun pass() {
            val count = c.save()
            when (s) {
                is TextShape.Flat -> { c.translate(-w / 2, -h / 2); s.layout.draw(c) }
                is TextShape.Curved -> { c.translate(s.dx, s.dy); c.drawTextOnPath(s.line, s.path, 0f, 0f, paint) }
            }
            c.restoreToCount(count)
        }
        val blur = (l.shadowBlur * l.size).coerceAtLeast(0.5f)
        val off = l.shadowDistance * l.size
        if (l.strokeWidth > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = l.strokeWidth * l.size
            paint.color = l.strokeColor
            if (l.shadow) paint.setShadowLayer(blur, off, off, l.shadowColor) else paint.clearShadowLayer()
            pass()
            paint.clearShadowLayer()
        }
        paint.style = Paint.Style.FILL
        paint.color = l.color
        val to = l.gradTo
        if (to != null) {
            // across the text's box, in the coordinates it is drawn in
            paint.shader = when (s) {
                is TextShape.Flat -> gradient(l.color, to, l.gradAngle, 0f, 0f, w, h)
                is TextShape.Curved -> gradient(l.color, to, l.gradAngle, -s.dx - w / 2, -s.dy - h / 2, -s.dx + w / 2, -s.dy + h / 2)
            }
            paint.color = 0xFFFFFFFF.toInt()
        }
        if (l.shadow && l.strokeWidth <= 0f) paint.setShadowLayer(blur, off, off, l.shadowColor) else paint.clearShadowLayer()
        pass()
        paint.clearShadowLayer()
        paint.shader = null
    }

    private fun drawPlate(c: Canvas, l: TextLayer, w: Float, h: Float) {
        val pad = l.bgPadding * l.size
        val r = l.bgRadius * l.size
        fill.reset(); fill.isAntiAlias = true; fill.color = l.bgColor
        c.drawRoundRect(-w / 2 - pad, -h / 2 - pad * 0.6f, w / 2 + pad, h / 2 + pad * 0.6f, r, r, fill)
    }

    /** [part] of [l]'s text laid out at the whole text's [width]. */
    private fun partial(l: TextLayer, part: String, width: Float): TextShape {
        val k = keyOf(l).copy(text = part, boxWidth = width, hug = false)
        texts[k]?.let { return it }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.typeface(context, k.fontId, k.bold)
            textSize = k.size.coerceAtLeast(1f)
            letterSpacing = k.letterSpacing
        }
        val layout = build(part, paint, ceil(width).toInt(), k)
        val shape = TextShape.Flat(layout, layout.width.toFloat(), layout.height.toFloat())
        texts[k] = shape
        return shape
    }

    private fun drawImage(c: Canvas, l: ImageLayer, w: Float, h: Float) {
        val rect = RectF(-w / 2, -h / 2, w / 2, h / 2)
        val outline = outline(l, w, h)
        val count = c.save()
        c.scale(if (l.flipH) -1f else 1f, if (l.flipV) -1f else 1f)
        val bmp = bitmap(l.file)
        if (bmp == null) {
            fill.reset(); fill.color = 0xFF3A3F4B.toInt()
            if (outline != null) c.drawPath(outline, fill) else c.drawRect(rect, fill)
        } else {
            // a layer of its own when something is cut away, so the cut doesn't reach what is under it
            val cut = outline != null || l.mask != null
            val layer = if (cut) c.saveLayer(rect, null) else -1
            val crop = crop(bmp.width / bmp.height.toFloat(), l, w, h)
            val pic = if (l.blur > 0.01f) blurredOf(l.file, bmp, l.blur) else bmp
            val lutFile = l.lut
            val looked = if (lutFile != null && l.lutAmount > 0.01f) {
                lutted(l.file, bmp, lutFile)?.let { lb -> if (l.blur > 0.01f) blurredOf("${l.file}|$lutFile", lb, l.blur) else lb }
            } else {
                null
            }
            image.alpha = 255
            image.xfermode = null
            image.colorFilter = colorFilter(l.filter, l.filterAmount, l.brightness, l.contrast, l.saturation)
            // the look over the picture at its strength: the same as mixing the two
            if (looked == null || l.lutAmount < 0.99f) c.drawBitmap(pic, part(crop, pic), rect, image)
            if (looked != null) {
                image.alpha = (l.lutAmount.coerceIn(0f, 1f) * 255).roundToInt()
                c.drawBitmap(looked, part(crop, looked), rect, image)
                image.alpha = 255
            }
            image.colorFilter = null
            val maskFile = l.mask
            if (maskFile != null) {
                bitmap(maskFile)?.let { m -> c.drawBitmap(m, part(crop, m), rect, maskPaint) }
            }
            if (outline != null) c.drawPath(outline, cutPaint)
            if (cut) c.restoreToCount(layer)
        }
        if (l.borderWidth > 0f) {
            val sw = l.borderWidth * min(w, h)
            stroke.color = l.borderColor
            stroke.strokeWidth = sw
            if (outline != null) {
                c.drawPath(outline, stroke)
            } else {
                c.drawRect(RectF(rect).apply { inset(sw / 2, sw / 2) }, stroke)
            }
        }
        c.restoreToCount(count)
    }

    /** The edge an image is cut to: its shape, or its rounded corners; null for a plain rectangle. */
    private fun outline(l: ImageLayer, w: Float, h: Float): Path? {
        val shape = l.shape
        return when {
            shape != null -> shapePath(shape, w, h, l.corner)
            l.corner > 0f -> shapePath(ShapeKind.Rect, w, h, l.corner)
            else -> null
        }
    }

    /** [crop]'s fractions of a picture, in [b]'s own pixels. */
    private fun part(crop: RectF, b: Bitmap) = Rect(
        (crop.left * b.width).roundToInt(),
        (crop.top * b.height).roundToInt(),
        (crop.right * b.width).roundToInt().coerceAtLeast((crop.left * b.width).roundToInt() + 1),
        (crop.bottom * b.height).roundToInt().coerceAtLeast((crop.top * b.height).roundToInt() + 1),
    )

    private val blurred = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 6
    }

    /** [bmp] blurred by shrinking it and drawing it large again, smoothly. */
    private fun blurredOf(file: String, bmp: Bitmap, amount: Float): Bitmap {
        val level = (amount * 20).roundToInt().coerceIn(1, 20)
        val key = "$file#$level"
        blurred[key]?.let { return it }
        val factor = 1f + level * 1.5f
        val sw = max(2, (bmp.width / factor).roundToInt())
        val sh = max(2, (bmp.height / factor).roundToInt())
        val small = Bitmap.createScaledBitmap(bmp, sw, sh, true)
        val mid = Bitmap.createScaledBitmap(small, min(bmp.width, sw * 4), min(bmp.height, sh * 4), true)
        if (small !== mid && small !== bmp) small.recycle()
        blurred[key] = mid
        return mid
    }

    private fun drawShape(c: Canvas, l: ShapeLayer) {
        val path = shapePath(l.kind, l.w, l.h, l.corner)
        if (l.fillOn) {
            fill.reset(); fill.isAntiAlias = true; fill.color = l.fill
            val to = l.gradTo
            if (to != null) fill.shader = gradient(l.fill, to, l.gradAngle, -l.w / 2, -l.h / 2, l.w / 2, l.h / 2)
            c.drawPath(path, fill)
            fill.shader = null
        }
        if (l.strokeWidth > 0f) {
            stroke.color = l.strokeColor
            stroke.strokeWidth = l.strokeWidth * min(l.w, l.h)
            c.drawPath(path, stroke)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Text layout

    private fun keyOf(l: TextLayer) = TextKey(l.text, l.fontId, l.bold, l.size, l.align, l.boxWidth, l.letterSpacing, l.lineSpacing, l.curve)

    private fun textShape(l: TextLayer): TextShape {
        val k = keyOf(l)
        texts[k]?.let { return it }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.typeface(context, k.fontId, k.bold)
            textSize = k.size.coerceAtLeast(1f)
            letterSpacing = k.letterSpacing
        }
        val shape = if (abs(k.curve) >= 1f) curved(k, paint) else flat(k, paint)
        texts[k] = shape
        return shape
    }

    private fun build(text: String, paint: TextPaint, width: Int, k: TextKey): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(
                when (k.align) {
                    TextAlignX.Start -> Layout.Alignment.ALIGN_NORMAL
                    TextAlignX.Center -> Layout.Alignment.ALIGN_CENTER
                    TextAlignX.End -> Layout.Alignment.ALIGN_OPPOSITE
                },
            )
            .setLineSpacing(0f, k.lineSpacing.coerceIn(0.4f, 4f))
            .setIncludePad(true)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .build()

    private fun flat(k: TextKey, paint: TextPaint): TextShape {
        val text = k.text.ifEmpty { " " }
        val wrap = k.boxWidth.roundToInt().coerceAtLeast(16)
        val first = build(text, paint, wrap, k)
        var widest = 0f
        for (i in 0 until first.lineCount) widest = max(widest, first.getLineWidth(i))
        // the box hugs the text, so a short line isn't a wide box
        val tight = ceil(widest).toInt() + 2
        val layout = if (tight < wrap) build(text, paint, tight, k) else first
        return TextShape.Flat(layout, layout.width.toFloat(), layout.height.toFloat())
    }

    private fun curved(k: TextKey, paint: TextPaint): TextShape {
        val line = k.text.replace('\n', ' ').ifEmpty { " " }
        val textW = paint.measureText(line).coerceAtLeast(1f)
        val sweep = (abs(k.curve) / 100f * 330f).coerceIn(4f, 330f)
        val r = textW / Math.toRadians(sweep.toDouble()).toFloat()
        val oval = RectF(-r, -r, r, r)
        val path = Path()
        // an arch reads along the top of the circle clockwise; a bowl along the bottom the other way
        if (k.curve > 0) path.addArc(oval, -90f - sweep / 2, sweep) else path.addArc(oval, 90f + sweep / 2, -sweep)
        val bounds = RectF()
        path.computeBounds(bounds, true)
        val fm = paint.fontMetrics
        val grow = abs(fm.ascent) + abs(fm.descent)
        bounds.inset(-grow, -grow)
        return TextShape.Curved(line, path, paint, -bounds.centerX(), -bounds.centerY(), bounds.width(), bounds.height())
    }

    // -----------------------------------------------------------------------------------------
    // Geometry

    /** A layer's size before its transform, centred on its position. */
    fun localSize(l: Layer): Pair<Float, Float> = when (l) {
        is TextLayer -> {
            val s = textShape(l)
            if (l.bg) {
                val pad = l.bgPadding * l.size
                (s.w + pad * 2) to (s.h + pad * 1.2f)
            } else {
                s.w to s.h
            }
        }
        is ImageLayer -> l.w to l.h
        is ShapeLayer -> l.w to l.h
    }

    /** The four corners of [l] in design pixels: top-left, top-right, bottom-right, bottom-left. */
    fun corners(l: Layer): FloatArray {
        val (w, h) = localSize(l)
        val a = Math.toRadians(l.t.rotation.toDouble())
        val ca = cos(a).toFloat() * l.t.scale
        val sa = sin(a).toFloat() * l.t.scale
        val local = floatArrayOf(-w / 2, -h / 2, w / 2, -h / 2, w / 2, h / 2, -w / 2, h / 2)
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val x = local[i * 2]
            val y = local[i * 2 + 1]
            out[i * 2] = l.t.cx + x * ca - y * sa
            out[i * 2 + 1] = l.t.cy + x * sa + y * ca
        }
        return out
    }

    /** Whether the design point (x, y) is on [l], with [slop] design pixels to spare. */
    fun contains(l: Layer, x: Float, y: Float, slop: Float): Boolean {
        val (w, h) = localSize(l)
        val a = Math.toRadians(-l.t.rotation.toDouble())
        val dx = x - l.t.cx
        val dy = y - l.t.cy
        val s = l.t.scale.coerceAtLeast(0.001f)
        val lx = (dx * cos(a) - dy * sin(a)).toFloat() / s
        val ly = (dx * sin(a) + dy * cos(a)).toFloat() / s
        val m = slop / s
        return abs(lx) <= w / 2 + m && abs(ly) <= h / 2 + m
    }

    /** The topmost visible layer at (x, y), or null. */
    fun hit(d: Design, x: Float, y: Float, slop: Float): String? =
        d.layers.asReversed().firstOrNull { !it.hidden && contains(it, x, y, slop) }?.id

    companion object {
        /** Decodes [file] at most about [maxSide] pixels on its longer side. */
        fun decode(file: File, maxSide: Int): Bitmap? = runCatching {
            if (!file.isFile) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()

        /**
         * The part of a picture of aspect [ia] (width / height) that fills [l]'s [w] × [h] frame, as
         * fractions of the picture: covering the frame, then zoomed and panned.
         */
        fun crop(ia: Float, l: ImageLayer, w: Float, h: Float): RectF {
            val fa = w / h.coerceAtLeast(0.001f)
            val z = l.zoom.coerceIn(1f, 4f)
            val fw: Float
            val fh: Float
            if (ia > fa) {
                fh = 1f / z
                fw = fa / ia / z
            } else {
                fw = 1f / z
                fh = ia / fa / z
            }
            val cx = 0.5f + l.panX.coerceIn(-1f, 1f) * (1f - fw) / 2f
            val cy = 0.5f + l.panY.coerceIn(-1f, 1f) * (1f - fh) / 2f
            return RectF(cx - fw / 2, cy - fh / 2, cx + fw / 2, cy + fh / 2)
        }

        /** A linear gradient from [a] to [b] at [angle] degrees across the box. */
        fun gradient(a: Int, b: Int, angle: Float, left: Float, top: Float, right: Float, bottom: Float): LinearGradient {
            val r = Math.toRadians(angle.toDouble())
            val dx = cos(r).toFloat()
            val dy = sin(r).toFloat()
            val cx = (left + right) / 2
            val cy = (top + bottom) / 2
            val half = (abs((right - left) * dx) + abs((bottom - top) * dy)) / 2f
            return LinearGradient(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, a, b, Shader.TileMode.CLAMP)
        }

        fun blendModeOf(b: BlendKind): BlendMode = when (b) {
            BlendKind.Normal -> BlendMode.SRC_OVER
            BlendKind.Multiply -> BlendMode.MULTIPLY
            BlendKind.Screen -> BlendMode.SCREEN
            BlendKind.Overlay -> BlendMode.OVERLAY
            BlendKind.Darken -> BlendMode.DARKEN
            BlendKind.Lighten -> BlendMode.LIGHTEN
            BlendKind.ColorDodge -> BlendMode.COLOR_DODGE
            BlendKind.ColorBurn -> BlendMode.COLOR_BURN
            BlendKind.HardLight -> BlendMode.HARD_LIGHT
            BlendKind.SoftLight -> BlendMode.SOFT_LIGHT
            BlendKind.Difference -> BlendMode.DIFFERENCE
            BlendKind.Exclusion -> BlendMode.EXCLUSION
            BlendKind.Hue -> BlendMode.HUE
            BlendKind.Saturation -> BlendMode.SATURATION
            BlendKind.Color -> BlendMode.COLOR
            BlendKind.Luminosity -> BlendMode.LUMINOSITY
        }

        /** A shape's outline in a [w] × [h] box centred on the origin. */
        fun shapePath(kind: ShapeKind, w: Float, h: Float, corner: Float = 0f): Path {
            val p = Path()
            val rx = w / 2
            val ry = h / 2
            when (kind) {
                ShapeKind.Rect -> {
                    val r = corner.coerceIn(0f, 0.5f) * min(w, h)
                    p.addRoundRect(RectF(-rx, -ry, rx, ry), r, r, Path.Direction.CW)
                }
                ShapeKind.Circle -> p.addOval(RectF(-rx, -ry, rx, ry), Path.Direction.CW)
                ShapeKind.Triangle -> { p.moveTo(0f, -ry); p.lineTo(rx, ry); p.lineTo(-rx, ry); p.close() }
                ShapeKind.Diamond -> { p.moveTo(0f, -ry); p.lineTo(rx, 0f); p.lineTo(0f, ry); p.lineTo(-rx, 0f); p.close() }
                ShapeKind.Hexagon -> polygon(p, 6, rx, ry, 1f, -90.0)
                ShapeKind.Star -> polygon(p, 10, rx, ry, 0.42f, -90.0)
                ShapeKind.Heart -> {
                    // on a unit box, then stretched
                    p.moveTo(0f, -0.2f * h)
                    p.cubicTo(0.1f * w, -0.5f * h, 0.5f * w, -0.45f * h, 0.5f * w, -0.15f * h)
                    p.cubicTo(0.5f * w, 0.1f * h, 0.2f * w, 0.3f * h, 0f, 0.5f * h)
                    p.cubicTo(-0.2f * w, 0.3f * h, -0.5f * w, 0.1f * h, -0.5f * w, -0.15f * h)
                    p.cubicTo(-0.5f * w, -0.45f * h, -0.1f * w, -0.5f * h, 0f, -0.2f * h)
                    p.close()
                }
            }
            return p
        }

        /** [n] points round an ellipse; every other one at [inner] of the radius (a star) when below 1. */
        private fun polygon(p: Path, n: Int, rx: Float, ry: Float, inner: Float, startDeg: Double) {
            for (i in 0 until n) {
                val a = Math.toRadians(startDeg + 360.0 * i / n)
                val k = if (inner < 1f && i % 2 == 1) inner else 1f
                val x = (cos(a) * rx * k).toFloat()
                val y = (sin(a) * ry * k).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
        }

        /** A filter preset blended by [amount], then brightness, contrast and saturation; null when none. */
        fun colorFilter(filter: FilterKind, amount: Float, brightness: Float, contrast: Float, saturation: Float): ColorMatrixColorFilter? {
            val m = colorMatrix(filter, amount, brightness, contrast, saturation) ?: return null
            return ColorMatrixColorFilter(m)
        }

        fun colorMatrix(filter: FilterKind, amount: Float, brightness: Float, contrast: Float, saturation: Float): ColorMatrix? {
            if (filter == FilterKind.None && brightness == 0f && contrast == 0f && saturation == 0f) return null
            val m = ColorMatrix()
            preset(filter)?.let { p ->
                val a = amount.coerceIn(0f, 1f)
                val id = ColorMatrix().array
                val pa = p.array
                m.set(FloatArray(20) { i -> id[i] + (pa[i] - id[i]) * a })
            }
            if (saturation != 0f) m.postConcat(ColorMatrix().apply { setSaturation((1f + saturation).coerceAtLeast(0f)) })
            if (contrast != 0f) m.postConcat(contrastMatrix(1f + contrast))
            if (brightness != 0f) m.postConcat(offsetMatrix(brightness * 110f))
            return m
        }

        private fun contrastMatrix(c: Float): ColorMatrix {
            val t = 128f * (1f - c)
            return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
        }

        private fun offsetMatrix(o: Float) =
            ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, o, 0f, 1f, 0f, 0f, o, 0f, 0f, 1f, 0f, o, 0f, 0f, 0f, 1f, 0f))

        private fun scaleMatrix(r: Float, g: Float, b: Float, r0: Float = 0f, g0: Float = 0f, b0: Float = 0f) =
            ColorMatrix(floatArrayOf(r, 0f, 0f, 0f, r0, 0f, g, 0f, 0f, g0, 0f, 0f, b, 0f, b0, 0f, 0f, 0f, 1f, 0f))

        private fun sepia() = ColorMatrix(
            floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )

        private fun preset(f: FilterKind): ColorMatrix? = when (f) {
            FilterKind.None -> null
            FilterKind.Mono -> ColorMatrix().apply { setSaturation(0f) }
            FilterKind.Sepia -> sepia()
            FilterKind.Warm -> scaleMatrix(1.08f, 1.0f, 0.86f, 12f, 4f, 0f)
            FilterKind.Cool -> scaleMatrix(0.9f, 1.0f, 1.1f, 0f, 4f, 14f)
            FilterKind.Vivid -> ColorMatrix().apply { setSaturation(1.55f); postConcat(contrastMatrix(1.12f)) }
            FilterKind.Fade -> ColorMatrix().apply { setSaturation(0.75f); postConcat(contrastMatrix(0.8f)); postConcat(offsetMatrix(22f)) }
            FilterKind.Noir -> ColorMatrix().apply { setSaturation(0f); postConcat(contrastMatrix(1.45f)) }
            FilterKind.Vintage -> ColorMatrix(sepia()).apply {
                postConcat(contrastMatrix(0.88f)); postConcat(scaleMatrix(1.05f, 0.98f, 0.9f, 10f, 6f, 0f))
            }
        }
    }
}
