package vn.nhom2.lokap.feature.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import vn.nhom2.lokap.feature.trip.Form
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*

/** Một dòng cho mỗi vấn đề, gộp các ô cùng loại trên một trang. */
internal class Finding(val page: Int, val text: String, val blocks: Boolean, val detail: String? = null)

internal fun BookUi.findings(): List<Finding> {
    val book = book ?: return emptyList()
    val rights = verdicts.filter { it.state != Permit.OK }.map {
        val what = if (it.item.kind == ItemKind.PHOTO) "Ảnh" else "Câu kể"
        Finding(it.page, "$what của ${names[it.item.join] ?: "người đã rời nhóm"} · ${it.state.label}", true)
    }
    val fresh = issues.filterIsInstance<Issue.Denied>().filterNot { denied ->
        verdicts.any { it.page == denied.page && it.item.id == denied.item && it.state != Permit.OK }
    }.map { Finding(it.page, it.state.label, true) }
    val rest = issues.filter { it !is Issue.Denied }.groupBy { it.page to it::class }.values.map { same ->
        when (val issue = same.first()) {
            is Issue.Empty -> Finding(issue.page, "${same.size} ô chưa có ảnh", false)
            is Issue.Blurry -> {
                Finding(issue.page, "${same.size} ảnh hơi nhỏ, in ra có thể mờ", false,
                    same.filterIsInstance<Issue.Blurry>().joinToString("\n") {
                        "Ô ${it.slot + 1} · ${it.ppi} điểm/inch · cần rộng ${it.need} px"
                    })
            }
            is Issue.Overflow -> Finding(issue.page, "Chữ tràn ở \"" + same.filterIsInstance<Issue.Overflow>()
                .joinToString("\", \"") { book.pages.getOrNull(it.page)?.texts(book)?.getOrNull(it.line)?.hint.orEmpty() } + "\"", true)
            is Issue.Denied -> error("đã lọc")
        }
    }
    return (rights + fresh + rest).sortedWith(compareBy({ !it.blocks }, { it.page }))
}

@Composable
internal fun ReviewContent(
    ui: BookUi, choose: (UsagePurpose) -> Unit, ask: () -> Unit, finish: () -> Unit, export: () -> Unit, save: () -> Unit,
    openPage: (Int) -> Unit
) {
    val findings = ui.findings()
    val blocked = findings.any { it.blocks }
    val final = ui.info?.final == ui.base && ui.base > 0
    val missing = ui.verdicts.filter { it.state != Permit.OK }.map { it.item }.distinct()
    val rights = missing.isNotEmpty() || ui.issues.any { it is Issue.Denied }
    val ready = !ui.busy && !ui.dirty && ui.clash == null && ui.purpose != null
    var step by rememberSaveable(ui.personal) { mutableIntStateOf(1) }
    var confirming by remember(ui.base, ui.purpose) { mutableStateOf(false) }
    val colors = LokapTheme.colors
    val reason = when {
        ui.busy -> "Đang xử lý…"
        ui.clash != null -> "Chọn bản cần giữ trước."
        ui.dirty -> "Lưu sách trước."
        ui.purpose == null -> "Chọn mục đích trước."
        else -> null
    }
    val permissionMessage = when {
        missing.isEmpty() -> "Quyền sử dụng vừa thay đổi. Kiểm tra lại các trang bên dưới."
        missing.all { it.kind == ItemKind.PHOTO } -> "Còn ${missing.size} ảnh chưa được cho phép."
        else -> "Còn ${missing.size} mục chưa được cho phép."
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Step("1. Dùng để làm gì?", step != 1 && ui.purpose != null, step == 1) { step = 1 }
            if (step == 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((purpose, label) in purposes) FilterChip(ui.purpose == purpose,
                        { choose(purpose) }, { Text(label) }, enabled = !ui.busy)
                }
                Button({ step = if (ui.personal) 3 else 2 }, enabled = ui.purpose != null && !ui.busy) {
                    Text("Tiếp tục")
                }
                if (ui.busy || ui.purpose == null) Text(reason.orEmpty())
            } else Text(purposes[ui.purpose].orEmpty(), color = colors.textSecondary)
        }
        if (!ui.personal) item {
            Step("2. Xin phép", !rights && ui.purpose != null && step != 1, step == 2) { step = 2 }
            if (step == 2) {
                Text(if (rights) permissionMessage else "Không còn mục nào cần xin phép.")
                reason?.let { Text(it) }
                if (ui.canEdit && ui.verdicts.any { it.state == Permit.NOT_ASKED }) {
                    Button(ask, enabled = ready) { Text("Gửi yêu cầu") }
                }
                if (!rights) Button({ step = 3 }) { Text("Tiếp tục") }
            }
        }
        item {
            Step(if (ui.personal) "2. Xuất PDF" else "3. Chốt và xuất", ui.file, step == 3) { step = 3 }
            if (step == 3) {
                val obstacle = reason ?: when {
                    rights -> permissionMessage
                    blocked -> "Sửa các lỗi bên dưới trước khi xuất."
                    else -> null
                }
                obstacle?.let { Text(it, color = colors.error) }
                if (!ui.personal) {
                    if (final) Text("Đã chốt · ${ui.info?.recipients.orEmpty().size} người nhận")
                    else {
                        if (ui.canEdit) OutlinedButton({ confirming = true }, enabled = ready && !blocked) {
                            Text("Chốt bản ${ui.base}")
                        }
                        Text("Chốt bản này trước khi xuất.")
                    }
                }
                val enabled = ready && !blocked && (ui.personal || final)
                if (ui.file) Button(save, enabled = enabled) { Text("Lưu tệp") }
                else Button(export, enabled = enabled) { Text("Xuất PDF") }
            }
        }
        if (findings.isEmpty() && !ui.busy) item { Text("Không có gì cần sửa", color = colors.textSecondary) }
        items(findings) { finding ->
            var details by remember(finding.detail) { mutableStateOf(false) }
            OutlinedCard({ openPage(finding.page) }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (finding.blocks) Icons.Rounded.Error else Icons.Rounded.Info,
                        if (finding.blocks) "Chặn xuất" else "Lời nhắc",
                        tint = if (finding.blocks) colors.error else colors.textSecondary)
                    Column(Modifier.weight(1f)) {
                        Text("Trang ${finding.page + 1}", style = MaterialTheme.typography.titleSmall)
                        Text(finding.text, color = if (finding.blocks) colors.error else colors.textPrimary)
                        finding.detail?.let {
                            TextButton({ details = !details }) { Text(if (details) "Thu gọn" else "Xem thông số") }
                            if (details) Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    if (confirming && !final && ui.canEdit && !ui.personal) Form("Chốt bản ${ui.base}?",
        { confirming = false }, { confirming = false; finish() }, ready && !blocked, "Chốt bản") {
        Text("Các thành viên hiện tại sẽ là người nhận bản sách này.")
    }
}

@Composable
private fun Step(title: String, done: Boolean, active: Boolean, select: () -> Unit) {
    TextButton(select, Modifier.fillMaxWidth()) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            color = if (active) LokapTheme.colors.primaryText else LokapTheme.colors.textPrimary)
        Icon(when {
            done -> Icons.Rounded.CheckCircle
            active -> Icons.Rounded.ExpandLess
            else -> Icons.Rounded.ExpandMore
        }, if (done) "Đã xong" else null)
    }
}

@LokapAdaptivePreviews
@Composable
private fun ReviewPreview() = LokapTheme {
    val book = Book("Huế", Template.PASSPORT, pages = listOf(Page("a", Layout.COVER), Page("b", Layout.STAGE)))
    StudioFrame("Duyệt và xuất", {}, false, null) {
        ReviewContent(BookUi(book = book, base = 2, personal = false, canEdit = true, purpose = UsagePurpose.PRINT,
            names = mapOf("j" to "Bình"), verdicts = listOf(Verdict(1, Item(ItemKind.PHOTO, "p", "j"), Permit.REFUSED)),
            issues = listOf(Issue.Blurry(0, 0, 183, 1890))), {}, {}, {}, {}, {}, {})
    }
}
