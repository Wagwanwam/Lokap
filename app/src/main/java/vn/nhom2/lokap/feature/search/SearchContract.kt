package vn.nhom2.lokap.feature.search

import vn.nhom2.lokap.domain.model.*
enum class SearchTab {
    PEOPLE,
    PLACES
}

/**
 * Trạng thái của một phần kết quả (người / địa danh) cho đúng truy vấn đang có trong ô tìm.
 * Đổi sang truy vấn khác (sau khi bỏ dấu cách hai đầu) thì quay về [LOADING] và xoá kết quả cũ.
 */
enum class SearchPhase {
    /** Chưa tìm: ô trống (riêng Địa danh), không có gì để báo. */
    IDLE,
    /** Đang chờ ngừng gõ hoặc đang hỏi server. */
    LOADING,
    /** Đã tìm xong cho truy vấn hiện tại; danh sách rỗng mới là "Không tìm thấy". */
    DONE,
    /** Lần tìm cho truy vấn hiện tại thất bại; kết quả cũ đã xoá, hiện lỗi kèm nút Thử lại. */
    ERROR
}

data class SearchUiState(
    val query: String = "",
    val selectedTab: SearchTab = SearchTab.PEOPLE,
    val recentSearches: List<String> = emptyList(),
    val userResults: List<User> = emptyList(),
    val placeResults: List<Place> = emptyList(),
    val friendStatuses: Map<String, FriendStatus> = emptyMap(),
    val userPhase: SearchPhase = SearchPhase.IDLE,
    val userError: String? = null,
    val placePhase: SearchPhase = SearchPhase.IDLE,
    val placeError: String? = null
) {
    /** Còn phần nào (người hoặc địa danh) đang tìm. */
    val isLoading: Boolean
        get() = userPhase == SearchPhase.LOADING || placePhase == SearchPhase.LOADING

    /** "Không tìm thấy" chỉ sau khi tìm xong một chuỗi không trống. */
    val showUsersNotFound: Boolean
        get() = query.isNotBlank() && userPhase == SearchPhase.DONE && userResults.isEmpty()

    val showPlacesNotFound: Boolean
        get() = query.isNotBlank() && placePhase == SearchPhase.DONE && placeResults.isEmpty()
}

sealed interface SearchAction {
    data class QueryChanged(val query: String) : SearchAction
    data class SelectTab(val tab: SearchTab) : SearchAction
    data class SelectRecentSearch(val term: String) : SearchAction
    data object ClearRecentSearches : SearchAction
    data class ToggleFriendRequest(val userId: String) : SearchAction
    data class AuthorClicked(val userId: String) : SearchAction
    data class PlaceClicked(val placeId: String) : SearchAction
    /** Tìm lại phần [tab] cho truy vấn hiện tại sau khi lỗi. */
    data class Retry(val tab: SearchTab) : SearchAction
    data object BackClicked : SearchAction
}

sealed interface SearchEffect {
    data object NavigateBack : SearchEffect
    data class NavigateToProfile(val userId: String) : SearchEffect
    data class NavigateToPlace(val place: Place) : SearchEffect
    /** Lỗi tìm kiếm / kết bạn (mất mạng, đủ 20 bạn…) hiện snackbar. */
    data class ShowMessage(val message: String) : SearchEffect
}
