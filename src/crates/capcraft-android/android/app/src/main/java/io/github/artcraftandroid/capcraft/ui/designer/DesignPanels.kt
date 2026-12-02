package io.github.artcraftandroid.capcraft.ui.designer

import android.graphics.Bitmap
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

internal val FILTER_NAMES = mapOf(
    FilterKind.None to "بدون",
    FilterKind.Mono to "أبيض وأسود",
    FilterKind.Sepia to "بني",
    FilterKind.Warm to "دافئ",
    FilterKind.Cool to "بارد",
    FilterKind.Vivid to "حيوي",
    FilterKind.Fade to "باهت",
    FilterKind.Noir to "داكن",
    FilterKind.Vintage to "عتيق",
)

private val SHAPE_NAMES = mapOf(
    ShapeKind.Rect to "مستطيل",
    ShapeKind.Circle to "دائرة",
    ShapeKind.Triangle to "مثلث",
    ShapeKind.Star to "نجمة",
    ShapeKind.Heart to "قلب",
    ShapeKind.Hexagon to "سداسي",
    ShapeKind.Diamond to "معيّن",
)

private fun pct(v: Float) = (v * 100).roundToInt().toString()

@Composable
internal fun PanelHost(
    panel: Panel,
    s: DesignEditorState,
    renderer: DesignRenderer,
    onClose: () -> Unit,
    onPickBackground: () -> Unit,
    onAddShape: (ShapeKind) -> Unit,
    onPickVideo: () -> Unit,
    onPreview: (Float) -> Unit,
    designDir: java.io.File,
) {
    Column(Modifier.fillMaxWidth().background(DC.Panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(panel.title, style = DC.Body, modifier = Modifier.weight(1f))
            TopIcon(LucideIcons.Check, "تم", onClick = onClose)
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            when (panel) {
                Panel.Fonts -> FontsPanel(s)
                Panel.TextStyles -> TextStylesPanel(s)
                Panel.TextColor -> TextColorPanel(s)
                Panel.Stroke -> StrokePanel(s)
                Panel.Shadow -> ShadowPanel(s)
                Panel.TextBg -> TextBgPanel(s)
                Panel.Spacing -> SpacingPanel(s)
                Panel.Curve -> CurvePanel(s)
                Panel.Opacity -> OpacityPanel(s)
                Panel.Motion -> MotionPanel(s, onPreview)
                Panel.Crop -> CropPanel(s, renderer)
                Panel.ImageShape -> ImageShapePanel(s)
                Panel.Stickers -> StickersPanel(s)
                Panel.Timing -> TimingPanel(s)
                Panel.Filters -> FiltersPanel(s, renderer, designDir)
                Panel.Adjust -> AdjustPanel(s)
                Panel.Corners -> CornersPanel(s)
                Panel.Border -> BorderPanel(s)
                Panel.ShapeFill -> ShapeFillPanel(s)
                Panel.ShapeStroke -> ShapeStrokePanel(s)
                Panel.Background -> BackgroundPanel(s, onPickBackground, onPickVideo, renderer, designDir)
                Panel.Size -> SizePanel(s)
                Panel.Shapes -> ShapesPanel(onAddShape)
                Panel.Layers -> LayersPanel(s)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FontsPanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fontsVersion by remember { mutableIntStateOf(0) }
    val fonts = remember(fontsVersion) { Fonts.all(context) }
    var deleting by remember { mutableStateOf<FontDef?>(null) }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                    Fonts.import(context, uri, name)
                }
            }
            r.onSuccess { id ->
                fontsVersion++
                s.edit<TextLayer> { it.copy(fontId = id) }
            }
            r.onFailure { Toast.makeText(context, it.message ?: "تعذّر إضافة الخط", Toast.LENGTH_SHORT).show() }
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        item {
            Column(
                Modifier
                    .width(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, DC.Accent, RoundedCornerShape(12.dp))
                    .clickable { pickFont.launch(arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream")) }
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(LucideIcons.Plus, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(26.dp))
                Text("خط من جهازك", style = DC.Tiny.copy(color = DC.Accent), maxLines = 1)
            }
        }
        items(fonts, key = { it.id }) { f ->
            val family = remember(f.id) { FontFamily(Fonts.typeface(context, f.id, false)) }
            val on = f.id == t.fontId
            Column(
                Modifier
                    .width(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) DC.Accent else DC.Card)
                    .combinedClickable(
                        onClick = { s.edit<TextLayer> { it.copy(fontId = f.id) } },
                        onLongClick = { if (f.user) deleting = f },
                    )
                    .padding(vertical = 10.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("أبجد", fontFamily = family, fontSize = 22.sp, color = DC.Text, maxLines = 1)
                Text(f.label, style = DC.Tiny.copy(color = if (on) Color.White else DC.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    SwitchRow("خط عريض", t.bold) { b -> s.edit<TextLayer> { it.copy(bold = b) } }
    Text("أضف خطوط TTF أو OTF من جهازك. اضغط مطولًا على خط أضفته لحذفه.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
    deleting?.let { f ->
        ConfirmDialog("حذف الخط «${f.label}»؟ النصوص التي تستخدمه ستظهر بخط الجهاز.", "حذف", onDismiss = { deleting = null }) {
            deleting = null
            Fonts.delete(context, f.id)
            fontsVersion++
        }
    }
}

/** A colour or, with a second colour, a gradient; shared by text and shapes. */
@Composable
private fun FillPicker(color: Int, gradTo: Int?, angle: Float, onColor: (Int) -> Unit, onGradient: (Int, Int?) -> Unit, onAngle: (Float) -> Unit, onDone: () -> Unit) {
    var gradient by remember { mutableStateOf(gradTo != null) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("لون", !gradient) { gradient = false; onGradient(color, null) }
        Chip("تدرّج", gradient) { gradient = true; if (gradTo == null) onGradient(GRADIENTS[1].first, GRADIENTS[1].second) }
    }
    if (!gradient) {
        ColorRow(color, onColor)
    } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        ) {
            items(GRADIENTS) { (a, b) ->
                val on = gradTo == b && color == a
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(a), Color(b))))
                        .border(if (on) 3.dp else 1.dp, if (on) DC.Accent else DC.Line, CircleShape)
                        .clickable { onGradient(a, b) },
                )
            }
        }
        Text("اللون الأول", style = DC.Tiny, modifier = Modifier.padding(start = 16.dp))
        ColorRow(color) { c -> onGradient(c, gradTo ?: c) }
        Text("اللون الثاني", style = DC.Tiny, modifier = Modifier.padding(start = 16.dp))
        ColorRow(gradTo) { c -> onGradient(color, c) }
        SliderRow("الاتجاه", angle, 0f..360f, { "${it.roundToInt()}°" }, onAngle, onDone)
    }
}

@Composable
private fun TextColorPanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    FillPicker(
        color = t.color,
        gradTo = t.gradTo,
        angle = t.gradAngle,
        onColor = { c -> s.edit<TextLayer> { it.copy(color = c, gradTo = null) } },
        onGradient = { a, b -> s.edit<TextLayer> { it.copy(color = a, gradTo = b) } },
        onAngle = { v -> s.edit<TextLayer>(live = true) { it.copy(gradAngle = v) } },
        onDone = s::settle,
    )
}

/** Looks a text can take at once, keeping its words, font and size. */
private val TEXT_STYLES: List<Pair<String, (TextLayer) -> TextLayer>> = listOf(
    "بسيط" to { t -> t.copy(strokeWidth = 0f, shadow = false, bg = false, gradTo = null) },
    "ظل ناعم" to { t -> t.copy(shadow = true, shadowColor = 0x80000000.toInt(), shadowBlur = 0.15f, shadowDistance = 0.05f, strokeWidth = 0f, bg = false) },
    "حدود" to { t -> t.copy(color = 0xFFFFFFFF.toInt(), strokeColor = 0xFF000000.toInt(), strokeWidth = 0.08f, shadow = false, bg = false, gradTo = null) },
    "مفرّغ" to { t -> t.copy(color = 0x00FFFFFF, strokeColor = 0xFFFFFFFF.toInt(), strokeWidth = 0.04f, shadow = false, bg = false, gradTo = null) },
    "نيون" to { t -> t.copy(color = 0xFFFFE4FA.toInt(), shadow = true, shadowColor = 0xFFFF2BD6.toInt(), shadowBlur = 0.4f, shadowDistance = 0f, strokeWidth = 0f, bg = false, gradTo = null) },
    "ثلاثي الأبعاد" to { t -> t.copy(color = 0xFFFACC15.toInt(), shadow = true, shadowColor = 0xFF7C2D12.toInt(), shadowBlur = 0.01f, shadowDistance = 0.07f, strokeWidth = 0f, bg = false, gradTo = null) },
    "لافتة" to { t -> t.copy(color = 0xFF111827.toInt(), bg = true, bgColor = 0xFFFACC15.toInt(), bgRadius = 0.2f, bgPadding = 0.35f, shadow = false, strokeWidth = 0f, gradTo = null) },
    "شريط" to { t -> t.copy(color = 0xFFFFFFFF.toInt(), bg = true, bgColor = 0xFF000000.toInt(), bgRadius = 0f, bgPadding = 0.3f, shadow = false, strokeWidth = 0f, gradTo = null) },
    "ملصق" to { t -> t.copy(color = 0xFFDC2626.toInt(), bold = true, bg = true, bgColor = 0xFFFFFFFF.toInt(), bgRadius = 1f, bgPadding = 0.5f, shadow = true, shadowColor = 0x40000000, shadowBlur = 0.2f, shadowDistance = 0.04f, strokeWidth = 0f, gradTo = null) },
    "غروب" to { t -> t.copy(color = 0xFFF97316.toInt(), gradTo = 0xFFEC4899.toInt(), gradAngle = 0f, strokeWidth = 0f, bg = false) },
    "ذهبي" to { t -> t.copy(color = 0xFFFDE68A.toInt(), gradTo = 0xFFB45309.toInt(), gradAngle = 90f, shadow = true, shadowColor = 0x66000000, shadowBlur = 0.08f, shadowDistance = 0.03f, strokeWidth = 0f, bg = false) },
)

@Composable
private fun TextStylesPanel(s: DesignEditorState) {
    s.selected as? TextLayer ?: return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        items(TEXT_STYLES) { (name, look) ->
            Chip(name, false) { s.edit<TextLayer> { look(it) } }
        }
    }
    Text("النمط يغيّر الألوان والحدود والظل والخلفية، ويُبقي النص والخط.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun StrokePanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    SliderRow("السماكة", t.strokeWidth, 0f..0.25f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(strokeWidth = v) } }, s::settle)
    ColorRow(t.strokeColor) { c ->
        s.edit<TextLayer> { it.copy(strokeColor = c, strokeWidth = if (it.strokeWidth == 0f) 0.06f else it.strokeWidth) }
    }
}

@Composable
private fun ShadowPanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    SwitchRow("إظهار الظل", t.shadow) { on -> s.edit<TextLayer> { it.copy(shadow = on) } }
    SliderRow("التمويه", t.shadowBlur, 0f..0.5f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(shadowBlur = v, shadow = true) } }, s::settle)
    SliderRow("المسافة", t.shadowDistance, 0f..0.3f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(shadowDistance = v, shadow = true) } }, s::settle)
    ColorRow(t.shadowColor) { c -> s.edit<TextLayer> { it.copy(shadowColor = c, shadow = true) } }
}

@Composable
private fun TextBgPanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    SwitchRow("خلفية خلف النص", t.bg) { on -> s.edit<TextLayer> { it.copy(bg = on) } }
    ColorRow(t.bgColor) { c -> s.edit<TextLayer> { it.copy(bgColor = c, bg = true) } }
    SliderRow("الهامش", t.bgPadding, 0f..1.2f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(bgPadding = v, bg = true) } }, s::settle)
    SliderRow("الزوايا", t.bgRadius, 0f..1.2f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(bgRadius = v, bg = true) } }, s::settle)
}

@Composable
private fun SpacingPanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    val d = s.design
    val maxSize = max(d.width, d.height) * 0.4f
    SliderRow("حجم الخط", t.size, 8f..maxSize, { it.roundToInt().toString() }, { v -> s.edit<TextLayer>(live = true) { it.copy(size = v) } }, s::settle)
    SliderRow("عرض السطر", t.boxWidth / d.width, 0.15f..1.5f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(boxWidth = v * d.width) } }, s::settle)
    SliderRow("بين الأسطر", t.lineSpacing, 0.6f..2.5f, { "%.1f".format(it) }, { v -> s.edit<TextLayer>(live = true) { it.copy(lineSpacing = v) } }, s::settle)
    SliderRow("بين الحروف", t.letterSpacing, -0.1f..0.6f, ::pct, { v -> s.edit<TextLayer>(live = true) { it.copy(letterSpacing = v) } }, s::settle)
    Text("التباعد بين الحروف يظهر في النصوص اللاتينية؛ الحروف العربية تبقى متصلة.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun CurvePanel(s: DesignEditorState) {
    val t = s.selected as? TextLayer ?: return
    SliderRow("التقوس", t.curve, -100f..100f, { it.roundToInt().toString() }, { v ->
        // a small dead zone round zero, so straight is easy to get back to
        val c = if (abs1(v) < 3f) 0f else v
        s.edit<TextLayer>(live = true) { it.copy(curve = c) }
    }, s::settle)
    Text("النص المقوّس يُكتب في سطر واحد.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
}

private fun abs1(v: Float) = if (v < 0) -v else v

// ---------------------------------------------------------------------------------------------
// Any layer

@Composable
private fun OpacityPanel(s: DesignEditorState) {
    val l = s.selected ?: return
    SliderRow("الشفافية", l.opacity, 0f..1f, ::pct, { v -> s.updateLayer(l.id, live = true) { it.withBase(opacity = v) } }, s::settle)
    Text("المزج مع ما تحته", style = DC.Small, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        items(BLEND_NAMES.entries.map { it.key to it.value }) { (b, name) ->
            Chip(name, l.blend == b) { s.updateLayer(l.id) { it.withBase(blend = b) } }
        }
    }
}

internal val BLEND_NAMES = linkedMapOf(
    BlendKind.Normal to "عادي",
    BlendKind.Multiply to "ضرب",
    BlendKind.Screen to "شاشة",
    BlendKind.Overlay to "تراكب",
    BlendKind.SoftLight to "ضوء ناعم",
    BlendKind.HardLight to "ضوء قوي",
    BlendKind.Darken to "تغميق",
    BlendKind.Lighten to "تفتيح",
    BlendKind.ColorDodge to "تفادي اللون",
    BlendKind.ColorBurn to "حرق اللون",
    BlendKind.Difference to "فرق",
    BlendKind.Exclusion to "استبعاد",
    BlendKind.Hue to "صبغة",
    BlendKind.Saturation to "تشبع",
    BlendKind.Color to "لون",
    BlendKind.Luminosity to "إضاءة",
)

// ---------------------------------------------------------------------------------------------
// Image

@Composable
private fun FiltersPanel(s: DesignEditorState, renderer: DesignRenderer, designDir: java.io.File) {
    val l = s.selected as? ImageLayer ?: return
    val thumb = remember(l.file) {
        renderer.bitmap(l.file)?.let { b ->
            val k = 160f / max(b.width, b.height)
            Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true).asImageBitmap()
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        items(FilterKind.entries.toList()) { f ->
            val on = l.filter == f
            Column(
                Modifier.width(72.dp).clickable { s.edit<ImageLayer> { it.copy(filter = f, filterAmount = if (it.filter == f) it.filterAmount else 1f) } },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(if (on) 2.dp else 0.dp, if (on) DC.Accent else Color.Transparent, RoundedCornerShape(10.dp))
                        .background(DC.Card),
                ) {
                    if (thumb != null) {
                        Image(
                            thumb,
                            contentDescription = FILTER_NAMES[f],
                            contentScale = ContentScale.Crop,
                            colorFilter = DesignRenderer.colorFilter(f, 1f, 0f, 0f, 0f)?.asComposeColorFilter(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Text(FILTER_NAMES[f].orEmpty(), style = DC.Tiny.copy(color = if (on) DC.Accent else DC.Text2), maxLines = 1)
            }
        }
    }
    if (l.filter != FilterKind.None) {
        SliderRow("القوة", l.filterAmount, 0f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(filterAmount = v) } }, s::settle)
    }
    Text("فلاترك: Lightroom و LUT", style = DC.Small, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
    LutRow(l.lut, renderer.bitmap(l.file), designDir) { name -> s.edit<ImageLayer> { it.copy(lut = name, lutAmount = 1f) } }
    if (l.lut != null) {
        SliderRow("قوة الفلتر", l.lutAmount, 0f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(lutAmount = v) } }, s::settle)
    }
}

/**
 * The imported looks: an import button, "none", then each look on a small copy of the picture.
 * Picking one hands back its name in the design's folder (copied there first), or null for none.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LutRow(current: String?, picture: Bitmap?, designDir: java.io.File, onPick: (String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Luts.Entry?>(null) }
    val entries by produceState(emptyList<Luts.Entry>(), version) {
        value = withContext(Dispatchers.IO) { Luts.list(context) }
    }
    val small = remember(picture) {
        picture?.let { b ->
            val k = 140f / max(b.width, b.height)
            Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                    val added = Luts.import(context, uri, name)
                    added to Luts.useIn(designDir, added.first())
                }
            }
            importing = false
            r.onSuccess { (added, first) ->
                version++
                onPick(first)
                if (added.size > 1) Toast.makeText(context, "تمت إضافة ${added.size} فلتر", Toast.LENGTH_SHORT).show()
            }
            r.onFailure { Toast.makeText(context, it.message ?: "تعذّر استيراد الملف", Toast.LENGTH_LONG).show() }
        }
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        item {
            Column(
                Modifier.width(72.dp).clickable(enabled = !importing) { pick.launch(arrayOf("*/*")) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, DC.Accent, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (importing) {
                        androidx.compose.material3.CircularProgressIndicator(color = DC.Accent, modifier = Modifier.size(22.dp))
                    } else {
                        Icon(LucideIcons.Plus, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(26.dp))
                    }
                }
                Text("استيراد", style = DC.Tiny.copy(color = DC.Accent), maxLines = 1)
            }
        }
        item {
            Column(Modifier.width(72.dp).clickable { onPick(null) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(if (current == null) 2.dp else 0.dp, if (current == null) DC.Accent else Color.Transparent, RoundedCornerShape(10.dp))
                        .background(DC.Card),
                ) {
                    small?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Text("بدون", style = DC.Tiny.copy(color = if (current == null) DC.Accent else DC.Text2), maxLines = 1)
            }
        }
        items(entries, key = { it.file.name }) { e ->
            val on = current == "lut_" + e.file.name
            val thumb by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, e.file.name, small) {
                value = withContext(Dispatchers.Default) {
                    val b = small ?: return@withContext null
                    val lut = Luts.load(e.file) ?: return@withContext null
                    runCatching { Luts.apply(b, lut).asImageBitmap() }.getOrNull()
                }
            }
            Column(
                Modifier.width(72.dp).combinedClickable(
                    onClick = { onPick(Luts.useIn(designDir, e)) },
                    onLongClick = { deleting = e },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(if (on) 2.dp else 0.dp, if (on) DC.Accent else Color.Transparent, RoundedCornerShape(10.dp))
                        .background(DC.Card),
                ) {
                    thumb?.let { Image(it, contentDescription = e.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Text(e.name, style = DC.Tiny.copy(color = if (on) DC.Accent else DC.Text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (entries.isEmpty()) {
        Text(
            "استورد ملفات LUT ‏(.cube) أو بريسيتات Lightroom ‏(.xmp و .lrtemplate و .dng)، أو ملف zip فيه مجموعة منها.",
            style = DC.Tiny,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    deleting?.let { e ->
        ConfirmDialog("حذف «${e.name}» من فلاترك؟ التصاميم التي تستخدمه تحتفظ بنسختها.", "حذف", onDismiss = { deleting = null }) {
            deleting = null
            Luts.delete(e)
            version++
        }
    }
}

@Composable
private fun AdjustPanel(s: DesignEditorState) {
    val l = s.selected as? ImageLayer ?: return
    SliderRow("السطوع", l.brightness, -1f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(brightness = v) } }, s::settle)
    SliderRow("التباين", l.contrast, -1f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(contrast = v) } }, s::settle)
    SliderRow("التشبع", l.saturation, -1f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(saturation = v) } }, s::settle)
    SliderRow("الضبابية", l.blur, 0f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(blur = v) } }, s::settle)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
        Chip("إعادة الضبط", false) { s.edit<ImageLayer> { it.copy(brightness = 0f, contrast = 0f, saturation = 0f, blur = 0f) } }
    }
}

@Composable
private fun CornersPanel(s: DesignEditorState) {
    val l = s.selected as? ImageLayer ?: return
    SliderRow("الاستدارة", l.corner, 0f..0.5f, { pct(it * 2) }, { v -> s.edit<ImageLayer>(live = true) { it.copy(corner = v) } }, s::settle)
}

@Composable
private fun BorderPanel(s: DesignEditorState) {
    val l = s.selected as? ImageLayer ?: return
    SliderRow("السماكة", l.borderWidth, 0f..0.1f, { pct(it * 10) }, { v -> s.edit<ImageLayer>(live = true) { it.copy(borderWidth = v) } }, s::settle)
    ColorRow(l.borderColor) { c ->
        s.edit<ImageLayer> { it.copy(borderColor = c, borderWidth = if (it.borderWidth == 0f) 0.02f else it.borderWidth) }
    }
}

// ---------------------------------------------------------------------------------------------
// Shape

@Composable
private fun ShapeFillPanel(s: DesignEditorState) {
    val l = s.selected as? ShapeLayer ?: return
    SwitchRow("تعبئة", l.fillOn) { on -> s.edit<ShapeLayer> { it.copy(fillOn = on) } }
    FillPicker(
        color = l.fill,
        gradTo = l.gradTo,
        angle = l.gradAngle,
        onColor = { c -> s.edit<ShapeLayer> { it.copy(fill = c, gradTo = null, fillOn = true) } },
        onGradient = { a, b -> s.edit<ShapeLayer> { it.copy(fill = a, gradTo = b, fillOn = true) } },
        onAngle = { v -> s.edit<ShapeLayer>(live = true) { it.copy(gradAngle = v) } },
        onDone = s::settle,
    )
    SliderRow("النسبة", l.h / l.w, 0.2f..3f, { "%.1f".format(it) }, { v -> s.edit<ShapeLayer>(live = true) { it.copy(h = it.w * v) } }, s::settle)
    if (l.kind == ShapeKind.Rect) {
        SliderRow("الزوايا", l.corner, 0f..0.5f, { pct(it * 2) }, { v -> s.edit<ShapeLayer>(live = true) { it.copy(corner = v) } }, s::settle)
    }
}

@Composable
private fun ShapeStrokePanel(s: DesignEditorState) {
    val l = s.selected as? ShapeLayer ?: return
    SliderRow("السماكة", l.strokeWidth, 0f..0.2f, { pct(it * 5) }, { v -> s.edit<ShapeLayer>(live = true) { it.copy(strokeWidth = v) } }, s::settle)
    ColorRow(l.strokeColor) { c ->
        s.edit<ShapeLayer> { it.copy(strokeColor = c, strokeWidth = if (it.strokeWidth == 0f) 0.04f else it.strokeWidth) }
    }
}

@Composable
private fun ShapesPanel(onAdd: (ShapeKind) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        items(ShapeKind.entries.toList()) { k ->
            Column(
                Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).background(DC.Card).clickable { onAdd(k) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ShapeIcon(k, Modifier.size(36.dp))
                Spacer(Modifier.size(4.dp))
                Text(SHAPE_NAMES[k].orEmpty(), style = DC.Tiny)
            }
        }
    }
}

@Composable
private fun ShapeIcon(kind: ShapeKind, modifier: Modifier) {
    Canvas(modifier) {
        val side = min(size.width, size.height) * 0.9f
        val path = DesignRenderer.shapePath(kind, side, side, 0.18f)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3B82F6.toInt() }
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            val count = nc.save()
            nc.translate(size.width / 2, size.height / 2)
            nc.drawPath(path, paint)
            nc.restoreToCount(count)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The design

@Composable
private fun BackgroundPanel(s: DesignEditorState, onPick: () -> Unit, onPickVideo: () -> Unit, renderer: DesignRenderer, designDir: java.io.File) {
    val bg = s.design.bg
    var tab by remember { mutableIntStateOf(if (bg.video != null) 3 else if (bg.image != null) 2 else if (bg.gradTo != null) 1 else 0) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("لون", tab == 0) { tab = 0 }
        Chip("تدرّج", tab == 1) { tab = 1 }
        Chip("صورة", tab == 2) { tab = 2 }
        Chip("فيديو", tab == 3) { tab = 3 }
    }
    if (bg.video != null && tab != 3) {
        Text("الخلفية الآن فيديو؛ أزِله من تبويب «فيديو» لتظهر هذه الخلفية.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
    }
    when (tab) {
        3 -> {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(if (bg.video == null) "اختر فيديو" else "تغيير الفيديو", onClick = onPickVideo)
                if (bg.video != null) Chip("إزالة الفيديو", false) { s.setBackground { it.copy(video = null, videoLength = 0f, videoStart = 0f) } }
            }
            if (bg.video != null) {
                Text("طول التصميم = طول الفيديو (حتى ${MAX_VIDEO_SECONDS.toInt()} ثانية). غيّر البداية من «المدة».", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
                SwitchRow("كتم صوت الفيديو", bg.muted) { on -> s.setBackground { it.copy(muted = on) } }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    items(FilterKind.entries.toList()) { f ->
                        Chip(FILTER_NAMES[f].orEmpty(), bg.imageFilter == f) { s.setBackground { it.copy(imageFilter = f) } }
                    }
                }
            } else {
                Text("اكتب على فيديو: يظهر الفيديو خلف التصميم، وتُصدّر النتيجة فيديو MP4 بصوته.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
            }
            return
        }
        0 -> ColorRow(if (bg.gradTo == null) bg.color else null) { c ->
            s.setBackground { it.copy(color = c, gradTo = null, transparent = false) }
        }
        1 -> {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                items(GRADIENTS) { (a, b) ->
                    val on = bg.gradTo == b && bg.color == a
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(a), Color(b))))
                            .border(if (on) 3.dp else 1.dp, if (on) DC.Accent else DC.Line, CircleShape)
                            .clickable { s.setBackground { it.copy(color = a, gradTo = b, transparent = false) } },
                    )
                }
            }
            if (bg.gradTo != null) {
                SliderRow("الاتجاه", bg.gradAngle, 0f..360f, { "${it.roundToInt()}°" }, { v -> s.setBackground(live = true) { it.copy(gradAngle = v) } }, s::settle)
            }
        }
        else -> {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton(if (bg.image == null) "اختر صورة" else "تغيير الصورة", onClick = onPick)
                if (bg.image != null) Chip("إزالة الصورة", false) { s.setBackground { it.copy(image = null) } }
            }
            if (bg.image != null) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    items(FilterKind.entries.toList()) { f ->
                        Chip(FILTER_NAMES[f].orEmpty(), bg.imageFilter == f) { s.setBackground { it.copy(imageFilter = f) } }
                    }
                }
                val file = bg.image
                if (file != null) {
                    Text("فلاترك: Lightroom و LUT", style = DC.Small, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
                    LutRow(bg.imageLut, renderer.bitmap(file), designDir) { name -> s.setBackground { it.copy(imageLut = name, imageLutAmount = 1f) } }
                    if (bg.imageLut != null) {
                        SliderRow("قوة الفلتر", bg.imageLutAmount, 0f..1f, ::pct, { v -> s.setBackground(live = true) { it.copy(imageLutAmount = v) } }, s::settle)
                    }
                }
            }
        }
    }
    if (bg.video == null) {
        SwitchRow("خلفية شفافة (PNG)", bg.transparent) { on -> s.setBackground { it.copy(transparent = on) } }
    }
}

// ---------------------------------------------------------------------------------------------
// Motion

@Composable
private fun MotionPanel(s: DesignEditorState, onPreview: (Float) -> Unit) {
    val l = s.selected ?: return
    val m = l.motion
    val len = s.design.length
    var tab by remember { mutableIntStateOf(0) }
    fun change(live: Boolean = false, f: (Motion) -> Motion) = s.updateLayer(l.id, live) { it.withBase(motion = f(it.motion)) }
    val start = m.start.coerceIn(0f, len)
    val end = (m.end ?: len).coerceIn(start, len)

    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("دخول", tab == 0) { tab = 0 }
        Chip("خروج", tab == 1) { tab = 1 }
        Chip("تكرار", tab == 2) { tab = 2 }
        Chip("التوقيت", tab == 3) { tab = 3 }
    }
    when (tab) {
        0, 1 -> {
            val entering = tab == 0
            val current = if (entering) m.inType else m.outType
            val kinds = ANIM_IN_NAMES.entries.filter { l is TextLayer || !isTextOnly(it.key) }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                items(kinds.map { it.key to it.value }) { (a, name) ->
                    Chip(if (!entering && isTextOnly(a)) name.replace("آلة كاتبة", "مسح") else name, current == a) {
                        change { if (entering) it.copy(inType = a) else it.copy(outType = a) }
                        if (a != AnimIn.None) {
                            onPreview(if (entering) start else (end - m.outDur - 0.4f).coerceAtLeast(start))
                        }
                    }
                }
            }
            if (current != AnimIn.None) {
                val dur = if (entering) m.inDur else m.outDur
                SliderRow("المدة", dur, 0.2f..3f, { "${formatSeconds(it)} ث" }, { v ->
                    change(live = true) { if (entering) it.copy(inDur = v) else it.copy(outDur = v) }
                }, s::settle)
            }
        }
        2 -> {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            ) {
                items(ANIM_LOOP_NAMES.entries.map { it.key to it.value }) { (a, name) ->
                    Chip(name, m.loop == a) {
                        change { it.copy(loop = a) }
                        if (a != AnimLoop.None) onPreview(start)
                    }
                }
            }
            if (m.loop != AnimLoop.None) {
                SliderRow("السرعة", m.loopSpeed, 0.2f..3f, { "×${"%.1f".format(Locale.US, it)}" }, { v ->
                    change(live = true) { it.copy(loopSpeed = v) }
                }, s::settle)
            }
        }
        else -> {
            SliderRow("يظهر عند", start, 0f..len, { formatSeconds(it) }, { v ->
                change(live = true) { it.copy(start = v.coerceAtMost((it.end ?: len) - 0.1f).coerceAtLeast(0f)) }
            }, s::settle)
            SliderRow("يختفي عند", end, 0f..len, { formatSeconds(it) }, { v ->
                change(live = true) { it.copy(end = if (v >= len - 0.05f) null else v.coerceAtLeast(it.start + 0.1f)) }
            }, s::settle)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                Chip("طوال المدة", m.start == 0f && m.end == null) { change { it.copy(start = 0f, end = null) } }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PrimaryButton("معاينة") { onPreview((start - 0.2f).coerceAtLeast(0f)) }
        if (m.active) Chip("إزالة الحركة", false) { change { Motion() } }
    }
}

@Composable
private fun TimingPanel(s: DesignEditorState) {
    val d = s.design
    val bg = d.bg
    if (bg.video != null) {
        val maxStart = (bg.videoLength - 0.5f).coerceAtLeast(0f)
        SliderRow("بداية الفيديو", bg.videoStart, 0f..maxStart.coerceAtLeast(0.01f), { formatSeconds(it) }, { v ->
            s.setBackground(live = true) { it.copy(videoStart = v.coerceIn(0f, maxStart)) }
        }, s::settle)
        Text(
            "طول التصميم ${formatSeconds(d.length)} ث من فيديو طوله ${formatSeconds(bg.videoLength)} ث" +
                if (bg.videoLength - bg.videoStart > MAX_VIDEO_SECONDS) " (يُقصّ عند ${MAX_VIDEO_SECONDS.toInt()} ث)" else "",
            style = DC.Tiny,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        SwitchRow("كتم صوت الفيديو", bg.muted) { on -> s.setBackground { it.copy(muted = on) } }
    } else {
        SliderRow("مدة الفيديو", d.duration, 1f..MAX_VIDEO_SECONDS, { "${it.roundToInt()} ث" }, { v ->
            s.preview(s.design.copy(duration = v.roundToInt().toFloat()))
        }, s::settle)
        Text("تُستخدم عند تصدير التصميم فيديو. أضف حركة لعنصر من زر «الحركة».", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun SizePanel(s: DesignEditorState) {
    val d = s.design
    var custom by remember { mutableStateOf(false) }
    Text("المقاس الحالي: ${d.width}×${d.height}", style = DC.Small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        items(SIZE_PRESETS) { p ->
            val on = p.w == d.width && p.h == d.height
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) DC.Accent else DC.Card)
                    .clickable { s.resize(p.w, p.h) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(p.label, style = DC.Small.copy(color = DC.Text), maxLines = 1)
                Text("${p.w}×${p.h}", style = DC.Tiny.copy(color = if (on) Color.White else DC.Text2))
            }
        }
        item {
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).background(DC.Card).clickable { custom = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("مخصص", style = DC.Small.copy(color = DC.Text))
                Text("…×…", style = DC.Tiny)
            }
        }
    }
    if (custom) {
        CustomSizeDialog(onDismiss = { custom = false }) { w, h ->
            custom = false
            s.resize(w, h)
        }
    }
}

@Composable
private fun LayersPanel(s: DesignEditorState) {
    val layers = s.design.layers
    if (layers.isEmpty()) {
        Text("لا توجد طبقات بعد. أضف نصًا أو صورة أو شكلًا.", style = DC.Small, modifier = Modifier.padding(16.dp))
        return
    }
    // the top of the stack first, as it is seen
    layers.asReversed().forEach { l ->
        val on = l.id == s.selectedId
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (on) DC.AccentSoft else Color.Transparent)
                .clickable { s.selectedId = l.id }
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when (l) {
                    is TextLayer -> LucideIcons.Type
                    is ImageLayer -> LucideIcons.Image
                    is ShapeLayer -> LucideIcons.Shapes
                },
                contentDescription = null,
                tint = if (l.hidden) DC.Text3 else DC.Text2,
                modifier = Modifier.size(18.dp),
            )
            Text(
                layerName(l),
                style = DC.Body.copy(color = if (l.hidden) DC.Text3 else DC.Text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            TopIcon(if (l.hidden) LucideIcons.EyeOff else LucideIcons.Eye, "إظهار") {
                s.updateLayer(l.id) { it.withBase(hidden = !it.hidden) }
            }
            TopIcon(if (l.locked) LucideIcons.Lock else LucideIcons.Unlock, "قفل") {
                s.updateLayer(l.id) { it.withBase(locked = !it.locked) }
            }
            TopIcon(LucideIcons.ChevronUp, "للأعلى", enabled = l.id != layers.last().id) { s.move(l.id, 1) }
            TopIcon(LucideIcons.ChevronDown, "للأسفل", enabled = l.id != layers.first().id) { s.move(l.id, -1) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Image: crop and shape

@Composable
private fun CropPanel(s: DesignEditorState, renderer: DesignRenderer) {
    val l = s.selected as? ImageLayer ?: return
    val bmp = renderer.bitmap(l.file)
    val ia = if (bmp != null) bmp.width / bmp.height.toFloat() else l.w / l.h
    // the frame keeps its area as its shape changes
    fun frame(ratio: Float): ImageLayer {
        val area = l.w * l.h
        val w = kotlin.math.sqrt(area * ratio)
        return l.copy(w = w, h = w / ratio, zoom = 1f, panX = 0f, panY = 0f)
    }
    val ratios = listOf("الأصلي" to ia, "١:١" to 1f, "٤:٥" to 0.8f, "٣:٤" to 0.75f, "١٦:٩" to 16f / 9f, "٩:١٦" to 9f / 16f)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        items(ratios) { (label, r) ->
            Chip(label, kotlin.math.abs(l.w / l.h - r) < 0.01f) { s.edit<ImageLayer> { frame(r) } }
        }
    }
    SliderRow("التكبير", l.zoom, 1f..4f, { "×${"%.1f".format(Locale.US, it)}" }, { v -> s.edit<ImageLayer>(live = true) { it.copy(zoom = v) } }, s::settle)
    SliderRow("أفقيًا", l.panX, -1f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(panX = v) } }, s::settle)
    SliderRow("رأسيًا", l.panY, -1f..1f, ::pct, { v -> s.edit<ImageLayer>(live = true) { it.copy(panY = v) } }, s::settle)
}

@Composable
private fun ImageShapePanel(s: DesignEditorState) {
    val l = s.selected as? ImageLayer ?: return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        item {
            Column(
                Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).background(if (l.shape == null) DC.Accent else DC.Card)
                    .clickable { s.edit<ImageLayer> { it.copy(shape = null) } }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(LucideIcons.Image, contentDescription = null, tint = DC.Text, modifier = Modifier.size(36.dp))
                Spacer(Modifier.size(4.dp))
                Text("بدون", style = DC.Tiny)
            }
        }
        items(ShapeKind.entries.toList()) { k ->
            Column(
                Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).background(if (l.shape == k) DC.Accent else DC.Card)
                    .clickable { s.edit<ImageLayer> { it.copy(shape = k) } }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ShapeIcon(k, Modifier.size(36.dp))
                Spacer(Modifier.size(4.dp))
                Text(SHAPE_NAMES[k].orEmpty(), style = DC.Tiny)
            }
        }
    }
    Text("لتغيير نسبة الشكل استخدم «اقتصاص».", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp))
}

// ---------------------------------------------------------------------------------------------
// Stickers

private val STICKERS = listOf(
    "الوجوه" to "😀 😂 🥰 😍 😎 🤩 🥳 😇 🤔 😴 😭 😡 🤯 🫶 👏 🙌 👍 🙏 💪 👑",
    "قلوب" to "❤️ 🧡 💛 💚 💙 💜 🤍 🖤 💖 💕 💯 ✨ ⭐ 🌟 💫 🔥 ⚡ 🌈 ☀️ 🌙",
    "مناسبات" to "🎉 🎊 🎁 🎂 🎈 🕌 🕋 📿 🌙 ⭐ 💍 💐 🌹 🌸 🌷 🎓 🏆 🥇 🎵 📸",
    "أشياء" to "☕ 🍕 🍔 🍰 🍩 🍉 🍓 🌴 🌍 ✈️ 🚗 🏠 💡 📚 💻 📱 🛍️ 💰 📅 📍",
).map { (name, list) -> name to list.split(' ').filter { it.isNotBlank() } }

@Composable
private fun StickersPanel(s: DesignEditorState) {
    STICKERS.forEach { (name, list) ->
        Text(name, style = DC.Small, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(list) { e ->
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).clickable {
                        val d = s.design
                        s.add(
                            TextLayer(
                                id = newId(),
                                t = Transform(d.width / 2f, d.height / 2f),
                                text = e,
                                fontId = "system",
                                size = minOf(d.width, d.height) * 0.22f,
                                boxWidth = d.width.toFloat(),
                            ),
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 28.sp) }
            }
        }
    }
}
