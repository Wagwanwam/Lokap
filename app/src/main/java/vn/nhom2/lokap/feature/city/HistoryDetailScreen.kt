package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryStatus

@Composable
fun HistoryDetailRoute(
    onBack: () -> Unit,
    onResubmit: (HistoryItem) -> Unit,
    onReshoot: (HistoryItem) -> Unit = {},
    vm: HistoryDetailViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    HistoryDetailScreen(state, vm::onAction, onBack, onResubmit, onReshoot)
}

@Composable
internal fun HistoryDetailScreen(
    state: HistoryDetailUiState,
    onAction: (HistoryDetailAction) -> Unit,
    onBack: () -> Unit,
    onResubmit: (HistoryItem) -> Unit,
    onReshoot: (HistoryItem) -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val item = state.item
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar(title = item?.years?.label ?: "Tư liệu", onBack = onBack)
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            state.isGone || item == null -> EmptyState(
                title = "Tư liệu này không còn hiển thị", actionLabel = "Quay lại", onActionClick = onBack,
                modifier = Modifier.padding(spacing.lg)
            )
            else -> Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).centeredMaxWidth(640.dp)
                    .padding(horizontal = spacing.lg).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                HistoryPhoto(item.imageUrl, "Ảnh ${item.years.label}", Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 520.dp))
                HistoryLabels(item, showStatus = state.isMine || state.isReviewer)
                if (item.content.story.isNotBlank()) {
                    Text(item.content.story, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                }
                HistoryCredits(item)
                if (state.isMine && item.status == HistoryStatus.NEEDS_INFO && item.reviewNote != null) {
                    Text("Người duyệt: ${item.reviewNote}", style = MaterialTheme.typography.bodyMedium, color = colors.accentYellowStrong)
                }
                if (state.isMine && item.status == HistoryStatus.WITHDRAWN && item.withdrawReason != null) {
                    Text("Lý do ẩn: ${item.withdrawReason}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
                if (state.canResubmit) PinkButton("Bổ sung", onClick = { onResubmit(item) }, modifier = Modifier.fillMaxWidth())
                // Đợt 4c: Tự chụp / Nhờ bạn; ảnh không cho chụp tiếp thì màn sau chỉ hiện nguồn
                if (item.status == HistoryStatus.APPROVED) {
                    PinkButton("Chụp tiếp góc này", onClick = { onReshoot(item) }, modifier = Modifier.fillMaxWidth())
                }
                if (state.canReport) {
                    GhostButton("Báo sai", onClick = { onAction(HistoryDetailAction.Open(DetailDialog.REPORT)) },
                        modifier = Modifier.fillMaxWidth())
                }
                if (state.canWithdraw) {
                    GhostButton(if (state.isMine) "Rút tư liệu" else "Ẩn tư liệu",
                        onClick = { onAction(HistoryDetailAction.Open(DetailDialog.WITHDRAW)) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
    when (state.dialog) {
        DetailDialog.WITHDRAW -> ReasonDialog(
            title = if (state.isMine) "Rút tư liệu?" else "Ẩn tư liệu",
            hint = if (state.isMine) "Lý do (không bắt buộc)" else "Lý do ẩn",
            text = if (state.isMine) "Ảnh không còn hiện ở địa danh, so sánh hay liên kết cũ. Không hoàn tác được." else null,
            required = !state.isMine,
            busy = state.isBusy,
            confirm = if (state.isMine) "Rút" else "Ẩn",
            onConfirm = { onAction(HistoryDetailAction.Withdraw(it)) },
            onDismiss = { onAction(HistoryDetailAction.DismissDialog) }
        )
        DetailDialog.REPORT -> ReasonDialog(
            title = "Báo sai", hint = "Sai năm, sai địa điểm, không có quyền đăng…", text = null, required = true,
            busy = state.isBusy, confirm = "Gửi",
            onConfirm = { onAction(HistoryDetailAction.Report(it)) },
            onDismiss = { onAction(HistoryDetailAction.DismissDialog) }
        )
        null -> Unit
    }
}

@Composable
internal fun ReasonDialog(
    title: String,
    hint: String,
    text: String?,
    required: Boolean,
    busy: Boolean,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)) {
                text?.let { Text(it) }
                OutlinedTextField(reason, { reason = it.take(HistoryContent.NOTE_MAX) }, placeholder = { Text(hint) },
                    minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason.trim()) }, enabled = !busy && (!required || reason.isNotBlank())) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Huỷ") } }
    )
}
