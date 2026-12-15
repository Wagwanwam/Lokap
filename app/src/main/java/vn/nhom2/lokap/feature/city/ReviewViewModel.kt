package vn.nhom2.lokap.feature.city

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryItem

/**
 * Hàng chờ duyệt và phiếu báo sai. Mỗi quyết định gửi kèm phiên bản đang hiện trên màn
 * ([HistoryItem.version]); tác giả vừa gửi bản mới thì rules từ chối và màn báo mở lại.
 */
@HiltViewModel
class ReviewViewModel @Inject constructor(private val repository: CityRepository) : ViewModel() {

    private val _uiState = MutableStateFlow(ReviewUiState())
    val uiState: StateFlow<ReviewUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            if (!repository.isReviewer()) {
                _uiState.update { it.copy(isLoading = false, isDenied = true) }
                return@launch
            }
            launch {
                repository.observeQueue()
                    .catch { _uiState.update { it.copy(isLoading = false, isDenied = true) } }
                    .collect { list -> _uiState.update { it.copy(isLoading = false, queue = list) } }
            }
            launch {
                repository.observeReports()
                    .catch { _uiState.update { it.copy(message = "Chưa tải được phiếu báo sai") } }
                    .collect { list -> _uiState.update { it.copy(reports = list) } }
            }
        }
    }

    fun onAction(action: ReviewAction) {
        when (action) {
            is ReviewAction.SelectTab -> _uiState.update { it.copy(tab = action.tab) }
            is ReviewAction.Approve -> decide(action.item, approve = true, note = null)
            is ReviewAction.AskInfo -> _uiState.update { it.copy(askingInfo = action.item) }
            is ReviewAction.SendInfo -> {
                val item = _uiState.value.askingInfo ?: return
                if (action.note.isBlank()) {
                    _uiState.update { it.copy(message = "Ghi rõ cần bổ sung gì") }
                    return
                }
                _uiState.update { it.copy(askingInfo = null) }
                decide(item, approve = false, note = action.note)
            }
            ReviewAction.DismissAsk -> _uiState.update { it.copy(askingInfo = null) }
            is ReviewAction.DismissReport -> busy(action.report.landmarkId + action.report.historyId + action.report.reporterId) {
                repository.dismissReport(action.report)
            }
            ReviewAction.DismissMessage -> _uiState.update { it.copy(message = null) }
        }
    }

    private fun decide(item: HistoryItem, approve: Boolean, note: String?) = busy(item.id) {
        repository.review(item, approve, note)
    }

    private fun busy(key: String, block: suspend () -> Result<Unit>) {
        if (key in _uiState.value.busyIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(busyIds = it.busyIds + key) }
            val result = block()
            _uiState.update {
                it.copy(busyIds = it.busyIds - key, message = result.exceptionOrNull()?.message ?: it.message)
            }
        }
    }
}
