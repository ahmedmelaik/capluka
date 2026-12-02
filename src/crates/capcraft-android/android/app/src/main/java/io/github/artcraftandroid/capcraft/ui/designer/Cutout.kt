package io.github.artcraftandroid.capcraft.ui.designer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.github.artcraftandroid.capcraft.core.designerPersonMask
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Image masks: white shows, black is cut away; stored as PNGs beside the design. The person cutout
 * comes from the engine's compiled-in selfie model, on the phone, with nothing downloaded.
 */
object Cutout {
    /** A mask's longer side: enough for a clean edge, small enough to paint on smoothly. */
    const val MASK_SIDE = 1024

    /** The size of a mask for a picture [w] × [h]. */
    fun maskSize(w: Int, h: Int): Pair<Int, Int> {
        val s = MASK_SIDE / max(w, h).toFloat()
        return max(1, (w * s).roundToInt()) to max(1, (h * s).roundToInt())
    }

    /** A mask that keeps the whole picture. */
    fun fullMask(w: Int, h: Int): Bitmap {
        val (mw, mh) = maskSize(w, h)
        return Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
    }

    /**
     * The person in [picture], as a mask the picture's shape. Blocking (a fraction of a second):
     * call it off the main thread. Throws when the engine can't.
     */
    fun personMask(picture: Bitmap): Bitmap {
        // the model reads 256 × 256; a modest copy is plenty to resample from
        val s = minOf(1f, 512f / max(picture.width, picture.height))
        val w = max(1, (picture.width * s).roundToInt())
        val h = max(1, (picture.height * s).roundToInt())
        val small = Bitmap.createScaledBitmap(picture, w, h, true).let {
            if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false)
        }
        val bytes = ByteBuffer.allocate(w * h * 4)
        small.copyPixelsToBuffer(bytes) // ARGB_8888 is laid out R, G, B, A in memory
        if (small !== picture) small.recycle()
        val m = designerPersonMask(bytes.array(), w.toUInt(), h.toUInt())
        val mw = m.width.toInt()
        val mh = m.height.toInt()
        // a firmer edge than the model's soft guess, then smoothly up to the mask's size
        val pixels = IntArray(mw * mh)
        for (i in pixels.indices) {
            val p = (m.data[i].toInt() and 0xFF) / 255f
            val firm = 1f / (1f + exp(-12f * (p - 0.5f)))
            val g = (firm * 255).roundToInt().coerceIn(0, 255)
            pixels[i] = Color.rgb(g, g, g)
        }
        val raw = Bitmap.createBitmap(pixels, mw, mh, Bitmap.Config.ARGB_8888)
        val (outW, outH) = maskSize(picture.width, picture.height)
        val out = Bitmap.createScaledBitmap(raw, outW, outH, true).copy(Bitmap.Config.ARGB_8888, true)
        raw.recycle()
        return out
    }

    /** Writes [mask] into [dir] under a new name, which it returns. */
    fun save(dir: File, mask: Bitmap): String {
        val name = "img_mask_${newId()}.png"
        FileOutputStream(File(dir, name)).use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return name
    }

    /** [mask] read back, editable, at the mask size for a [w] × [h] picture. */
    fun load(file: File, w: Int, h: Int): Bitmap {
        val (mw, mh) = maskSize(w, h)
        val read = DesignRenderer.decode(file, MASK_SIDE) ?: return fullMask(w, h)
        val sized = if (read.width == mw && read.height == mh) read else Bitmap.createScaledBitmap(read, mw, mh, true)
        val editable = sized.copy(Bitmap.Config.ARGB_8888, true)
        if (sized !== read) sized.recycle()
        read.recycle()
        return editable
    }

    /** Whites out [mask] where [keep] is true and blacks it where false: the whole picture back, or none of it. */
    fun fill(mask: Bitmap, keep: Boolean) {
        Canvas(mask).drawColor(if (keep) Color.WHITE else Color.BLACK)
    }

    /** Turns [mask] over: what was cut shows, what showed is cut. */
    fun invert(mask: Bitmap) {
        val px = IntArray(mask.width * mask.height)
        mask.getPixels(px, 0, mask.width, 0, 0, mask.width, mask.height)
        for (i in px.indices) {
            val g = 255 - Color.red(px[i])
            px[i] = Color.rgb(g, g, g)
        }
        mask.setPixels(px, 0, mask.width, 0, 0, mask.width, mask.height)
    }

    internal val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
}
