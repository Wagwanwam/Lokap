package vn.nhom2.lokap.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.data.studio.BookPainter
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.feature.trip.PrivateImage
import vn.nhom2.lokap.feature.trip.tripDates

private const val MAX_TEXT = 600
private val tintNames = listOf("Giấy kem", "Giấy hồng", "Giấy xanh dương", "Giấy xanh lá")

/** Sửa một trang. Mọi thay đổi nằm ở [page] cho tới khi bấm Xong. */
@Composable
internal fun PageEditor(ui: BookUi, page: Page, change: (Page) -> Unit) {
    var slot by rememberSaveable(page.id) { mutableStateOf<Int?>(null) }
    var picking by rememberSaveable(page.id) { mutableStateOf(false) }
    val book = ui.book ?: return
    val number = book.pages.indexOfFirst { it.id == page.id } + 1
    androidx.activity.compose.BackHandler(picking) { picking = false }
    if (picking) return PhotoPicker(ui, page, { picking = false }) { ref ->
        slot?.let { change(page.copy(photos = if (ref == null) page.photos - it else page.photos + (it to Placed(ref)))) }
        picking = false
    }
    var tab by rememberSaveable(page.id) { mutableIntStateOf(if (page.frames(book).isEmpty()) 1 else 0) }
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.imePadding().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                listOf("Ảnh", "Chữ", "Giấy").forEachIndexed { i, label ->
                    Tab(tab == i, { tab = i }, Modifier.weight(1f).background(
                        if (tab == i) LokapTheme.colors.primarySoft else Color.Transparent), text = { Text(label) },
                        selectedContentColor = LokapTheme.colors.primaryText,
                        unselectedContentColor = LokapTheme.colors.textSecondary)
                }
            }
            if (tab == 0) {
                val chosen = slot
                when {
                    page.frames(book).isEmpty() -> Text("Trang này không có ô ảnh.")
                    chosen == null -> Text("Chạm một ô ảnh trên trang để đổi")
                    else -> SlotTools(page, chosen, change) { picking = true }
                }
            }
            if (tab == 1 && page.texts(book).isEmpty()) Text("Trang này không có ô chữ.")
            if (tab == 1) page.texts(book).forEachIndexed { i, box ->
                val line = page.lines[i] ?: Line()
                fun write(next: Line) = change(page.copy(lines = if (next.blank) page.lines - i else page.lines + (i to next)))
                // Lời nhắn trong sách nhóm là của chính người viết, chủ biên chỉ chọn đặt của ai.
                if (box.member && !ui.personal) WordChoice(ui, box, line, ::write)
                else OutlinedTextField(line.text, { write(Line(it.take(MAX_TEXT))) }, Modifier.fillMaxWidth(), label = { Text(box.hint) })
            }
            if (tab == 2) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                val paper = ui.book?.let { page.design(it) }?.paperColor
                BookPainter.tints.forEachIndexed { i, color ->
                    Box(Modifier.size(48.dp).clickable(role = Role.RadioButton) { change(page.copy(tint = i)) }
                        .semantics { contentDescription = if (i == 0 && paper != null) "Giấy theo mẫu" else tintNames[i]; selected = page.tint == i }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(Color(if (i == 0 && paper != null) paper else color)).border(if (page.tint == i) 3.dp else 1.dp,
                            if (page.tint == i) LokapTheme.colors.primary else LokapTheme.colors.outline, CircleShape))
                    }
                }
                FilterChip(page.serif, { change(page.copy(serif = !page.serif)) }, { Text("Chữ có chân") })
                if (page.texts(book).any { it.stamp }) FilterChip(page.stamp, { change(page.copy(stamp = !page.stamp)) }, { Text("Con dấu") })
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp)) {
        val wide = maxWidth >= 560.dp || androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val width = minOf(maxWidth * (if (wide) .46f else 1f),
            maxHeight * (if (wide) 1f else .42f) * (book.paper.width / book.paper.height))
        val preview: @Composable () -> Unit = {
            PageView(book, page, number, ui.material, true, Modifier.width(width), slot) { slot = it; tab = 0 }
        }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            preview()
            controls(Modifier.weight(1f).fillMaxHeight())
        } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            preview()
            controls(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun SlotTools(page: Page, slot: Int, change: (Page) -> Unit, pick: () -> Unit) {
    val placed = page.photos[slot]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (page.layout == Layout.MONTH) "Ngày ${slot + 1}" else "Ô ${slot + 1}", Modifier.weight(1f))
        OutlinedButton(onClick = pick) { Text(if (placed == null) "Chọn ảnh" else "Đổi ảnh") }
        if (placed != null) TextButton(onClick = { change(page.copy(photos = page.photos - slot)) }) { Text("Gỡ") }
    }
    if (placed == null) return
    fun crop(next: Crop) = change(page.copy(photos = page.photos + (slot to placed.copy(crop = next))))
    val now = placed.crop
    CropSlider("Phóng", now.zoom, 1f..3f) { crop(now.copy(zoom = it)) }
    CropSlider("Ngang", now.x, 0f..1f) { crop(now.copy(x = it)) }
    CropSlider("Dọc", now.y, 0f..1f) { crop(now.copy(y = it)) }
}

@Composable
private fun CropSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(64.dp))
        Slider(value, change, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = range)
    }
}

@Composable
private fun WordChoice(ui: BookUi, box: TextBox, line: Line, write: (Line) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = when {
        line.word.isEmpty() -> "Chọn câu kể"
        else -> ui.names[line.word] ?: "Đã rời nhóm"
    }
    Column {
        Text(box.hint, style = MaterialTheme.typography.bodySmall)
        Box {
            OutlinedButton(onClick = { open = true }) { Text(name) }
            DropdownMenu(open, { open = false }) {
                if (line.word.isNotEmpty()) DropdownMenuItem({ Text("Để trống") }, { write(Line()); open = false })
                val written = ui.material.words.keys.filter { it in ui.names }
                if (written.isEmpty()) DropdownMenuItem({ Text("Chưa ai viết câu kể") }, { open = false })
                for (join in written) DropdownMenuItem({ Text(ui.names.getValue(join)) }, { write(Line(word = join)); open = false })
            }
        }
        if (line.word.isNotEmpty() && line.word !in ui.material.words) Text("Câu này không còn xem được")
    }
}

/** null là bỏ trống ô. Ảnh đã dùng vẫn chọn lại được. */
@Composable
private fun PhotoPicker(ui: BookUi, page: Page, close: () -> Unit, pick: (PhotoRef?) -> Unit) {
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var leg by rememberSaveable { mutableStateOf<String?>(null) }
    var author by rememberSaveable { mutableStateOf<String?>(null) }
    val shots = ui.source.shots
    val shown = shots.filter { (day == null || it.day.orEmpty() == day) && (leg == null || it.leg == leg) && (author == null || it.author == author) }
    val used = (ui.book!!.pages.filter { it.id != page.id } + page).flatMap { it.photos.values }.map { it.photo }.toSet()
    val alike = remember(shots) { similar(shots).flatten().toSet() }
    val names = remember(shots, ui.names) { shots.distinctBy { it.author }.associate { it.author to (ui.names[it.ref.join] ?: "Đã rời nhóm") } }
    LazyVerticalGrid(PhotoGridCells, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row {
                    TextButton(onClick = close) { Text("Quay lại trang") }
                    TextButton(onClick = { pick(null) }) { Text("Để trống") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                    val days = shots.map { it.day.orEmpty() }.distinct().sorted()
                    Filter("Ngày", days.associateWith { if (it.isEmpty()) "Không rõ ngày" else tripDates(it) }, day) { day = it }
                    if (ui.source.legs.isNotEmpty()) Filter("Chặng", ui.source.legs.associate { it.id to it.name }, leg) { leg = it }
                    if (names.size > 1) Filter("Người chụp", names, author) { author = it }
                }
                if (shown.isEmpty()) Text("Không có ảnh")
            }
        }
        itemsIndexed(shown, key = { _, shot -> shot.ref.id }) { i, shot ->
            Card(onClick = { pick(shot.ref) }) {
                PrivateImage(ui.material.photos[shot.ref].orEmpty(), Modifier.fillMaxWidth().aspectRatio(1f), "Ảnh ${i + 1}")
                val notes = listOfNotNull("Đã dùng".takeIf { shot.ref in used }, "Gần giống".takeIf { shot.ref in alike })
                Text(notes.joinToString(" · ").ifEmpty { shot.day?.let { tripDates(it) } ?: "Không rõ ngày" }, Modifier.padding(6.dp),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Filter(label: String, options: Map<String, String>, chosen: String?, choose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(chosen != null, { open = true }, { Text(chosen?.let { options[it] } ?: label) })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Tất cả") }, { choose(null); open = false })
            for ((key, name) in options) DropdownMenuItem({ Text(name) }, { choose(key); open = false })
        }
    }
}

@LokapAdaptivePreviews
@Composable
private fun EditorPreview() {
    val page = Page("sample", Layout.PAIR)
    LokapTheme { PageEditor(BookUi(book = Book("Đôi mình", Template.LOVE, pages = listOf(page))), page) {} }
}
