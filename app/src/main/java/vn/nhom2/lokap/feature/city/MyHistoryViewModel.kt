package vn.nhom2.lokap.feature.city

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryStatus

@HiltViewModel
class MyHistoryViewModel @Inject constructor(private val repository: CityRepository) : ViewModel() {

    private val reviewer = MutableStateFlow(false)

    val uiState: StateFlow<MyHistoryUiState> =
        combine(repository.observeDrafts(), repository.observeMine(), reviewer) { drafts, mine, isReviewer ->
            MyHistoryUiState(
                isLoading = false,
                drafts = drafts,
                sent = mine.sortedBy { if (it.status == HistoryStatus.NEEDS_INFO) 0 else 1 },
                isReviewer = isReviewer
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MyHistoryUiState())

    init {
        viewModelScope.launch { reviewer.value = repository.isReviewer() }
    }

    fun deleteDraft(id: String) {
        viewModelScope.launch { repository.deleteDraft(id) }
    }
}
