package io.github.artcraftandroid.capcraft.ui.designer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The designs on the phone: one folder per design under files/designs, holding design.json, the
 * pictures it uses and thumb.jpg. All of it is blocking file work: call it off the main thread.
 */
class DesignStore(context: Context) {
    private val app = context.applicationContext
    val root: File = File(app.filesDir, "designs").apply { mkdirs() }

    fun dir(id: String) = File(root, id)

    fun list(): List<DesignSummary> =
        root.listFiles().orEmpty()
            .filter { it.isDirectory && File(it, "design.json").isFile }
            .mapNotNull { folder ->
                runCatching {
                    val o = JSONObject(File(folder, "design.json").readText())
                    DesignSummary(
                        id = o.getString("id"),
                        name = o.optString("name", "تصميم"),
                        width = o.optInt("width", 1080),
                        height = o.optInt("height", 1080),
                        updated = o.optLong("updated"),
                        thumb = File(folder, "thumb.jpg"),
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.updated }

    fun load(id: String): Design = designFrom(JSONObject(File(dir(id), "design.json").readText()))

    /** Writes [d] (stamped with the time) by replacing the old file whole, so a crash can't leave half of it. */
    fun save(d: Design): Design {
        val stamped = d.copy(updated = System.currentTimeMillis())
        val folder = dir(d.id).apply { mkdirs() }
        val tmp = File(folder, "design.json.${System.nanoTime()}.tmp")
        tmp.writeText(stamped.toJson().toString())
        if (!tmp.renameTo(File(folder, "design.json"))) {
            File(folder, "design.json").writeText(tmp.readText())
            tmp.delete()
        }
        return stamped
    }

    fun saveThumb(d: Design) {
        val longest = max(d.width, d.height).toFloat()
        val outW = (d.width * (480f / longest)).roundToInt().coerceAtLeast(1)
        val frame = d.bg.video?.let { VideoFiles.frame(File(dir(d.id), it), d.bg.videoStart, 480, 480) }
        val bmp = DesignRenderer(app, dir(d.id), maxImageSide = 640).render(d, outW, null, frame)
        frame?.recycle()
        FileOutputStream(File(dir(d.id), "thumb.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
    }

    fun create(name: String, w: Int, h: Int): Design {
        val d = Design(id = newId(), name = name, width = w, height = h)
        return save(d).also { runCatching { saveThumb(it) } }
    }

    /** A design the size of the picture at [uri], with the picture as its background. */
    fun createFromImage(name: String, uri: Uri): Design {
        val id = newId()
        val img = importImage(id, uri)
        val d = Design(id = id, name = name, width = img.w, height = img.h, bg = Background(image = img.file))
        return save(d).also { runCatching { saveThumb(it) } }
    }

    /** A design the size of the video at [uri] (at most 1920 on its longer side), playing it as its background. */
    fun createFromVideo(name: String, uri: Uri): Design {
        val id = newId()
        val v = VideoFiles.import(app, dir(id), uri)
        val s = minOf(1f, 1920f / max(v.w, v.h))
        val w = ((v.w * s).roundToInt() / 2) * 2
        val h = ((v.h * s).roundToInt() / 2) * 2
        val d = Design(id = id, name = name, width = w.coerceAtLeast(16), height = h.coerceAtLeast(16), bg = Background(video = v.file, videoLength = v.length))
        return save(d).also { runCatching { saveThumb(it) } }
    }

    fun importVideo(designId: String, uri: Uri): VideoFiles.Imported = VideoFiles.import(app, dir(designId).apply { mkdirs() }, uri)

    fun createFromTemplate(t: Template): Design {
        val d = t.build(newId()).copy(name = nextName(t.name))
        return save(d).also { runCatching { saveThumb(it) } }
    }

    /**
     * A collage of 2 … 9 pictures, each in a cell of a grid that suits how many there are, cropped to
     * fill its cell (each can be panned later from Crop).
     */
    fun createCollage(name: String, uris: List<Uri>): Design {
        val pics = uris.take(9)
        require(pics.size >= 2) { "اختر صورتين على الأقل" }
        val id = newId()
        val n = pics.size
        val w = 1080
        val h = if (n == 5 || n == 6) 1350 else 1080
        val gap = 14f
        val cells = mutableListOf<android.graphics.RectF>()
        if (n == 3) {
            val cw = (w - gap * 3) / 2
            val ch = (h - gap * 3) / 2
            cells += android.graphics.RectF(gap, gap, gap + cw, h - gap)
            cells += android.graphics.RectF(gap * 2 + cw, gap, w - gap, gap + ch)
            cells += android.graphics.RectF(gap * 2 + cw, gap * 2 + ch, w - gap, h - gap)
        } else {
            val rows = when (n) {
                2 -> listOf(2)
                4 -> listOf(2, 2)
                5 -> listOf(2, 3)
                6 -> listOf(2, 2, 2)
                7 -> listOf(2, 3, 2)
                8 -> listOf(3, 2, 3)
                else -> listOf(3, 3, 3)
            }
            val rh = (h - gap * (rows.size + 1)) / rows.size
            rows.forEachIndexed { r, count ->
                val cw = (w - gap * (count + 1)) / count
                val top = gap + r * (rh + gap)
                for (c in 0 until count) {
                    val left = gap + c * (cw + gap)
                    cells += android.graphics.RectF(left, top, left + cw, top + rh)
                }
            }
        }
        val layers = pics.mapIndexed { i, uri ->
            val img = importImage(id, uri)
            val cell = cells[i]
            ImageLayer(
                id = newId(),
                t = Transform(cell.centerX(), cell.centerY()),
                file = img.file,
                w = cell.width(),
                h = cell.height(),
                corner = 0.04f,
            )
        }
        val d = Design(id = id, name = name, width = w, height = h, layers = layers)
        return save(d).also { runCatching { saveThumb(it) } }
    }

    /** The design's folder as one file to send (a zip), in the cache folder the app shares from. */
    fun exportPackage(id: String): File {
        val d = load(id)
        val out = File(app.cacheDir, "exports").apply { mkdirs() }
        val safe = d.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40).ifBlank { "design" }
        val file = File(out, "$safe.capluka")
        java.util.zip.ZipOutputStream(FileOutputStream(file)).use { zip ->
            dir(id).listFiles().orEmpty()
                .filter { it.isFile && it.name != "thumb.jpg" && !it.name.endsWith(".tmp") }
                .forEach { f ->
                    zip.putNextEntry(java.util.zip.ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
        return file
    }

    /**
     * A design from a file [exportPackage] made. Only plain file names are taken from it (nothing
     * can be written outside the new design's folder), and at most 1 GB.
     */
    fun importPackage(uri: Uri): Design {
        val id = newId()
        val folder = dir(id).apply { mkdirs() }
        val plain = Regex("[A-Za-z0-9_.\\-]+")
        var total = 0L
        try {
            val input = app.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
            java.util.zip.ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    if (e.isDirectory || !plain.matches(name) || name.startsWith(".")) continue
                    FileOutputStream(File(folder, name)).use { o ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            total += n
                            require(total < 1L shl 30) { "الملف كبير جدًا" }
                            o.write(buf, 0, n)
                        }
                    }
                }
            }
            val json = File(folder, "design.json")
            require(json.isFile) { "هذا ليس ملف تصميم" }
            val d = designFrom(JSONObject(json.readText())).copy(id = id)
            return save(d).also { runCatching { saveThumb(it) } }
        } catch (e: Throwable) {
            folder.deleteRecursively()
            throw e
        }
    }

    fun delete(id: String) {
        dir(id).deleteRecursively()
        val lib = library()
        if (id in lib.favorites || lib.placement.containsKey(id)) {
            saveLibrary(lib.copy(favorites = lib.favorites - id, placement = lib.placement - id))
        }
    }

    // -----------------------------------------------------------------------------------------
    // Folders and favourites: one small file beside the designs

    data class Folder(val id: String, val name: String)

    data class Library(
        val folders: List<Folder> = emptyList(),
        val favorites: Set<String> = emptySet(),
        /** Design id to folder id. */
        val placement: Map<String, String> = emptyMap(),
    )

    private val libraryFile get() = File(root, "library.json")

    @Synchronized
    fun library(): Library = runCatching {
        val o = JSONObject(libraryFile.readText())
        val fa = o.optJSONArray("folders") ?: org.json.JSONArray()
        val folders = (0 until fa.length()).mapNotNull { i ->
            fa.optJSONObject(i)?.let { Folder(it.getString("id"), it.optString("name", "مجلد")) }
        }
        val fav = o.optJSONArray("favorites") ?: org.json.JSONArray()
        val pl = o.optJSONObject("placement") ?: JSONObject()
        Library(
            folders = folders,
            favorites = (0 until fav.length()).map { fav.getString(it) }.toSet(),
            placement = pl.keys().asSequence().associateWith { pl.getString(it) }.filterValues { v -> folders.any { it.id == v } },
        )
    }.getOrDefault(Library())

    @Synchronized
    fun saveLibrary(lib: Library) {
        val o = JSONObject()
        o.put("folders", org.json.JSONArray().apply { lib.folders.forEach { f -> put(JSONObject().put("id", f.id).put("name", f.name)) } })
        o.put("favorites", org.json.JSONArray().apply { lib.favorites.forEach { put(it) } })
        o.put("placement", JSONObject().apply { lib.placement.forEach { (k, v) -> put(k, v) } })
        val tmp = File(root, "library.json.${System.nanoTime()}.tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(libraryFile)) {
            libraryFile.writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun createFolder(name: String): Folder {
        val f = Folder(newId(), name)
        val lib = library()
        saveLibrary(lib.copy(folders = lib.folders + f))
        return f
    }

    fun renameFolder(id: String, name: String) {
        val lib = library()
        saveLibrary(lib.copy(folders = lib.folders.map { if (it.id == id) it.copy(name = name) else it }))
    }

    /** Takes the folder away; its designs stay, out of any folder. */
    fun deleteFolder(id: String) {
        val lib = library()
        saveLibrary(lib.copy(folders = lib.folders.filterNot { it.id == id }, placement = lib.placement.filterValues { it != id }))
    }

    fun moveToFolder(designId: String, folderId: String?) {
        val lib = library()
        saveLibrary(lib.copy(placement = if (folderId == null) lib.placement - designId else lib.placement + (designId to folderId)))
    }

    fun setFavorite(designId: String, on: Boolean) {
        val lib = library()
        saveLibrary(lib.copy(favorites = if (on) lib.favorites + designId else lib.favorites - designId))
    }

    /** The design as a PDF page at print quality (300 dots an inch), text kept sharp, in Download/Capluka. */
    fun exportPdf(d: Design, time: Float? = null): Uri {
        val points = 72f / 300f
        val pw = (d.width * points).roundToInt().coerceAtLeast(1)
        val ph = (d.height * points).roundToInt().coerceAtLeast(1)
        val doc = android.graphics.pdf.PdfDocument()
        try {
            val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pw, ph, 1).create())
            val frame = d.bg.video?.let { VideoFiles.frame(File(dir(d.id), it), d.bg.videoStart + (time ?: 0f), d.width, d.height) }
            DesignRenderer(app, dir(d.id), maxImageSide = max(d.width, d.height).coerceAtMost(4096)).draw(page.canvas, d, pw / d.width.toFloat(), time, frame)
            frame?.recycle()
            doc.finishPage(page)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safe = d.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "${safe}_$stamp.pdf")
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Capluka")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("تعذّر إنشاء ملف PDF")
            try {
                val out = resolver.openOutputStream(uri) ?: error("تعذّر كتابة ملف PDF")
                out.use { doc.writeTo(it) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        } finally {
            doc.close()
        }
    }

    fun rename(id: String, name: String) {
        save(load(id).copy(name = name))
    }

    fun duplicate(id: String, copySuffix: String): Design {
        val src = load(id)
        val newId = newId()
        dir(id).copyRecursively(dir(newId), overwrite = true)
        val d = save(src.copy(id = newId, name = src.name + copySuffix))
        runCatching { saveThumb(d) }
        return d
    }

    /** Unused names "تصميم 1", "تصميم 2"… */
    fun nextName(base: String): String {
        val taken = list().map { it.name }.toSet()
        var n = 1
        while ("$base $n" in taken) n++
        return "$base $n"
    }

    data class Imported(val file: String, val w: Int, val h: Int)

    /**
     * Copies the picture at [uri] into the design's folder, upright (EXIF orientation applied) and at
     * most [maxSide] pixels on its longer side. Pictures with transparency stay PNG.
     */
    fun importImage(designId: String, uri: Uri, maxSide: Int = 3000): Imported {
        val folder = dir(designId).apply { mkdirs() }
        val tmp = File(folder, "import.tmp")
        try {
            val input = app.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
            input.use { i -> FileOutputStream(tmp).use { o -> i.copyTo(o) } }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "not a picture" }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            var bmp = BitmapFactory.decodeFile(tmp.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("cannot decode")
            val longer = max(bmp.width, bmp.height)
            if (longer > maxSide) {
                val s = maxSide / longer.toFloat()
                val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt(), (bmp.height * s).roundToInt(), true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            val degrees = runCatching {
                when (ExifInterface(tmp.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }.getOrDefault(0f)
            if (degrees != 0f) {
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
            val keepAlpha = bmp.hasAlpha() && (bounds.outMimeType == "image/png" || bounds.outMimeType == "image/webp")
            val name = "img_${newId()}.${if (keepAlpha) "png" else "jpg"}"
            FileOutputStream(File(folder, name)).use {
                if (keepAlpha) bmp.compress(Bitmap.CompressFormat.PNG, 100, it) else bmp.compress(Bitmap.CompressFormat.JPEG, 92, it)
            }
            val result = Imported(name, bmp.width, bmp.height)
            bmp.recycle()
            return result
        } finally {
            tmp.delete()
        }
    }

    /** Deletes pictures in the design's folder that nothing uses any more. */
    fun cleanUnused(d: Design) {
        val used = buildSet {
            d.bg.image?.let(::add)
            d.bg.video?.let(::add)
            d.layers.filterIsInstance<ImageLayer>().forEach { l ->
                add(l.file)
                l.mask?.let(::add)
            }
        }
        dir(d.id).listFiles().orEmpty()
            .filter { (it.name.startsWith("img_") || it.name.startsWith("vid_")) && it.name !in used }
            .forEach { it.delete() }
    }

    /**
     * Renders [d] at [factor] times its size into the gallery (Pictures/Capluka) and returns the new
     * picture's uri. Very large sizes are brought down to what the phone can hold.
     */
    fun export(d: Design, factor: Float, png: Boolean, time: Float? = null): Uri {
        var f = factor
        val maxSide = 8192f
        val maxPixels = 40_000_000f
        f = minOf(f, maxSide / d.width, maxSide / d.height)
        val pixels = d.width * f * d.height * f
        if (pixels > maxPixels) f *= sqrt(maxPixels / pixels)
        val outW = (d.width * f).roundToInt().coerceAtLeast(1)
        val outLonger = max(outW, (d.height * f).roundToInt())
        val renderer = DesignRenderer(app, dir(d.id), maxImageSide = outLonger.coerceAtMost(4096))
        val frame = d.bg.video?.let { VideoFiles.frame(File(dir(d.id), it), d.bg.videoStart + (time ?: 0f), outW, outLonger) }
        val bmp = renderer.render(d, outW, time, frame)
        frame?.recycle()
        try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safe = d.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
            val ext = if (png) "png" else "jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "${safe}_$stamp.$ext")
                put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Capluka")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: error("cannot create the picture")
            try {
                val out = resolver.openOutputStream(uri) ?: error("cannot write the picture")
                out.use {
                    if (png) bmp.compress(Bitmap.CompressFormat.PNG, 100, it) else bmp.compress(Bitmap.CompressFormat.JPEG, 95, it)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        } finally {
            bmp.recycle()
        }
    }
}
