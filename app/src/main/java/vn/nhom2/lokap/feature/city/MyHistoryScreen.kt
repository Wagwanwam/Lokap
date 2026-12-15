package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.LokapPulseLoader
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.HistoryDraft
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryStatus

@Composable
fun MyHistoryRoute(
    onBack: () -> Unit,
    onOpenDraft: (HistoryDraft) -> Unit,
    onOpenItem: (HistoryItem) -> Unit,
    onReview: () -> Unit,
    vm: MyHistoryViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar("Tư liệu của tôi", onBack = onBack) {
            if (state.isReviewer) LokapCircleIconButton(Icons.Rounded.RateReview, "Duyệt tư liệu", onReview)
        }
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LokapPulseLoader() }
            state.isEmpty -> EmptyState("Chưa góp tư liệu nào", modifier = Modifier.padding(spacing.lg))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                if (state.drafts.isNotEmpty()) item("h-drafts") { Header("Nháp trên máy") }
                items(state.drafts, key = { "d-" + it.id }) { draft ->
                    Row(
                        Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg).clickable(role = Role.Button) { onOpenDraft(draft) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.md)
                    ) {
                        HistoryPhoto(draft.imagePath, "Nháp", Modifier.size(72.dp), crop = true)
                        Column(Modifier.weight(1f)) {
                            Text(draft.landmarkName, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                            Text(draft.content.years.label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        LokapCircleIconButton(Icons.Rounded.DeleteOutline, "Xoá nháp", { vm.deleteDraft(draft.id) }, size = 40.dp)
                    }
                }
                if (state.sent.isNotEmpty()) item("h-sent") { Header("Đã gửi") }
                items(state.sent, key = { "s-" + it.id }) { item ->
                    Row(
                        Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg).clickable(role = Role.Button) { onOpenItem(item) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.md)
                    ) {
                        HistoryPhoto(item.imageUrl, "Ảnh ${item.years.label}", Modifier.size(72.dp), crop = true)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            HistoryLabels(item, showStatus = true)
                            if (item.status == HistoryStatus.NEEDS_INFO && item.reviewNote != null) {
                                Text(item.reviewNote, style = MaterialTheme.typography.bodySmall, color = colors.accentYellowStrong, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    val spacing = LokapTheme.spacing
    Text(text, style = MaterialTheme.typography.titleMedium, color = LokapTheme.colors.textPrimary,
        modifier = Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg, vertical = spacing.xs))
}
