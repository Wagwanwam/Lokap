package vn.nhom2.lokap.core.designsystem.component
import androidx.compose.runtime.Composable
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.ReportReasons
@Composable
fun ContentEditDialog(title: String, text: String, busy: Boolean, onChange: (String) -> Unit, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = onChange, modifier = Modifier.semantics { contentDescription = "Nội dung chỉnh sửa" }, enabled = !busy) },
        confirmButton = { TextButton(onClick = onSave, enabled = !busy && text.trim().isNotEmpty()) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Huỷ") } })
}
@Composable
fun ContentDeleteDialog(title: String, busy: Boolean, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(title) }, text = { Text("Nội dung sẽ bị xoá khỏi cuộc trò chuyện hoặc bài viết.") },
        confirmButton = { TextButton(onClick = onDelete, enabled = !busy) { Text("Xoá") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Huỷ") } })
}

/**
 * Chọn lý do báo cáo (danh sách [ReportReasons]); dùng chung cho Feed, chi tiết bài và địa danh (mục 23).
 * Bảng kéo từ dưới lên, danh sách cuộn được khi máy thấp hoặc chữ lớn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportReasonDialog(
    onDismiss: () -> Unit,
    onReport: (String) -> Unit,
    title: String = "Báo cáo bài viết"
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = shapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.lg, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            ReportReasons.forEach { reason ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(shapes.card)
                        .background(colors.surfaceHigh)
                        .border(1.dp, colors.outline, shapes.card)
                        .clickable(role = Role.Button) { onReport(reason) }
                        .padding(horizontal = spacing.lg, vertical = spacing.md),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(text = reason, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                }
            }
        }
    }
}
