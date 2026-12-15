package vn.nhom2.lokap.feature.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Collator
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.repository.CommentRepository
import vn.nhom2.lokap.domain.repository.MessagingRepository
import vn.nhom2.lokap.domain.repository.NotificationRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.model.toRegionAlbumTarget
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.repository.SettingsRepository
import vn.nhom2.lokap.domain.model.ExploreViewer
import vn.nhom2.lokap.domain.model.rankExplore
import vn.nhom2.lokap.data.location.ProvinceCatalog
import java.time.Instant
import vn.nhom2.lokap.domain.repository.isOffline
import vn.nhom2.lokap.domain.model.RepostState
import vn.nhom2.lokap.feature.post.mergeFriendTimeline
import vn.nhom2.lokap.feature.post.sendPhotoReply

/**
 * Feed đọc bài qua PostRepository (bản Firestore: cache Room hiện ngay, làm mới từ server),
 * bạn bè qua SocialRepository. Bình luận và thông báo theo dõi trực tiếp từ Firestore.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FeedViewModel @Inject constructor(
    private val posts: PostRepository,
    private val social: SocialRepository,
    private val auth: AuthRepository,
    private val comments: CommentRepository,
    private val messages: MessagingRepository,
    private val notifications: NotificationRepository,
    private val settings: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FeedUiState(now = posts.now(), currentUserId = auth.currentUser.value?.id.orEmpty())
    )
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    private val _effects = Channel<FeedEffect>(Channel.BUFFERED)
    val effects: Flow<FeedEffect> = _effects.receiveAsFlow()

    private var exactProvince = false
    private var cachedPublicPosts: List<Post> = emptyList()
    /**
     * Id bài public: chỉ bài public có bình luận (Khám phá + bài public của bạn bè ở tab Bạn bè, kể cả đang hẹn giờ).
     * Set nên đổi thứ tự không dựng lại listener.
     */
    private val publicPostIds = MutableStateFlow<Set<String>>(emptySet())
    private val friendPublicPostIds = MutableStateFlow<Set<String>>(emptySet())
    private var searchJob: Job? = null
    /** Đang đăng lại / bỏ (postId → trạng thái muốn tới): bấm liên tục thì bỏ qua tới khi xong. */
    private val pendingReposts = mutableMapOf<String, Boolean>()
    private var graphFriends: List<User> = emptyList()
    private val nameCollator: Collator = Collator.getInstance(Locale.forLanguageTag("vi"))

    /** Mốc chấm điểm Khám phá (mục 13): chốt lúc làm mới, cuộn hay tải thêm không đổi thứ tự đã hiện. */
    private var exploreSnapshotAt: Instant = posts.now()
    /** Thứ tự bài Khám phá đang hiện; bài mới tải (trang cũ hơn) nối sau. Đổi bộ lọc tỉnh hay làm mới thì xếp lại. */
    private var exploreOrder: List<String> = emptyList()
    /** Tỉnh quê trong hồ sơ riêng: chấm điểm "gần" khi không lọc tỉnh. Không dùng GPS. */
    private var homeProvinceCode: String? = null
    /** Vừa làm mới xong: Room phát bài mới sau khi refreshFeeds trả về, lần phát đó phải xếp lại từ đầu. */
    private var rerankOnNextPublicPosts = false

    init {
        viewModelScope.launch {
            auth.currentUser.collect { me ->
                _uiState.update { it.copy(currentUserId = me?.id.orEmpty()) }
                updateFriendFilterOptions()
            }
        }
        viewModelScope.launch {
            // Tab Bạn bè = bài bạn bè + ảnh công khai mình / bạn bè đã đăng lại
            combine(posts.friendFeed, posts.friendReposts, ::mergeFriendTimeline).collect { list ->
                // Có bài trong máy (Room) thì hiện ngay, không đợi server
                _uiState.update { it.copy(friendPosts = list, isLoading = it.isLoading && list.isEmpty() && it.allPublicPosts.isEmpty())
                    .dropUnavailableActions() }
                updateFriendFilterOptions()
                friendPublicPostIds.value = list.filter { it.audience == Audience.PUBLIC }.map { it.id }.toSet()
            }
        }
        viewModelScope.launch {
            posts.publicPosts.collect { list ->
                cachedPublicPosts = list
                if (rerankOnNextPublicPosts) {
                    rerankOnNextPublicPosts = false
                    exploreOrder = emptyList()
                }
                applyProvinceFilter(list, _uiState.value.currentProvinceName)
                publicPostIds.value = list.map { it.id }.toSet()
            }
        }
        viewModelScope.launch {
            social.graph.collect { graph ->
                graphFriends = graph.usersWith(FriendStatus.FRIENDS)
                _uiState.update { current ->
                    current.copy(friendStatuses = graph.statuses,
                        searchResults = current.searchResults.filterNot { it.id in graph.excludedUserIds }
                    ).dropUnavailableActions()
                }
                updateFriendFilterOptions()
                // Gợi ý suy ra từ graph (bản Firestore): danh sách bạn về muộn thì nạp lại
                if (_uiState.value.searchQuery.isBlank()) searchUsers("")
            }
        }
        viewModelScope.launch {
            var previous: Int? = null
            notifications.observeUnreadCount().collect { count ->
                _uiState.update { it.copy(unreadNotificationsCount = count) }
                // Có thông báo mới (bạn đăng ảnh, vừa nhận lời mời…): feed bạn bè không có listener nên tải lại
                if (previous != null && count > previous!!) refreshInBackground()
                previous = count
            }
        }
        viewModelScope.launch {
            // Mỗi bài public một listener chỉ đếm số bình luận; chỉ dựng lại khi tập bài đổi
            combine(publicPostIds, friendPublicPostIds) { a, b -> a + b }.distinctUntilChanged().flatMapLatest { ids ->
                if (ids.isEmpty()) flowOf(emptyMap()) else combine(ids.map { id -> comments.observeCommentCount(id).map { id to it } }) { it.toMap() }
            }.collect { counts -> _uiState.update { it.copy(commentsCountMap = counts) } }
        }
        viewModelScope.launch {
            // Mỗi ảnh công khai một listener đếm lượt đăng lại (cùng tập bài với số bình luận)
            combine(publicPostIds, friendPublicPostIds) { a, b -> a + b }.distinctUntilChanged().flatMapLatest { ids ->
                if (ids.isEmpty()) flowOf(emptyMap()) else combine(ids.map { id -> posts.observeRepostState(id).map { id to it } }) { it.toMap() }
            }.collect { states ->
                states.forEach { (id, s) -> if (pendingReposts[id] == s.isMine) pendingReposts.remove(id) }
                _uiState.update { it.copy(repostStates = states) }
            }
        }
        viewModelScope.launch {
            settings.settings.map { it.homeProvinceCode }.distinctUntilChanged().collect { home ->
                homeProvinceCode = home
                exploreOrder = emptyList()
                applyProvinceFilter(cachedPublicPosts, _uiState.value.currentProvinceName)
            }
        }
        viewModelScope.launch { settings.refresh() }
        searchUsers("")
        // Mở màn: dùng cache có hạn (vừa tải ở Bản đồ / Album thì không tải lại)
        refresh(initial = true, force = false)
    }

    /**
     * Dropdown tab Bạn bè: bạn bè trong graph + tác giả đang có bài trong feed (gồm chính mình),
     * mình đứng đầu, còn lại xếp theo tên tiếng Việt. Người đang chọn biến mất (huỷ kết bạn, chặn)
     * thì quay về "Tất cả".
     */
    private fun updateFriendFilterOptions() {
        _uiState.update { state ->
            val me = state.currentUserId
            val options = (graphFriends + state.friendPosts.map { it.repostedBy ?: it.author })
                .distinctBy { it.id }
                .sortedWith(compareBy<User> { it.id != me }.thenComparator { a, b -> nameCollator.compare(a.displayName, b.displayName) })
            val selected = state.selectedFriendId?.takeIf { id -> options.any { it.id == id } }
            state.copy(friendFilterOptions = options, selectedFriendId = selected)
        }
    }

    /** Không giữ bình luận đang mở hay bản nháp gửi riêng của ảnh vừa mất quyền xem. */
    private fun FeedUiState.dropUnavailableActions(): FeedUiState {
        if (activeCommentPostId == null && messageDrafts.isEmpty()) return this
        val posts = (friendPosts + allPublicPosts).associateBy { it.id }
        return copy(
            activeCommentPostId = activeCommentPostId?.takeIf { it in posts },
            messageDrafts = messageDrafts.filterKeys { id -> posts[id]?.let(::canMessage) == true }
        )
    }

    private fun applyProvinceFilter(publicPosts: List<Post>, provinceName: String) {
        val q = provinceName.trim()
        val isAll = q.isEmpty() || q.equals(NATIONWIDE_VIETNAM, ignoreCase = true) ||
            q.equals("Việt Nam", ignoreCase = true) || q.equals("Toàn quốc", ignoreCase = true)

        val filtered = if (isAll) {
            publicPosts
        } else if (exactProvince) {
            publicPosts.filter { it.location.matchesProvince(q) }
        } else {
            publicPosts.filter { post ->
                val loc = post.location
                listOf(loc.provinceName, loc.placeName, loc.wardName, post.caption)
                    .any { it?.contains(q, ignoreCase = true) == true }
            }
        }

        val ranked = rankExplore(filtered, exploreViewer(if (isAll || !exactProvince) null else q), exploreSnapshotAt, keepOrder = exploreOrder)
        exploreOrder = ranked.map { it.id }
        val landmarks = ranked.filter { !it.location.landmarkId.isNullOrBlank() }

        _uiState.update { state ->
            state.copy(
                isLoading = state.isLoading && publicPosts.isEmpty() && state.friendPosts.isEmpty(),
                allPublicPosts = publicPosts,
                explorePosts = ranked,
                nearbyPosts = ranked,
                landmarkPosts = landmarks,
                currentProvinceName = if (isAll) NATIONWIDE_VIETNAM else q,
                locationSearchQuery = if (isAll) "" else q
            ).dropUnavailableActions()
        }
    }

    /** Tỉnh đang lọc (đúng tên trong danh mục) hoặc tỉnh quê. Chưa có danh mục phường cho người xem. */
    private fun exploreViewer(filterProvinceName: String?): ExploreViewer {
        val filterCode = filterProvinceName?.let { name ->
            ProvinceCatalog.allProvinces.firstOrNull { it.name.equals(name, ignoreCase = true) }?.code
        }
        return ExploreViewer(provinceCode = filterCode ?: homeProvinceCode, wardCode = null)
    }

    /** Đổi bộ lọc tỉnh: xếp lại từ đầu (thứ tự cũ của bộ lọc khác không áp lên bộ lọc mới). */
    private fun applyNewProvinceFilter(provinceName: String) {
        exploreOrder = emptyList()
        applyProvinceFilter(cachedPublicPosts.ifEmpty { _uiState.value.allPublicPosts }, provinceName)
    }

    /** Cuộn tới cuối Khám phá: tải một trang bài cũ hơn; đang tải hoặc đã hết thì bỏ qua. */
    private fun loadOlderExplore() {
        val state = _uiState.value
        if (state.isLoadingMoreExplore || !state.canLoadMoreExplore) return
        _uiState.update { it.copy(isLoadingMoreExplore = true) }
        viewModelScope.launch {
            val result = posts.loadOlderPublicPosts()
            // Lỗi (mất mạng): vẫn cho tải lại khi cuộn tới cuối lần sau
            _uiState.update { it.copy(isLoadingMoreExplore = false, canLoadMoreExplore = result.getOrDefault(true)) }
        }
    }

    /**
     * Tab Bạn bè đang hiện: tải lại ngầm, có giới hạn (vừa tải chưa quá hạn thì bỏ qua), không hiện vòng xoay.
     * Khám phá giữ nguyên thứ tự đang xem nên không tự làm mới.
     */
    private fun refreshInBackground() {
        if (_uiState.value.selectedTab == FeedTab.FRIENDS) refresh(force = false, silent = true)
    }

    /**
     * Làm mới từ server. Có bài trong máy thì lỗi chỉ hiện banner offline, không che bằng màn lỗi.
     * [silent]: lần tự làm mới, không hiện vòng xoay và không xếp lại Khám phá đang xem.
     */
    private fun refresh(initial: Boolean = false, force: Boolean = true, silent: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { state ->
                val empty = state.friendPosts.isEmpty() && state.allPublicPosts.isEmpty()
                if (silent) state.copy(now = posts.now())
                else state.copy(isLoading = initial && empty, isRefreshing = !initial, errorMessage = null, now = posts.now())
            }
            val result = posts.refreshFeeds(force)
            if (!silent) {
                // Làm mới = chấm điểm lại từ mốc mới; feed công khai về trang đầu nên lại có thể tải thêm.
                // Xếp lại ngay với bài đang có, và lần nữa khi Room phát bài mới tải.
                exploreSnapshotAt = posts.now()
                exploreOrder = emptyList()
                rerankOnNextPublicPosts = true
                _uiState.update { it.copy(canLoadMoreExplore = true) }
                applyProvinceFilter(cachedPublicPosts, _uiState.value.currentProvinceName)
            }
            _uiState.update { state ->
                val empty = state.friendPosts.isEmpty() && state.allPublicPosts.isEmpty()
                val error = result.exceptionOrNull()
                state.copy(
                    isLoading = false,
                    // Lần tự làm mới xong không tắt vòng xoay của lần kéo đang chạy song song
                    isRefreshing = state.isRefreshing && silent,
                    isOffline = error?.isOffline == true,
                    errorMessage = if (error != null && empty && !error.isOffline) error.message else null
                )
            }
        }
    }

    fun onAction(action: FeedAction) {
        when (action) {
            is FeedAction.OnSelectTab -> {
                _uiState.update { it.copy(selectedTab = action.tab) }
                refreshInBackground()
            }

            is FeedAction.OnSelectFriendFilter -> {
                _uiState.update { it.copy(selectedFriendId = action.userId) }
            }

            FeedAction.OnRefresh -> refresh()

            FeedAction.OnScreenResumed -> refreshInBackground()

            FeedAction.OnExploreEndReached -> loadOlderExplore()

            FeedAction.OnRetry -> refresh(initial = true)

            FeedAction.OnSwipeDownToCamera -> {
                sendEffect(FeedEffect.NavigateBackToCamera)
            }

            FeedAction.OnNotificationsClick -> {
                sendEffect(FeedEffect.NavigateToNotifications)
            }

            FeedAction.OnSearchClick -> {
                sendEffect(FeedEffect.NavigateToSearch)
            }

            is FeedAction.OnLocationChipClick -> {
                val (level, code) = action.post.location.toRegionAlbumTarget() ?: return
                sendEffect(FeedEffect.NavigateToRegionAlbum(level = level, code = code))
            }

            is FeedAction.OnAuthorClick -> {
                sendEffect(FeedEffect.NavigateToProfile(action.userId))
            }

            is FeedAction.OnMessageDraftChange -> _uiState.update { state ->
                val drafts = if (action.text.isEmpty()) state.messageDrafts - action.postId
                else state.messageDrafts + (action.postId to action.text.take(1000))
                state.copy(messageDrafts = drafts)
            }

            is FeedAction.OnSendPhotoMessage -> sendPhotoMessage(action.post)

            is FeedAction.OnReact -> viewModelScope.launch {
                posts.toggleReaction(action.postId, action.emoji)
                    .onFailure { sendEffect(FeedEffect.ShowMessage(it.message ?: "Không thả cảm xúc được")) }
            }

            is FeedAction.OnRetrySendPost -> viewModelScope.launch {
                posts.retrySend(action.postId)
            }

            is FeedAction.OnOpenReport -> _uiState.update { it.copy(reportingPostId = action.postId) }

            is FeedAction.OnSavePost -> viewModelScope.launch {
                posts.setSaved(action.postId, saved = true).fold(
                    onSuccess = { sendEffect(FeedEffect.ShowMessage("Đã lưu vào tab Đã lưu")) },
                    onFailure = { sendEffect(FeedEffect.ShowMessage(it.message ?: "Không lưu được bài")) }
                )
            }

            FeedAction.OnDismissReport -> _uiState.update { it.copy(reportingPostId = null) }

            is FeedAction.OnReport -> {
                _uiState.update { it.copy(reportingPostId = null) }
                viewModelScope.launch {
                    posts.reportPost(action.postId, reason = action.reason).fold(
                        onSuccess = { sendEffect(FeedEffect.ShowMessage("Đã gửi báo cáo")) },
                        onFailure = { sendEffect(FeedEffect.ShowMessage(it.message ?: "Không gửi được báo cáo")) }
                    )
                }
            }

            is FeedAction.OnBlockUser -> {
                _uiState.update { it.copy(pendingBlock = BlockTarget(action.userId, action.displayName)) }
            }

            FeedAction.OnDismissBlockDialog -> {
                _uiState.update { it.copy(pendingBlock = null) }
            }

            FeedAction.OnConfirmBlock -> {
                val target = _uiState.value.pendingBlock ?: return
                _uiState.update { it.copy(pendingBlock = null) }
                viewModelScope.launch {
                    val result = social.block(target.userId)
                    if (result.isSuccess) {
                        // Sau khi chặn: bỏ ngay mọi bài của người đó khỏi máy
                        posts.hidePostsByAuthor(target.userId)
                    } else {
                        sendEffect(FeedEffect.ShowMessage(result.exceptionOrNull()?.message ?: "Không chặn được, thử lại sau"))
                    }
                }
            }

            is FeedAction.OnToggleRepost -> {
                val postId = action.postId
                if (postId in pendingReposts) return
                val target = !(_uiState.value.repostStates[postId] ?: RepostState()).isMine
                pendingReposts[postId] = target
                viewModelScope.launch {
                    // Listener đổi ngay (Firestore ghi trên máy trước); lỗi thì báo, số lượt tự trả lại
                    posts.setReposted(postId, target)
                        .onFailure { sendEffect(FeedEffect.ShowMessage(it.message ?: "Không đăng lại được")) }
                    pendingReposts.remove(postId)
                }
            }

            is FeedAction.OnOpenComments -> {
                _uiState.update { it.copy(activeCommentPostId = action.postId) }
            }

            FeedAction.OnDismissComments -> {
                _uiState.update { it.copy(activeCommentPostId = null) }
            }

            is FeedAction.OnSearchQueryChange -> {
                _uiState.update { it.copy(searchQuery = action.query) }
                searchUsers(action.query)
            }

            is FeedAction.OnToggleFriendRequest -> toggleFriendRequest(action.userId)

            is FeedAction.OnSelectProvince -> {
                exactProvince = true
                applyNewProvinceFilter(action.provinceName)
                _uiState.update { it.copy(isProvincePickerOpen = false, provinceFilterSearch = "") }
            }

            is FeedAction.OnLocationSearchQueryChange -> {
                exactProvince = false
                applyNewProvinceFilter(action.query)
            }

            FeedAction.OnClearLocationSearch -> {
                exactProvince = false
                applyNewProvinceFilter(NATIONWIDE_VIETNAM)
            }

            FeedAction.OnOpenProvincePicker -> {
                _uiState.update { it.copy(isProvincePickerOpen = true, provinceFilterSearch = "") }
            }

            FeedAction.OnDismissProvincePicker -> {
                _uiState.update { it.copy(isProvincePickerOpen = false, provinceFilterSearch = "") }
            }

            is FeedAction.OnProvinceFilterSearchChange -> {
                _uiState.update { it.copy(provinceFilterSearch = action.query) }
            }
        }
    }

    /** Gửi tin dưới ảnh (kiểu Locket): ở lại Feed, xong thì báo "Đã gửi"; lỗi thì giữ nội dung đang gõ. */
    private fun sendPhotoMessage(post: Post) {
        val state = _uiState.value
        val text = state.messageDrafts[post.id]?.trim().orEmpty()
        if (text.isEmpty() || post.id in state.sendingMessagePostIds || !state.canMessage(post)) return
        _uiState.update { it.copy(sendingMessagePostIds = it.sendingMessagePostIds + post.id) }
        viewModelScope.launch {
            val result = messages.sendPhotoReply(post, text)
            _uiState.update {
                it.copy(
                    sendingMessagePostIds = it.sendingMessagePostIds - post.id,
                    messageDrafts = if (result.isSuccess) it.messageDrafts - post.id else it.messageDrafts
                )
            }
            sendEffect(FeedEffect.ShowMessage(result.fold({ "Đã gửi cho ${post.author.displayName}" }, { it.message ?: "Không gửi được tin nhắn" })))
        }
    }

    /** Ô tìm bạn trong Feed: chưa gõ thì gợi ý, gõ thì đợi 300 ms rồi hỏi server. */
    private fun searchUsers(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (query.isNotBlank()) delay(300)
            val result = if (query.isBlank()) social.suggestions() else social.search(query)
            result.onSuccess { users ->
                val hidden = social.graph.value.excludedUserIds
                _uiState.update { it.copy(searchResults = users.filterNot { user -> user.id in hidden }) }
            }
        }
    }

    private fun toggleFriendRequest(userId: String) {
        viewModelScope.launch {
            val message: Result<String> = when (social.graph.value.statusOf(userId)) {
                FriendStatus.NONE -> social.sendFriendRequest(userId).map { status ->
                    if (status == FriendStatus.FRIENDS) "Hai bạn đã trở thành bạn bè!" else "Đã gửi lời mời kết bạn"
                }
                FriendStatus.REQUEST_SENT -> social.cancelFriendRequest(userId).map { "Đã huỷ lời mời kết bạn" }
                FriendStatus.REQUEST_RECEIVED -> social.acceptFriendRequest(userId).map { "Hai bạn đã trở thành bạn bè!" }
                FriendStatus.FRIENDS -> social.unfriend(userId).map { "Đã huỷ kết bạn" }
                FriendStatus.BLOCKED -> return@launch
            }
            message.onFailure { sendEffect(FeedEffect.ShowMessage(it.message ?: "Không thực hiện được")) }
        }
    }

    private fun sendEffect(effect: FeedEffect) {
        viewModelScope.launch {
            _effects.send(effect)
        }
    }
}
