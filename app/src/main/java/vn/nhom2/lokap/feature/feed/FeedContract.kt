package vn.nhom2.lokap.feature.feed

import androidx.compose.runtime.Immutable
import java.time.Instant
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.model.*

enum class FeedTab(val labelVi: String) {
    EXPLORE("Khám phá"),
    FRIENDS("Bạn bè")
}

const val NATIONWIDE_VIETNAM = "Việt Nam"

val POPULAR_PROVINCES = listOf(
    NATIONWIDE_VIETNAM,
    "Hà Nội",
    "Đà Nẵng",
    "Thành phố Hồ Chí Minh",
    "Huế",
    "Khánh Hòa",
    "Lâm Đồng",
    "Cần Thơ",
    "Lào Cai",
    "Hải Phòng",
    "Quảng Ninh"
)

val ALL_VIETNAM_PROVINCES = listOf(
    NATIONWIDE_VIETNAM,
    "An Giang", "Bà Rịa - Vũng Tàu", "Bắc Giang", "Bắc Kạn", "Bạc Liêu", "Bắc Ninh",
    "Bến Tre", "Bình Định", "Bình Dương", "Bình Phước", "Bình Thuận", "Cà Mau",
    "Cần Thơ", "Cao Bằng", "Đà Nẵng", "Đắk Lắk", "Đắk Nông", "Điện Biên", "Đồng Nai",
    "Đồng Tháp", "Gia Lai", "Hà Giang", "Hà Nam", "Hà Nội", "Hà Tĩnh", "Hải Dương",
    "Hải Phòng", "Hậu Giang", "Hòa Bình", "Hưng Yên", "Khánh Hòa", "Kiên Giang",
    "Kon Tum", "Lai Châu", "Lâm Đồng", "Lạng Sơn", "Lào Cai", "Long An", "Nam Định",
    "Nghệ An", "Ninh Bình", "Ninh Thuận", "Phú Thọ", "Phú Yên", "Quảng Bình",
    "Quảng Nam", "Quảng Ngãi", "Quảng Ninh", "Quảng Trị", "Sóc Trăng", "Sơn La",
    "Tây Ninh", "Thái Bình", "Thái Nguyên", "Thanh Hóa", "Thừa Thiên Huế", "Tiền Giang",
    "Thành phố Hồ Chí Minh", "Trà Vinh", "Tuyên Quang", "Vĩnh Long", "Vĩnh Phúc", "Yên Bái"
)

@Immutable
data class FeedUiState(
    val selectedTab: FeedTab = FeedTab.EXPLORE,
    val friendPosts: List<Post> = emptyList(),
    val explorePosts: List<Post> = emptyList(),
    val allPublicPosts: List<Post> = emptyList(),
    val nearbyPosts: List<Post> = emptyList(),
    val landmarkPosts: List<Post> = emptyList(),
    val unreadNotificationsCount: Int = 0,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    /** Đang tải trang Khám phá cũ hơn (mục 13). */
    val isLoadingMoreExplore: Boolean = false,
    /** Server có thể còn bài cũ hơn; false thì cuộn tới cuối không tải nữa (tới lần làm mới sau). */
    val canLoadMoreExplore: Boolean = true,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val currentProvinceName: String = NATIONWIDE_VIETNAM,
    val locationSearchQuery: String = "",
    val isProvincePickerOpen: Boolean = false,
    val provinceFilterSearch: String = "",
    val now: Instant = Instant.now(),
    val currentUserId: String = "",
    val pendingBlock: BlockTarget? = null,
    /** Bài đang mở hộp chọn lý do báo cáo (null = đóng). */
    val reportingPostId: String? = null,
    /** Số lượt đăng lại + mình đã đăng lại chưa, cho mọi ảnh công khai đang hiện (Khám phá + tab Bạn bè). */
    val repostStates: Map<String, RepostState> = emptyMap(),
    val commentsCountMap: Map<String, Int> = emptyMap(),
    /** Bài đang mở popup bình luận (null = đóng). */
    val activeCommentPostId: String? = null,
    /** Tin nhắn đang gõ dưới từng ảnh (postId → nội dung); gửi lỗi thì giữ lại để gửi lại. */
    val messageDrafts: Map<String, String> = emptyMap(),
    val sendingMessagePostIds: Set<String> = emptySet(),
    val searchQuery: String = "",
    val searchResults: List<User> = emptyList(),
    val friendStatuses: Map<String, FriendStatus> = emptyMap(),
    /** Người có thể chọn trong dropdown tab Bạn bè (bạn bè + tác giả có bài trong feed). */
    val friendFilterOptions: List<User> = emptyList(),
    /** null = xem tất cả. */
    val selectedFriendId: String? = null
) {
    /** Chọn 1 người: ảnh của người đó + ảnh người đó đã đăng lại. */
    val visibleFriendPosts: List<Post>
        get() = selectedFriendId?.let { id -> friendPosts.filter { it.author.id == id || it.repostedBy?.id == id } } ?: friendPosts

    fun canRepost(post: Post): Boolean = vn.nhom2.lokap.feature.post.canRepost(post, currentUserId, now)

    fun canMessage(post: Post): Boolean = vn.nhom2.lokap.feature.post.canMessageAbout(
        post, currentUserId, friendStatuses[post.author.id] ?: FriendStatus.NONE
    )
}

@Immutable
data class BlockTarget(val userId: String, val displayName: String)

sealed interface FeedAction {
    data class OnSelectTab(val tab: FeedTab) : FeedAction
    /** userId = null: xem ảnh của tất cả. */
    data class OnSelectFriendFilter(val userId: String?) : FeedAction
    data object OnRefresh : FeedAction
    /** Màn Feed hiện lại (mở lại app, quay về từ màn khác). */
    data object OnScreenResumed : FeedAction
    /** Danh sách Khám phá cuộn gần tới cuối: tải thêm bài cũ hơn. */
    data object OnExploreEndReached : FeedAction
    data object OnRetry : FeedAction
    data object OnSwipeDownToCamera : FeedAction
    data object OnNotificationsClick : FeedAction
    data object OnSearchClick : FeedAction
    data class OnLocationChipClick(val post: Post) : FeedAction
    data class OnAuthorClick(val userId: String) : FeedAction
    data class OnMessageDraftChange(val postId: String, val text: String) : FeedAction
    /** Gửi tin nhắn đang gõ dưới ảnh vào Chat với tác giả, kèm ảnh. */
    data class OnSendPhotoMessage(val post: Post) : FeedAction
    data class OnReact(val postId: String, val emoji: String) : FeedAction
    data class OnRetrySendPost(val postId: String) : FeedAction
    /** Mở hộp chọn lý do báo cáo cho bài [postId]. */
    data class OnOpenReport(val postId: String) : FeedAction
    /** ⋯ → Lưu bài vào tab "Đã lưu" ở Hồ sơ (bỏ lưu trong trang ảnh). */
    data class OnSavePost(val postId: String) : FeedAction
    data object OnDismissReport : FeedAction
    /** Gửi báo cáo với lý do đã chọn trong [vn.nhom2.lokap.domain.model.ReportReasons]. */
    data class OnReport(val postId: String, val reason: String) : FeedAction
    data class OnBlockUser(val userId: String, val displayName: String) : FeedAction
    data object OnConfirmBlock : FeedAction
    data object OnDismissBlockDialog : FeedAction

    data class OnToggleRepost(val postId: String) : FeedAction
    data class OnOpenComments(val postId: String) : FeedAction
    data object OnDismissComments : FeedAction

    data class OnSearchQueryChange(val query: String) : FeedAction
    data class OnToggleFriendRequest(val userId: String) : FeedAction

    data class OnSelectProvince(val provinceName: String) : FeedAction
    data class OnLocationSearchQueryChange(val query: String) : FeedAction
    data object OnClearLocationSearch : FeedAction
    data object OnOpenProvincePicker : FeedAction
    data object OnDismissProvincePicker : FeedAction
    data class OnProvinceFilterSearchChange(val query: String) : FeedAction
}

sealed interface FeedEffect {
    data object NavigateBackToCamera : FeedEffect
    data object NavigateToNotifications : FeedEffect
    data object NavigateToSearch : FeedEffect
    data class NavigateToRegionAlbum(val level: String, val code: String) : FeedEffect
    data class NavigateToProfile(val userId: String) : FeedEffect
    data class ShowMessage(val message: String) : FeedEffect
}

/** Chọn tỉnh theo địa chỉ, không khớp nội dung chú thích hoặc địa danh trùng tên. */
internal fun PostLocation.matchesProvince(selected: String): Boolean {
    fun String.normalized() = trim().lowercase().removePrefix("thành phố ").removePrefix("tỉnh ")
        .removePrefix("tp. ").removePrefix("tp ").let { if (it == "thừa thiên huế") "huế" else it }
    val name = provinceCode?.let(ProvinceCatalog::findByCode)?.name ?: provinceName
    return !name.isNullOrBlank() && name.normalized() == selected.normalized()
}
