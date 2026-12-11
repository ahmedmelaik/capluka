package io.github.artcraftandroid.capcraft.ui

import android.content.Context
import android.graphics.Typeface
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import io.github.artcraftandroid.capcraft.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Capboda's palette, BadBoda IPTV's "Afterglow": a deep violet night, glass cards with a faint
 * light edge, a lavender accent with dark ink on it, and the icon's orange for warmth.
 */
object Palette {
    val Black = Color(0xFF0D0A19)
    /** The editor's chrome: top bar, timeline and dock. */
    val Chrome = Color(0xFF120E22)
    /** Panels and sheets over the editor. */
    val Panel = Color(0xFF1B1630)
    /** Cards and raised rows. */
    val Card = Color(0xFF241D3E)
    val CardPressed = Color(0xFF2A2347)
    val Divider = Color(0xFF2A2342)
    val Accent = Color(0xFFC3B2FF)
    /** Words on the accent: the Export button's dark ink. */
    val OnAccent = Color(0xFF1B1340)
    /** The brand's violet and orange, from the icon. */
    val Violet = Color(0xFF8B6CFF)
    val Orange = Color(0xFFFFB547)
    /** The editor's top part: top bar, preview surround and play bar. */
    val EditorTop = Color(0xFF120E22)
    /** The timeline and the bottom bar under it. */
    val Timeline = Color(0xFF161229)
    /** The bottom bar while a clip is selected, and the panels. */
    val DockSelected = Color(0xFF1E1835)
    /** The back button of a bottom bar level. */
    val DockBack = Color(0xFF2E2650)
    /** Labels and icons in the bottom bar. */
    val DockText = Color(0xFFDCD5F5)
    /** The resolution chip in the top bar. */
    val Chip = Color(0xFF241D3E)
    /** The "add audio" / "add text" rows and their tiles. */
    val HintRow = Color(0xFF1E1835)
    val HintIcon = Color(0xFF766E98)
    val Text = Color(0xFFF2EEFF)
    val TextSecondary = Color(0xFFA9A1C8)
    val TextTertiary = Color(0xFF6E6690)
    val Disabled = Color(0xFF4A4366)
    /** Timeline clip colours by row. */
    val TextClip = Color(0xFFE67300)
    /** Captions, a lighter amber than titles. */
    val CaptionClip = Color(0xFFDA9208)
    val EffectClip = Color(0xFF7E61EE)
    val FilterClip = Color(0xFFE36BBF)
    val StickerClip = Color(0xFFDCB108)
    val AudioClip = Color(0xFF2E2556)
    /** Beat marks on sound clips. */
    val Beat = Color(0xFFFFB547)
    val AudioWave = Color(0xFFB59CFF)
    val OverlayClip = Color(0xFF2A2342)
    val Danger = Color(0xFFFF8A9A)
}

/**
 * The app's font, as BadBoda IPTV's: Ubuntu for Latin letters and Noto Kufi Arabic for Arabic, in
 * one typeface, so "Export الفيديو" takes each from its own. Every weight is in it, so a bold or a
 * medium style picks the real one. Built once, before the first screen; [family] is the system
 * font until then.
 */
object AppFont {
    @Volatile
    var family: FontFamily = FontFamily.Default
        private set

    fun init(context: Context) {
        if (family != FontFamily.Default) return
        family = runCatching { build(context.applicationContext) }.getOrDefault(FontFamily.Default)
    }

    private fun build(context: Context): FontFamily {
        val res = context.resources
        fun family(vararg fonts: Pair<Int, Int>): android.graphics.fonts.FontFamily {
            val builder = android.graphics.fonts.FontFamily.Builder(
                android.graphics.fonts.Font.Builder(res, fonts[0].first).setWeight(fonts[0].second).build(),
            )
            for (i in 1 until fonts.size) {
                builder.addFont(android.graphics.fonts.Font.Builder(res, fonts[i].first).setWeight(fonts[i].second).build())
            }
            return builder.build()
        }
        val ubuntu = family(R.font.ubuntu_regular to 400, R.font.ubuntu_medium to 500, R.font.ubuntu_bold to 700)
        val kufi = family(R.font.noto_kufi_arabic_regular to 400, R.font.noto_kufi_arabic_medium to 500, R.font.noto_kufi_arabic_bold to 700)
        val typeface = Typeface.CustomFallbackBuilder(ubuntu)
            .addCustomFallback(kufi)
            .setSystemFallback("sans-serif")
            .build()
        return FontFamily(androidx.compose.ui.text.font.Typeface(typeface))
    }
}

/**
 * BadBoda's page background: the night with two violet glows, one high on the right and one low on
 * the left; on a light page, a lavender-white with soft lilac light.
 */
fun Modifier.afterglow(dark: Boolean = true): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val base = if (dark) Palette.Black else Color(0xFFECEEF6)
    val a = Brush.radialGradient(
        listOf((if (dark) Color(0xFF6B3FD6) else Color(0xFFDCD4FF)).copy(alpha = if (dark) 0.55f else 0.7f), Color.Transparent),
        center = Offset(w * 0.85f, h * 0.05f),
        radius = maxOf(w, h) * 0.6f,
    )
    val b = Brush.radialGradient(
        listOf((if (dark) Color(0xFF3C1F86) else Color(0xFFE9F0FF)).copy(alpha = if (dark) 0.45f else 0.8f), Color.Transparent),
        center = Offset(w * 0.05f, h * 0.55f),
        radius = maxOf(w, h) * 0.55f,
    )
    onDrawBehind {
        drawRect(base)
        drawRect(a)
        drawRect(b)
    }
}

object Type {
    val Title = TextStyle(fontFamily = AppFont.family, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val Body = TextStyle(fontFamily = AppFont.family, color = Palette.Text, fontSize = 14.sp)
    val BodyStrong = TextStyle(fontFamily = AppFont.family, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val Small = TextStyle(fontFamily = AppFont.family, color = Palette.TextSecondary, fontSize = 12.sp)
    val Tiny = TextStyle(fontFamily = AppFont.family, color = Palette.TextSecondary, fontSize = 10.sp)
    val DockLabel = TextStyle(fontFamily = AppFont.family, color = Palette.Text, fontSize = 10.sp)
}

@Composable
fun CapCraftTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val typography = remember {
        AppFont.init(context)
        val f = AppFont.family
        val d = Typography()
        Typography(
            displayLarge = d.displayLarge.copy(fontFamily = f),
            displayMedium = d.displayMedium.copy(fontFamily = f),
            displaySmall = d.displaySmall.copy(fontFamily = f),
            headlineLarge = d.headlineLarge.copy(fontFamily = f),
            headlineMedium = d.headlineMedium.copy(fontFamily = f),
            headlineSmall = d.headlineSmall.copy(fontFamily = f),
            titleLarge = d.titleLarge.copy(fontFamily = f),
            titleMedium = d.titleMedium.copy(fontFamily = f),
            titleSmall = d.titleSmall.copy(fontFamily = f),
            bodyLarge = d.bodyLarge.copy(fontFamily = f),
            bodyMedium = d.bodyMedium.copy(fontFamily = f),
            bodySmall = d.bodySmall.copy(fontFamily = f),
            labelLarge = d.labelLarge.copy(fontFamily = f),
            labelMedium = d.labelMedium.copy(fontFamily = f),
            labelSmall = d.labelSmall.copy(fontFamily = f),
        )
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Palette.OnAccent,
            secondary = Color(0xFFE2A9FF),
            background = Palette.Black,
            surface = Palette.Panel,
            onSurface = Palette.Text,
            onBackground = Palette.Text,
            surfaceVariant = Color(0xFF2A2342),
            onSurfaceVariant = Palette.TextSecondary,
            outline = Color(0x2EFFFFFF),
            error = Palette.Danger,
        ),
        typography = typography,
    ) {
        CompositionLocalProvider(LocalTextStyle provides typography.bodyMedium, content = content)
    }
}
