package vn.nhom2.lokap.feature.city

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.repository.AuthRepository

@HiltViewModel
class HistoryDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository,
    auth: AuthRepository
) : ViewModel() {

    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private val historyId: String = savedState.get<String>("historyId").orEmpty()

    private val _uiState = MutableStateFlow(HistoryDetailUiState(meId = auth.currentUser.value?.id))
    val uiState: StateFlow<HistoryDetailUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeItem(landmarkId, historyId).collect { load ->
                _uiState.update {
                    when (load) {
                        HistoryLoad.Loading -> it.copy(isLoading = true)
                        HistoryLoad.Gone -> it.copy(isLoading = false, isGone = true, item = null, dialog = null)
                        is HistoryLoad.Loaded -> it.copy(isLoading = false, isGone = false, item = load.item)
                    }
                }
            }
        }
        viewModelScope.launch {
            val isReviewer = repository.isReviewer()
            _uiState.update { it.copy(isReviewer = isReviewer) }
        }
    }

    fun onAction(action: HistoryDetailAction) {
        when (action) {
            is HistoryDetailAction.Open -> _uiState.update { it.copy(dialog = action.dialog) }
            HistoryDetailAction.DismissDialog -> _uiState.update { it.copy(dialog = null) }
            is HistoryDetailAction.Withdraw -> run { item ->
                repository.withdraw(item, action.reason).map { "Đã rút tư liệu" }
            }
            is HistoryDetailAction.Report -> run { item ->
                repository.report(item, action.reason).map { "Đã gửi, người duyệt sẽ xem lại" }
            }
            HistoryDetailAction.DismissMessage -> _uiState.update { it.copy(message = null) }
        }
    }

    private fun run(block: suspend (vn.nhom2.lokap.domain.city.HistoryItem) -> Result<String>) {
        val item = _uiState.value.item ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val result = block(item)
            _uiState.update {
                it.copy(isBusy = false, dialog = if (result.isSuccess) null else it.dialog,
                    message = result.getOrElse { e -> e.message ?: "Chưa thực hiện được, thử lại sau" })
            }
        }
    }
}
