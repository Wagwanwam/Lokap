package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryReport

@Composable
fun ReviewRoute(
    onBack: () -> Unit,
    onOpenItem: (landmarkId: String, historyId: String) -> Unit,
    vm: ReviewViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    ReviewScreen(state, vm::onAction, onBack, onOpenItem)
}

@Composable
internal fun ReviewScreen(
    state: ReviewUiState,
    onAction: (ReviewAction) -> Unit,
    onBack: () -> Unit,
    onOpenItem: (landmarkId: String, historyId: String) -> Unit
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar("Duyệt tư liệu", onBack = onBack)
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            state.isDenied -> EmptyState("Chỉ người duyệt mới mở được", modifier = Modifier.padding(spacing.lg))
            else -> {
                Row(Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    GlassChip("${ReviewTab.QUEUE.label} (${state.queue.size})", selected = state.tab == ReviewTab.QUEUE,
                        onClick = { onAction(ReviewAction.SelectTab(ReviewTab.QUEUE)) })
                    GlassChip("${ReviewTab.REPORTS.label} (${state.reports.size})", selected = state.tab == ReviewTab.REPORTS,
                        onClick = { onAction(ReviewAction.SelectTab(ReviewTab.REPORTS)) })
                }
                state.message?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error,
                        modifier = Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg, vertical = spacing.xs))
                }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = spacing.md, bottom = spacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(spacing.lg)
                ) {
                    if (state.tab == ReviewTab.QUEUE) {
                        if (state.queue.isEmpty()) item("empty") { EmptyState("Không còn tư liệu chờ duyệt") }
                        items(state.queue, key = { it.landmarkId + it.id }) { item ->
                            QueueCard(item, busy = item.id in state.busyIds, onAction = onAction)
                        }
                    } else {
                        if (state.reports.isEmpty()) item("empty") { EmptyState("Không có phiếu báo sai") }
                        items(state.reports, key = { it.landmarkId + it.historyId + it.reporterId }) { report ->
                            ReportCard(report, busy = (report.landmarkId + report.historyId + report.reporterId) in state.busyIds,
                                onOpen = { onOpenItem(report.landmarkId, report.historyId) },
                                onDismiss = { onAction(ReviewAction.DismissReport(report)) })
                        }
                    }
                }
            }
        }
    }
    state.askingInfo?.let {
        ReasonDialog(
            title = "Cần bổ sung", hint = "Ví dụ: ghi rõ nguồn, năm chụp…", text = null, required = true, busy = false,
            confirm = "Gửi", onConfirm = { note -> onAction(ReviewAction.SendInfo(note)) },
            onDismiss = { onAction(ReviewAction.DismissAsk) }
        )
    }
}

@Composable
private fun QueueCard(item: HistoryItem, busy: Boolean, onAction: (ReviewAction) -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        HistoryPhoto(item.imageUrl, "Ảnh chờ duyệt ${item.years.label}", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
        HistoryLabels(item)
        if (item.version > 1) Text("Bản bổ sung lần ${item.version - 1}", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        if (item.content.story.isNotBlank()) Text(item.content.story, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
        HistoryCredits(item)
        if (item.content.placeNote.isNotBlank()) {
            Text("Về nơi này: ${item.content.placeNote}", style = MaterialTheme.typography.bodyMedium, color = colors.accentYellowStrong)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            GhostButton("Cần bổ sung", onClick = { onAction(ReviewAction.AskInfo(item)) }, enabled = !busy, modifier = Modifier.weight(1f))
            PinkButton("Duyệt", onClick = { onAction(ReviewAction.Approve(item)) }, loading = busy, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ReportCard(report: HistoryReport, busy: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(report.reason, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            GhostButton("Bỏ qua phiếu", onClick = onDismiss, loading = busy, modifier = Modifier.weight(1f))
            PinkButton("Mở tư liệu", onClick = onOpen, modifier = Modifier.weight(1f))
        }
    }
}
