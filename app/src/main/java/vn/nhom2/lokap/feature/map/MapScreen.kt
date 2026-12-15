package vn.nhom2.lokap.feature.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import vn.nhom2.lokap.core.designsystem.theme.DarkContentUnderStatusBar
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.feature.city.CityGhostPlacesButton
import vn.nhom2.lokap.feature.city.ProvideCityNavigator
import vn.nhom2.lokap.feature.landmark.AddLandmarkSheet
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.observeMapPosts
import vn.nhom2.lokap.domain.repository.LocationRepository
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.DetailPaneWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LocalTabBarSpace
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.PaneHandoffEffect
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.navigateToTab
import vn.nhom2.lokap.core.navigation.openInPane
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.feature.region.RegionAlbumRoute
import vn.nhom2.lokap.feature.region.hasVisitedRegion
enum class MapAudienceFilter(val label: String) {
    ALL("Tất cả"),
    FRIENDS("Bạn bè"),
    PUBLIC("Công khai")
}

data class RegionSheetPreview(
    val level: String,
    val code: String,
    val regionName: String,
    val photoUrls: List<String>,
    val postCount: Int,
    val visited: Boolean
)

data class MapUiState(
    val isLoading: Boolean = true,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val camera: MapCameraState = MapCameraState(
        centerLat = 16.0544,
        centerLng = 108.2022,
        zoom = 6.2f
    ),
    /**
     * Khung cần thấy trọn sau khi chạm một cụm (LK-07); null = chỉ bay tới [camera]. Bản đồ tự chọn mức zoom và tâm
     * để mọi bong bóng của cụm nằm ngoài header, thanh tab và cụm nút nổi, rồi báo camera thật qua OnCameraChanged.
     */
    val cameraFit: MapCameraFit? = null,
    val audienceFilter: MapAudienceFilter = MapAudienceFilter.ALL,
    /** Chỉ dùng khi lọc Bạn bè: null = mọi bạn bè, có giá trị = chỉ ảnh của người bạn đó. */
    val selectedFriendId: String? = null,
    /** Bạn bè để chọn ở nút lọc; ai có nhiều ảnh trên bản đồ đứng trước. */
    val friends: List<User> = emptyList(),
    val visibleBubbles: List<MapBubble> = emptyList(),
    val landmarks: List<Landmark> = emptyList(),
    val isViewportEmpty: Boolean = false,
    val selectedRegionPreview: RegionSheetPreview? = null,
    /** Bảng "Thêm địa danh" đang mở. */
    val isAddLandmarkOpen: Boolean = false,
    /**
     * Vị trí của tôi sau khi bấm "Về vị trí của tôi": chỉ để vẽ chấm đỏ trên máy này,
     * không lưu, không gửi lên server (null = chưa xác định).
     */
    val myLocation: DeviceLocation? = null
)

sealed interface MapAction {
    data class OnCameraChanged(val camera: MapCameraState) : MapAction
    data class OnAudienceFilterChange(val filter: MapAudienceFilter) : MapAction
    /** Chọn một người bạn (null = tất cả bạn bè); tự chuyển sang lọc Bạn bè. */
    data class OnFriendFilterChange(val friendId: String?) : MapAction
    data class OnBubbleClick(val bubble: MapBubble) : MapAction
    data class OnLandmarkClick(val landmark: Landmark) : MapAction
    data object OnMyLocationClick : MapAction
    data object OnDismissSheet : MapAction
    data class OnOpenRegionAlbumClick(val level: String, val code: String) : MapAction
    data object OnRetry : MapAction
    /** Quay lại màn Bản đồ (đổi tab, mở lại app): làm mới có hạn 30 giây để thấy ảnh mới / ảnh hẹn giờ vừa hiện. */
    data object OnScreenResumed : MapAction
    data object OnAddLandmarkClick : MapAction
    data object OnDismissAddLandmark : MapAction
    /** Đã thêm địa danh (hoặc địa điểm đã là địa danh): đóng bảng và mở màn Địa danh. */
    data class OnLandmarkAdded(val landmarkId: String) : MapAction
}

sealed interface MapEffect {
    /** Mở album với đúng bộ lọc đang chọn trên bản đồ (null = Tất cả / mọi bạn bè). */
    data class NavigateToRegionAlbum(
        val level: String,
        val code: String,
        val filter: String? = null,
        val friendId: String? = null
    ) : MapEffect
    data class NavigateToLandmark(val landmarkId: String) : MapEffect
    data class NavigateToPostDetail(val postId: String) : MapEffect
}

/** Bản đồ gom các bài có quyền xem từ repository. */
@HiltViewModel
class MapViewModel @Inject constructor(
    private val location: LocationRepository,
    private val posts: PostRepository,
    private val social: SocialRepository,
    private val landmarks: LandmarkRepository,
    private val auth: AuthRepository
) : ViewModel() {


    private val _uiState = MutableStateFlow(MapUiState(isLoading = true))
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _effect = Channel<MapEffect>(Channel.BUFFERED)
    val effect = _effect.receiveAsFlow()

    private var cachedPosts: List<Post> = emptyList()
    /** Danh mục địa danh trên server (kể cả địa danh chưa có ảnh). */
    private var cachedLandmarks: List<Landmark> = emptyList()
    private var friendIds: Set<String> = emptySet()

    /** Tỉnh đã tải bài public theo vùng trong phiên này (mục 2): mỗi tỉnh chỉ tải một lần. */
    private val loadedProvinces = MutableStateFlow<Set<String>>(emptySet())

    init {
        observePostsAndLoad()
        loadProvinceInView()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observePostsAndLoad() {
        // Feed Khám phá chỉ có 50 bài mới nhất cả nước: cộng thêm bài public của các tỉnh đã phóng vào
        val regionPosts = loadedProvinces.flatMapLatest { codes ->
            if (codes.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(codes.map { posts.observeRegionPosts(RegionLevel.PROVINCE.name, it) }) { lists ->
                    lists.toList().flatten().filter { it.location.level != LocationLevel.COUNTRY }
                }
            }
        }
        val mapPosts = combine(posts.observeMapPosts(), regionPosts) { visible, region ->
            (visible + region).distinctBy { it.id }
        }
        viewModelScope.launch {
            combine(mapPosts, social.graph, landmarks.landmarks) { visible, graph, catalog ->
                Triple(visible, graph, catalog)
            }
                .collectLatest { (visible, graph, catalog) ->
                    cachedPosts = visible
                    cachedLandmarks = catalog
                    friendIds = graph.statuses.filterValues { it == FriendStatus.FRIENDS }.keys
                    updateFriendOptions(graph.users)
                    recalculateMapData(isLoading = false)
                }
        }
        // Mở màn: dùng cache có hạn cho feed và danh mục địa danh
        refreshPosts(force = false)
    }

    /** Danh sách bạn cho nút chọn bạn bè; bỏ chọn nếu người đó không còn là bạn. */
    private fun updateFriendOptions(users: Map<String, User>) {
        val postCounts = cachedPosts.groupingBy { it.author.id }.eachCount()
        val friends = friendIds
            .mapNotNull { id -> users[id] ?: cachedPosts.firstOrNull { it.author.id == id }?.author }
            .sortedWith(compareByDescending<User> { postCounts[it.id] ?: 0 }.thenBy { it.displayName.lowercase() })
        _uiState.update { state ->
            state.copy(
                friends = friends,
                selectedFriendId = state.selectedFriendId?.takeIf { it in friendIds }
            )
        }
    }

    /** Camera đứng yên ở một tỉnh chưa tải thì tải tối đa [MAP_REGION_LIMIT] bài public của tỉnh đó. */
    @OptIn(FlowPreview::class)
    private fun loadProvinceInView() {
        viewModelScope.launch {
            _uiState.map { it.camera }
                .distinctUntilChanged()
                .debounce(MAP_REGION_DEBOUNCE_MS)
                .mapNotNull { provinceInView(it, ProvinceCatalog.allProvinces) }
                .collect { code ->
                    if (code in loadedProvinces.value) return@collect
                    loadedProvinces.update { it + code }
                    // Lỗi (mất mạng) thì bỏ khỏi tập để lần sau dừng lại ở tỉnh này còn tải lại
                    posts.refreshRegionPosts(RegionLevel.PROVINCE.name, code, MAP_REGION_LIMIT)
                        .onFailure { loadedProvinces.update { it - code } }
                }
        }
    }

    private fun refreshPosts(force: Boolean = true) {
        // Danh mục địa danh lỗi (mất mạng) thì vẫn còn địa danh suy ra từ bài đã tải
        viewModelScope.launch { landmarks.refresh(force) }
        viewModelScope.launch {
            posts.refreshFeeds(force).onSuccess {
                _uiState.update { it.copy(errorMessage = null) }
                recalculateMapData(isLoading = false)
            }.onFailure { error ->
                _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
            }
        }
    }

    fun onAction(action: MapAction) {
        when (action) {
            is MapAction.OnCameraChanged -> {
                // Camera thật đã dừng (kể cả sau khi tự đóng khung một cụm): bỏ yêu cầu đóng khung
                _uiState.update { it.copy(camera = action.camera, cameraFit = null) }
                recalculateMapData()
            }

            is MapAction.OnAudienceFilterChange -> {
                // Đổi nhóm đối tượng thì bỏ chọn bạn cụ thể
                _uiState.update {
                    if (it.audienceFilter == action.filter) it
                    else it.copy(audienceFilter = action.filter, selectedFriendId = null)
                }
                recalculateMapData()
            }

            is MapAction.OnFriendFilterChange -> {
                _uiState.update {
                    it.copy(
                        audienceFilter = MapAudienceFilter.FRIENDS,
                        selectedFriendId = action.friendId?.takeIf { id -> id in friendIds }
                    )
                }
                recalculateMapData()
            }

            is MapAction.OnMyLocationClick -> {
                viewModelScope.launch {
                    // Chưa cấp quyền / tắt định vị thì giữ nguyên bản đồ
                    val here = location.currentLocation().getOrNull() ?: return@launch
                    _uiState.update {
                        it.copy(
                            myLocation = here,
                            camera = MapCameraState(centerLat = here.lat, centerLng = here.lng, zoom = 13f),
                            cameraFit = null
                        )
                    }
                    recalculateMapData()
                }
            }

            is MapAction.OnBubbleClick -> handleBubbleClick(action.bubble)

            is MapAction.OnLandmarkClick -> {
                viewModelScope.launch {
                    _effect.send(MapEffect.NavigateToLandmark(action.landmark.id))
                }
            }

            is MapAction.OnDismissSheet -> {
                _uiState.update { it.copy(selectedRegionPreview = null) }
            }

            is MapAction.OnOpenRegionAlbumClick -> {
                val state = _uiState.value
                _uiState.update { it.copy(selectedRegionPreview = null) }
                viewModelScope.launch {
                    // Album giữ bộ lọc của bản đồ: đang xem ảnh của riêng B thì album cũng chỉ có ảnh của B
                    _effect.send(
                        MapEffect.NavigateToRegionAlbum(
                            level = action.level,
                            code = action.code,
                            filter = state.audienceFilter.takeIf { it != MapAudienceFilter.ALL }?.name,
                            friendId = state.selectedFriendId.takeIf { state.audienceFilter == MapAudienceFilter.FRIENDS }
                        )
                    )
                }
            }

            MapAction.OnScreenResumed -> refreshPosts(force = false)

            is MapAction.OnRetry -> {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                refreshPosts()
            }

            MapAction.OnAddLandmarkClick -> _uiState.update { it.copy(isAddLandmarkOpen = true) }

            MapAction.OnDismissAddLandmark -> _uiState.update { it.copy(isAddLandmarkOpen = false) }

            is MapAction.OnLandmarkAdded -> {
                _uiState.update { it.copy(isAddLandmarkOpen = false) }
                viewModelScope.launch { _effect.send(MapEffect.NavigateToLandmark(action.landmarkId)) }
            }
        }
    }

    private fun handleBubbleClick(bubble: MapBubble) {
        val currentZoom = _uiState.value.camera.zoom
        when (bubble.type) {
            MapBubbleType.PROVINCE -> {
                if (currentZoom < 8f) {
                    // Phóng vào cụm tỉnh: không nhỏ hơn 8 (bong bóng tỉnh gom lại), không lớn hơn 9 như trước
                    zoomIntoCluster(bubble, level = "PROVINCE", minZoom = 8f, maxZoom = 9f)
                } else {
                    openRegionPreview(level = "PROVINCE", bubble = bubble)
                }
            }

            // "Khắp <tỉnh>": phóng to thì bong bóng ẩn (từ PROVINCE_WIDE_MAX_ZOOM), nên mở album tỉnh luôn
            MapBubbleType.PROVINCE_WIDE -> openRegionPreview(level = "PROVINCE", bubble = bubble)

            MapBubbleType.WARD -> {
                if (currentZoom < 10.5f) {
                    zoomIntoCluster(bubble, level = "WARD", minZoom = 10.5f, maxZoom = 11.2f)
                } else {
                    openRegionPreview(level = "WARD", bubble = bubble)
                }
            }

            MapBubbleType.PLACE -> {

                val postId = findPostIdForPlaceBubble(bubble) ?: return
                viewModelScope.launch {
                    _effect.send(MapEffect.NavigateToPostDetail(postId))
                }
            }

            MapBubbleType.LANDMARK -> {
                val landmarkId = bubble.code ?: bubble.id
                viewModelScope.launch {
                    _effect.send(MapEffect.NavigateToLandmark(landmarkId))
                }
            }
        }
    }

    /**
     * Chạm một cụm khi còn xa: bay tới tâm cụm ở [maxZoom] như trước, kèm khung các bong bóng sẽ hiện sau khi phóng
     * (bong bóng của vùng + địa danh có ảnh trong vùng) để bản đồ lùi zoom / dời tâm cho mọi bong bóng nằm ngoài
     * các nút nổi và không sát mép (LK-07).
     */
    private fun zoomIntoCluster(bubble: MapBubble, level: String, minZoom: Float, maxZoom: Float) {
        val code = bubble.code ?: bubble.id
        val inRegion = filterPostsForRegion(level = level, code = code)
        val bubblePoints = mapBubblesFromPosts(inRegion, maxZoom, friendIds) { provinceCode ->
            ProvinceCatalog.findByCode(provinceCode)?.let { it.lat to it.lng }
        }.map { it.lat to it.lng }
        val landmarkPoints = landmarksForMap(cachedLandmarks, inRegion, posts.now())
            .filter { it.postCount > 0 }
            .map { it.lat to it.lng }
        _uiState.update {
            it.copy(
                camera = MapCameraState(centerLat = bubble.lat, centerLng = bubble.lng, zoom = maxZoom),
                cameraFit = clusterCameraFit(bubblePoints + landmarkPoints, minZoom = minZoom, maxZoom = maxZoom)
            )
        }
        recalculateMapData()
    }

    private fun openRegionPreview(level: String, bubble: MapBubble) {
        val code = bubble.code ?: bubble.id
        val matchingPosts = filterPostsForRegion(level = level, code = code)
        val photoUrls = matchingPosts.map { it.imageUrl }
            .ifEmpty { listOfNotNull(bubble.coverImageUrl) }
            .take(4)

        val preview = RegionSheetPreview(
            level = level,
            code = code,
            regionName = bubble.label.removePrefix("Khắp ").trim(),
            photoUrls = photoUrls,
            postCount = bubble.postCount,
            // ĐÃ ĐẾN = chính mình có bài ở vùng này (như Hồ sơ), không phải "vùng có ảnh của ai đó" (LK-38)
            visited = hasVisitedRegion(cachedPosts, auth.currentUser.value?.id, level, code)
        )
        _uiState.update { it.copy(selectedRegionPreview = preview) }
    }

    private fun filterPostsForRegion(level: String, code: String): List<Post> {

        val validPosts = filteredPosts()
        return validPosts.filter { post ->
            if (level == "PROVINCE") {
                post.location.provinceCode == code
            } else {
                post.location.wardCode == code
            }
        }
    }

    private fun findPostIdForPlaceBubble(bubble: MapBubble): String? {
        val validPosts = filteredPosts()
        validPosts.firstOrNull { it.id == bubble.code || it.id == bubble.id }?.let { return it.id }
        validPosts.firstOrNull {
            it.location.placeName?.equals(bubble.label, ignoreCase = true) == true
        }?.let { return it.id }
        return null
    }

    private fun recalculateMapData(isLoading: Boolean = _uiState.value.isLoading) {
        val state = _uiState.value
        val zoom = state.camera.zoom

        val countablePosts = filteredPosts()
        // Không vẽ lại địa danh ẩn thành bong bóng địa điểm ở mức zoom đường phố.
        val activeIds = cachedLandmarks.mapTo(HashSet()) { it.id }
        val bubblePosts = if (zoom < 13f) countablePosts else countablePosts.filter {
            it.location.landmarkId == null || it.location.landmarkId in activeIds
        }
        val filteredBubbles = mapBubblesFromPosts(bubblePosts, zoom, friendIds) { code ->
            ProvinceCatalog.findByCode(code)?.let { it.lat to it.lng }
        }
        val countedLandmarks = landmarksForMap(cachedLandmarks, countablePosts, posts.now())
            .filter { state.audienceFilter != MapAudienceFilter.FRIENDS || it.postCount > 0 }

        val latSpan = 12.0 / Math.pow(2.0, (zoom - 5f).toDouble())
        val lngSpan = 10.0 / Math.pow(2.0, (zoom - 5f).toDouble())

        val bubblesInViewport = filteredBubbles.any { b ->
            abs(b.lat - state.camera.centerLat) <= latSpan &&
                abs(b.lng - state.camera.centerLng) <= lngSpan
        }
        val landmarksInViewport = zoom >= 8f && countedLandmarks.any { lm ->
            abs(lm.lat - state.camera.centerLat) <= latSpan &&
                abs(lm.lng - state.camera.centerLng) <= lngSpan
        }

        _uiState.update {
            it.copy(
                isLoading = isLoading,
                visibleBubbles = filteredBubbles,
                landmarks = countedLandmarks,
                isViewportEmpty = !isLoading && (!bubblesInViewport && !landmarksInViewport)
            )
        }
    }

    private fun filteredPosts(): List<Post> {
        val state = _uiState.value
        return cachedPosts.filter { post -> matchesAudienceFilter(post, state.audienceFilter, state.selectedFriendId) }
    }

    private fun matchesAudienceFilter(post: Post, filter: MapAudienceFilter, friendId: String?): Boolean {
        return when (filter) {
            MapAudienceFilter.ALL -> true
            // Vòng bạn bè gồm cả ảnh của chính mình (khớp bộ lọc của Album vùng)
            MapAudienceFilter.FRIENDS ->
                (post.author.id in friendIds || post.author.id == auth.currentUser.value?.id) &&
                    (friendId == null || post.author.id == friendId)
            MapAudienceFilter.PUBLIC -> post.audience == Audience.PUBLIC &&
                (post.publicVisibleAt == null || !post.publicVisibleAt.isAfter(posts.now()))
        }
    }
}

fun NavGraphBuilder.mapScreen(navController: NavController) {
    composable<Route.Map> {
        val wc = LokapTheme.windowClass
        // Expanded: album mở ở khung phải (NavHost lồng); lựa chọn chỉ đọc từ back stack lồng
        val paneNav = rememberNavController()
        val paneEntry by paneNav.currentBackStackEntryAsState()
        val albumKey = if (wc.isExpanded) {
            paneEntry
                ?.takeIf { entry -> entry.destination.hasRoute<Route.RegionAlbum>() }
                ?.toRoute<Route.RegionAlbum>()
                ?.let(::albumPaneKey)
        } else {
            null
        }
        // Rời Expanded khi đang mở album: album mở toàn màn bằng NavController ngoài
        PaneHandoffEffect(expanded = wc.isExpanded, paneNav = paneNav, selectedKey = albumKey) { key ->
            navController.navigateSingleTop(albumFromPaneKey(key))
        }

        Row(modifier = Modifier.fillMaxSize()) {
            // Bản đồ luôn là con đầu, không nằm trong if: đổi lớp cửa sổ không dựng lại MapView
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // Album mở bên phải: bản đồ không chạm mép phải, bỏ inset bên đó (thanh điều hướng khi máy ngang)
                    .then(
                        if (albumKey != null) {
                            Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                        } else {
                            Modifier
                        }
                    )
            ) {
                // Nút "Nơi cũ" (Đợt 4b) mở màn Thành phố qua CompositionLocal
                ProvideCityNavigator(navController) { MapRoute(
                    onNavigateToRegionAlbum = { album ->
                        if (wc.isExpanded) {
                            // Đang mở đúng album này (cùng bộ lọc) thì giữ nguyên, không dựng lại
                            if (albumPaneKey(album) != albumKey) {
                                paneNav.openInPane(album)
                            }
                        } else {
                            navController.navigateSingleTop(album)
                        }
                    },
                    onNavigateToLandmark = { landmarkId ->
                        navController.navigateSingleTop(Route.Landmark(id = landmarkId))
                    },
                    onNavigateToPostDetail = { postId ->
                        navController.navigateSingleTop(Route.PostDetail(id = postId))
                    },
                    onNavigateToTab = { tab ->
                        when (tab) {
                            MainTab.FEED -> navController.navigateToTab(Route.Feed)
                            MainTab.MAP -> Unit
                            MainTab.CAMERA -> navController.navigateToTab(Route.Camera)
                            MainTab.INBOX -> navController.navigateToTab(Route.Inbox)
                            MainTab.PROFILE -> navController.navigateToTab(Route.Profile())
                        }
                    },
                    mapUnderStatusBar = albumKey == null
                ) }
            }

            if (wc.isExpanded) {
                // Bề rộng đổi 0 ↔ 400dp một lần, không animate: MapView không đo lại từng khung hình
                Row(
                    modifier = Modifier
                        .width(if (albumKey != null) DetailPaneWidth else 0.dp)
                        .fillMaxHeight()
                        .clipToBounds()
                ) {
                    VerticalDivider(color = LokapTheme.colors.outline)
                    // Thoát = None: khung về 0 là album biến mất ngay. Back hệ thống do NavHost này bắt khi còn album
                    NavHost(
                        navController = paneNav,
                        startDestination = Route.PaneEmpty,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        enterTransition = { fadeIn(tween(200)) },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { fadeIn(tween(200)) },
                        popExitTransition = { ExitTransition.None },
                        predictivePopEnterTransition = { EnterTransition.None },
                        predictivePopExitTransition = { ExitTransition.None }
                    ) {
                        composable<Route.PaneEmpty> { }
                        composable<Route.RegionAlbum> {
                            RegionAlbumRoute(
                                onBackClick = { paneNav.popBackStack() },
                                onNavigateToPostDetail = { postId ->
                                    navController.navigateSingleTop(Route.PostDetail(id = postId))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Khoá album trong khung phải: "level|code|filter|friendId". */
private fun albumPaneKey(album: Route.RegionAlbum): String =
    listOf(album.level, album.code, album.filter.orEmpty(), album.friendId.orEmpty()).joinToString("|")

private fun albumFromPaneKey(key: String): Route.RegionAlbum {
    val parts = key.split('|', limit = 4)
    return Route.RegionAlbum(
        level = parts[0],
        code = parts.getOrElse(1) { "" },
        filter = parts.getOrNull(2)?.ifEmpty { null },
        friendId = parts.getOrNull(3)?.ifEmpty { null }
    )
}

@Composable
fun MapRoute(
    onNavigateToRegionAlbum: (album: Route.RegionAlbum) -> Unit,
    onNavigateToLandmark: (landmarkId: String) -> Unit,
    onNavigateToPostDetail: (postId: String) -> Unit,
    onNavigateToTab: (MainTab) -> Unit = {},
    /** false khi khung album (nền sáng) mở cạnh bản đồ ở màn rộng: thanh trạng thái không chỉ nằm trên bản đồ. */
    mapUnderStatusBar: Boolean = true,
    viewModel: MapViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Luôn gọi callback mới nhất: đổi lớp cửa sổ mà không dựng lại Activity thì album vẫn mở đúng chỗ
    val navigateToRegionAlbum by rememberUpdatedState(onNavigateToRegionAlbum)
    val navigateToLandmark by rememberUpdatedState(onNavigateToLandmark)
    val navigateToPostDetail by rememberUpdatedState(onNavigateToPostDetail)

    LifecycleResumeEffect(viewModel) {
        viewModel.onAction(MapAction.OnScreenResumed)
        onPauseOrDispose { }
    }

    LaunchedEffect(viewModel) {
        viewModel.effect.collect { effect ->
            when (effect) {
                is MapEffect.NavigateToRegionAlbum -> navigateToRegionAlbum(
                    Route.RegionAlbum(effect.level, effect.code, effect.filter, effect.friendId)
                )
                is MapEffect.NavigateToLandmark -> navigateToLandmark(effect.landmarkId)
                is MapEffect.NavigateToPostDetail -> navigateToPostDetail(effect.postId)
            }
        }
    }

    // Nền bản đồ (style tối) nằm dưới thanh trạng thái: icon giờ, sóng, pin phải sáng cả ở giao diện sáng (LK-06).
    // Đang tải / lỗi thì dưới thanh trạng thái là màu nền app nên giữ icon theo giao diện. Rời màn thì tự trả lại.
    DarkContentUnderStatusBar(
        enabled = mapUnderStatusBar && mapHasDarkBackground && !uiState.isLoading && uiState.errorMessage == null
    )

    MapScreen(
        uiState = uiState,
        onAction = viewModel::onAction,
        onNavigateToTab = onNavigateToTab
    )
}

private const val ALL_FRIENDS_LABEL = "Tất cả bạn bè"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    uiState: MapUiState,
    onAction: (MapAction) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToTab: (MainTab) -> Unit = {}
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    var headerHeightPx by remember { mutableIntStateOf(0) }
    // Đáy bản đồ bị thanh tab của app (0 khi có rail) + thanh điều hướng hệ thống che:
    // tâm bản đồ nằm giữa phần còn thấy
    val bottomBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
        LocalTabBarSpace.current
    // Cụm nút cạnh phải không lọt xuống dưới thanh tab
    val controlsBottomReservePx = with(density) { (bottomBarHeight + 8.dp).roundToPx() }
    // Tai thỏ / thanh hệ thống ở hai cạnh (máy ngang): cụm nút nổi cũng đệm phần này
    val layoutDirection = LocalLayoutDirection.current
    val sideInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

    // Tâm hai nút kéo trong toạ độ của Box gốc: vòng lựa chọn vẽ quanh các điểm này
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rootHeightPx by remember { mutableIntStateOf(0) }
    var audienceAnchor by remember { mutableStateOf<Offset?>(null) }
    var friendAnchor by remember { mutableStateOf<Offset?>(null) }
    fun centerInRoot(coords: LayoutCoordinates): Offset? {
        val root = rootCoords ?: return null
        if (!root.isAttached || !coords.isAttached) return null
        return root.localPositionOf(coords, Offset(coords.size.width / 2f, coords.size.height / 2f))
    }

    // Vòng đang mở; giữ lại sau khi thả tay để chạy hiệu ứng thu vào
    var ringPicker by remember { mutableStateOf(MapPicker.AUDIENCE) }
    var ringOpen by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableStateOf<Int?>(null) }
    // Chạm nhanh để đổi lựa chọn: tên lựa chọn mới hiện cạnh nút một lúc
    var hint by remember { mutableStateOf<Pair<MapPicker, String>?>(null) }
    var hintTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(hintTick) {
        if (hint != null) {
            delay(1200)
            hint = null
        }
    }

    val audienceOptions = remember {
        MapAudienceFilter.entries.map { MapPickerOption(label = it.label, icon = it.icon) }
    }
    val friendOptions = remember(uiState.friends) {
        listOf(MapPickerOption(label = ALL_FRIENDS_LABEL, icon = Icons.Rounded.Groups)) +
            uiState.friends.map { MapPickerOption(label = it.displayName, user = it) }
    }
    val audienceIndex = uiState.audienceFilter.ordinal
    val selectedFriend = uiState.friends.firstOrNull { it.id == uiState.selectedFriendId }
    val friendIndex = selectedFriend?.let { uiState.friends.indexOf(it) + 1 } ?: 0
    val showFriendPicker = uiState.audienceFilter == MapAudienceFilter.FRIENDS && uiState.friends.isNotEmpty()

    // Vòng không đè lên logo (chừa chỗ cho nhãn) và không lọt xuống dưới thanh tab
    val ringItemPx = with(density) { MapPickerRing.ItemSize.toPx() }
    val firstRadiusPx = with(density) { MapPickerRing.FirstRadius.toPx() }
    val ringGapPx = with(density) { MapPickerRing.RingGap.toPx() }
    val itemSpacingPx = with(density) { MapPickerRing.ItemSpacing.toPx() }
    val activationPx = with(density) { MapPickerRing.ActivationRadius.toPx() }
    // Chữ lớn thì nhãn trên vòng cao hơn: chừa thêm 22dp cho mỗi 1.0 cỡ chữ vượt mức thường
    val labelSpacePx = with(density) {
        MapPickerRing.LabelSpace.toPx() + (fontScale - 1f).coerceAtLeast(0f) * 22.dp.toPx()
    }
    val topLimitPx = headerHeightPx + labelSpacePx + ringItemPx * 0.65f
    val bottomLimitPx = rootHeightPx - with(density) { (bottomBarHeight + 8.dp).toPx() } - ringItemPx * 0.65f
    val ringEdgePx = with(density) { 12.dp.toPx() }
    val tightRingPx = with(density) { 56.dp.toPx() }
    fun ringPositions(count: Int, anchor: Offset?): List<Offset> =
        if (anchor == null) emptyList()
        else MapPickerRing.layout(
            count = count,
            firstRadiusPx = firstRadiusPx,
            ringGapPx = ringGapPx,
            spacingPx = itemSpacingPx,
            maxUpPx = anchor.y - topLimitPx,
            maxDownPx = bottomLimitPx - anchor.y,
            // Máy hẹp: không ra mép trái; hết chỗ thì xếp sát hơn, vẫn thiếu thì chỉ hiện N lựa chọn đầu
            maxLeftPx = anchor.x - ringEdgePx - ringItemPx / 2,
            tightSpacingPx = tightRingPx,
            tightGapPx = tightRingPx
        )
    val audiencePositions = remember(audienceAnchor, topLimitPx, bottomLimitPx, density) {
        ringPositions(audienceOptions.size, audienceAnchor)
    }
    val friendPositions = remember(friendOptions.size, friendAnchor, topLimitPx, bottomLimitPx, density) {
        ringPositions(friendOptions.size, friendAnchor)
    }
    // Hết chỗ trên vòng: ô cuối là "+N", thả tay ở đó mở danh sách đủ mọi người bạn
    val friendRingOptions = remember(friendOptions, friendPositions.size) {
        ringOptionsWithMore(friendOptions, friendPositions.size)
    }
    val friendMoreIndex = friendRingOptions.indexOfFirst { it.moreCount > 0 }
    // Người đang chọn nằm trong phần bị ẩn thì tô ô "+N"
    val friendRingSelected = if (friendMoreIndex in 0..friendIndex) friendMoreIndex else friendIndex
    var friendListOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showFriendPicker) { if (!showFriendPicker) friendListOpen = false }

    fun openRing(picker: MapPicker) {
        ringPicker = picker
        hoveredIndex = null
        hint = null
        ringOpen = true
    }

    fun dragRing(finger: Offset, positions: List<Offset>) {
        val index = MapPickerRing.indexAt(finger, positions, activationPx, hitRadiusPx = itemSpacingPx * 0.75f)
        if (index != hoveredIndex) {
            hoveredIndex = index
            if (index != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Thả tay ngoài các lựa chọn thì giữ nguyên lựa chọn cũ
    fun releaseRing(pick: (Int) -> Unit) {
        hoveredIndex?.let(pick)
        hoveredIndex = null
        ringOpen = false
    }

    fun pickAudience(index: Int) =
        onAction(MapAction.OnAudienceFilterChange(MapAudienceFilter.entries[index]))

    fun pickFriend(index: Int) =
        onAction(MapAction.OnFriendFilterChange(uiState.friends.getOrNull(index - 1)?.id))

    // Đang kéo một nút: ẩn các nút còn lại để vòng có chỗ (giống Camera)
    val locationAlpha by animateFloatAsState(if (ringOpen) 0f else 1f, tween(160), label = "map_location_alpha")
    val audienceAlpha by animateFloatAsState(
        if (ringOpen && ringPicker != MapPicker.AUDIENCE) 0f else 1f, tween(160), label = "map_audience_alpha"
    )
    val friendAlpha by animateFloatAsState(
        if (ringOpen && ringPicker != MapPicker.FRIEND) 0f else 1f, tween(160), label = "map_friend_alpha"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .onGloballyPositioned {
                rootCoords = it
                rootHeightPx = it.size.height
            }
    ) {
        when {
            uiState.errorMessage != null -> {
                ErrorState(
                    message = uiState.errorMessage,
                    onRetry = { onAction(MapAction.OnRetry) },
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                        .padding(spacing.lg)
                )
            }

            uiState.isLoading -> {
                MapLoadingSkeleton(
                    modifier = Modifier.fillMaxSize()
                )
            }

            else -> {
                LokapMap(
                    bubbles = uiState.visibleBubbles,
                    landmarks = uiState.landmarks,
                    myLocation = uiState.myLocation,
                    camera = uiState.camera,
                    onCameraChange = { onAction(MapAction.OnCameraChanged(it)) },
                    onBubbleClick = { onAction(MapAction.OnBubbleClick(it)) },
                    onLandmarkClick = { onAction(MapAction.OnLandmarkClick(it)) },
                    modifier = Modifier.fillMaxSize(),
                    topInset = with(density) { headerHeightPx.toDp() },
                    bottomInset = bottomBarHeight,
                    // Tự đóng khung một cụm: chừa tai thỏ hai bên và cụm nút nổi bên phải (LK-07)
                    cameraFit = uiState.cameraFit,
                    leftInset = with(density) { sideInsets.getLeft(this, layoutDirection).toDp() },
                    rightInset = with(density) { sideInsets.getRight(this, layoutDirection).toDp() } +
                        spacing.lg + MapPickerRing.ButtonSize
                )
            }
        }

        // Góc trên bên trái chỉ còn logo. Chỉ đệm cạnh trên + hai bên (gồm tai thỏ): đệm cả cạnh dưới thì cộng cả
        // chiều cao thanh điều hướng vào header nên tâm bản đồ bị đẩy xuống.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { headerHeightPx = it.height }
                .windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.22f)),
                    shadowElevation = 4.dp
                ) {
                    LokapLogo(
                        size = 30.dp,
                        showText = true,
                        modifier = Modifier.padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)
                    )
                }
                if (uiState.errorMessage == null) {
                    MapControlButton(onClick = { onAction(MapAction.OnAddLandmarkClick) }) {
                        Icon(
                            imageVector = Icons.Rounded.AddLocationAlt,
                            contentDescription = "Thêm địa danh",
                            tint = colors.accentYellowStrong,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (uiState.isOffline) {
                OfflineBanner(modifier = Modifier.fillMaxWidth())
            }
        }

        AnimatedVisibility(
            visible = !uiState.isLoading && uiState.errorMessage == null && uiState.isViewportEmpty,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(bottom = LocalTabBarSpace.current + 8.dp)
        ) {
            GlassChip(
                label = "Chưa có bài ở khu vực này",
                leadingIcon = Icons.Default.Refresh,
                selected = false,
                onClick = { onAction(MapAction.OnMyLocationClick) }
            )
        }

        if (uiState.errorMessage == null) {
            MapPickerScrim(open = ringOpen)

            // Cạnh phải, ở khoảng 2/3 chiều cao màn hình: về vị trí của tôi · lọc đối tượng ·
            // lọc bạn bè (chỉ khi đang lọc Bạn bè)
            Column(
                modifier = Modifier
                    .placeAtTwoThirdsEnd(
                        bottomReservePx = controlsBottomReservePx,
                        topReservePx = headerHeightPx
                    )
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))
                    .padding(end = spacing.lg),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(MapControlGap)
            ) {
                MapControlButton(
                    onClick = { onAction(MapAction.OnMyLocationClick) },
                    modifier = Modifier.graphicsLayer { alpha = locationAlpha }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Về vị trí của tôi",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Đợt 4b: danh sách "Nơi cũ" (feature/city)
                CityGhostPlacesButton(modifier = Modifier.graphicsLayer { alpha = locationAlpha })

                MapPickerRow(hint = hint?.takeIf { it.first == MapPicker.AUDIENCE }?.second) {
                    val filtered = uiState.audienceFilter != MapAudienceFilter.ALL
                    MapPickerButton(
                        contentDescription = "Lọc ảnh trên bản đồ",
                        stateDescription = uiState.audienceFilter.label,
                        highlighted = filtered,
                        onTap = {
                            val next = (audienceIndex + 1) % audienceOptions.size
                            pickAudience(next)
                            hint = MapPicker.AUDIENCE to audienceOptions[next].label
                            hintTick++
                        },
                        onOpen = { openRing(MapPicker.AUDIENCE) },
                        onDrag = { dragRing(it, audiencePositions) },
                        onRelease = { releaseRing { index -> pickAudience(index) } },
                        modifier = Modifier
                            .onGloballyPositioned { audienceAnchor = centerInRoot(it) }
                            .graphicsLayer { alpha = audienceAlpha }
                    ) {
                        Icon(
                            imageVector = uiState.audienceFilter.icon,
                            contentDescription = null,
                            tint = if (filtered) colors.primaryText else colors.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Luôn giữ chỗ cho nút thứ ba để hai nút trên không xê dịch khi nút này hiện / ẩn
                MapPickerRow(hint = hint?.takeIf { it.first == MapPicker.FRIEND }?.second) {
                    Box(modifier = Modifier.size(MapPickerRing.ButtonSize)) {
                        // Gọi bản không phạm vi: bên ngoài còn ColumnScope nên phải ghi rõ
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showFriendPicker,
                            enter = fadeIn() + scaleIn(initialScale = 0.6f),
                            exit = fadeOut() + scaleOut(targetScale = 0.6f)
                        ) {
                            MapPickerButton(
                                contentDescription = "Chọn bạn bè",
                                stateDescription = selectedFriend?.displayName ?: ALL_FRIENDS_LABEL,
                                highlighted = selectedFriend != null,
                                onTap = {
                                    val next = (friendIndex + 1) % friendOptions.size
                                    pickFriend(next)
                                    hint = MapPicker.FRIEND to friendOptions[next].label
                                    hintTick++
                                },
                                onOpen = { openRing(MapPicker.FRIEND) },
                                onDrag = { dragRing(it, friendPositions) },
                                onRelease = {
                                    releaseRing { index ->
                                        if (index == friendMoreIndex) friendListOpen = true else pickFriend(index)
                                    }
                                },
                                modifier = Modifier
                                    .onGloballyPositioned { friendAnchor = centerInRoot(it) }
                                    .graphicsLayer { alpha = friendAlpha }
                            ) {
                                if (selectedFriend != null) {
                                    AvatarRing(
                                        avatarUrl = selectedFriend.avatarUrl,
                                        displayName = selectedFriend.displayName,
                                        size = 44.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Groups,
                                        contentDescription = null,
                                        tint = colors.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val isAudienceRing = ringPicker == MapPicker.AUDIENCE
            MapPickerRingOverlay(
                open = ringOpen,
                anchor = if (isAudienceRing) audienceAnchor else friendAnchor,
                positions = if (isAudienceRing) audiencePositions else friendPositions,
                options = if (isAudienceRing) audienceOptions else friendRingOptions,
                selectedIndex = if (isAudienceRing) audienceIndex else friendRingSelected,
                hoveredIndex = hoveredIndex
            )
        }

        if (uiState.isAddLandmarkOpen) {
            AddLandmarkSheet(
                onDismiss = { onAction(MapAction.OnDismissAddLandmark) },
                onOpenLandmark = { onAction(MapAction.OnLandmarkAdded(it)) }
            )
        }

        val regionPreview = uiState.selectedRegionPreview
        if (regionPreview != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { onAction(MapAction.OnDismissSheet) },
                sheetState = sheetState,
                containerColor = colors.surfaceHigh,
                contentColor = colors.textPrimary,
                shape = shapes.sheet
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Máy ngang / chữ lớn: thẻ vùng + nút cao hơn sheet thì cuộn được
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = spacing.lg)
                        .padding(bottom = spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(spacing.md)
                ) {
                    RegionCard(
                        code = regionPreview.code,
                        regionName = regionPreview.regionName,
                        photoUrls = regionPreview.photoUrls,
                        postCount = regionPreview.postCount,
                        visited = regionPreview.visited,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onAction(
                                MapAction.OnOpenRegionAlbumClick(
                                    level = regionPreview.level,
                                    code = regionPreview.code
                                )
                            )
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                    ) {
                        GhostButton(
                            text = "Đóng",
                            onClick = { onAction(MapAction.OnDismissSheet) },
                            modifier = Modifier.weight(1f)
                        )
                        PinkButton(
                            text = "Xem album",
                            onClick = {
                                onAction(
                                    MapAction.OnOpenRegionAlbumClick(
                                        level = regionPreview.level,
                                        code = regionPreview.code
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Danh sách đủ mọi người bạn khi vòng không đủ chỗ (ô "+N")
        if (friendListOpen && showFriendPicker) {
            ModalBottomSheet(
                onDismissRequest = { friendListOpen = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = colors.surfaceHigh,
                contentColor = colors.textPrimary,
                shape = shapes.sheet
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = spacing.xl)
                ) {
                    itemsIndexed(friendOptions, key = { index, option -> option.user?.id ?: "all_$index" }) { index, option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    pickFriend(index)
                                    friendListOpen = false
                                }
                                .padding(horizontal = spacing.lg, vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.md)
                        ) {
                            val user = option.user
                            if (user != null) {
                                AvatarRing(avatarUrl = user.avatarUrl, displayName = user.displayName, size = 36.dp)
                            } else {
                                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = option.icon ?: Icons.Rounded.Groups,
                                        contentDescription = null,
                                        tint = colors.primaryText,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (index == friendIndex) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Đang chọn",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLoadingSkeleton(modifier: Modifier = Modifier) {
    val spacing = LokapTheme.spacing
    val shapes = LokapTheme.shapes

    Box(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(spacing.lg)
    ) {
        ShimmerBox(
            modifier = Modifier
                .size(110.dp)
                .align(Alignment.Center),
            shape = shapes.pill
        )
        ShimmerBox(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 120.dp)
                .size(84.dp),
            shape = shapes.pill
        )
        ShimmerBox(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 96.dp)
                .size(92.dp),
            shape = shapes.pill
        )
    }
}

/**
 * Đặt cụm nút sát cạnh phải sao cho khoảng giữa nút vị trí và nút lọc nằm ở 2/3 chiều cao khung chứa.
 * Phần tử chiếm cả khung nhưng không nhận chạm (chỉ các nút bên trong nhận), nên bản đồ vẫn kéo được.
 * [bottomReservePx]: chỗ chừa ở đáy (thanh tab + thanh hệ thống); máy thấp thì cụm nút dồn lên trên.
 */
private fun Modifier.placeAtTwoThirdsEnd(bottomReservePx: Int, topReservePx: Int = 0): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val pairCenter = (MapPickerRing.ButtonSize + MapControlGap / 2).roundToPx()
    val maxY = (constraints.maxHeight - bottomReservePx - placeable.height).coerceAtLeast(0)
    // Màn thấp (ngang 320dp): không đủ chỗ thì ưu tiên không đè header (nút Thêm địa danh)
    val y = (constraints.maxHeight * 2 / 3 - pairCenter).coerceAtMost(maxY).coerceAtLeast(topReservePx)
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(constraints.maxWidth - placeable.width, y)
    }
}

private val MapControlGap = 12.dp

/** Một nút kéo + nhãn ngắn hiện bên trái nút sau khi chạm đổi lựa chọn. */
@Composable
private fun MapPickerRow(hint: String?, content: @Composable () -> Unit) {
    // Giữ chữ cũ trong lúc nhãn đang mờ dần
    val lastHint = remember { arrayOf("") }
    if (hint != null) lastHint[0] = hint
    Row(verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(
            visible = hint != null,
            enter = fadeIn() + slideInHorizontally { it / 3 },
            exit = fadeOut()
        ) {
            MapPickerHintPill(
                text = lastHint[0],
                modifier = Modifier
                    .padding(end = 10.dp)
                    .widthIn(max = 200.dp)
            )
        }
        content()
    }
}





@Preview(name = "Map - Vùng trống & Offline", showBackground = true)
@Composable
private fun MapScreenEmptyOfflinePreview() {
    LokapTheme {
        MapScreen(
            uiState = MapUiState(
                isLoading = false,
                isOffline = true,
                isViewportEmpty = true,
                visibleBubbles = emptyList()
            ),
            onAction = {}
        )
    }
}

/** Bản sao của preview trên ở các cỡ màn khó: 320dp, chữ lớn, ngang, tablet. */
@LokapAdaptivePreviews
@Composable
private fun MapScreenEmptyOfflineAdaptivePreview() {
    LokapTheme {
        MapScreen(
            uiState = MapUiState(
                isLoading = false,
                isOffline = true,
                isViewportEmpty = true,
                visibleBubbles = emptyList()
            ),
            onAction = {}
        )
    }
}

@Preview(name = "Map - Đang tải", showBackground = true)
@Composable
private fun MapScreenLoadingPreview() {
    LokapTheme {
        MapScreen(
            uiState = MapUiState(isLoading = true),
            onAction = {}
        )
    }
}

@Preview(name = "Map - Lỗi", showBackground = true)
@Composable
private fun MapScreenErrorPreview() {
    LokapTheme {
        MapScreen(
            uiState = MapUiState(
                isLoading = false,
                errorMessage = "Không tải được"
            ),
            onAction = {}
        )
    }
}
