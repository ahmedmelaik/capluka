package io.github.artcraftandroid.capcraft.ui.designer

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Painting an image layer's mask by hand: the eraser cuts away, the restore brush brings back, and
 * the person cutout does it all at once. The whole picture is shown, uncropped; what is cut away
 * shows faintly over a checkerboard so it can be brought back.
 */
@Composable
internal fun MaskEditor(dir: File, layer: ImageLayer, renderer: DesignRenderer, autoAtStart: Boolean, onCancel: () -> Unit, onDone: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picture = remember(layer.file) { renderer.bitmap(layer.file) }
    var mask by remember { mutableStateOf<Bitmap?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var erase by remember { mutableStateOf(true) }
    var size by remember { mutableFloatStateOf(0.05f) }
    var soft by remember { mutableFloatStateOf(0.3f) }
    var busy by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf<Offset?>(null) }
    val undo = remember { ArrayDeque<Bitmap>() }
    var canUndo by remember { mutableStateOf(false) }
    var box by remember { mutableStateOf(IntSize.Zero) }

    BackHandler(onBack = onCancel)

    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

    fun snapshot(m: Bitmap) {
        undo.addLast(m.copy(Bitmap.Config.ARGB_8888, true))
        while (undo.size > 8) undo.removeFirst().recycle()
        canUndo = true
    }

    fun auto() {
        val pic = picture ?: return
        val m = mask ?: return
        busy = true
        scope.launch {
            val r = runCatching { withContext(Dispatchers.Default) { Cutout.personMask(pic) } }
            busy = false
            r.onSuccess { found ->
                snapshot(m)
                android.graphics.Canvas(m).drawBitmap(found, null, RectF(0f, 0f, m.width.toFloat(), m.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                found.recycle()
                version++
            }
            r.onFailure { toast("تعذّرت إزالة الخلفية: ${it.message ?: ""}") }
        }
    }

    LaunchedEffect(layer.file) {
        val pic = picture ?: return@LaunchedEffect
        mask = withContext(Dispatchers.IO) {
            val existing = layer.mask?.let { File(dir, it) }
            if (existing != null && existing.isFile) Cutout.load(existing, pic.width, pic.height) else Cutout.fullMask(pic.width, pic.height)
        }
        if (autoAtStart) auto()
    }

    val ghost = remember { Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 70 } }
    val plain = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val maskPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            colorFilter = ColorMatrixColorFilter(floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f))
        }
    }

    // the editor under this screen takes no touches while it is up
    Column(
        Modifier
            .fillMaxSize()
            .background(DC.Bg)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).background(DC.Bar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TopIcon(LucideIcons.X, "إلغاء", onClick = onCancel)
            Text("قص الصورة يدويًا", style = DC.Body, modifier = Modifier.weight(1f))
            TopIcon(LucideIcons.Undo2, "تراجع", enabled = canUndo && !busy) {
                val m = mask
                val prev = undo.removeLastOrNull()
                if (m != null && prev != null) {
                    android.graphics.Canvas(m).drawBitmap(prev, 0f, 0f, null)
                    prev.recycle()
                    version++
                }
                canUndo = undo.isNotEmpty()
            }
            PrimaryButton("تم", modifier = Modifier.padding(horizontal = 6.dp), enabled = mask != null && !busy) {
                val m = mask ?: return@PrimaryButton
                busy = true
                scope.launch {
                    val r = runCatching { withContext(Dispatchers.IO) { Cutout.save(dir, m) } }
                    busy = false
                    r.onSuccess(onDone).onFailure { toast("تعذّر الحفظ") }
                }
            }
        }

        val pic = picture
        val m = mask
        val fit = if (pic == null || box.width == 0) 0f else
            min((box.width - 32f) / pic.width, (box.height - 32f) / pic.height)
        val dw = (pic?.width ?: 0) * fit
        val dh = (pic?.height ?: 0) * fit
        val ox = (box.width - dw) / 2f
        val oy = (box.height - dh) / 2f

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { box = it }
                .pointerInput(fit, ox, oy, m) {
                    if (m == null || fit <= 0f) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (busy) return@awaitEachGesture
                        snapshot(m)
                        val canvas = android.graphics.Canvas(m)
                        val k = m.width / dw
                        val brush = Cutout.brush
                        brush.color = if (erase) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                        brush.strokeWidth = size * m.width
                        brush.maskFilter = if (soft > 0.02f) BlurMaskFilter(brush.strokeWidth * soft * 0.5f, BlurMaskFilter.Blur.NORMAL) else null
                        fun at(p: Offset) = Offset((p.x - ox) * k, (p.y - oy) * k)
                        var last = at(down.position)
                        canvas.drawLine(last.x, last.y, last.x + 0.1f, last.y, brush)
                        cursor = down.position
                        version++
                        down.consume()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val now = at(c.position)
                            canvas.drawLine(last.x, last.y, now.x, now.y, brush)
                            last = now
                            cursor = c.position
                            c.consume()
                            version++
                        }
                        cursor = null
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                if (version < 0 || pic == null || m == null || fit <= 0f) return@Canvas
                drawIntoCanvas { c ->
                    val nc = c.nativeCanvas
                    val count = nc.save()
                    nc.translate(ox, oy)
                    val rect = RectF(0f, 0f, dw, dh)
                    checker(nc, dw, dh, 12.dp.toPx())
                    nc.drawBitmap(pic, null, rect, ghost)
                    val layerCount = nc.saveLayer(rect, null)
                    nc.drawBitmap(pic, null, rect, plain)
                    nc.drawBitmap(m, null, rect, maskPaint)
                    nc.restoreToCount(layerCount)
                    nc.restoreToCount(count)
                }
                cursor?.let { p ->
                    val r = size * dw / 2f
                    drawCircle(Color.White, r, p, style = Stroke(2.dp.toPx()))
                    drawCircle(DC.Accent, r, p, style = Stroke(1.dp.toPx()))
                }
            }
            if (busy || m == null) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DC.Accent)
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(DC.Panel).padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryButton("إزالة الخلفية تلقائيًا", enabled = !busy && m != null) { auto() }
                Chip("ممحاة", erase) { erase = true }
                Chip("استعادة", !erase) { erase = false }
                Chip("عكس", false) { if (m != null && !busy) { snapshot(m); Cutout.invert(m); version++ } }
                Chip("استعادة الكل", false) { if (m != null && !busy) { snapshot(m); Cutout.fill(m, keep = true); version++ } }
            }
            SliderRow("حجم الفرشاة", size, 0.01f..0.2f, { (it * 100).toInt().toString() }, { size = it }, {})
            SliderRow("نعومة الحافة", soft, 0f..1f, { (it * 100).toInt().toString() }, { soft = it }, {})
            Text(
                "الإزالة التلقائية تعمل على الأشخاص وتتم على الجهاز. صحّح الحواف بالممحاة والاستعادة.",
                style = DC.Tiny,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}
