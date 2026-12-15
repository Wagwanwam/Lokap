package vn.nhom2.lokap.feature.studio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.permissions.NotificationPermission
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.feature.trip.Field
import vn.nhom2.lokap.feature.trip.Form
import vn.nhom2.lokap.feature.trip.PrivateImage
import vn.nhom2.lokap.feature.trip.TripCamera

private enum class Panel { NONE, REVIEW, CAMERA }
private enum class Sheet { TEMPLATE, HISTORY, SETTINGS, ANCHOR, ADD }

@Composable
fun BookDestination(book: String, trip: String?, back: () -> Unit, vm: BookViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    var dialog by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var after by rememberSaveable { mutableStateOf<String?>(null) }
    var noCamera by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(vm) { vm.open(book, trip) }
    LifecycleResumeEffect(vm) { onPauseOrDispose { vm.keepPage(close = false) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        if (uris.isNotEmpty()) vm.add(uris.map { it.toString() })
    }
    val target = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        uri?.let { vm.deliver(it.toString()) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        noCamera = !it
        if (it) panel = Panel.CAMERA
    }
    val remind = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun shoot() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) panel = Panel.CAMERA
        else camera.launch(Manifest.permission.CAMERA)
    }
    fun close() = when {
        panel == Panel.CAMERA -> panel = Panel.NONE
        ui.page != null -> vm.keepPage(close = true)
        panel != Panel.NONE -> panel = Panel.NONE
        ui.trial != null -> vm.cancelTrial()
        ui.old != null -> vm.closeOld()
        else -> back()
    }
    BackHandler(panel != Panel.NONE || ui.page != null || ui.trial != null || ui.old != null) { close() }

    val page = ui.page
    val title = when {
        panel == Panel.CAMERA -> "Chụp tiếp"
        page != null -> page.layout.label
        panel == Panel.REVIEW -> "Duyệt và xuất"
        else -> ui.book?.title ?: "Sách"
    }
    StudioFrame(title, ::close, ui.busy, if (noCamera) "Cần quyền máy ảnh" else ui.notice, {
        if (page != null) TextButton(onClick = { vm.keepPage(close = true) }) { Text("Xong") }
        else if (ui.canEdit && panel != Panel.CAMERA && ui.trial == null && ui.old == null) {
            IconButton(vm::undo, enabled = ui.undo && !ui.busy) { Icon(Icons.AutoMirrored.Rounded.Undo, "Hoàn tác") }
            IconButton(vm::save, enabled = ui.dirty && !ui.busy) { Icon(Icons.Rounded.Save, "Lưu", Modifier.size(28.dp)) }
        }
    }) {
        val shown = ui.book
        when {
            ui.missing -> Text("Không mở được sách này", Modifier.padding(16.dp))
            shown == null -> Text("Đang mở…", Modifier.padding(16.dp))
            panel == Panel.CAMERA -> TripCamera({
                ui.info?.plan?.let { PrivateImage(ui.material.photos[it.anchor].orEmpty(), Modifier.fillMaxSize().alpha(0.35f)) }
            }) { path -> panel = Panel.NONE; vm.retake(path) }
            page != null -> PageEditor(ui, page, vm::sketch)
            panel == Panel.REVIEW -> ReviewContent(ui, vm::review, vm::ask, vm::finish, vm::export,
                { target.launch(shown.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "Sach" } + ".pdf") }) {
                panel = Panel.NONE
                scope.launch { list.scrollToItem(it + 1) }
            }
            else -> {
                Banners(ui, vm)
                LazyColumn(state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    item {
                        Tools(ui, { dialog = it }, {
                            if (ui.purpose == null) vm.review(UsagePurpose.EXPORT_FILE)
                            panel = Panel.REVIEW
                        }, { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, ::shoot)
                    }
                    pages(ui, vm) { after = it; dialog = Sheet.ADD }
                }
            }
        }
    }
    when (dialog) {
        null -> Unit
        Sheet.TEMPLATE -> TemplateForm(ui, { dialog = null }, vm::tryTemplate)
        Sheet.HISTORY -> History(ui, { dialog = null }, vm::look)
        Sheet.SETTINGS -> Settings(ui, { dialog = null }, vm::change)
        Sheet.ANCHOR -> AnchorForm(ui, { dialog = null }) { photo, every ->
            vm.anchor(photo, every)
            if (every != null && Build.VERSION.SDK_INT >= 33 && !NotificationPermission.isGranted(context)) {
                NotificationPermission.markRequested(context)
                remind.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        Sheet.ADD -> AddPage({ dialog = null }) { layout -> vm.change { it.add(layout, after) } }
    }
}

@Composable
private fun Banners(ui: BookUi, vm: BookViewModel) {
    if (ui.clash != null) Banner("Người khác vừa sửa " + if (ui.clash.isEmpty()) "cùng phần này." else
        "cùng trang: " + ui.clash.map { id -> ui.book!!.pages.indexOfFirst { it.id == id } + 1 }
            .joinToString { if (it == 0) "đã xoá" else "$it" }, "Dùng bản của tôi", { vm.settle(Side.MINE) },
        "Giữ bản kia", { vm.settle(Side.THEIRS) }, !ui.busy)
    if (ui.trial != null) Banner("Bản thử. Sách chưa đổi.", "Áp dụng", vm::applyTrial, "Huỷ", vm::cancelTrial)
    if (ui.old != null) Banner("Bản cũ", "Khôi phục", vm::restore, "Đóng", vm::closeOld, restore = ui.canEdit)
}

@Composable
private fun Banner(
    text: String, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit, enabled: Boolean = true, restore: Boolean = true
) = Column(Modifier.padding(horizontal = 16.dp)) {
    Text(text, color = LokapTheme.colors.primaryText)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (restore) Button(onYes, enabled = enabled) { Text(yes) }
        OutlinedButton(onNo, enabled = enabled) { Text(no) }
    }
}

@Composable
private fun Tools(ui: BookUi, ask: (Sheet) -> Unit, review: () -> Unit, add: () -> Unit, shoot: () -> Unit) {
    if (ui.trial != null || ui.old != null || ui.clash != null) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
            if (ui.canEdit) {
                if (ui.personal) IconButton(add, enabled = !ui.busy) { Icon(Icons.Rounded.AddPhotoAlternate, "Thêm ảnh") }
                IconButton({ ask(Sheet.TEMPLATE) }) { Icon(Icons.Rounded.AutoAwesomeMosaic, "Đổi mẫu") }
                IconButton({ ask(Sheet.SETTINGS) }) { Icon(Icons.Rounded.Tune, "Tên, khổ giấy, QR") }
                IconButton({ ask(Sheet.HISTORY) }) { Icon(Icons.Rounded.History, "Lịch sử") }
            }
            // Album đã đóng: chủ và chủ biên vẫn xuất được bản đã chốt. Người nhận thì chỉ xem.
            if (ui.canEdit || (ui.editor && ui.info?.final == ui.base)) Button(review) {
                Icon(Icons.Rounded.PictureAsPdf, null); Text("Duyệt và xuất")
            }
        }
        if (ui.personal && ui.book?.template == Template.PARALLEL) Parallel(ui, { ask(Sheet.ANCHOR) }, shoot)
        val tray = ui.book?.tray.orEmpty()
        if (ui.canEdit && tray.isNotEmpty()) {
            Text("Chưa xếp · ${tray.size}", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tray, key = { it.id }) {
                    PrivateImage(ui.material.photos[it].orEmpty(), Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

@Composable
private fun Parallel(ui: BookUi, choose: () -> Unit, shoot: () -> Unit) {
    val plan = ui.info?.plan
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        plan?.let { PrivateImage(ui.material.photos[it.anchor].orEmpty(), Modifier.size(64.dp).clip(RoundedCornerShape(8.dp))) }
        Column(Modifier.weight(1f)) {
            Text(if (plan == null) "Chưa chọn ảnh mốc" else plan.every?.label ?: "Không nhắc")
            TextButton(choose, enabled = !ui.busy) { Text(if (plan == null) "Chọn ảnh mốc" else "Đổi") }
        }
        if (plan != null) Button(shoot, enabled = !ui.busy) { Icon(Icons.Rounded.CameraAlt, null); Text("Chụp tiếp") }
    }
}

private fun LazyListScope.pages(ui: BookUi, vm: BookViewModel, add: (String) -> Unit) {
    val book = ui.trial ?: ui.old ?: ui.book ?: return
    val free = ui.canEdit && ui.trial == null && ui.old == null && ui.clash == null && !ui.busy
    itemsIndexed(book.pages, key = { _, page -> page.id }) { i, page ->
        Column(Modifier.widthIn(max = CardMaxWidth)) {
            PageView(book, page, i + 1, ui.material, editing = free, onSlot = if (free) ({ vm.edit(page.id) }) else null)
            if (free) FlowRow(horizontalArrangement = Arrangement.Center) {
                IconButton({ vm.edit(page.id) }) { Icon(Icons.Rounded.Edit, "Sửa trang ${i + 1}") }
                IconButton({ vm.change { it.move(page.id, -1) } }, enabled = i > 0) { Icon(Icons.Rounded.ArrowUpward, "Đưa lên") }
                IconButton({ vm.change { it.move(page.id, 1) } }, enabled = i < book.pages.lastIndex) {
                    Icon(Icons.Rounded.ArrowDownward, "Đưa xuống")
                }
                IconButton({ vm.change { it.duplicate(page.id) } }) { Icon(Icons.Rounded.ContentCopy, "Nhân bản trang") }
                IconButton({ add(page.id) }) { Icon(Icons.Rounded.Add, "Thêm trang sau trang ${i + 1}") }
                IconButton({ vm.change { it.remove(page.id) } }, enabled = book.pages.size > 1) { Icon(Icons.Rounded.Delete, "Xoá trang") }
            }
        }
    }
}

@Composable
private fun TemplateForm(ui: BookUi, close: () -> Unit, choose: (Template) -> Unit) {
    var template by rememberSaveable { mutableStateOf(ui.book?.template ?: Template.LOVE) }
    Form("Thử mẫu khác", close, { close(); choose(template) }, true) {
        TemplateGrid(Template.entries.filter { ui.personal || it.forGroup }, template) { template = it }
        Text("Chữ ở các trang hiện tại không chuyển theo, vẫn còn trong Lịch sử.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun History(ui: BookUi, close: () -> Unit, look: (Int) -> Unit) = AlertDialog(close, title = { Text("Lịch sử") },
    text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items((1..(ui.info?.version ?: 0)).reversed().toList()) { n ->
                val note = listOfNotNull("đang mở".takeIf { n == ui.base }, "đã chốt".takeIf { n == ui.info?.final }).joinToString(", ")
                TextButton({ close(); look(n) }, Modifier.fillMaxWidth()) { Text("Bản $n" + if (note.isEmpty()) "" else " · $note") }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Đóng") } })

@Composable
private fun Settings(ui: BookUi, close: () -> Unit, change: ((Book) -> Book) -> Unit) {
    val book = ui.book ?: return
    var title by rememberSaveable { mutableStateOf(book.title) }
    var paper by rememberSaveable { mutableStateOf(book.paper) }
    var qr by rememberSaveable { mutableStateOf(book.qr) }
    Form("Sách", close, { close(); change { it.copy(title = title.trim(), paper = paper, qr = qr) } }, title.isNotBlank()) {
        Field("Tên sách", title) { title = it.take(80) }
        PaperChips(paper) { paper = it }
        if (!ui.personal) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("QR ở trang kết")
                Text("Chỉ người nhận sách mở được", style = MaterialTheme.typography.bodySmall)
            }
            Switch(qr, { qr = it })
        }
    }
}

@Composable
private fun AnchorForm(ui: BookUi, close: () -> Unit, choose: (PhotoRef, Every?) -> Unit) {
    val photos = ui.source.shots.map { it.ref }
    val plan = ui.info?.plan
    var anchor by remember { mutableStateOf(plan?.anchor ?: photos.firstOrNull()) }
    var every by rememberSaveable { mutableStateOf(if (plan == null) Every.YEAR else plan.every) }
    Form("Ảnh mốc", close, { close(); anchor?.let { choose(it, every) } }, anchor != null) {
        if (photos.isEmpty()) Text("Thêm ảnh vào sách trước")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(photos, key = { _, ref -> ref.id }) { i, ref ->
                Column(Modifier.selectable(ref == anchor, role = Role.RadioButton) { anchor = ref },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrivateImage(ui.material.photos[ref].orEmpty(), Modifier.size(84.dp).clip(RoundedCornerShape(8.dp)), "Ảnh ${i + 1}")
                    RadioButton(ref == anchor, null)
                }
            }
        }
        Text("Nhắc chụp lại")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (item in Every.entries) FilterChip(every == item, { every = item }, { Text(item.label) })
            FilterChip(every == null, { every = null }, { Text("Không nhắc") })
        }
        if (plan != null) Text("Chỉ đổi cho lần chụp sau", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AddPage(close: () -> Unit, add: (Layout) -> Unit) = AlertDialog(close, title = { Text("Thêm trang") }, text = {
    LazyColumn {
        items(Layout.entries.filter { it != Layout.COVER && it != Layout.TWIN }) { layout ->
            TextButton({ close(); add(layout) }, Modifier.fillMaxWidth()) { Text(layout.label) }
        }
    }
}, confirmButton = { TextButton(close) { Text("Đóng") } })

@LokapAdaptivePreviews
@Composable
private fun BookPreview() = LokapTheme {
    val book = draftBook(Template.PASSPORT, "Huế mùa mưa", Paper.SQUARE,
        Source(legs = listOf(Leg("a", "Đại Nội", "2026-12-15", "Huế")), start = "2026-12-15", end = "2026-12-18"))
    StudioFrame(book.title, {}, false, null) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(book.pages) { i, page -> PageView(book, page, i + 1, Material(), editing = true) }
        }
    }
}
