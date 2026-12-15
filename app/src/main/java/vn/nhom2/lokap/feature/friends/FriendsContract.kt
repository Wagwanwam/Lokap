package vn.nhom2.lokap.feature.friends

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.model.*
@Immutable
data class FriendUserItemUi(
    val user: User,
    val status: FriendStatus
)

enum class FriendConfirmActionType {
    UNFRIEND,
    BLOCK
}

@Immutable
data class PendingFriendConfirmation(
    val user: User,
    val actionType: FriendConfirmActionType
)

@Immutable
data class FriendsUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isOffline: Boolean = false,
    val searchQuery: String = "",
    val debouncedQuery: String = "",
    val searchResults: List<FriendUserItemUi> = emptyList(),
    /** Lỗi của lần tìm cho [debouncedQuery]; khi có lỗi, [searchResults] đã xoá (không giữ người của lần tìm trước). */
    val searchError: String? = null,
    /** Đang hỏi server cho chuỗi trong ô tìm (kể cả bấm Thử lại). */
    val isSearchLoading: Boolean = false,
    val incomingRequests: List<User> = emptyList(),
    val sentRequests: List<User> = emptyList(),
    val friends: List<User> = emptyList(),
    /** Số bạn thật (server đếm), có thể khác friends.size khi chưa tải xong hồ sơ của từng người. */
    val friendCount: Int = 0,
    val maxFriends: Int = 20,
    val pendingConfirmation: PendingFriendConfirmation? = null,
    val workingUserIds: Set<String> = emptySet()
) {
    val isFriendLimitReached: Boolean
        get() = friendCount >= maxFriends

    val isSearching: Boolean
        get() = debouncedQuery.isNotBlank()
}

sealed interface FriendsAction {
    data object Retry : FriendsAction
    data object NavigateBack : FriendsAction
    data object OpenAddFriend : FriendsAction
    data class ChangeSearchQuery(val query: String) : FriendsAction
    data object ClearSearch : FriendsAction
    /** Tìm lại chuỗi đang có trong ô sau khi lỗi. */
    data object RetrySearch : FriendsAction
    data class OpenProfile(val userId: String) : FriendsAction

    data class SendRequest(val userId: String) : FriendsAction
    data class CancelSentRequest(val userId: String) : FriendsAction
    data class AcceptRequest(val userId: String) : FriendsAction
    data class DeclineRequest(val userId: String) : FriendsAction
    data class UnblockUser(val userId: String) : FriendsAction

    data class RequestUnfriendConfirm(val user: User) : FriendsAction
    data class RequestBlockConfirm(val user: User) : FriendsAction
    data object DismissConfirmDialog : FriendsAction
    data object ConfirmPendingAction : FriendsAction
}

sealed interface FriendsEffect {
    data object NavigateBack : FriendsEffect
    data object NavigateToAddFriend : FriendsEffect
    data class NavigateToProfile(val userId: String) : FriendsEffect
    data class ShowMessage(val message: String) : FriendsEffect
}
