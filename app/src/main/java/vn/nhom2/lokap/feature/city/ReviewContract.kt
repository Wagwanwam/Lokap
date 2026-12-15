package vn.nhom2.lokap.feature.city

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryReport

enum class ReviewTab(val label: String) { QUEUE("Chờ duyệt"), REPORTS("Báo sai") }

@Immutable
data class ReviewUiState(
    val isLoading: Boolean = true,
    /** Không phải người duyệt (hoặc rules từ chối): chỉ hiện thông báo, không lộ hàng chờ. */
    val isDenied: Boolean = false,
    val tab: ReviewTab = ReviewTab.QUEUE,
    val queue: List<HistoryItem> = emptyList(),
    val reports: List<HistoryReport> = emptyList(),
    /** Đang hỏi "Cần bổ sung gì?" cho tư liệu này. */
    val askingInfo: HistoryItem? = null,
    val busyIds: Set<String> = emptySet(),
    val message: String? = null
)

sealed interface ReviewAction {
    data class SelectTab(val tab: ReviewTab) : ReviewAction
    data class Approve(val item: HistoryItem) : ReviewAction
    data class AskInfo(val item: HistoryItem) : ReviewAction
    data class SendInfo(val note: String) : ReviewAction
    data object DismissAsk : ReviewAction
    data class DismissReport(val report: HistoryReport) : ReviewAction
    data object DismissMessage : ReviewAction
}
