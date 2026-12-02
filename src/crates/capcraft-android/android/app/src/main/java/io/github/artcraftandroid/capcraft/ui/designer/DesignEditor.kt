package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

/** The panels that open above the tool bar. */
internal enum class Panel(val title: String, val global: Boolean = false) {
    Fonts("الخط"),
    TextStyles("أنماط النص"),
    TextColor("لون النص"),
    Stroke("حدود النص"),
    Shadow("الظل"),
    TextBg("خلفية النص"),
    Spacing("التباعد والحجم"),
    Curve("تقوس النص"),
    Opacity("الشفافية والمزج"),
    Motion("الحركة"),
    Crop("اقتصاص"),
    ImageShape("شكل الصورة"),
    Filters("الفلاتر"),
    Adjust("ضبط الصورة"),
    Corners("الزوايا"),
    Border("الإطار"),
    ShapeFill("التعبئة"),
    ShapeStroke("الحدود"),
    Background("الخلفية", global = true),
    Size("المقاس", global = true),
    Shapes("الأشكال", global = true),
    Layers("الطبقات", global = true),
    Timing("المدة", global = true),
    Stickers("ملصقات", global = true),
}

private enum class PickFor { Add, Replace, Background, BackgroundVideo }

@Composable
internal fun DesignEditor(store: DesignStore, id: String, close: () -> Unit) {
    var state by remember(id) { mutableStateOf<DesignEditorState?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        runCatching { withContext(Dispatchers.IO) { store.load(id) } }
            .onSuccess { state = DesignEditorState(it) }
            .onFailure { error = it.message ?: "تعذّر فتح التصميم" }
    }
    val s = state
    if (s == null) {
        BackHandler(onBack = close)
        Box(Modifier.fillMaxSize().background(DC.Bg), contentAlignment = Alignment.Center) {
            val e = error
            if (e == null) {
                CircularProgressIndicator(color = DC.Accent)
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("تعذّر فتح التصميم", style = DC.Title)
                    Text(e, style = DC.Small)
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("رجوع", onClick = close)
                }
            }
        }
        return
    }
    EditorBody(store, s, close)
}

@Composable
private fun EditorBody(store: DesignStore, s: DesignEditorState, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val designId = s.design.id
    val renderer = remember(s) { DesignRenderer(context, store.dir(designId)) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var editingText by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var pickFor by remember { mutableStateOf(PickFor.Add) }
    /** The moment shown (seconds), or null to show every layer in place for editing. */
    var time by remember { mutableStateOf<Float?>(null) }
    var playing by remember { mutableStateOf(false) }
    var playToken by remember { mutableIntStateOf(0) }
    /** The image layer whose mask is being painted, and whether to start with the person cutout. */
    var masking by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    /** Where a picked colour goes while the eyedropper is out. */
    var eyedrop by remember { mutableStateOf<((Int) -> Unit)?>(null) }
    /** The layer whose look "copy style" took. */
    var styleClip by remember { mutableStateOf<Layer?>(null) }

    val bg = s.design.bg
    val videoFile = bg.video?.let { File(store.dir(designId), it) }
    val preview = remember(videoFile?.path) { videoFile?.let { VideoPreview(it) } }
    DisposableEffect(preview) { onDispose { preview?.release() } }
    LaunchedEffect(preview, bg.muted) { preview?.muted = bg.muted }

    // playing: the layers follow the clock, the video plays along under them
    LaunchedEffect(playing, playToken) {
        if (!playing) {
            preview?.pause()
            return@LaunchedEffect
        }
        val length = s.design.length
        var from = time ?: 0f
        if (from >= length - 0.05f) from = 0f
        preview?.play(s.design.bg.videoStart + from)
        val started = System.nanoTime()
        while (true) {
            withFrameNanos { }
            val t = from + (System.nanoTime() - started) / 1e9f
            if (t >= length) {
                time = length
                playing = false
                break
            }
            time = t
        }
    }
    // a paused moment shows its video frame
    LaunchedEffect(time, playing, preview) {
        if (!playing) preview?.seek(s.design.bg.videoStart + (time ?: 0f))
    }

    fun previewFrom(t: Float) {
        time = t.coerceIn(0f, s.design.length)
        playing = true
        playToken++
    }

    fun stopPreview() {
        playing = false
        time = null
    }

    // saved a moment after every change
    LaunchedEffect(s) {
        snapshotFlow { s.design }.drop(1).collectLatest { d ->
            delay(800)
            withContext(Dispatchers.IO) { runCatching { store.save(d) } }
        }
    }

    // a layer's panel closes when the layer is no longer selected
    LaunchedEffect(s.selectedId) {
        val p = panel
        if (p != null && !p.global) panel = null
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    fun exit() {
        if (closing) return
        closing = true
        s.settle()
        val d = s.design
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val saved = store.save(d)
                    store.cleanUnused(saved)
                    store.saveThumb(saved)
                }
            }
            close()
        }
    }

    BackHandler {
        when {
            playing -> stopPreview()
            panel != null -> { s.settle(); panel = null }
            s.selectedId != null -> s.selectedId = null
            else -> exit()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val purpose = pickFor
        importing = true
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { store.importImage(designId, uri) } }
            importing = false
            r.onFailure { toast("تعذّر إضافة الصورة") }
            r.onSuccess { img ->
                when (purpose) {
                    PickFor.Add -> s.add(newImage(s.design, img))
                    PickFor.Replace -> s.edit<ImageLayer> { it.copy(file = img.file, h = it.w * img.h / img.w.toFloat()) }
                    PickFor.Background -> s.setBackground { it.copy(image = img.file, transparent = false) }
                    PickFor.BackgroundVideo -> {}
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        stopPreview()
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { store.importVideo(designId, uri) } }
            importing = false
            r.onFailure { toast("تعذّر إضافة الفيديو") }
            r.onSuccess { v ->
                s.setBackground { it.copy(video = v.file, videoLength = v.length, videoStart = 0f, transparent = false) }
            }
        }
    }

    fun pick(p: PickFor) {
        pickFor = p
        if (p == PickFor.BackgroundVideo) {
            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        } else {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    fun togglePanel(p: Panel) {
        s.settle()
        panel = if (panel == p) null else p
    }

    fun addText() {
        val l = newText(s.design)
        s.add(l)
        panel = null
        editingText = l.id
    }

    Box(Modifier.fillMaxSize().background(DC.Bg)) {
        CompositionLocalProvider(LocalEyedropper provides { cb -> s.settle(); playing = false; eyedrop = cb }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).background(DC.Bar).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackArrow(::exit)
                Text(s.design.name, style = DC.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TopIcon(LucideIcons.Undo2, "تراجع", enabled = s.canUndo) { s.undo() }
                TopIcon(LucideIcons.Redo2, "إعادة", enabled = s.canRedo) { s.redo() }
                TopIcon(LucideIcons.Layers, "الطبقات") { togglePanel(Panel.Layers) }
                PrimaryButton("تصدير", modifier = Modifier.padding(horizontal = 6.dp)) {
                    s.settle()
                    playing = false
                    exporting = true
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                DesignCanvas(
                    s, renderer,
                    time = time,
                    preview = preview,
                    videoFile = videoFile,
                    onInteract = { if (time != null) stopPreview() },
                    onEditText = { l -> editingText = l.id },
                    dir = store.dir(designId),
                    eyedrop = eyedrop,
                    onEyedropEnd = { eyedrop = null },
                )
            }
            if (s.design.animated) {
                TimelineBar(
                    time = time ?: 0f,
                    length = s.design.length,
                    playing = playing,
                    onPlay = {
                        s.settle()
                        if (playing) playing = false else previewFrom(time ?: 0f)
                    },
                    onScrub = { playing = false; time = it },
                )
            }
            panel?.let { p ->
                PanelHost(
                    panel = p,
                    s = s,
                    renderer = renderer,
                    onClose = { s.settle(); panel = null },
                    onPickBackground = { pick(PickFor.Background) },
                    onAddShape = { kind ->
                        s.add(newShape(s.design, kind))
                        panel = null
                    },
                    onPickVideo = { pick(PickFor.BackgroundVideo) },
                    designDir = store.dir(designId),
                    onPreview = { t -> previewFrom(t) },
                )
            }
            Toolbar(
                s = s,
                panel = panel,
                togglePanel = ::togglePanel,
                onAddText = ::addText,
                onAddImage = { pick(PickFor.Add) },
                onReplaceImage = { pick(PickFor.Replace) },
                onEditText = { editingText = it },
                onMask = { auto -> s.selectedId?.let { masking = it to auto } },
                styleClip = styleClip,
                onCopyStyle = { styleClip = it; toast("تم نسخ النمط") },
            )
        }
        }
        if (importing || closing) {
            Box(
                Modifier.fillMaxSize().background(Color(0x88000000)).clickable(enabled = true) {},
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(color = DC.Accent) }
        }
        masking?.let { (lid, auto) ->
            val l = s.design.layer(lid) as? ImageLayer
            if (l == null) {
                masking = null
            } else {
                MaskEditor(
                    dir = store.dir(designId),
                    layer = l,
                    renderer = renderer,
                    autoAtStart = auto,
                    onCancel = { masking = null },
                    onDone = { name ->
                        masking = null
                        s.updateLayer(lid) { (it as? ImageLayer)?.copy(mask = name) ?: it }
                    },
                )
            }
        }
    }

    editingText?.let { tid ->
        val layer = s.design.layer(tid) as? TextLayer
        if (layer == null) {
            editingText = null
        } else {
            TextEditDialog(layer.text, onCancel = { editingText = null }) { text ->
                editingText = null
                s.updateLayer(tid) { (it as? TextLayer)?.copy(text = text.ifBlank { " " }) ?: it }
            }
        }
    }

    if (exporting) {
        ExportDialog(store, s.design, time, onDismiss = { exporting = false })
    }
}

// ---------------------------------------------------------------------------------------------
// New layers

/** [to] with [from]'s look (colours, font, effects), keeping [to]'s own words, picture, place and size. */
internal fun pasteStyle(from: Layer, to: Layer): Layer = when {
    from is TextLayer && to is TextLayer -> to.copy(
        fontId = from.fontId, bold = from.bold, color = from.color, gradTo = from.gradTo, gradAngle = from.gradAngle,
        align = from.align, letterSpacing = from.letterSpacing, lineSpacing = from.lineSpacing,
        strokeColor = from.strokeColor, strokeWidth = from.strokeWidth,
        shadow = from.shadow, shadowColor = from.shadowColor, shadowBlur = from.shadowBlur, shadowDistance = from.shadowDistance,
        bg = from.bg, bgColor = from.bgColor, bgPadding = from.bgPadding, bgRadius = from.bgRadius,
        opacity = from.opacity, blend = from.blend,
    )
    from is ShapeLayer && to is ShapeLayer -> to.copy(
        fill = from.fill, fillOn = from.fillOn, gradTo = from.gradTo, gradAngle = from.gradAngle,
        strokeColor = from.strokeColor, strokeWidth = from.strokeWidth, corner = from.corner,
        opacity = from.opacity, blend = from.blend,
    )
    from is ImageLayer && to is ImageLayer -> to.copy(
        filter = from.filter, filterAmount = from.filterAmount, brightness = from.brightness, contrast = from.contrast,
        saturation = from.saturation, blur = from.blur, corner = from.corner, shape = from.shape,
        borderColor = from.borderColor, borderWidth = from.borderWidth, opacity = from.opacity, blend = from.blend,
        lut = from.lut, lutAmount = from.lutAmount,
    )
    else -> to
}

internal fun isLight(color: Int): Boolean {
    val r = android.graphics.Color.red(color)
    val g = android.graphics.Color.green(color)
    val b = android.graphics.Color.blue(color)
    return (0.299 * r + 0.587 * g + 0.114 * b) > 160
}

internal fun newText(d: Design): TextLayer {
    val picture = d.bg.image != null || d.bg.video != null
    val dark = !picture && !d.bg.transparent && isLight(d.bg.color) && d.bg.gradTo.let { it == null || isLight(it) }
    return TextLayer(
        id = newId(),
        t = Transform(d.width / 2f, d.height / 2f),
        text = "اكتب هنا",
        size = min(d.width, d.height) * 0.09f,
        boxWidth = d.width * 0.85f,
        color = if (dark) 0xFF111827.toInt() else 0xFFFFFFFF.toInt(),
        shadow = picture,
    )
}

internal fun newImage(d: Design, img: DesignStore.Imported): ImageLayer {
    var w = d.width * 0.6f
    var h = w * img.h / img.w.toFloat()
    if (h > d.height * 0.7f) {
        h = d.height * 0.7f
        w = h * img.w / img.h.toFloat()
    }
    return ImageLayer(id = newId(), t = Transform(d.width / 2f, d.height / 2f), file = img.file, w = w, h = h)
}

internal fun newShape(d: Design, kind: ShapeKind): ShapeLayer {
    val side = min(d.width, d.height) * 0.3f
    return ShapeLayer(id = newId(), t = Transform(d.width / 2f, d.height / 2f), kind = kind, w = side, h = side)
}

/**
 * [v] (a centre on one axis) moved onto the nearest of [lines] that its middle or either edge
 * ([half] away) comes within [tolerance] of; and the line, or null when none is near.
 */
private fun snapAxis(v: Float, half: Float, lines: List<Float>, tolerance: Float): Pair<Float, Float?> {
    var best = tolerance
    var out = v
    var line: Float? = null
    for (c in lines) {
        for (off in floatArrayOf(-half, 0f, half)) {
            val dist = abs(v + off - c)
            if (dist < best) {
                best = dist
                out = c - off
                line = c
            }
        }
    }
    return out to line
}

/** Picks a colour from the design: a tap samples it as drawn (at the moment shown). */
@Composable
private fun EyedropOverlay(d: Design, dir: File, time: Float?, ox: Float, oy: Float, fit: Float, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var picture by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(d, time) {
        picture = withContext(Dispatchers.IO) {
            runCatching {
                val outW = minOf(d.width, 1080)
                val frame = d.bg.video?.let { VideoFiles.frame(File(dir, it), d.bg.videoStart + (time ?: 0f), outW, outW * 2) }
                DesignRenderer(context, dir, 1080).render(d, outW, time, frame).also { frame?.recycle() }
            }.getOrNull()
        }
    }
    BackHandler(onBack = onCancel)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(ox, oy, fit, picture) {
                detectTapGestures { pos ->
                    val p = picture ?: return@detectTapGestures
                    val x = ((pos.x - ox) / fit / d.width * p.width).toInt()
                    val y = ((pos.y - oy) / fit / d.height * p.height).toInt()
                    if (x in 0 until p.width && y in 0 until p.height) onPick(p.getPixel(x, y) or 0xFF000000.toInt()) else onCancel()
                }
            },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xCC000000))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(LucideIcons.Pipette, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(20.dp))
            Text(
                if (picture == null) "لحظة…" else "اضغط على اللون الذي تريده في التصميم",
                style = DC.Small.copy(color = DC.Text),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onCancel).padding(6.dp))
        }
    }
}

private fun snapAngle(a: Float): Float {
    val n = (a / 45f).roundToInt() * 45f
    return if (abs(a - n) < 3f) n else a
}

// ---------------------------------------------------------------------------------------------
// The canvas

@Composable
private fun DesignCanvas(
    s: DesignEditorState,
    renderer: DesignRenderer,
    time: Float?,
    preview: VideoPreview?,
    videoFile: File?,
    onInteract: () -> Unit,
    onEditText: (TextLayer) -> Unit,
    dir: File,
    eyedrop: ((Int) -> Unit)?,
    onEyedropEnd: () -> Unit,
) {
    val density = LocalDensity.current
    var box by remember { mutableStateOf(IntSize.Zero) }
    /** Snap lines being shown, in design pixels. */
    var guideX by remember { mutableStateOf<Float?>(null) }
    var guideY by remember { mutableStateOf<Float?>(null) }
    val d = s.design
    val pad = with(density) { 20.dp.toPx() }
    val fit = if (box.width == 0 || box.height == 0) 0f else
        min((box.width - 2 * pad) / d.width, (box.height - 2 * pad) / d.height).coerceAtLeast(0.01f)
    val ox = (box.width - d.width * fit) / 2f
    val oy = (box.height - d.height * fit) / 2f
    val handleTouch = with(density) { 32.dp.toPx() }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(fit, ox, oy) {
                if (fit <= 0f) return@pointerInput
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    onInteract()
                    val d0 = s.design
                    val p0 = Offset((down.position.x - ox) / fit, (down.position.y - oy) / fit)
                    val sel = s.selected
                    var handle = false
                    var direct = false
                    var target: Layer? = null
                    if (sel != null && !sel.hidden && !sel.locked) {
                        val c = renderer.corners(sel)
                        val hp = Offset(ox + c[4] * fit, oy + c[5] * fit)
                        if ((down.position - hp).getDistance() <= handleTouch) {
                            handle = true
                            target = sel
                        } else if (renderer.contains(sel, p0.x, p0.y, slop / fit)) {
                            // the selected layer is dragged even from under another
                            direct = true
                            target = sel
                        }
                    }
                    if (target == null) {
                        val hitId = renderer.hit(d0, p0.x, p0.y, slop / fit)
                        if (hitId != null) {
                            target = d0.layer(hitId)
                            direct = true
                        } else {
                            // two fingers on the empty canvas still pinch the selection
                            target = sel
                        }
                    }
                    val start = target ?: return@awaitEachGesture
                    if (start.locked) return@awaitEachGesture
                    val lid = start.id
                    val center = Offset(ox + start.t.cx * fit, oy + start.t.cy * fit)
                    val snap = 8.dp.toPx() / fit
                    // what a moved layer lines up with: the canvas's edges and middle, and the other layers'
                    val xs = mutableListOf(0f, d0.width / 2f, d0.width.toFloat())
                    val ys = mutableListOf(0f, d0.height / 2f, d0.height.toFloat())
                    for (o in d0.layers) {
                        if (o.id == start.id || o.hidden) continue
                        val c = renderer.corners(o)
                        val ox0 = minOf(c[0], c[2], c[4], c[6]); val ox1 = maxOf(c[0], c[2], c[4], c[6])
                        val oy0 = minOf(c[1], c[3], c[5], c[7]); val oy1 = maxOf(c[1], c[3], c[5], c[7])
                        xs += listOf(ox0, (ox0 + ox1) / 2, ox1)
                        ys += listOf(oy0, (oy0 + oy1) / 2, oy1)
                    }
                    val sc = renderer.corners(start)
                    val halfW = (maxOf(sc[0], sc[2], sc[4], sc[6]) - minOf(sc[0], sc[2], sc[4], sc[6])) / 2
                    val halfH = (maxOf(sc[1], sc[3], sc[5], sc[7]) - minOf(sc[1], sc[3], sc[5], sc[7])) / 2
                    var moving = false
                    var pan = Offset.Zero
                    var zoom = 1f
                    var rot = 0f
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.any { it.isConsumed }) break
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (handle) {
                            val pos = pressed.first().position
                            if (!moving && (pos - down.position).getDistance() > slop / 2) moving = true
                            if (!moving) continue
                            val v0 = down.position - center
                            val v1 = pos - center
                            val r0 = v0.getDistance().coerceAtLeast(1f)
                            val scale = (start.t.scale * v1.getDistance() / r0).coerceIn(0.05f, 40f)
                            val turn = Math.toDegrees((atan2(v1.y, v1.x) - atan2(v0.y, v0.x)).toDouble()).toFloat()
                            val angle = snapAngle(start.t.rotation + turn)
                            s.updateLayer(lid, live = true) { it.withBase(t = it.t.copy(scale = scale, rotation = angle)) }
                            pressed.forEach { it.consume() }
                        } else {
                            if (!direct && pressed.size < 2) continue
                            pan += ev.calculatePan()
                            zoom *= ev.calculateZoom()
                            rot += ev.calculateRotation()
                            if (!moving) {
                                if (pan.getDistance() > slop || abs(zoom - 1f) > 0.04f || abs(rot) > 3f) moving = true else continue
                            }
                            s.selectedId = lid
                            val (cx, gx) = snapAxis(start.t.cx + pan.x / fit, halfW, xs, snap)
                            val (cy, gy) = snapAxis(start.t.cy + pan.y / fit, halfH, ys, snap)
                            guideX = gx
                            guideY = gy
                            val scale = (start.t.scale * zoom).coerceIn(0.05f, 40f)
                            val angle = snapAngle(start.t.rotation + rot)
                            s.updateLayer(lid, live = true) { it.withBase(t = Transform(cx, cy, scale, angle)) }
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                    guideX = null
                    guideY = null
                    s.settle()
                }
            }
            .pointerInput(fit, ox, oy) {
                if (fit <= 0f) return@pointerInput
                detectTapGestures(
                    onTap = { pos ->
                        s.settle()
                        s.selectedId = renderer.hit(s.design, (pos.x - ox) / fit, (pos.y - oy) / fit, 6.dp.toPx() / fit)
                    },
                    onDoubleTap = { pos ->
                        val hitId = renderer.hit(s.design, (pos.x - ox) / fit, (pos.y - oy) / fit, 6.dp.toPx() / fit)
                        s.selectedId = hitId
                        (s.design.layer(hitId) as? TextLayer)?.let(onEditText)
                    },
                )
            },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        if (preview != null && videoFile != null && fit > 0f) {
            VideoUnderlay(preview, videoFile, d.bg.imageFilter, ox, oy, d.width * fit, d.height * fit)
        }
        Canvas(Modifier.fillMaxSize()) {
            if (fit <= 0f) return@Canvas
            val w = d.width * fit
            val h = d.height * fit
            val video = d.bg.video != null
            if (!video) {
                drawRect(Color(0x55000000), topLeft = Offset(ox + 3.dp.toPx(), oy + 4.dp.toPx()), size = androidx.compose.ui.geometry.Size(w, h))
            }
            drawIntoCanvas { c ->
                val nc = c.nativeCanvas
                val count = nc.save()
                nc.translate(ox, oy)
                nc.clipRect(0f, 0f, w, h)
                if (d.bg.transparent && !video) checker(nc, w, h, 10.dp.toPx())
                renderer.draw(nc, d, fit, time)
                nc.restoreToCount(count)
            }
            val stroke = 1.dp.toPx()
            guideX?.let { gx -> drawLine(DC.Guide, Offset(ox + gx * fit, oy), Offset(ox + gx * fit, oy + h), stroke) }
            guideY?.let { gy -> drawLine(DC.Guide, Offset(ox, oy + gy * fit), Offset(ox + w, oy + gy * fit), stroke) }
            val l = d.layer(s.selectedId)
            if (l != null && !l.hidden) {
                val c = renderer.corners(l)
                val pts = (0 until 4).map { Offset(ox + c[it * 2] * fit, oy + c[it * 2 + 1] * fit) }
                val outline = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until 4) lineTo(pts[i].x, pts[i].y)
                    close()
                }
                drawPath(outline, Color.White.copy(alpha = 0.6f), style = Stroke(stroke * 3f))
                drawPath(outline, DC.Accent, style = Stroke(stroke * 1.5f))
                if (!l.locked) {
                    drawCircle(Color.White, 12.dp.toPx(), pts[2])
                    drawCircle(DC.Accent, 9.dp.toPx(), pts[2])
                    // the handle's mark: a little arc arrow
                    drawArc(
                        Color.White, startAngle = 200f, sweepAngle = 230f, useCenter = false,
                        topLeft = Offset(pts[2].x - 5.dp.toPx(), pts[2].y - 5.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(10.dp.toPx(), 10.dp.toPx()),
                        style = Stroke(stroke * 1.6f),
                    )
                }
            }
        }
        if (eyedrop != null && fit > 0f) {
            EyedropOverlay(s.design, dir, time, ox, oy, fit, onPick = { c -> eyedrop(c); onEyedropEnd() }, onCancel = onEyedropEnd)
        }
    }
}

internal fun checker(c: android.graphics.Canvas, w: Float, h: Float, cell: Float) {
    val p = android.graphics.Paint()
    p.color = 0xFFFFFFFF.toInt()
    c.drawRect(0f, 0f, w, h, p)
    p.color = 0xFFD9DEE7.toInt()
    var y = 0f
    var row = 0
    while (y < h) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < w) {
            c.drawRect(x, y, x + cell, y + cell, p)
            x += cell * 2
        }
        y += cell
        row++
    }
}

// ---------------------------------------------------------------------------------------------
// The tool bar

@Composable
private fun Toolbar(
    s: DesignEditorState,
    panel: Panel?,
    togglePanel: (Panel) -> Unit,
    onAddText: () -> Unit,
    onAddImage: () -> Unit,
    onReplaceImage: () -> Unit,
    onEditText: (String) -> Unit,
    onMask: (auto: Boolean) -> Unit,
    styleClip: Layer?,
    onCopyStyle: (Layer) -> Unit,
) {
    val sel = s.selected
    Row(
        Modifier
            .fillMaxWidth()
            .background(DC.Bar)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        if (sel == null) {
            ToolButton(LucideIcons.Type, "نص", onClick = onAddText)
            ToolButton(LucideIcons.ImagePlus, "صورة", onClick = onAddImage)
            ToolButton(LucideIcons.Shapes, "أشكال", active = panel == Panel.Shapes) { togglePanel(Panel.Shapes) }
            ToolButton(LucideIcons.PaintBucket, "الخلفية", active = panel == Panel.Background) { togglePanel(Panel.Background) }
            ToolButton(LucideIcons.Ratio, "المقاس", active = panel == Panel.Size) { togglePanel(Panel.Size) }
            ToolButton(LucideIcons.Layers, "الطبقات", active = panel == Panel.Layers) { togglePanel(Panel.Layers) }
            ToolButton(LucideIcons.Smile, "ملصقات", active = panel == Panel.Stickers) { togglePanel(Panel.Stickers) }
            ToolButton(LucideIcons.Timer, "المدة", active = panel == Panel.Timing) { togglePanel(Panel.Timing) }
            return@Row
        }
        ToolButton(LucideIcons.Check, "تم") { s.settle(); s.selectedId = null }
        ToolButton(LucideIcons.WandSparkles, "الحركة", active = panel == Panel.Motion || sel.motion.active) { togglePanel(Panel.Motion) }
        when (sel) {
            is TextLayer -> {
                ToolButton(LucideIcons.Pencil, "تعديل") { onEditText(sel.id) }
                ToolButton(LucideIcons.Type, "الخط", active = panel == Panel.Fonts) { togglePanel(Panel.Fonts) }
                ToolButton(LucideIcons.Sparkles, "أنماط", active = panel == Panel.TextStyles) { togglePanel(Panel.TextStyles) }
                ToolButton(LucideIcons.Palette, "اللون", active = panel == Panel.TextColor) { togglePanel(Panel.TextColor) }
                val (alignIcon, next) = when (sel.align) {
                    TextAlignX.Start -> LucideIcons.AlignRight to TextAlignX.Center
                    TextAlignX.Center -> LucideIcons.AlignCenter to TextAlignX.End
                    TextAlignX.End -> LucideIcons.AlignLeft to TextAlignX.Start
                }
                ToolButton(alignIcon, "المحاذاة") { s.edit<TextLayer> { it.copy(align = next) } }
                ToolButton(LucideIcons.Bold, "عريض", active = sel.bold) { s.edit<TextLayer> { it.copy(bold = !it.bold) } }
                ToolButton(LucideIcons.SquareDashed, "الحدود", active = panel == Panel.Stroke) { togglePanel(Panel.Stroke) }
                ToolButton(LucideIcons.Contrast, "الظل", active = panel == Panel.Shadow) { togglePanel(Panel.Shadow) }
                ToolButton(LucideIcons.PaintBucket, "خلفية", active = panel == Panel.TextBg) { togglePanel(Panel.TextBg) }
                ToolButton(LucideIcons.ALargeSmall, "التباعد", active = panel == Panel.Spacing) { togglePanel(Panel.Spacing) }
                ToolButton(LucideIcons.Spline, "التقوس", active = panel == Panel.Curve) { togglePanel(Panel.Curve) }
            }
            is ImageLayer -> {
                ToolButton(LucideIcons.UserRoundX, "إزالة الخلفية") { onMask(true) }
                ToolButton(LucideIcons.Eraser, "الممحاة", active = sel.mask != null) { onMask(false) }
                ToolButton(LucideIcons.Crop, "اقتصاص", active = panel == Panel.Crop) { togglePanel(Panel.Crop) }
                ToolButton(LucideIcons.Heart, "شكل", active = panel == Panel.ImageShape || sel.shape != null) { togglePanel(Panel.ImageShape) }
                ToolButton(LucideIcons.Sparkles, "فلاتر", active = panel == Panel.Filters) { togglePanel(Panel.Filters) }
                ToolButton(LucideIcons.SlidersHorizontal, "ضبط", active = panel == Panel.Adjust) { togglePanel(Panel.Adjust) }
                ToolButton(LucideIcons.Square, "الزوايا", active = panel == Panel.Corners) { togglePanel(Panel.Corners) }
                ToolButton(LucideIcons.SquareDashed, "إطار", active = panel == Panel.Border) { togglePanel(Panel.Border) }
                ToolButton(LucideIcons.FlipHorizontal2, "قلب") { s.edit<ImageLayer> { it.copy(flipH = !it.flipH) } }
                ToolButton(LucideIcons.FlipVertical2, "قلب رأسي") { s.edit<ImageLayer> { it.copy(flipV = !it.flipV) } }
                ToolButton(LucideIcons.Replace, "استبدال", onClick = onReplaceImage)
            }
            is ShapeLayer -> {
                ToolButton(LucideIcons.PaintBucket, "التعبئة", active = panel == Panel.ShapeFill) { togglePanel(Panel.ShapeFill) }
                ToolButton(LucideIcons.SquareDashed, "الحدود", active = panel == Panel.ShapeStroke) { togglePanel(Panel.ShapeStroke) }
            }
        }
        ToolButton(LucideIcons.Droplet, "الشفافية", active = panel == Panel.Opacity) { togglePanel(Panel.Opacity) }
        ToolButton(LucideIcons.Crosshair, "توسيط") {
            val d = s.design
            s.updateLayer(sel.id) { it.withBase(t = it.t.copy(cx = d.width / 2f, cy = d.height / 2f)) }
        }
        ToolButton(LucideIcons.Paintbrush, "نسخ النمط") { onCopyStyle(sel) }
        val clip = styleClip
        if (clip != null && clip::class == sel::class && clip.id != sel.id) {
            ToolButton(LucideIcons.Replace, "لصق النمط") { s.updateLayer(sel.id) { pasteStyle(clip, it) } }
        }
        ToolButton(LucideIcons.Copy, "نسخ") { s.duplicate(sel.id) }
        ToolButton(LucideIcons.BringToFront, "للأمام") { s.move(sel.id, 1) }
        ToolButton(LucideIcons.SendToBack, "للخلف") { s.move(sel.id, -1) }
        ToolButton(if (sel.locked) LucideIcons.Unlock else LucideIcons.Lock, if (sel.locked) "فك القفل" else "قفل", active = sel.locked) {
            s.updateLayer(sel.id) { it.withBase(locked = !it.locked) }
        }
        ToolButton(LucideIcons.Trash2, "حذف", danger = true) { s.delete(sel.id) }
    }
}

// ---------------------------------------------------------------------------------------------
// The timeline

@Composable
private fun TimelineBar(time: Float, length: Float, playing: Boolean, onPlay: () -> Unit, onScrub: (Float) -> Unit) {
    // time runs left to right, as in every video player, even in a right-to-left screen
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth().background(DC.Bar).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopIcon(if (playing) LucideIcons.Pause else LucideIcons.Play, if (playing) "إيقاف" else "تشغيل", onClick = onPlay)
            Slider(
                value = time.coerceIn(0f, length),
                onValueChange = onScrub,
                valueRange = 0f..length,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(thumbColor = DC.Accent, activeTrackColor = DC.Accent, inactiveTrackColor = DC.Line),
            )
            Text(
                "${formatSeconds(time)} / ${formatSeconds(length)}",
                style = DC.Tiny,
                modifier = Modifier.width(78.dp),
                maxLines = 1,
            )
        }
    }
}

internal fun formatSeconds(t: Float): String {
    val total = (t * 10).roundToInt()
    val tenths = total % 10
    val secs = (total / 10) % 60
    val mins = total / 600
    return if (mins > 0) "%d:%02d.%d".format(Locale.US, mins, secs, tenths) else "%d.%d".format(Locale.US, secs, tenths)
}

// ---------------------------------------------------------------------------------------------
// Export

@Composable
private fun ExportDialog(store: DesignStore, design: Design, time: Float?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asVideo by remember { mutableStateOf(design.animated) }
    var png by remember { mutableStateOf(design.bg.transparent) }
    var pdf by remember { mutableStateOf(false) }
    var factor by remember { mutableFloatStateOf(1f) }
    var shortSide by remember { mutableIntStateOf(1080) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun share(uri: android.net.Uri, type: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(type)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(Intent.createChooser(send, "مشاركة التصميم")) }
    }

    fun run(shareAfter: Boolean) {
        if (busy) return
        busy = true
        progress = 0f
        job = scope.launch {
            val video = asVideo
            val asPdf = !video && pdf
            val r = runCatching {
                withContext(Dispatchers.IO) {
                    when {
                        video -> VideoExporter(context, store).export(design, shortSide) { p -> progress = p }
                        asPdf -> store.exportPdf(design, time)
                        else -> store.export(design, factor, png, time)
                    }
                }
            }
            busy = false
            job = null
            r.onSuccess { uri ->
                if (shareAfter) {
                    share(uri, if (video) "video/mp4" else if (asPdf) "application/pdf" else if (png) "image/png" else "image/jpeg")
                } else {
                    val where = if (video) "الفيديو ‹ Movies/Capluka" else if (asPdf) "التنزيلات ‹ Download/Capluka" else "الصور ‹ Pictures/Capluka"
                    Toast.makeText(context, "تم الحفظ في $where", Toast.LENGTH_SHORT).show()
                }
                onDismiss()
            }
            r.onFailure { e ->
                if (e !is CancellationException) {
                    Toast.makeText(context, "تعذّر التصدير: ${e.message ?: ""}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.width(320.dp).clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(18.dp)) {
            Text("تصدير التصميم", style = DC.Title)
            Spacer(Modifier.height(14.dp))
            if (design.animated) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("فيديو MP4", asVideo) { if (!busy) asVideo = true }
                    Chip("صورة", !asVideo) { if (!busy) asVideo = false }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (asVideo) {
                Text("الجودة", style = DC.Small)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("720p", shortSide == 720) { if (!busy) shortSide = 720 }
                    Chip("1080p", shortSide == 1080) { if (!busy) shortSide = 1080 }
                }
                Text(
                    "المدة ${formatSeconds(design.length)} ث · ${VideoExporter.FPS} إطار/ث" +
                        if (design.bg.video != null && !design.bg.muted) " · مع صوت الفيديو" else "",
                    style = DC.Tiny,
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Text("الصيغة", style = DC.Small)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("PNG", png && !pdf) { png = true; pdf = false }
                    Chip("JPG", !png && !pdf) { png = false; pdf = false }
                    Chip("PDF للطباعة", pdf) { pdf = true }
                }
                if (design.bg.transparent && !png && !pdf) {
                    Text("صيغة JPG لا تحفظ الشفافية", style = DC.Tiny.copy(color = DC.Danger), modifier = Modifier.padding(top = 4.dp))
                }
                if (pdf) {
                    val cmW = design.width / 300f * 2.54f
                    val cmH = design.height / 300f * 2.54f
                    Text(
                        "صفحة ${"%.1f".format(Locale.US, cmW)} × ${"%.1f".format(Locale.US, cmH)} سم بدقة 300 نقطة/بوصة، والنص يبقى حادًّا عند الطباعة. يُحفظ في التنزيلات.",
                        style = DC.Tiny,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text("الحجم", style = DC.Small)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("نصف", factor == 0.5f) { factor = 0.5f }
                        Chip("الأصلي", factor == 1f) { factor = 1f }
                        Chip("×2", factor == 2f) { factor = 2f }
                    }
                    Text(
                        "${(design.width * factor).roundToInt()} × ${(design.height * factor).roundToInt()} بكسل" +
                            if (design.animated && time != null) " · اللقطة عند ${formatSeconds(time)} ث" else "",
                        style = DC.Tiny,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            if (busy) {
                if (asVideo) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = DC.Accent,
                        trackColor = DC.Line,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("جارٍ إنشاء الفيديو… ${(progress * 100).roundToInt()}٪", style = DC.Small, modifier = Modifier.weight(1f))
                        Text(
                            "إلغاء",
                            style = DC.Body.copy(color = DC.Danger),
                            modifier = Modifier.clickable { job?.cancel() }.padding(8.dp),
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DC.Accent) }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (asVideo) "حفظ في المعرض" else if (pdf) "حفظ PDF" else "حفظ في الصور", modifier = Modifier.weight(1f)) { run(shareAfter = false) }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(DC.Card)
                            .clickable { run(shareAfter = true) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("مشاركة", style = DC.Body) }
                }
            }
        }
    }
}
