package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * A font the designer offers. [file] is under assets/designer/fonts (SIL Open Font License, see
 * assets/designer/fonts/licenses), or, for a font the user added, under files/designer_fonts;
 * null for the phone's own fonts. A [variable] font gets its bold from its weight axis, a static
 * one from [boldFile] or, without one, from synthetic bold.
 */
data class FontDef(
    val id: String,
    val label: String,
    val file: String?,
    val boldFile: String? = null,
    val variable: Boolean = false,
    /** Added by the user: [file] is a name in [Fonts.userDir]. */
    val user: Boolean = false,
)

object Fonts {
    val builtIn: List<FontDef> = listOf(
        FontDef("cairo", "القاهرة", "Cairo-VF.ttf", variable = true),
        FontDef("tajawal", "تجوال", "Tajawal-Regular.ttf", "Tajawal-Bold.ttf"),
        FontDef("amiri", "أميري", "Amiri-Regular.ttf", "Amiri-Bold.ttf"),
        FontDef("ruqaa", "رقعة", "ArefRuqaa-Regular.ttf", "ArefRuqaa-Bold.ttf"),
        FontDef("reemkufi", "ريم كوفي", "ReemKufi-VF.ttf", variable = true),
        FontDef("notokufi", "نوتو كوفي", "NotoKufiArabic-VF.ttf", variable = true),
        FontDef("messiri", "المسيري", "ElMessiri-VF.ttf", variable = true),
        FontDef("changa", "تشانجا", "Changa-VF.ttf", variable = true),
        FontDef("lalezar", "لاله زار", "Lalezar-Regular.ttf"),
        FontDef("lemonada", "ليمونادة", "Lemonada-VF.ttf", variable = true),
        FontDef("marhey", "مرحي", "Marhey-VF.ttf", variable = true),
        FontDef("rakkas", "رقاص", "Rakkas-Regular.ttf"),
        FontDef("jomhuria", "جمهورية", "Jomhuria-Regular.ttf"),
        FontDef("vibes", "فايبز", "Vibes-Regular.ttf"),
        FontDef("system", "خط الجهاز", null),
        FontDef("serif", "نسخ الجهاز", null),
    )

    private const val USER_PREFIX = "user:"

    private val cache = ConcurrentHashMap<String, Typeface>()

    fun userDir(context: Context) = File(context.applicationContext.filesDir, "designer_fonts").apply { mkdirs() }

    /** The fonts the user added, newest first. */
    fun user(context: Context): List<FontDef> =
        userDir(context).listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(".ttf", true) || it.name.endsWith(".otf", true)) }
            .sortedByDescending { it.lastModified() }
            .map { FontDef(USER_PREFIX + it.name, it.nameWithoutExtension.replace('_', ' ').take(20), it.name, user = true) }

    /** Everything offered: the user's own fonts first. */
    fun all(context: Context): List<FontDef> = user(context) + builtIn

    fun def(context: Context, id: String): FontDef =
        if (id.startsWith(USER_PREFIX)) {
            val name = id.removePrefix(USER_PREFIX)
            FontDef(id, name.substringBeforeLast('.'), name, user = true)
        } else {
            builtIn.firstOrNull { it.id == id } ?: builtIn.first()
        }

    fun typeface(context: Context, id: String, bold: Boolean): Typeface =
        cache.getOrPut("$id:$bold") { load(context.applicationContext, def(context, id), bold) }

    private fun load(context: Context, f: FontDef, bold: Boolean): Typeface = runCatching {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        when {
            f.user -> {
                val file = File(userDir(context), f.file ?: "")
                // a font the user since deleted falls back to the phone's
                if (!file.isFile) return@runCatching Typeface.create(Typeface.DEFAULT, style)
                val base = Typeface.Builder(file).build() ?: Typeface.DEFAULT
                if (bold) Typeface.create(base, Typeface.BOLD) else base
            }
            f.file == null -> Typeface.create(if (f.id == "serif") Typeface.SERIF else Typeface.DEFAULT, style)
            f.variable -> Typeface.Builder(context.assets, "designer/fonts/${f.file}")
                .setFontVariationSettings("'wght' ${if (bold) 700 else 400}")
                .build() ?: Typeface.DEFAULT
            bold && f.boldFile != null -> Typeface.createFromAsset(context.assets, "designer/fonts/${f.boldFile}")
            else -> {
                val base = Typeface.createFromAsset(context.assets, "designer/fonts/${f.file}")
                if (bold) Typeface.create(base, Typeface.BOLD) else base
            }
        }
    }.getOrElse { Typeface.DEFAULT }

    /**
     * Copies the font at [uri] in, after checking the phone can read it as one. Returns its id.
     * Blocking: call it off the main thread.
     */
    fun import(context: Context, uri: Uri, displayName: String?): String {
        val dir = userDir(context)
        val base = (displayName ?: "font").substringBeforeLast('.')
            .replace(Regex("[^\\p{L}\\p{N}_ -]"), "").trim().replace(' ', '_').take(40).ifBlank { "font" }
        val ext = if (displayName?.endsWith(".otf", true) == true) "otf" else "ttf"
        var name = "$base.$ext"
        var n = 2
        while (File(dir, name).exists()) name = "${base}_${n++}.$ext"
        val out = File(dir, name)
        val input = context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")
        input.use { i -> FileOutputStream(out).use { o -> i.copyTo(o) } }
        val ok = runCatching { Typeface.Builder(out).build() }.getOrNull()
        if (ok == null) {
            out.delete()
            error("هذا الملف ليس خطًا صالحًا")
        }
        return USER_PREFIX + name
    }

    fun delete(context: Context, id: String) {
        if (!id.startsWith(USER_PREFIX)) return
        File(userDir(context), id.removePrefix(USER_PREFIX)).delete()
        cache.keys.filter { it.startsWith("$id:") }.forEach { cache.remove(it) }
    }
}
