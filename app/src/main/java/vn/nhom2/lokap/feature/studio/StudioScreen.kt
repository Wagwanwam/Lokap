package vn.nhom2.lokap.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.feature.trip.Field
import vn.nhom2.lokap.feature.trip.Form

internal const val MAX_PICK = 100
internal val purposes = mapOf(UsagePurpose.EXPORT_FILE to "PDF gia đình", UsagePurpose.PRINT to "Bản in")

/** [trip] null là sách riêng trên máy, khác null là sách của chuyến đi đó. */
@Composable
fun StudioDestination(trip: String?, back: () -> Unit, open: (String) -> Unit, vm: StudioViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var making by rememberSaveable { mutableStateOf<Template?>(null) }
    var wanted by rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(vm, trip) { vm.load(trip) }
    LaunchedEffect(ui.created) { ui.created?.let { vm.opened(); open(it) } }
    // Mẫu Yêu xa nói trước có bao nhiêu cặp ảnh từ Nhật ký đôi.
    LaunchedEffect(making, trip) { if (making == Template.DISTANCE && trip == null) vm.checkTwin() }
    fun make(choice: List<String>, paths: List<String>) =
        vm.create(Template.valueOf(choice[0]), choice[1], Paper.valueOf(choice[2]), paths)
    // Form vẫn mở trong lúc chọn ảnh: huỷ bộ chọn thì quay lại đúng form với tên đã gõ.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        val choice = wanted
        wanted = null
        if (choice != null && uris.isNotEmpty()) {
            making = null
            make(choice, uris.map { uri -> uri.toString() })
        }
    }
    val noAccess = ui.trip != null && ui.album == null && ui.notice != null
    StudioFrame(if (trip == null) "Studio" else "Sách", back, ui.busy, if (noAccess) null else ui.notice) {
        if (noAccess) {
            vn.nhom2.lokap.core.designsystem.component.EmptyState(ui.notice.orEmpty(), Modifier.fillMaxSize())
            return@StudioFrame
        }
        StudioContent(ui, { making = it }, open, vm::delete, vm::answer, vm::say)
    }
    val chosen = making
    if (chosen != null && ui.canCreate) CreateForm(chosen, trip != null, ui.album?.info?.title.orEmpty(), ui.busy,
        ui.twin, vm::checkTwin, { making = null }) { template, title, paper, pick ->
        val choice = listOf(template.name, title, paper.name)
        if (pick) {
            wanted = choice
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            making = null
            make(choice, emptyList())
        }
    }
}

@Composable
private fun StudioContent(
    ui: StudioUi, make: (Template) -> Unit, open: (String) -> Unit, delete: (String) -> Unit, answer: (String, ConsentState) -> Unit,
    say: (String) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.trip != null && ui.album == null) {
            if (ui.notice == null) item { Text("Đang kiểm tra quyền xem…") }
            return@LazyColumn
        }
        val waiting = ui.asks.filter { it.state == ConsentState.PENDING }
        if (waiting.isNotEmpty()) item { Text("Chờ bạn cho phép", style = MaterialTheme.typography.titleMedium) }
        items(waiting, key = { it.id }) { AskCard(it, ui, answer) }
        if (ui.books.isNotEmpty()) item {
            Text("Sách đã làm", style = MaterialTheme.typography.titleMedium)
            LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(ui.books, key = { it.id }) { BookCard(it, ui, open, delete) }
            }
        }
        if (ui.canCreate) item {
            Text("Làm sách mới", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            TemplateGrid(ui.trip != null, !ui.busy, make)
        } else item {
            // Người góp vào từ nút "Xem sách": nói rõ ai làm sách được thay vì để trống.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.books.isEmpty()) Text("Chưa có sách", style = MaterialTheme.typography.titleMedium)
                ui.createBlocked?.let { Text(it, color = LokapTheme.colors.textSecondary) }
            }
        }
        if (ui.canWrite) item(key = "words") { MyWords(ui, say) }
        val answered = ui.asks - waiting.toSet()
        if (answered.isNotEmpty()) item {
            TextButton({ expanded = !expanded }) {
                Text("Đã trả lời (${answered.size})")
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
        }
        if (expanded) items(answered, key = { it.id }) { AskCard(it, ui, answer) }
    }
}

@Composable
private fun BookCard(info: BookInfo, ui: StudioUi, open: (String) -> Unit, delete: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.width(166.dp).clickable { open(info.id) }) {
        SampleView(info.template, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Text(info.title, style = MaterialTheme.typography.titleMedium)
                Text(if (info.final == info.version && info.final > 0) "Đã chốt" else "Bản ${info.version}",
                    color = LokapTheme.colors.textSecondary)
                if (info.final in 1 until info.version) Text("Đã chốt bản ${info.final}", style = MaterialTheme.typography.bodySmall)
            }
            if (ui.trip == null) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Tuỳ chọn ${info.title}") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Xoá sách", color = LokapTheme.colors.error) },
                        { menu = false; confirm = true }, enabled = !ui.busy)
                }
            }
        }
    }
    if (confirm) Form("Xoá sách \"${info.title}\"?", { confirm = false }, { confirm = false; delete(info.id) }, !ui.busy, "Xoá", true) {
        Text("Ảnh và mọi bản của sách trên máy này sẽ mất. Ảnh gốc trong thư viện vẫn còn.")
    }
}

/** Mỗi người chỉ sửa được câu của mình. Chủ biên chỉ chọn chỗ đặt. */
@Composable
private fun MyWords(ui: StudioUi, say: (String) -> Unit) {
    var text by rememberSaveable(ui.mine) { mutableStateOf(ui.mine) }
    var writing by rememberSaveable { mutableStateOf(false) }
    if (!writing && ui.mine.isBlank() && text.isBlank()) {
        TextButton({ writing = true }) { Text("Câu kể của bạn") }
        return
    }
    Column {
        OutlinedTextField(text, { text = it.take(MAX_WORDS) }, Modifier.fillMaxWidth(), label = { Text("Câu kể của bạn") },
            placeholder = { Text("Nếu quay lại, bạn muốn làm gì?") }, supportingText = { Text("Cả nhóm đọc được · ${text.length}/$MAX_WORDS") })
        if (text.trim() != ui.mine) TextButton(onClick = { say(text) }, enabled = !ui.busy) { Text("Lưu") }
    }
}

@Composable
private fun AskCard(ask: Ask, ui: StudioUi, answer: (String, ConsentState) -> Unit) {
    var large by remember { mutableStateOf(false) }
    val book = Book(ask.title, ask.page.proof ?: ui.books.find { it.id == ask.book }?.template ?: Template.PASSPORT,
        templateVersion = if (ask.page.proof == null) 1 else 2, paper = ask.paper)
    if (large) Dialog({ large = false }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                PageView(book, ask.page, ask.number, ui.material, editing = false)
                TextButton({ large = false }) { Text("Đóng") }
            }
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(88.dp).clickable(onClickLabel = "Xem trang lớn") { large = true }) {
                    PageView(book, ask.page, ask.number, ui.material, editing = false)
                }
                Column(Modifier.weight(1f)) {
                    val item = if (ask.kind == ItemKind.PHOTO) "ảnh" else "câu kể"
                    Text("Dùng $item của bạn trong ${ask.title}, trang ${ask.number}", style = MaterialTheme.typography.titleSmall)
                    Text("${purposes[ask.purpose]} · ${ask.paper.label} · ${ask.recipients.size} người nhận",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            val state = when (ask.state) {
                ConsentState.PENDING -> null
                ConsentState.GRANTED -> "Đã cho phép"
                ConsentState.DECLINED -> "Đã từ chối"
                ConsentState.REVOKED -> "Đã thu hồi. Tệp đã lưu trước đó vẫn còn ở người nhận."
            }
            state?.let { Text(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ask.state != ConsentState.GRANTED) FilledTonalButton(enabled = !ui.busy && ui.album?.info?.closed == false,
                    onClick = { answer(ask.id, ConsentState.GRANTED) }) { Text("Cho phép") }
                if (ask.state == ConsentState.PENDING) OutlinedButton(enabled = !ui.busy,
                    onClick = { answer(ask.id, ConsentState.DECLINED) }) { Text("Từ chối") }
                if (ask.state == ConsentState.GRANTED) OutlinedButton(enabled = !ui.busy,
                    onClick = { answer(ask.id, ConsentState.REVOKED) }) { Text("Thu hồi") }
            }
        }
    }
}

/**
 * [make] nhận thêm `pick`: true là mở bộ chọn ảnh máy trước khi tạo. Sách nhóm lấy ảnh từ album. Mẫu Yêu xa lấy
 * trang đôi từ [twin], ảnh máy chỉ thêm khi người dùng muốn. Mẫu riêng khác luôn cần ảnh máy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateForm(template: Template, group: Boolean, album: String, busy: Boolean,
    twin: TwinReadiness?, retry: () -> Unit, close: () -> Unit, make: (Template, String, Paper, Boolean) -> Unit) {
    var title by rememberSaveable { mutableStateOf(album) }
    var paper by rememberSaveable { mutableStateOf(Paper.SQUARE) }
    val named = !busy && title.isNotBlank()
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(template.title, style = MaterialTheme.typography.titleLarge)
            SampleView(template, Modifier.align(Alignment.CenterHorizontally).width(208.dp), paper)
            Field("Tên sách", title) { title = it.take(80) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (item in Paper.entries) Column(Modifier.weight(1f)) {
                    val name = if (item == Paper.SQUARE) "Vuông" else "A5 dọc"
                    FilterChip(item == paper, { paper = item }, { Text(name) })
                    Text(item.label.removePrefix(name).trim(), style = MaterialTheme.typography.bodySmall)
                }
            }
            when {
                group -> Button({ make(template, title.trim(), paper, false) }, Modifier.fillMaxWidth(), enabled = named) {
                    Text("Tạo sách")
                }
                template == Template.DISTANCE -> TwinChoices(twin ?: TwinReadiness(), named, retry) { pick ->
                    make(template, title.trim(), paper, pick)
                }
                else -> Button({ make(template, title.trim(), paper, true) }, Modifier.fillMaxWidth(), enabled = named) {
                    Text("Chọn ảnh")
                }
            }
        }
    }
}

/** Yêu xa: tạo thẳng từ các cặp ảnh đã có, ảnh máy tuỳ chọn. Không có buổi hẹn nào thì chỉ còn chọn ảnh máy. */
@Composable
private fun TwinChoices(twin: TwinReadiness, named: Boolean, retry: () -> Unit, make: (Boolean) -> Unit) {
    val colors = LokapTheme.colors
    Text(twin.message, style = MaterialTheme.typography.bodyMedium,
        color = if (twin.error != null || twin.blocked) colors.error else colors.textSecondary)
    if (twin.error != null) TextButton(retry) { Text("Thử lại") }
    when {
        twin.fromPairs -> {
            Button({ make(false) }, Modifier.fillMaxWidth(), enabled = named) { Text("Tạo sách") }
            OutlinedButton({ make(true) }, Modifier.fillMaxWidth(), enabled = named) { Text("Thêm ảnh từ máy rồi tạo") }
        }
        twin.photosOnly -> Button({ make(true) }, Modifier.fillMaxWidth(), enabled = named) { Text("Chọn ảnh") }
        // Đang tải, lỗi mạng hoặc chưa ai đồng ý: tạo lúc này chắc chắn bị từ chối.
        else -> Button({}, Modifier.fillMaxWidth(), enabled = false) { Text("Tạo sách") }
    }
}

@Composable
internal fun TemplateList(options: List<Template>, chosen: Template, choose: (Template) -> Unit) = Column {
    for (item in options) Row(Modifier.fillMaxWidth().selectable(item == chosen, role = Role.RadioButton) { choose(item) }
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(item == chosen, null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(item.title)
            Text(item.hint, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun PaperChips(chosen: Paper, choose: (Paper) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (item in Paper.entries) FilterChip(item == chosen, { choose(item) }, { Text(item.label) })
}

@LokapAdaptivePreviews
@Composable
private fun StudioPreview() = LokapTheme {
    StudioFrame("Studio", {}, false, null) {
        StudioContent(StudioUi(books = listOf(BookInfo("1", "Huế mùa mưa", Template.PASSPORT, 2, java.time.Instant.EPOCH))),
            {}, {}, {}, { _, _ -> }, {})
    }
}
