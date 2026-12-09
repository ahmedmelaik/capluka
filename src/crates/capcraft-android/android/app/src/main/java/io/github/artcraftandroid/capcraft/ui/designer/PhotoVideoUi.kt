package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Fonts offered for the titles and captions. */
private val PV_FONTS = listOf(
    "ruqaa" to "رقعة", "changa" to "تشانجا", "tajawal" to "تجوال", "amiri" to "أميري",
    "messiri" to "المسيري", "vibes" to "فايبز", "lemonada" to "ليمونادة", "lalezar" to "لاله زار",
)

/**
 * A photo video template ([startStyle], changeable here): the picked photos ([initial]) become a
 * video. The user sees it play, reorders or replaces photos, writes the title and a caption for
 * every scene, adds music and saves it.
 */
@Composable
internal fun PhotoVideoScreen(initial: List<Uri>, startStyle: PvStyle, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dir = remember { File(context.cacheDir, "photovideo").apply { deleteRecursively(); mkdirs() } }
    val photos = remember { mutableStateListOf<PvPhoto>() }
    var importing by remember { mutableIntStateOf(0) }
    var style by remember { mutableStateOf(startStyle) }
    var ratio by remember { mutableStateOf(PvRatio.Wide) }
    var title by remember { mutableStateOf("ذكرياتنا") }
    var subtitle by remember { mutableStateOf("أجمل اللحظات") }
    var endTitle by remember { mutableStateOf("ذكريات لا تُنسى") }
    val captions = remember { mutableStateListOf<String>() }
    var font by remember { mutableStateOf("") }
    var music by remember { mutableStateOf<PvMusic?>(null) }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var replacing by remember { mutableStateOf<Int?>(null) }
    var exporting by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { dir.deleteRecursively() } }
    BackHandler(onBack = close)

    fun importAll(uris: List<Uri>, at: Int? = null) {
        if (uris.isEmpty()) return
        importing += uris.size
        scope.launch {
            var failed = 0
            for ((n, uri) in uris.withIndex()) {
                if (photos.size >= PhotoVideo.MAX_PHOTOS && at == null) { failed++; importing--; continue }
                val p = runCatching { withContext(Dispatchers.IO) { PhotoVideo.import(context, dir, uri) } }.getOrNull()
                importing--
                if (p == null) { failed++; continue }
                if (at != null && n == 0 && at in photos.indices) photos[at] = p else photos.add(p)
            }
            if (failed > 0) Toast.makeText(context, "تعذّر إضافة $failed من الصور", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) { importAll(initial) }

    val addPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoVideo.MAX_PHOTOS)) { uris -> importAll(uris) }
    val replacePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val at = replacing
        replacing = null
        if (uri != null && at != null) importAll(listOf(uri), at)
    }
    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: "موسيقى"
        music = PvMusic(uri, name)
    }

    val project = PvProject(
        photos = photos.toList(),
        style = style,
        ratio = ratio,
        title = title,
        subtitle = subtitle,
        endTitle = endTitle,
        captions = captions.toList(),
        font = font,
        music = music,
    )

    Box(Modifier.fillMaxSize().background(DC.Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackArrow(close)
                Column(Modifier.weight(1f)) {
                    Text(style.name, style = DC.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${photos.size} صورة · ${project.scenes.size} مشهد", style = DC.Tiny)
                }
                PrimaryButton("حفظ الفيديو", enabled = photos.isNotEmpty() && importing == 0) { exporting = true }
                Spacer(Modifier.width(8.dp))
            }

            PvPreview(project, active = !exporting)

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Section("القالب")
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PvStyles.ALL.size) { i ->
                        val st = PvStyles.ALL[i]
                        Chip(st.name, style.key == st.key) {
                            if (style.key != st.key) {
                                style = st
                                // captions the user never touched follow the new template's
                                captions.clear()
                            }
                        }
                    }
                }
                Text(style.blurb, style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

                Section("المقاس")
                Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PvRatio.entries.forEach { r -> Chip(r.label, ratio == r) { ratio = r } }
                }

                Section(if (importing > 0) "الصور (جارٍ إضافة $importing…)" else "الصور — اضغط على صورة لتغييرها")
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(photos, key = { _, p -> p.file.name }) { i, p ->
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(DC.Card).clickable { menuFor = i },
                        ) {
                            Image(p.thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Text(
                                "${i + 1}",
                                style = DC.Tiny.copy(color = Color.White),
                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                    item {
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).border(1.5.dp, DC.Accent, RoundedCornerShape(10.dp))
                                .clickable { addPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (importing > 0) CircularProgressIndicator(color = DC.Accent, modifier = Modifier.size(22.dp))
                            else Icon(LucideIcons.ImagePlus, contentDescription = "إضافة صور", tint = DC.Accent, modifier = Modifier.size(26.dp))
                        }
                    }
                }

                Section("الموسيقى")
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(DC.Panel)
                            .clickable { pickMusic.launch(arrayOf("audio/*")) }.padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(LucideIcons.Music, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(music?.name ?: "اختر ملف موسيقى", style = DC.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (music != null) TopIcon(LucideIcons.X, "إزالة الموسيقى") { music = null }
                }
                Text("تتكرر إن كانت أقصر من الفيديو، وتظهر وتختفي بهدوء.", style = DC.Tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

                Section("العناوين")
                PvField("العنوان", title) { title = it }
                PvField("تحت العنوان", subtitle) { subtitle = it }
                PvField("عنوان النهاية", endTitle) { endTitle = it }
                Text("خط العناوين والتعليقات", style = DC.Small, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp))
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PV_FONTS.size) { i -> Chip(PV_FONTS[i].second, project.fontId == PV_FONTS[i].first) { font = PV_FONTS[i].first } }
                }

                Section("تعليق كل مشهد")
                project.scenes.forEachIndexed { k, scene ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
                            scene.take(3).forEach { i ->
                                Image(
                                    photos[i].thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, DC.Bg, RoundedCornerShape(6.dp)),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedTextField(
                            value = project.caption(k),
                            onValueChange = { v ->
                                while (captions.size <= k) captions.add(style.caption(captions.size))
                                captions[k] = v.take(40)
                            },
                            singleLine = true,
                            textStyle = DC.Body,
                            colors = fieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        val m = menuFor
        if (m != null && m in photos.indices) {
            MenuDialog(
                title = "الصورة ${m + 1}",
                actions = buildList<Pair<String, () -> Unit>> {
                    add("استبدال" to {
                        menuFor = null
                        replacing = m
                        replacePhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                    if (m > 0) add("تقديم" to { val p = photos.removeAt(m); photos.add(m - 1, p); menuFor = null })
                    if (m < photos.size - 1) add("تأخير" to { val p = photos.removeAt(m); photos.add(m + 1, p); menuFor = null })
                    add("حذف" to { photos.removeAt(m); menuFor = null })
                },
                danger = setOf("حذف"),
                onDismiss = { menuFor = null },
            )
        }

        if (exporting) PvExportDialog(project) { exporting = false }
    }
}

@Composable
private fun Section(text: String) {
    Text(text, style = DC.Body, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp))
}

@Composable
private fun PvField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(40)) },
        label = { Text(label) },
        singleLine = true,
        textStyle = DC.Body,
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp),
    )
}

/** The video playing small, drawn by the same renderer as the export (without the motion blur). */
@Composable
private fun PvPreview(project: PvProject, active: Boolean) {
    val context = LocalContext.current
    val pw = if (project.ratio.w >= project.ratio.h) 640 else 360
    val ph = pw * project.ratio.h / project.ratio.w
    var playing by remember { mutableStateOf(true) }
    var time by remember { mutableFloatStateOf(0f) }
    var length by remember { mutableFloatStateOf(1f) }
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var assets by remember { mutableStateOf<PvAssets?>(null) }
    val activeNow by androidx.compose.runtime.rememberUpdatedState(active)

    // the pictures change only with the photos, the size and the font
    LaunchedEffect(project.photos, project.ratio, project.fontId, project.style) {
        assets = if (project.photos.isEmpty()) null
        else withContext(Dispatchers.Default) { PvAssets(context, project, pw, ph, preview = true) }
    }
    val a = assets
    val renderer = remember(project, a) { a?.let { PvRenderer(project, it, pw, ph) } }

    LaunchedEffect(renderer) {
        val r = renderer ?: run { frame = null; return@LaunchedEffect }
        length = r.timeline.total
        if (time > length) time = 0f
        val buffers = Array(2) { Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888) }
        var which = 0
        var last = System.nanoTime()
        var drawnAt = -1f
        while (isActive) {
            if (!activeNow) {
                // the export is using the processor
                delay(200)
                last = System.nanoTime()
                continue
            }
            val now = System.nanoTime()
            if (playing) time = (time + (now - last) / 1e9f).let { if (it >= length) 0f else it }
            last = now
            if (time != drawnAt) {
                val b = buffers[which]
                which = 1 - which
                val t = time
                withContext(Dispatchers.Default) {
                    b.eraseColor(android.graphics.Color.BLACK)
                    r.draw(Canvas(b), t, motionBlur = false)
                }
                drawnAt = t
                frame = b.asImageBitmap()
            }
            delay(if (playing) 8 else 40)
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Box(
            Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(project.ratio.w / project.ratio.h.toFloat(), matchHeightConstraintsFirst = true)
                .align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp)).background(Color.Black)
                .clickable { playing = !playing },
            contentAlignment = Alignment.Center,
        ) {
            val f = frame
            if (f != null) Image(f, contentDescription = "معاينة", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else if (project.photos.isEmpty()) Text("أضف صورًا", style = DC.Small)
            else CircularProgressIndicator(color = DC.Accent)
            if (!playing && f != null) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    Icon(LucideIcons.Play, contentDescription = "تشغيل", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatSeconds(time).substringBeforeLast('.'), style = DC.Tiny, modifier = Modifier.width(40.dp))
            Slider(
                value = time.coerceIn(0f, length),
                onValueChange = { time = it; playing = false },
                valueRange = 0f..length.coerceAtLeast(0.1f),
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = DC.Accent, activeTrackColor = DC.Accent, inactiveTrackColor = DC.Line),
            )
            Text(formatSeconds(length).substringBeforeLast('.'), style = DC.Tiny, modifier = Modifier.width(40.dp))
        }
    }
}

@Composable
private fun PvExportDialog(project: PvProject, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shortSide by remember { mutableIntStateOf(1080) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    val length = remember(project) { PvTimeline(project.scenes).total }

    fun run(shareAfter: Boolean) {
        if (busy) return
        busy = true
        progress = 0f
        job = scope.launch {
            val r = runCatching {
                withContext(Dispatchers.Default) { PhotoVideoExporter(context).export(project, shortSide) { p -> progress = p } }
            }
            busy = false
            job = null
            r.onSuccess { done ->
                if (done.musicSkipped) Toast.makeText(context, "تعذّرت قراءة ملف الموسيقى، فحُفظ الفيديو بلا صوت", Toast.LENGTH_LONG).show()
                if (shareAfter) {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("video/mp4")
                        .putExtra(Intent.EXTRA_STREAM, done.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "مشاركة الفيديو")) }
                } else {
                    Toast.makeText(context, "تم الحفظ في الفيديو ‹ Movies/Capluka", Toast.LENGTH_SHORT).show()
                }
                onDismiss()
            }
            r.onFailure { e ->
                if (e !is CancellationException) Toast.makeText(context, "تعذّر التصدير: ${e.message ?: ""}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(Modifier.width(320.dp).clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(18.dp)) {
            Text("حفظ الفيديو", style = DC.Title)
            Spacer(Modifier.height(14.dp))
            Text("الجودة", style = DC.Small)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("720p", shortSide == 720) { if (!busy) shortSide = 720 }
                Chip("1080p", shortSide == 1080) { if (!busy) shortSide = 1080 }
            }
            Text(
                "المدة ${formatSeconds(length).substringBeforeLast('.')} · ${project.ratio.label}" + if (project.music != null) " · مع الموسيقى" else " · بلا صوت",
                style = DC.Tiny,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(18.dp))
            if (busy) {
                LinearProgressIndicator(progress = { progress }, color = DC.Accent, trackColor = DC.Line, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("جارٍ إنشاء الفيديو… ${(progress * 100).roundToInt()}٪", style = DC.Small, modifier = Modifier.weight(1f))
                    Text("إلغاء", style = DC.Body.copy(color = DC.Danger), modifier = Modifier.clickable { job?.cancel() }.padding(8.dp))
                }
                Text("اترك التطبيق مفتوحًا حتى ينتهي.", style = DC.Tiny, modifier = Modifier.padding(top = 4.dp))
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("حفظ في المعرض", modifier = Modifier.weight(1f)) { run(shareAfter = false) }
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(DC.Card).clickable { run(shareAfter = true) }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("مشاركة", style = DC.Body) }
                }
            }
        }
    }
}
