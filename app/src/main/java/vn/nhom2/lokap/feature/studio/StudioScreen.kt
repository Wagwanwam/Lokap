package vn.nhom2.lokap.feature.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
    var making by rememberSaveable { mutableStateOf(false) }
    var wanted by rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(vm, trip) { vm.load(trip) }
    LaunchedEffect(ui.created) { ui.created?.let { vm.opened(); open(it) } }
    fun make(choice: List<String>, paths: List<String>) =
        vm.create(Template.valueOf(choice[0]), choice[1], Paper.valueOf(choice[2]), paths)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        wanted?.let { make(it, uris.map { uri -> uri.toString() }) }
        wanted = null
    }
    StudioFrame(if (trip == null) "Studio" else "Sách", back, ui.busy, ui.notice) {
        StudioContent(ui, { making = true }, open, vm::delete, vm::answer, vm::say)
    }
    if (making) CreateForm(trip != null, ui.album?.info?.title.orEmpty(), { making = false }) { template, title, paper ->
        making = false
        val choice = listOf(template.name, title, paper.name)
        if (trip == null) {
            wanted = choice
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else make(choice, emptyList())
    }
}

@Composable
private fun StudioContent(
    ui: StudioUi, make: () -> Unit, open: (String) -> Unit, delete: (String) -> Unit, answer: (String, ConsentState) -> Unit,
    say: (String) -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (ui.trip != null && ui.album == null) {
            if (ui.notice == null) item { Text("Đang kiểm tra quyền xem…") }
            return@LazyColumn
        }
        if (ui.canCreate) item {
            Button(onClick = make, enabled = !ui.busy) { Icon(Icons.Rounded.Add, null); Text("Làm sách") }
        }
        if (ui.canWrite) item { MyWords(ui, say) }
        val waiting = ui.asks.filter { it.state == ConsentState.PENDING }
        if (waiting.isNotEmpty()) item { Text("Chờ bạn cho phép", style = MaterialTheme.typography.titleMedium) }
        items(waiting, key = { it.id }) { AskCard(it, ui, answer) }
        if (ui.books.isEmpty()) item { Text("Chưa có sách") }
        items(ui.books, key = { it.id }) { BookCard(it, ui, open, delete) }
        val answered = ui.asks - waiting.toSet()
        if (answered.isNotEmpty()) item { Text("Đã trả lời", style = MaterialTheme.typography.titleMedium) }
        items(answered, key = { it.id }) { AskCard(it, ui, answer) }
    }
}

@Composable
private fun BookCard(info: BookInfo, ui: StudioUi, open: (String) -> Unit, delete: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { open(info.id) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(info.title, style = MaterialTheme.typography.titleMedium)
                val state = if (info.final == 0) "" else if (info.final == info.version) " · Đã chốt" else " · Đã chốt bản ${info.final}"
                Text("${info.template.title} · Bản ${info.version}$state", style = MaterialTheme.typography.bodyMedium)
            }
            if (ui.trip == null) IconButton(onClick = { confirm = true }) { Icon(Icons.Rounded.Delete, "Xoá sách") }
        }
    }
    if (confirm) Form("Xoá sách \"${info.title}\"?", { confirm = false }, { confirm = false; delete(info.id) }, true) {
        Text("Ảnh và mọi bản của sách trên máy này sẽ mất. Ảnh gốc trong thư viện vẫn còn.")
    }
}

/** Mỗi người chỉ sửa được câu của mình. Chủ biên chỉ chọn chỗ đặt. */
@Composable
private fun MyWords(ui: StudioUi, say: (String) -> Unit) {
    var text by rememberSaveable(ui.mine) { mutableStateOf(ui.mine) }
    Column {
        OutlinedTextField(text, { text = it.take(MAX_WORDS) }, Modifier.fillMaxWidth(), label = { Text("Câu kể của bạn") },
            placeholder = { Text("Nếu quay lại, bạn muốn làm gì?") }, supportingText = { Text("Cả nhóm đọc được · ${text.length}/$MAX_WORDS") })
        if (text.trim() != ui.mine) TextButton(onClick = { say(text) }, enabled = !ui.busy) { Text("Lưu") }
    }
}

@Composable
private fun AskCard(ask: Ask, ui: StudioUi, answer: (String, ConsentState) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val item = if (ask.kind == ItemKind.PHOTO) "Ảnh của bạn" else "Câu kể của bạn"
            Text("$item · ${ask.title} · trang ${ask.number}", style = MaterialTheme.typography.titleSmall)
            PageView(Book(ask.title, Template.PASSPORT, paper = ask.paper), ask.page, ask.number, ui.material, editing = false)
            Text("${purposes[ask.purpose]} · ${ask.paper.label} · ${ask.recipients.size} người nhận")
            val state = when (ask.state) {
                ConsentState.PENDING -> null
                ConsentState.GRANTED -> "Đã cho phép"
                ConsentState.DECLINED -> "Đã từ chối"
                ConsentState.REVOKED -> "Đã thu hồi. Tệp đã lưu trước đó vẫn còn ở người nhận."
            }
            state?.let { Text(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ask.state != ConsentState.GRANTED) Button(enabled = !ui.busy && ui.album?.info?.closed == false,
                    onClick = { answer(ask.id, ConsentState.GRANTED) }) { Text("Cho phép") }
                if (ask.state == ConsentState.PENDING) OutlinedButton(enabled = !ui.busy,
                    onClick = { answer(ask.id, ConsentState.DECLINED) }) { Text("Từ chối") }
                if (ask.state == ConsentState.GRANTED) OutlinedButton(enabled = !ui.busy,
                    onClick = { answer(ask.id, ConsentState.REVOKED) }) { Text("Thu hồi") }
            }
        }
    }
}

@Composable
private fun CreateForm(group: Boolean, album: String, close: () -> Unit, make: (Template, String, Paper) -> Unit) {
    val options = Template.entries.filter { !group || it.forGroup }
    var template by rememberSaveable { mutableStateOf(if (group) Template.PASSPORT else Template.LOVE) }
    var title by rememberSaveable { mutableStateOf(album) }
    var paper by rememberSaveable { mutableStateOf(Paper.SQUARE) }
    Form("Làm sách", close, { make(template, title.trim(), paper) }, title.isNotBlank()) {
        Field("Tên sách", title) { title = it.take(80) }
        TemplateList(options, template) { template = it }
        PaperChips(paper) { paper = it }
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
