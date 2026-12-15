package vn.nhom2.lokap.feature.passport

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.isOffline

@Immutable
data class PassportUiState(
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val footprints: List<ProvinceFootprintUi> = emptyList(),
    val stamps: List<DiscoveryStampUi> = emptyList()
) {
    val visitedCount: Int get() = footprints.count { it.visited }
    val totalCount: Int get() = footprints.size
}

/**
 * Dữ liệu chung của màn Dấu chân và Dấu mộc: bài của chính mình (đã có trong máy, làm mới nền)
 * cùng danh sách địa danh. Không có truy vấn Firestore mới.
 */
@HiltViewModel
class PassportViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val posts: PostRepository,
    private val landmarks: LandmarkRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PassportUiState())
    val uiState: StateFlow<PassportUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun retry() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null, isOffline = false) }
        load()
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val me = auth.currentUser.value?.id
            if (me == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Bạn cần đăng nhập lại") }
                return@launch
            }
            launch {
                posts.refreshUserPosts(me).onFailure { e -> _uiState.update { it.copy(isOffline = e.isOffline) } }
            }
            launch { landmarks.refresh(force = false) }
            combine(posts.observeUserPosts(me), landmarks.landmarks) { userPosts, active ->
                buildProvinceFootprints(userPosts, ProvinceCatalog.allProvinces) to
                    buildDiscoveryStamps(userPosts, active)
            }.collect { (footprints, stamps) ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = null, footprints = footprints, stamps = stamps)
                }
            }
        }
    }
}
