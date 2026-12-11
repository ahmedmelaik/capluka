package io.github.artcraftandroid.capcraft.ui.designer

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.afterglow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The photo designer: the list of designs and, over it, the editor on one of them. The whole
 * feature reads right to left.
 */
@Composable
fun DesignerScreen(close: () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        val context = LocalContext.current
        val store = remember { DesignStore(context) }
        var openId by remember { mutableStateOf<String?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        var photoVideo by remember { mutableStateOf<Pair<List<android.net.Uri>, PvStyle>?>(null) }
        val id = openId
        val pv = photoVideo
        if (pv != null) {
            PhotoVideoScreen(pv.first, pv.second, close = { photoVideo = null })
        } else if (id == null) {
            DesignerHome(store, refresh, close = close, open = { openId = it }, openPhotoVideo = { photoVideo = it })
        } else {
            DesignEditor(store, id, close = { openId = null; refresh++ })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesignerHome(store: DesignStore, refreshKey: Int, close: () -> Unit, open: (String) -> Unit, openPhotoVideo: (Pair<List<android.net.Uri>, PvStyle>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var designs by remember { mutableStateOf<List<DesignSummary>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var menuFor by remember { mutableStateOf<DesignSummary?>(null) }
    var renaming by remember { mutableStateOf<DesignSummary?>(null) }
    var deleting by remember { mutableStateOf<DesignSummary?>(null) }
    var customSize by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var library by remember { mutableStateOf(DesignStore.Library()) }
    /** 0 everything, 1 favourites, 2 folders. */
    var tab by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf<DesignStore.Folder?>(null) }
    var query by remember { mutableStateOf<String?>(null) }
    var byName by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<DesignSummary?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<DesignStore.Folder?>(null) }
    var renamingFolder by remember { mutableStateOf<DesignStore.Folder?>(null) }
    var deletingFolder by remember { mutableStateOf<DesignStore.Folder?>(null) }

    BackHandler {
        when {
            query != null -> query = null
            folder != null -> folder = null
            else -> close()
        }
    }

    LaunchedEffect(refresh, refreshKey) {
        designs = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
        library = withContext(Dispatchers.IO) { store.library() }
    }

    /** Library work off the main thread, then a fresh list. */
    fun libraryChange(work: () -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { work() } }.onFailure { e ->
                Toast.makeText(context, "تعذّر ذلك: ${e.message ?: ""}", Toast.LENGTH_SHORT).show()
            }
            refresh++
        }
    }

    fun failed(e: Throwable) {
        Toast.makeText(context, "تعذّر ذلك: ${e.message ?: "خطأ غير معروف"}", Toast.LENGTH_LONG).show()
    }

    fun create(w: Int, h: Int) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.create(store.nextName("تصميم"), w, h) } }
                .onSuccess { open(it.id) }
                .onFailure(::failed)
            busy = false
        }
    }

    fun duplicate(d: DesignSummary) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.duplicate(d.id, " (نسخة)") } }.onFailure(::failed)
            refresh++
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.createFromImage(store.nextName("تصميم"), uri) } }
                .onSuccess { open(it.id) }
                .onFailure(::failed)
            busy = false
        }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.createFromVideo(store.nextName("فيديو"), uri) } }
                .onSuccess { open(it.id) }
                .onFailure(::failed)
            busy = false
        }
    }

    val pickCollage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        if (uris.size < 2) {
            Toast.makeText(context, "اختر صورتين على الأقل", Toast.LENGTH_SHORT).show()
            return@rememberLauncherForActivityResult
        }
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.createCollage(store.nextName("تجميعة"), uris) } }
                .onSuccess { open(it.id) }
                .onFailure(::failed)
            busy = false
        }
    }

    var albumStyle by remember { mutableStateOf(PvStyles.Memories) }
    val pickAlbum = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoVideo.MAX_PHOTOS)) { uris ->
        if (uris.isNotEmpty()) openPhotoVideo(uris to albumStyle)
    }

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.importPackage(uri) } }
                .onSuccess { refresh++; Toast.makeText(context, "تم استيراد «${it.name}»", Toast.LENGTH_SHORT).show() }
                .onFailure(::failed)
            busy = false
        }
    }

    fun fromTemplate(t: Template) {
        if (busy) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { store.createFromTemplate(t) } }
                .onSuccess { open(it.id) }
                .onFailure(::failed)
            busy = false
        }
    }

    fun sharePackage(d: DesignSummary) {
        scope.launch {
            runCatching {
                val file = withContext(Dispatchers.IO) { store.exportPackage(d.id) }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                val send = Intent(Intent.ACTION_SEND)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, "مشاركة ملف التصميم"))
            }.onFailure(::failed)
        }
    }

    Box(Modifier.fillMaxSize().afterglow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackArrow { if (folder != null) folder = null else close() }
                val q = query
                if (q != null) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { query = it },
                        placeholder = { Text("ابحث في تصاميمك", style = DC.Small) },
                        singleLine = true,
                        textStyle = DC.Body,
                        colors = fieldColors(),
                        modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                    )
                    TopIcon(LucideIcons.X, "إغلاق البحث") { query = null }
                } else {
                    Text(folder?.name ?: "Template", style = DC.Title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TopIcon(LucideIcons.Search, "بحث") { query = "" }
                    TopIcon(LucideIcons.FolderOpen, "استيراد ملف تصميم") { importFile.launch(arrayOf("*/*")) }
                }
            }
            if (folder == null && query == null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Chip("الكل", tab == 0) { tab = 0 }
                    Chip("المفضلة", tab == 1) { tab = 1 }
                    Chip("المجلدات", tab == 2) { tab = 2 }
                    Spacer(Modifier.weight(1f))
                    Chip(if (byName) "حسب الاسم" else "الأحدث", false) { byName = !byName }
                }
            }
            val all = designs
            val shown = all?.let { list ->
                val q = query?.trim().orEmpty()
                val f = folder
                list.filter { d ->
                    (q.isEmpty() || d.name.contains(q, ignoreCase = true)) &&
                        (f == null || library.placement[d.id] == f.id) &&
                        (tab != 1 || f != null || query != null || d.id in library.favorites)
                }.let { if (byName) it.sortedBy { d -> d.name } else it }
            }
            val showFolders = tab == 2 && folder == null && query == null
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (tab == 0 && folder == null && query == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("تصميم جديد", style = DC.Body, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                NewCard(label = "من صورة", sub = "بحجم الصورة", ratio = 1f, icon = true) {
                                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            }
                            item {
                                NewCard(label = "تجميعات", sub = "من ٢ إلى ٩ صور", ratio = 1f, icon = true) {
                                    pickCollage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            }
                            item {
                                NewCard(label = "من فيديو", sub = "اكتب على فيديو", ratio = 1f, icon = true) {
                                    pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                }
                            }
                            items(SIZE_PRESETS) { p ->
                                NewCard(label = p.label, sub = "${p.w}×${p.h}", ratio = p.w / p.h.toFloat()) { create(p.w, p.h) }
                            }
                            item {
                                NewCard(label = "مقاس مخصص", sub = "اختر العرض والارتفاع", ratio = 1f, icon = true) { customSize = true }
                            }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("قوالب فيديو بصورك", style = DC.Body, modifier = Modifier.padding(top = 10.dp))
                    }
                    items(PvStyles.ALL, key = { "pv:" + it.key }, span = { GridItemSpan(maxLineSpan) }) { st ->
                        PhotoVideoCard(st) {
                            albumStyle = st
                            pickAlbum.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("قوالب جاهزة", style = DC.Body, modifier = Modifier.padding(top = 10.dp))
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(TEMPLATES, key = { it.key }) { t -> TemplateCard(t) { fromTemplate(t) } }
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("التصاميم", style = DC.Body, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                if (showFolders) {
                    item {
                        FolderCard("مجلد جديد", null, isNew = true, onClick = { newFolder = true }, onMenu = {})
                    }
                    items(library.folders, key = { "folder:" + it.id }) { f ->
                        val count = all.orEmpty().count { library.placement[it.id] == f.id }
                        FolderCard(f.name, "$count تصميم", isNew = false, onClick = { folder = f }, onMenu = { folderMenu = f })
                    }
                } else {
                    when {
                        shown == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DC.Accent) }
                        }
                        shown.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(LucideIcons.LayoutTemplate, contentDescription = null, tint = DC.Text3, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    when {
                                        query != null -> "لا توجد نتائج"
                                        folder != null -> "هذا المجلد فارغ"
                                        tab == 1 -> "لا توجد تصاميم مفضلة بعد"
                                        else -> "لا توجد تصاميم بعد"
                                    },
                                    style = DC.Body,
                                )
                                Text(
                                    when {
                                        folder != null -> "انقل تصميمًا إليه من قائمة خياراته"
                                        tab == 1 -> "أضف تصميمًا إلى المفضلة من قائمة خياراته"
                                        query != null -> "جرّب كلمة أخرى"
                                        else -> "اختر مقاسًا من الأعلى لتبدأ"
                                    },
                                    style = DC.Small,
                                )
                            }
                        }
                        else -> items(shown, key = { it.id }) { d ->
                            DesignCard(d, favorite = d.id in library.favorites, onClick = { open(d.id) }, onMenu = { menuFor = d })
                        }
                    }
                }
            }
        }
        if (busy) {
            Box(Modifier.fillMaxSize().background(DC.Bg.copy(alpha = 0.6f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DC.Accent)
            }
        }
    }

    menuFor?.let { d ->
        MenuDialog(
            title = d.name,
            actions = listOf(
                "فتح" to { menuFor = null; open(d.id) },
                "إعادة تسمية" to { menuFor = null; renaming = d },
                "تكرار" to { menuFor = null; duplicate(d) },
                (if (d.id in library.favorites) "إزالة من المفضلة" else "إضافة إلى المفضلة") to {
                    menuFor = null
                    val on = d.id !in library.favorites
                    libraryChange { store.setFavorite(d.id, on) }
                },
                "نقل إلى مجلد" to { menuFor = null; moving = d },
                "مشاركة ملف التصميم" to { menuFor = null; sharePackage(d) },
                "حذف" to { menuFor = null; deleting = d },
            ),
            danger = setOf("حذف"),
            onDismiss = { menuFor = null },
        )
    }
    renaming?.let { d ->
        NameDialog("إعادة تسمية التصميم", d.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { store.rename(d.id, name) } }.onFailure(::failed)
                refresh++
            }
        }
    }
    moving?.let { d ->
        MenuDialog(
            title = "نقل «${d.name}» إلى",
            actions = listOf<Pair<String, () -> Unit>>("بدون مجلد" to { moving = null; libraryChange { store.moveToFolder(d.id, null) } }) +
                library.folders.map { f -> f.name to { moving = null; libraryChange { store.moveToFolder(d.id, f.id) } } } +
                listOf("+ مجلد جديد" to { moving = null; newFolder = true }),
            onDismiss = { moving = null },
        )
    }
    if (newFolder) {
        NameDialog("مجلد جديد", "", onDismiss = { newFolder = false }) { name ->
            newFolder = false
            libraryChange { store.createFolder(name) }
        }
    }
    folderMenu?.let { f ->
        MenuDialog(
            title = f.name,
            actions = listOf(
                "فتح" to { folderMenu = null; folder = f },
                "إعادة تسمية" to { folderMenu = null; renamingFolder = f },
                "حذف المجلد" to { folderMenu = null; deletingFolder = f },
            ),
            danger = setOf("حذف المجلد"),
            onDismiss = { folderMenu = null },
        )
    }
    renamingFolder?.let { f ->
        NameDialog("إعادة تسمية المجلد", f.name, onDismiss = { renamingFolder = null }) { name ->
            renamingFolder = null
            libraryChange { store.renameFolder(f.id, name) }
        }
    }
    deletingFolder?.let { f ->
        ConfirmDialog("حذف المجلد «${f.name}»؟ تصاميمه لن تُحذف.", "حذف", onDismiss = { deletingFolder = null }) {
            deletingFolder = null
            if (folder?.id == f.id) folder = null
            libraryChange { store.deleteFolder(f.id) }
        }
    }
    deleting?.let { d ->
        ConfirmDialog("حذف «${d.name}»؟ لا يمكن التراجع عن الحذف.", "حذف", onDismiss = { deleting = null }) {
            deleting = null
            scope.launch {
                withContext(Dispatchers.IO) { store.delete(d.id) }
                refresh++
            }
        }
    }
    if (customSize) {
        CustomSizeDialog(onDismiss = { customSize = false }) { w, h ->
            customSize = false
            create(w, h)
        }
    }
}

@Composable
private fun NewCard(label: String, sub: String, ratio: Float, icon: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.width(104.dp).clip(RoundedCornerShape(14.dp)).background(DC.Panel).clickable(onClick = onClick).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            if (icon) {
                val glyph = when (label) {
                    "من صورة" -> LucideIcons.ImagePlus
                    "من فيديو" -> LucideIcons.Film
                    "تجميعات" -> LucideIcons.Grid3x3
                    else -> LucideIcons.Ratio
                }
                Icon(glyph, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(30.dp))
            } else {
                val w = if (ratio >= 1f) 58f else 58f * ratio
                val h = if (ratio >= 1f) 58f / ratio else 58f
                Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(4.dp)).border(1.5.dp, DC.Accent, RoundedCornerShape(4.dp)))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = DC.Small.copy(color = DC.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, style = DC.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesignCard(d: DesignSummary, favorite: Boolean, onClick: () -> Unit, onMenu: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, d.thumb.path, d.updated) {
        value = withContext(Dispatchers.IO) { loadThumb(d.thumb) }
    }
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(DC.Panel).combinedClickable(onClick = onClick, onLongClick = onMenu)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(DC.Card), contentAlignment = Alignment.Center) {
            val t = thumb
            if (t != null) {
                Image(t, contentDescription = d.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
            } else {
                Icon(LucideIcons.Image, contentDescription = null, tint = DC.Text3, modifier = Modifier.size(28.dp))
            }
            if (favorite) {
                Icon(
                    LucideIcons.Star,
                    contentDescription = "مفضل",
                    tint = Color(0xFFFACC15),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(d.name, style = DC.Small.copy(color = DC.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${d.width}×${d.height}", style = DC.Tiny)
            }
            TopIcon(LucideIcons.EllipsisVertical, "خيارات", onClick = onMenu)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderCard(name: String, sub: String?, isNew: Boolean, onClick: () -> Unit, onMenu: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DC.Panel)
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.4f).clip(RoundedCornerShape(10.dp)).background(DC.Card), contentAlignment = Alignment.Center) {
            Icon(if (isNew) LucideIcons.Plus else LucideIcons.Folder, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(34.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = DC.Small.copy(color = DC.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, style = DC.Tiny)
            }
            if (!isNew) TopIcon(LucideIcons.EllipsisVertical, "خيارات", onClick = onMenu)
        }
    }
}

/** A photo video template: pick photos, get a video. The little picture hints at its look. */
@Composable
private fun PhotoVideoCard(style: PvStyle, onClick: () -> Unit) {
    val back = Color(style.tableBase)
    val paper = if (style.border > 0f) Color(style.paper) else Color(0xFF6E6257)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DC.Panel).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(back),
            contentAlignment = Alignment.Center,
        ) {
            val lean = style.lean
            Box(Modifier.size(40.dp, 30.dp).graphicsLayer(rotationZ = -8f * lean).background(paper).padding(if (style.border > 0f) 3.dp else 0.dp).background(Color(0xFF8A7560)))
            Box(Modifier.size(40.dp, 30.dp).graphicsLayer(rotationZ = 5f * lean, translationX = 6f, translationY = 6f).background(paper).padding(if (style.border > 0f) 3.dp else 0.dp).background(Color(0xFFB0906E)))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(style.name, style = DC.Body)
            Text(style.blurb, style = DC.Tiny, maxLines = 2)
        }
        Icon(LucideIcons.Clapperboard, contentDescription = null, tint = DC.Accent, modifier = Modifier.size(24.dp))
    }
}

/** A template's picture, drawn on the phone the first time it is shown. */
@Composable
private fun TemplateCard(t: Template, onClick: () -> Unit) {
    val context = LocalContext.current
    val pic by produceState<ImageBitmap?>(null, t.key) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val d = t.build("preview")
                val longest = maxOf(d.width, d.height).toFloat()
                DesignRenderer(context, context.cacheDir, 256).render(d, (d.width * 260f / longest).toInt().coerceAtLeast(1)).asImageBitmap()
            }.getOrNull()
        }
    }
    Column(
        Modifier.width(120.dp).clip(RoundedCornerShape(14.dp)).background(DC.Panel).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
            val p = pic
            if (p != null) {
                Image(p, contentDescription = t.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)))
            } else {
                CircularProgressIndicator(color = DC.Accent, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(t.name, style = DC.Small.copy(color = DC.Text), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun loadThumb(f: File): ImageBitmap? =
    if (f.isFile) runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() else null

@Composable
internal fun CustomSizeDialog(onDismiss: () -> Unit, onDone: (Int, Int) -> Unit) {
    var w by remember { mutableStateOf("1080") }
    var h by remember { mutableStateOf("1080") }
    val wi = w.toIntOrNull()
    val hi = h.toIntOrNull()
    val ok = wi != null && hi != null && wi in 64..8000 && hi in 64..8000
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(DC.Panel).padding(16.dp)) {
            Text("مقاس مخصص (بكسل)", style = DC.Title)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = w, onValueChange = { s -> w = s.filter(Char::isDigit).take(4) }, label = { Text("العرض") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors(), textStyle = DC.Body, modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = h, onValueChange = { s -> h = s.filter(Char::isDigit).take(4) }, label = { Text("الارتفاع") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors(), textStyle = DC.Body, modifier = Modifier.weight(1f),
                )
            }
            Text("من 64 إلى 8000 بكسل", style = DC.Tiny, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text("إلغاء", style = DC.Body.copy(color = DC.Text2), modifier = Modifier.clickable(onClick = onDismiss).padding(12.dp))
                PrimaryButton("إنشاء", enabled = ok) { if (wi != null && hi != null) onDone(wi, hi) }
            }
        }
    }
}
