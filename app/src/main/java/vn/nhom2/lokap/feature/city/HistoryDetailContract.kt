package vn.nhom2.lokap.feature.city

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryStatus

@Immutable
data class HistoryDetailUiState(
    val isLoading: Boolean = true,
    /** Không tồn tại, đã rút hoặc không còn quyền xem (A06): không lộ lý do. */
    val isGone: Boolean = false,
    val item: HistoryItem? = null,
    val meId: String? = null,
    val isReviewer: Boolean = false,
    val dialog: DetailDialog? = null,
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val isMine: Boolean get() = item != null && item.author.id == meId
    val canWithdraw: Boolean get() = item != null && item.status != HistoryStatus.WITHDRAWN && (isMine || isReviewer)
    val canResubmit: Boolean get() = isMine && item?.status == HistoryStatus.NEEDS_INFO
    val canReport: Boolean get() = !isMine && item?.status == HistoryStatus.APPROVED
}

enum class DetailDialog { WITHDRAW, REPORT }

sealed interface HistoryDetailAction {
    data class Open(val dialog: DetailDialog) : HistoryDetailAction
    data object DismissDialog : HistoryDetailAction
    data class Withdraw(val reason: String) : HistoryDetailAction
    data class Report(val reason: String) : HistoryDetailAction
    data object DismissMessage : HistoryDetailAction
}
