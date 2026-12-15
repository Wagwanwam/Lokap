package vn.nhom2.lokap.feature.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*

/** Một dòng cho mỗi vấn đề, gộp các ô cùng loại trên một trang. */
private class Finding(val page: Int, val text: String, val blocks: Boolean)

private fun BookUi.findings(): List<Finding> {
    val book = book ?: return emptyList()
    val rights = verdicts.filter { it.state != Permit.OK }.map {
        val what = if (it.item.kind == ItemKind.PHOTO) "Ảnh" else "Câu kể"
        Finding(it.page, "$what của ${names[it.item.join] ?: "người đã rời nhóm"} · ${it.state.label}", true)
    }
    val rest = issues.filter { it !is Issue.Denied }.groupBy { it.page to it::class }.values.map { same ->
        when (val issue = same.first()) {
            is Issue.Empty -> Finding(issue.page, "${same.size} ô chưa có ảnh", false)
            is Issue.Blurry -> {
                val worst = same.filterIsInstance<Issue.Blurry>().minBy { it.ppi }
                Finding(issue.page, "Ảnh ${worst.ppi} điểm/inch, in có thể mờ. Cần ${worst.need} px chiều rộng.", false)
            }
            is Issue.Overflow -> Finding(issue.page, "Chữ tràn ở \"" + same.filterIsInstance<Issue.Overflow>()
                .joinToString("\", \"") { book.pages.getOrNull(it.page)?.texts()?.getOrNull(it.line)?.hint.orEmpty() } + "\"", true)
            is Issue.Denied -> error("đã lọc")
        }
    }
    return (rights + rest).sortedWith(compareBy({ it.page }, { !it.blocks }))
}

@Composable
internal fun ReviewContent(
    ui: BookUi, choose: (UsagePurpose) -> Unit, ask: () -> Unit, finish: () -> Unit, export: () -> Unit, save: () -> Unit,
    openPage: (Int) -> Unit
) {
    val findings = ui.findings()
    val blocked = findings.any { it.blocks }
    val final = ui.info?.final == ui.base && ui.base > 0
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((purpose, label) in purposes) FilterChip(ui.purpose == purpose, { choose(purpose) }, { Text(label) })
            }
        }
        if (ui.dirty) item { Text("Lưu sách trước khi xin duyệt hoặc xuất.") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                val ready = !ui.busy && !ui.dirty
                if (!ui.personal) {
                    if (ui.canEdit && ui.verdicts.any { it.state == Permit.NOT_ASKED }) Button(ask, enabled = ready) { Text("Xin duyệt") }
                    if (final) Text("Đã chốt · ${ui.info?.recipients.orEmpty().size} người nhận")
                    else if (ui.canEdit) OutlinedButton(finish, enabled = ready) { Text("Chốt bản ${ui.base}") }
                }
                if (ui.file) Button(save, enabled = !ui.busy) { Text("Lưu tệp") }
                else Button(export, enabled = ready && !blocked && (ui.personal || final)) { Text("Xuất PDF") }
            }
        }
        if (findings.isEmpty()) item { Text("Không có gì cần sửa") }
        items(findings) { finding ->
            OutlinedCard(onClick = { openPage(finding.page) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Trang ${finding.page + 1}", style = MaterialTheme.typography.titleSmall)
                        Text(finding.text)
                    }
                    Text(if (finding.blocks) "Chặn xuất" else "Nhắc",
                        color = if (finding.blocks) LokapTheme.colors.error else LokapTheme.colors.textSecondary)
                }
            }
        }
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
