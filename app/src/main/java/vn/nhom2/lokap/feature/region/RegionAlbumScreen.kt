package vn.nhom2.lokap.feature.region

import android.content.Intent
import java.time.Instant
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.repository.observeMapPosts
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import coil3.compose.AsyncImage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.CardMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.PhotoGridCells
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.domain.model.*
/** Số bài public của vùng xin server mỗi lần (truy vấn theo provinceCode / wardCode). */
private const val REGION_SERVER_PAGE = 60L

/** Khớp bộ lọc của bản đồ: mặc định "Tất cả" để album đếm đúng các bài đã thấy trên bản đồ. */
enum class RegionAudienceFilter(val label: String) {
    ALL("Tất cả"),
    FRIENDS("Bạn bè"),
    // Cùng chữ với nhãn đối tượng ở Bảng tin, màn soạn và bộ lọc Bản đồ (LK-41)
    PUBLIC("Công khai");

    companion object {
        /** Tên bộ lọc của Bản đồ (MapAudienceFilter) → bộ lọc album; lạ / null = Tất cả. */
        fun fromRoute(name: String?): RegionAudienceFilter = entries.firstOrNull { it.name == name } ?: ALL
    }
}

data class RegionAlbumUiState(
    val level: String = "PROVINCE",
    val code: String = "",
    val regionName: String = "",
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val filter: RegionAudienceFilter = RegionAudienceFilter.ALL,
    /** Lọc Bạn bè của riêng một người (mở từ Bản đồ đang chọn người bạn đó). */
    val friendId: String? = null,
    val friendName: String? = null,
    val displayedPosts: List<Post> = emptyList(),
    val totalPostCount: Int = 0,
    val canLoadMore: Boolean = false,
    /** Lỗi khi xin thêm ảnh từ server lúc đã có ảnh trên màn: hiện dưới lưới kèm Thử lại (LK-43). */
    val loadMoreError: String? = null,
    /** Người đang đăng nhập đã có bài của mình ở vùng này, không phụ thuộc bộ lọc (LK-38). */
    val visited: Boolean = false,
    /** Mốc "x phút trước" cho tên trợ năng của ảnh không chú thích. */
    val now: Instant = Instant.now()
)

sealed interface RegionAlbumAction {
    data class OnFilterSelected(val filter: RegionAudienceFilter) : RegionAlbumAction
    data class OnPostClick(val postId: String) : RegionAlbumAction
    data object OnLoadMoreClick : RegionAlbumAction
    data object OnShareClick : RegionAlbumAction
    data object OnRetry : RegionAlbumAction
    data object OnBackClick : RegionAlbumAction
}

sealed interface RegionAlbumEffect {
    data object NavigateBack : RegionAlbumEffect
    data class NavigateToPostDetail(val postId: String) : RegionAlbumEffect
    data class ShowSnackbar(val message: String) : RegionAlbumEffect
    /** Mở bảng chia sẻ của Android với [text] (LK-39). */
    data class ShareAlbum(val text: String) : RegionAlbumEffect
}

@HiltViewModel
class RegionAlbumViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val posts: PostRepository,
    private val social: SocialRepository,
    private val auth: AuthRepository
) : ViewModel() {

    private val routeArgs: Route.RegionAlbum = runCatching {
        savedStateHandle.toRoute<Route.RegionAlbum>()
    }.getOrElse {
        Route.RegionAlbum(
            level = savedStateHandle["level"] ?: "PROVINCE",
            code = savedStateHandle["code"] ?: "",
            filter = savedStateHandle["filter"],
            friendId = savedStateHandle["friendId"],
            userId = savedStateHandle["userId"]
        )
    }
    private val initialFilter = RegionAudienceFilter.fromRoute(routeArgs.filter)

    private val _uiState = MutableStateFlow(
        RegionAlbumUiState(
            level = routeArgs.level,
            code = routeArgs.code,
            regionName = ProvinceCatalog.findByCode(routeArgs.code)?.name ?: "Khu vực",
            isLoading = true,
            // Giữ bộ lọc của Bản đồ: đang xem ảnh của riêng B thì album cũng chỉ có ảnh của B
            filter = initialFilter,
            friendId = routeArgs.friendId?.takeIf { initialFilter == RegionAudienceFilter.FRIENDS }
        )
    )
    val uiState: StateFlow<RegionAlbumUiState> = _uiState.asStateFlow()

    private val _effect = Channel<RegionAlbumEffect>(Channel.BUFFERED)
    val effect = _effect.receiveAsFlow()

    private val pageSize = 9
    private var currentPage = 1
    private var allRegionPosts: List<Post> = emptyList()

    private var loadJob: Job? = null
    private var friendIds: Set<String> = emptySet()

    /**
     * Số bài public của vùng đã tải được từ server (0 = chưa lần nào thành công). "Xem thêm" hết bài trên máy thì
     * xin [loadedServerLimit] + một trang; chỉ tăng khi server trả lời được, lỗi thì lần sau xin lại đúng trang đó.
     */
    private var loadedServerLimit = 0L
    private var serverHasMore = false
    /** Lần xin server gần nhất bị lỗi: vẫn cho "Xem thêm" để thử lại, không coi như đã hết bài (LK-43). */
    private var serverFetchFailed = false

    init {
        // Mở màn: dùng cache có hạn (thường vừa tải ở Bản đồ / Feed / Hồ sơ)
        loadRegionPosts(force = false)
    }

    private fun loadRegionPosts(force: Boolean = true) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, loadMoreError = null) }
            val profileId = routeArgs.userId
            val source = if (profileId != null) {
                // Hồ sơ đã làm mới đúng tác giả. Chỉ tải lại khi Thử lại, không đọc trang public của tỉnh.
                if (force) launch {
                    posts.refreshUserPosts(profileId).onFailure { error ->
                        _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                    }
                }
                posts.observeUserPosts(profileId)
            } else {
                launch {
                    posts.refreshFeeds(force).onFailure { error ->
                        _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                    }
                }
                // Thử lại: tải lại đúng số bài đã có (ít nhất trang đầu)
                launch { fetchRegionPage(loadedServerLimit.coerceAtLeast(REGION_SERVER_PAGE)) }
                combine(posts.observeMapPosts(), posts.observeRegionPosts(routeArgs.level, routeArgs.code)) { visible, region ->
                    (visible + region).distinctBy { it.id }
                }
            }
            // Bài của chính mình trên máy (cùng nguồn với Hồ sơ): dấu ĐÃ ĐẾN không lấy từ ảnh của người khác
            combine(source, posts.ownPosts, social.graph) { visible, own, graph ->
                AlbumSources(visible, own, graph.statuses.filterValues { it == FriendStatus.FRIENDS }.keys, graph.users)
            }.collectLatest { (base, own, friends, users) ->
                friendIds = friends
                _uiState.value.friendId?.let { id ->
                    val name = users[id]?.displayName?.ifBlank { null }
                        ?: base.firstOrNull { it.author.id == id }?.author?.displayName
                    _uiState.update { it.copy(friendName = name ?: it.friendName) }
                }

                allRegionPosts = base
                    .filter { profileId == null || (it.author.id == profileId && it.sendState == PostSendState.SENT) }
                    .filter { it.location.level != LocationLevel.COUNTRY }
                    .filter { post ->
                        if (routeArgs.level.equals("WARD", ignoreCase = true)) {
                            post.location.wardCode == routeArgs.code
                        } else {
                            post.location.provinceCode == routeArgs.code
                        }
                    }
                    .sortedByDescending { it.takenAt }
                val location = allRegionPosts.firstOrNull()?.location
                val name = if (routeArgs.level.equals("WARD", true)) location?.wardName else location?.provinceName
                val visited = hasVisitedRegion(own + base, auth.currentUser.value?.id, routeArgs.level, routeArgs.code)
                _uiState.update { it.copy(regionName = name ?: it.regionName, visited = visited) }
                applyFilterAndPagination(resetPage = false)
            }
        }
    }

    private data class AlbumSources(
        val visible: List<Post>,
        val own: List<Post>,
        val friendIds: Set<String>,
        val users: Map<String, User>
    )

    fun onAction(action: RegionAlbumAction) {
        when (action) {
            is RegionAlbumAction.OnFilterSelected -> {
                // Chọn lại nhóm thì bỏ lọc theo một người bạn
                _uiState.update { it.copy(filter = action.filter, friendId = null, friendName = null) }
                applyFilterAndPagination(resetPage = true)
            }

            is RegionAlbumAction.OnPostClick -> {
                viewModelScope.launch {
                    _effect.send(RegionAlbumEffect.NavigateToPostDetail(action.postId))
                }
            }

            RegionAlbumAction.OnLoadMoreClick -> {
                if (_uiState.value.isLoadingMore || !_uiState.value.canLoadMore) return
                viewModelScope.launch {
                    _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }
                    // Hết bài trên máy thì xin server trang tiếp theo trước khi mở rộng lưới.
                    // Lần xin trước bị lỗi thì xin lại ngay trang đó (nút Thử lại dưới lưới).
                    val localExhausted = currentPage * pageSize >= _uiState.value.totalPostCount
                    if (serverFetchFailed || (localExhausted && serverHasMore)) {
                        // Lỗi: giữ nguyên trang đang xem để lần sau còn tải tiếp (LK-43)
                        if (!fetchRegionPage(loadedServerLimit + REGION_SERVER_PAGE)) return@launch
                    }
                    currentPage += 1
                    applyFilterAndPagination(resetPage = false)
                }
            }

            RegionAlbumAction.OnShareClick -> {
                val state = _uiState.value
                val text = regionShareText(
                    regionName = state.regionName,
                    // Cả album (mọi ảnh mình xem được ở vùng), không theo bộ lọc đang chọn
                    photoCount = allRegionPosts.size,
                    downloadUrl = lokapDownloadUrl()
                )
                viewModelScope.launch { _effect.send(RegionAlbumEffect.ShareAlbum(text)) }
            }

            RegionAlbumAction.OnRetry -> loadRegionPosts()

            RegionAlbumAction.OnBackClick -> {
                viewModelScope.launch {
                    _effect.send(RegionAlbumEffect.NavigateBack)
                }
            }
        }
    }

    /**
     * Xin server tối đa [limit] bài public của vùng. Lỗi thì không coi là đã hết bài: [serverHasMore] và số bài
     * đã tải giữ nguyên, "Xem thêm" vẫn còn; đã có ảnh trên màn thì báo lỗi dưới lưới thay vì im lặng (LK-43).
     * Trả về true khi server trả lời được.
     */
    private suspend fun fetchRegionPage(limit: Long): Boolean {
        val result = posts.refreshRegionPosts(routeArgs.level, routeArgs.code, limit)
        result
            .onSuccess { more ->
                loadedServerLimit = maxOf(loadedServerLimit, limit)
                serverHasMore = more
                serverFetchFailed = false
                _uiState.update { it.copy(loadMoreError = null) }
            }
            .onFailure { error ->
                serverFetchFailed = true
                if (_uiState.value.displayedPosts.isEmpty()) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                } else {
                    val message = error.message?.takeIf { it.isNotBlank() } ?: "Không tải thêm được ảnh"
                    _uiState.update { it.copy(loadMoreError = message) }
                }
            }
        applyFilterAndPagination(resetPage = false)
        return result.isSuccess
    }

    private fun applyFilterAndPagination(resetPage: Boolean) {
        if (resetPage) currentPage = 1
        val currentFilter = _uiState.value.filter
        val friendId = _uiState.value.friendId
        val myId = auth.currentUser.value?.id

        val filtered = allRegionPosts.filter { post ->
            when (currentFilter) {
                RegionAudienceFilter.ALL -> true
                // Vòng bạn bè gồm cả bài của chính mình
                RegionAudienceFilter.FRIENDS ->
                    (post.author.id == myId || post.author.id in friendIds) &&
                        (friendId == null || post.author.id == friendId)
                RegionAudienceFilter.PUBLIC -> post.audience == Audience.PUBLIC &&
                    (post.publicVisibleAt == null || !post.publicVisibleAt.isAfter(posts.now()))
            }
        }

        val limit = currentPage * pageSize
        val sliced = filtered.take(limit)

        _uiState.update {
            it.copy(
                isLoading = false,
                isLoadingMore = false,
                displayedPosts = sliced,
                totalPostCount = filtered.size,
                // Server lỗi lần trước: chưa biết đã hết bài hay chưa nên vẫn cho thử tải tiếp
                canLoadMore = filtered.size > sliced.size || serverHasMore || serverFetchFailed,
                now = posts.now()
            )
        }
    }
}

fun NavGraphBuilder.regionAlbumScreen(navController: NavController) {
    composable<Route.RegionAlbum> {
        RegionAlbumRoute(
            onBackClick = { navController.popBackStackSafely() },
            onNavigateToPostDetail = { postId ->
                navController.navigateSingleTop(Route.PostDetail(id = postId))
            }
        )
    }
}

@Composable
fun RegionAlbumRoute(
    onBackClick: () -> Unit,
    onNavigateToPostDetail: (postId: String) -> Unit,
    viewModel: RegionAlbumViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                RegionAlbumEffect.NavigateBack -> onBackClick()
                is RegionAlbumEffect.NavigateToPostDetail -> onNavigateToPostDetail(effect.postId)
                is RegionAlbumEffect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
                is RegionAlbumEffect.ShareAlbum -> {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, effect.text)
                    }
                    val opened = runCatching {
                        context.startActivity(Intent.createChooser(send, "Chia sẻ album"))
                    }.isSuccess
                    if (!opened) snackbarHostState.showSnackbar("Không mở được bảng chia sẻ")
                }
            }
        }
    }

    RegionAlbumScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onAction = viewModel::onAction
    )
}

@Composable
fun RegionAlbumScreen(
    uiState: RegionAlbumUiState,
    snackbarHostState: SnackbarHostState,
    onAction: (RegionAlbumAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                // weight: tên dài / chữ lớn thì xuống dòng, không đẩy nút Chia sẻ ra ngoài
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                ) {
                    LokapCircleIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại",
                        onClick = { onAction(RegionAlbumAction.OnBackClick) }
                    )
                    Column {
                        Text(
                            text = uiState.regionName,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = if (uiState.level.equals("WARD", ignoreCase = true)) {
                                "Album Phường / Xã"
                            } else {
                                "Album Tỉnh / Thành phố"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }

                LokapCircleIconButton(
                    icon = Icons.Default.Share,
                    contentDescription = "Chia sẻ",
                    onClick = { onAction(RegionAlbumAction.OnShareClick) },
                    contentColor = colors.primary
                )
            }

            when {
                uiState.errorMessage != null -> {
                    ErrorState(
                        message = uiState.errorMessage,
                        onRetry = { onAction(RegionAlbumAction.OnRetry) },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(spacing.lg)
                    )
                }

                uiState.isLoading -> {
                    RegionAlbumLoadingContent(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = spacing.md)
                    )
                }

                else -> {
                    LazyVerticalGrid(
                        // Số cột theo bề rộng thật: 3 ở điện thoại và khung 400dp cạnh Bản đồ, tới 6 ở tablet
                        columns = PhotoGridCells,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = spacing.md,
                            end = spacing.md,
                            top = spacing.xs,
                            bottom = spacing.xxl
                        ),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs)
                    ) {

                        item(span = { GridItemSpan(maxLineSpan) }) {
                            RegionCard(
                                code = uiState.code,
                                regionName = uiState.regionName,
                                photoUrls = uiState.displayedPosts.map { it.imageUrl }.take(4),
                                postCount = uiState.totalPostCount,
                                visited = uiState.visited,
                                // Màn rộng: thẻ tối đa 560dp, căn giữa
                                modifier = Modifier
                                    .centeredMaxWidth(CardMaxWidth)
                                    .padding(bottom = spacing.sm)
                            )
                        }

                        item(span = { GridItemSpan(maxLineSpan) }) {
                            // Máy hẹp / chữ lớn: hàng lọc cuộn ngang. Đủ chỗ thì Row rộng ít nhất bằng khung,
                            // Spacer weight đẩy chữ đếm sát mép phải như cũ (Row cuộn chia weight theo minWidth)
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = spacing.sm)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .widthIn(min = maxWidth),
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RegionAudienceFilter.entries.forEach { filter ->
                                        GlassChip(
                                            label = filter.label,
                                            selected = uiState.filter == filter && uiState.friendId == null,
                                            onClick = { onAction(RegionAlbumAction.OnFilterSelected(filter)) }
                                        )
                                        // Mở từ Bản đồ đang lọc một người bạn: chip tên người đó, chạm "Bạn bè" để xem mọi bạn
                                        if (filter == RegionAudienceFilter.FRIENDS && uiState.friendId != null) {
                                            GlassChip(
                                                label = uiState.friendName ?: "Một người bạn",
                                                selected = true
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text(
                                        text = "${uiState.totalPostCount} khoảnh khắc",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }

                        if (uiState.displayedPosts.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                EmptyState(
                                    title = "Chưa có ảnh",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = spacing.xxl)
                                )
                            }
                        } else {
                            items(
                                items = uiState.displayedPosts,
                                key = { post -> post.id }
                            ) { post ->
                                // Ảnh không chú thích vẫn có tên cho trợ năng: người chụp + thời gian (LK-42)
                                val description = remember(post, uiState.now) { regionPhotoDescription(post, uiState.now) }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(shapes.card)
                                        .background(colors.surfaceHigh)
                                        .clickable(onClickLabel = "Xem ảnh", role = Role.Image) {
                                            onAction(RegionAlbumAction.OnPostClick(post.id))
                                        }
                                        .semantics { contentDescription = description }
                                ) {
                                    AsyncImage(
                                        model = post.imageUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }

                            val loadMoreError = uiState.loadMoreError
                            if (loadMoreError != null) {
                                // Đã có ảnh mà xin thêm bị lỗi: báo ngay dưới lưới, Thử lại xin lại đúng trang đó
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    ErrorState(
                                        message = loadMoreError,
                                        onRetry = { onAction(RegionAlbumAction.OnLoadMoreClick) },
                                        modifier = Modifier
                                            .centeredMaxWidth(CardMaxWidth)
                                            .padding(top = spacing.md)
                                    )
                                }
                            } else if (uiState.canLoadMore) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = spacing.md),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        GhostButton(
                                            text = if (uiState.isLoadingMore) {
                                                "Đang tải thêm..."
                                            } else {
                                                "Xem thêm ảnh (${uiState.displayedPosts.size}/${uiState.totalPostCount})"
                                            },
                                            onClick = { onAction(RegionAlbumAction.OnLoadMoreClick) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(spacing.md)
        )
    }
}

@Composable
private fun RegionAlbumLoadingContent(modifier: Modifier = Modifier) {
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(spacing.sm)
    ) {
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            shape = shapes.card
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            ShimmerBox(modifier = Modifier.size(width = 88.dp, height = 34.dp), shape = shapes.pill)
            ShimmerBox(modifier = Modifier.size(width = 88.dp, height = 34.dp), shape = shapes.pill)
        }
        repeat(3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                repeat(3) {
                    ShimmerBox(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f),
                        shape = shapes.card
                    )
                }
            }
        }
    }
}



@LokapAdaptivePreviews
@Preview(name = "RegionAlbum - Trống", showBackground = true)
@Composable
private fun RegionAlbumEmptyPreview() {
    LokapTheme {
        RegionAlbumScreen(
            uiState = RegionAlbumUiState(
                level = "WARD",
                code = "46_vyda",
                regionName = "P. Vỹ Dạ",
                isLoading = false,
                displayedPosts = emptyList(),
                totalPostCount = 0,
                visited = false
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onAction = {}
        )
    }
}

@Preview(name = "RegionAlbum - Đang tải", showBackground = true)
@Composable
private fun RegionAlbumLoadingPreview() {
    LokapTheme {
        RegionAlbumScreen(
            uiState = RegionAlbumUiState(isLoading = true),
            snackbarHostState = remember { SnackbarHostState() },
            onAction = {}
        )
    }
}

@Preview(name = "RegionAlbum - Lỗi", showBackground = true)
@Composable
private fun RegionAlbumErrorPreview() {
    LokapTheme {
        RegionAlbumScreen(
            uiState = RegionAlbumUiState(
                isLoading = false,
                errorMessage = "Không tải được"
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onAction = {}
        )
    }
}
