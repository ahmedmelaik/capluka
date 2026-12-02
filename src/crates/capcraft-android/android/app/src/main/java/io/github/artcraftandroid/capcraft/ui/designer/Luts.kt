package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * The user's imported looks: .cube LUTs as they are, and Lightroom presets (.xmp, .lrtemplate,
 * .dng, or a .zip of any of them) turned into .cube files, all kept in files/designer_luts. A layer
 * that uses one gets its own copy in the design's folder, so the design carries its look with it.
 */
object Luts {
    data class Entry(val file: File, val name: String)

    fun dir(context: Context) = File(context.applicationContext.filesDir, "designer_luts").apply { mkdirs() }

    /** The library, newest first. */
    fun list(context: Context): List<Entry> =
        dir(context).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".cube", true) }
            .sortedByDescending { it.lastModified() }
            .map { Entry(it, titleOf(it) ?: it.nameWithoutExtension) }

    /** A .cube file's TITLE, from its first lines. */
    private fun titleOf(f: File): String? = runCatching {
        f.bufferedReader().useLines { lines ->
            lines.take(20).firstOrNull { it.trim().startsWith("TITLE", true) }
                ?.substringAfter(' ')?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    fun delete(e: Entry) {
        e.file.delete()
    }

    /**
     * Imports the file at [uri] ([displayName] tells what it is), returning what was added: one
     * look, or several from a zip. Blocking: call it off the main thread.
     */
    fun import(context: Context, uri: Uri, displayName: String?): List<Entry> {
        val name = displayName ?: "look"
        val input = context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
        return input.use { stream ->
            if (name.endsWith(".zip", true)) {
                val added = mutableListOf<Entry>()
                ZipInputStream(stream.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        val inner = e.name.substringAfterLast('/')
                        if (inner.startsWith(".") || inner.startsWith("__")) continue
                        runCatching { importOne(context, inner, readCapped(zip)) }.getOrNull()?.let(added::add)
                    }
                }
                require(added.isNotEmpty()) { "لم أجد في الملف المضغوط ملفات LUT أو بريسيتات Lightroom" }
                added
            } else {
                listOf(importOne(context, name, readCapped(stream)))
            }
        }
    }

    /** At most 200 MB: a DNG preset is a whole photo, the XMP only a few kilobytes of it. */
    private fun readCapped(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() < 200 shl 20) { "الملف كبير جدًا" }
        }
        return out.toByteArray()
    }

    private fun importOne(context: Context, fileName: String, bytes: ByteArray): Entry {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val lut = when (ext) {
            "cube" -> LutMath.parseCube(String(bytes, Charsets.UTF_8)).let { if (it.title.isBlank()) Lut(it.size, it.data, base, it.domainMin, it.domainMax) else it }
            "xmp" -> LutMath.presetToLut(LutMath.parseXmp(String(bytes, Charsets.UTF_8), base))
            "lrtemplate" -> LutMath.presetToLut(LutMath.parseLrTemplate(String(bytes, Charsets.UTF_8), base))
            else -> {
                // a .dng preset, or anything else carrying an XMP packet
                val xmp = LutMath.xmpIn(bytes) ?: error("نوع الملف غير مدعوم: .$ext")
                LutMath.presetToLut(LutMath.parseXmp(xmp, base))
            }
        }
        val safe = base.replace(Regex("[^\\p{L}\\p{N}_ -]"), "").trim().replace(' ', '_').take(40).ifBlank { "look" }
        val file = File(dir(context), "${safe}_${newId().take(6)}.cube")
        file.writeText(LutMath.writeCube(lut))
        return Entry(file, lut.title.ifBlank { base })
    }

    /** The design's own copy of a library look (made the first time), by its name in [designDir]. */
    fun useIn(designDir: File, e: Entry): String {
        val name = "lut_" + e.file.name
        val copy = File(designDir, name)
        if (!copy.isFile) e.file.copyTo(copy, overwrite = true)
        return name
    }

    fun load(file: File): Lut? = runCatching { LutMath.parseCube(file.readText()) }.getOrNull()

    private val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors().coerceIn(1, 8))

    /** [src] with [lut] applied, as a new bitmap; the rows are shared across the phone's cores. */
    fun apply(src: Bitmap, lut: Lut): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val parts = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        val step = (h + parts - 1) / parts
        val jobs = (0 until parts).mapNotNull { i ->
            val from = i * step
            val to = minOf(h, from + step)
            if (from >= to) null else pool.submit { LutMath.apply(lut, px, w, from, to) }
        }
        jobs.forEach { it.get(60, TimeUnit.SECONDS) }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}
