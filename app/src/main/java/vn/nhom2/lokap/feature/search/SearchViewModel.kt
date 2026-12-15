package vn.nhom2.lokap.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.repository.LocationRepository
import kotlinx.coroutines.flow.collectLatest
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.repository.SocialRepository

/**
 * Tìm kiếm: người qua SocialRepository (chưa gõ = gợi ý, gõ = hỏi server sau 300 ms ngừng gõ);
 * địa điểm lấy qua LocationRepository. Hai phần tìm song song, mỗi phần có trạng thái riêng
 * (đang tìm / xong / lỗi) gắn với đúng truy vấn trong ô: đổi truy vấn là xoá kết quả cũ,
 * thêm/bớt dấu cách hai đầu thì giữ nguyên.
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val social: SocialRepository,
    private val location: LocationRepository
) : ViewModel() {

    private val queryFlow = MutableStateFlow("")

    // Mở màn là tải gợi ý ngay (ô trống)
    private val _uiState = MutableStateFlow(SearchUiState(userPhase = SearchPhase.LOADING))
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _effect = Channel<SearchEffect>(Channel.BUFFERED)
    val effect = _effect.receiveAsFlow()

    /** Lần bấm Thử lại đang chạy, huỷ khi người dùng đổi sang truy vấn khác. */
    private val retryJobs = mutableMapOf<SearchTab, Job>()

    init {
        viewModelScope.launch {
            social.graph.collect { graph ->
                _uiState.update { it.copy(friendStatuses = graph.statuses) }
                // Gợi ý suy ra từ graph (bản Firestore): danh sách bạn về muộn thì nạp lại, không chớp trạng thái tải
                if (_uiState.value.query.isBlank()) searchUsers("", background = true)
            }
        }
        viewModelScope.launch {
            queryFlow
                .map { it.trim() }
                .distinctUntilChanged()
                .debounce { query -> if (query.isBlank()) 0L else 300L }
                .collectLatest { query ->
                    // Người và địa danh chạy song song: địa danh chậm không làm tab Mọi người chờ, và ngược lại
                    coroutineScope {
                        launch { searchUsers(query) }
                        launch { searchPlaces(query) }
                    }
                }
        }
    }

    /** Kết quả về muộn của truy vấn cũ thì bỏ qua: truy vấn mới tự ghi kết quả của nó. */
    private fun isCurrent(state: SearchUiState, query: String) = state.query.trim() == query

    /**
     * [background]: nạp lại gợi ý khi graph đổi. Không bật trạng thái tải, lỗi thì giữ nguyên danh sách đang hiện.
     */
    private suspend fun searchUsers(query: String, background: Boolean = false) {
        if (!background) {
            _uiState.update { if (isCurrent(it, query)) it.copy(userPhase = SearchPhase.LOADING, userError = null) else it }
        }
        val result = if (query.isBlank()) social.suggestions() else social.search(query)
        // Bị huỷ vì đã gõ chuỗi khác: không ghi gì, kể cả khi repository trả lỗi huỷ dưới dạng Result
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        if (background && error != null) return
        var applied = false
        _uiState.update { state ->
            applied = isCurrent(state, query)
            if (!applied) return@update state
            result.fold(
                onSuccess = { users -> state.copy(userResults = users, userPhase = SearchPhase.DONE, userError = null) },
                // Lỗi thì xoá người của lần tìm trước: không để tên cũ dưới truy vấn mới
                onFailure = {
                    state.copy(
                        userResults = emptyList(),
                        userPhase = SearchPhase.ERROR,
                        userError = error?.message ?: if (query.isBlank()) "Không tải được gợi ý" else "Không tìm được, thử lại sau"
                    )
                }
            )
        }
        if (applied && error != null && query.isNotBlank() && _uiState.value.selectedTab == SearchTab.PEOPLE) {
            _effect.send(SearchEffect.ShowMessage(error.message ?: "Không tìm được, thử lại sau"))
        }
    }

    private suspend fun searchPlaces(query: String) {
        if (query.isBlank()) {
            // Ô trống: chưa phải một lần tìm, không báo "Không tìm thấy"
            _uiState.update {
                if (isCurrent(it, query)) it.copy(placeResults = emptyList(), placePhase = SearchPhase.IDLE, placeError = null) else it
            }
            return
        }
        _uiState.update { if (isCurrent(it, query)) it.copy(placePhase = SearchPhase.LOADING, placeError = null) else it }
        val result = location.searchPlaces(query, near = null)
        currentCoroutineContext().ensureActive()
        val error = result.exceptionOrNull()
        var applied = false
        _uiState.update { state ->
            applied = isCurrent(state, query)
            if (!applied) return@update state
            result.fold(
                onSuccess = { places -> state.copy(placeResults = places, placePhase = SearchPhase.DONE, placeError = null) },
                // Lỗi giữ trong trạng thái: đang ở tab Mọi người thì sang tab Địa danh vẫn thấy lỗi + nút Thử lại
                onFailure = {
                    state.copy(
                        placeResults = emptyList(),
                        placePhase = SearchPhase.ERROR,
                        placeError = error?.message ?: "Không tìm được địa danh"
                    )
                }
            )
        }
        if (applied && error != null && _uiState.value.selectedTab == SearchTab.PLACES) {
            _effect.send(SearchEffect.ShowMessage(error.message ?: "Không tìm được địa danh"))
        }
    }

    fun onAction(action: SearchAction) {
        when (action) {
            is SearchAction.QueryChanged -> setQuery(action.query)

            is SearchAction.SelectTab -> {
                _uiState.update { it.copy(selectedTab = action.tab) }
            }

            is SearchAction.SelectRecentSearch -> setQuery(action.term)

            SearchAction.ClearRecentSearches -> {
                _uiState.update { it.copy(recentSearches = emptyList()) }
            }

            is SearchAction.Retry -> {
                val query = _uiState.value.query.trim()
                retryJobs.remove(action.tab)?.cancel()
                retryJobs[action.tab] = viewModelScope.launch {
                    when (action.tab) {
                        SearchTab.PEOPLE -> searchUsers(query)
                        SearchTab.PLACES -> searchPlaces(query)
                    }
                }
            }

            is SearchAction.ToggleFriendRequest -> viewModelScope.launch {
                val message: Result<String> = when (social.graph.value.statusOf(action.userId)) {
                    FriendStatus.NONE -> social.sendFriendRequest(action.userId).map { status ->
                        if (status == FriendStatus.FRIENDS) "Hai bạn đã trở thành bạn bè!" else "Đã gửi lời mời kết bạn"
                    }
                    FriendStatus.REQUEST_SENT -> social.cancelFriendRequest(action.userId).map { "Đã huỷ lời mời kết bạn" }
                    FriendStatus.REQUEST_RECEIVED -> social.acceptFriendRequest(action.userId).map { "Hai bạn đã trở thành bạn bè!" }
                    FriendStatus.FRIENDS -> social.unfriend(action.userId).map { "Đã huỷ kết bạn" }
                    FriendStatus.BLOCKED -> return@launch
                }
                // Trạng thái mới tự về qua graph; lỗi (đủ 20 bạn, mất mạng…) báo đúng câu của server
                message.onFailure { _effect.send(SearchEffect.ShowMessage(it.message ?: "Không thực hiện được")) }
            }

            is SearchAction.AuthorClicked -> {
                viewModelScope.launch {
                    _effect.send(SearchEffect.NavigateToProfile(action.userId))
                }
            }

            is SearchAction.PlaceClicked -> {
                viewModelScope.launch {
                    val place = _uiState.value.placeResults.firstOrNull { it.id == action.placeId } ?: return@launch
                    location.placeDetail(place).fold(
                        onSuccess = { _effect.send(SearchEffect.NavigateToPlace(it)) },
                        onFailure = { _effect.send(SearchEffect.ShowMessage(it.message ?: "Không mở được địa điểm")) }
                    )
                }
            }

            SearchAction.BackClicked -> {
                viewModelScope.launch {
                    _effect.send(SearchEffect.NavigateBack)
                }
            }
        }
    }

    private fun setQuery(query: String) {
        var changed = false
        // Cập nhật trạng thái trước khi đẩy vào luồng tìm: kết quả về ngay (bản giả, gợi ý) không bị ghi đè lại thành "đang tìm"
        _uiState.update { state ->
            val trimmed = query.trim()
            changed = trimmed != state.query.trim()
            if (!changed) {
                // Chỉ thêm/bớt dấu cách hai đầu: cùng truy vấn, giữ kết quả (luồng tìm cũng bỏ qua chuỗi trùng)
                state.copy(query = query)
            } else {
                // Truy vấn khác: xoá kết quả của truy vấn cũ, chờ lần tìm mới
                state.copy(
                    query = query,
                    userResults = emptyList(),
                    userPhase = SearchPhase.LOADING,
                    userError = null,
                    placeResults = emptyList(),
                    placePhase = if (trimmed.isBlank()) SearchPhase.IDLE else SearchPhase.LOADING,
                    placeError = null
                )
            }
        }
        if (changed) {
            retryJobs.values.forEach { it.cancel() }
            retryJobs.clear()
        }
        queryFlow.value = query
    }
}
