package vn.nhom2.lokap.feature.city

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.city.HistoryDraft
import vn.nhom2.lokap.domain.city.HistoryItem

@Immutable
data class MyHistoryUiState(
    val isLoading: Boolean = true,
    val drafts: List<HistoryDraft> = emptyList(),
    /** Đã gửi, mọi trạng thái; "Cần bổ sung" đứng đầu để tác giả thấy ngay. */
    val sent: List<HistoryItem> = emptyList(),
    val isReviewer: Boolean = false
) {
    val isEmpty: Boolean get() = !isLoading && drafts.isEmpty() && sent.isEmpty()
}
