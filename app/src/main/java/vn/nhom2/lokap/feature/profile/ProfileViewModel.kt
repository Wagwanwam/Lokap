package vn.nhom2.lokap.feature.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.landmarksForMap
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.MessagingRepository
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.MapBubble
import vn.nhom2.lokap.domain.model.MapBubbleType
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.ProfileNote
import vn.nhom2.lokap.domain.model.pickCover
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthStoreException
import vn.nhom2.lokap.domain.repository.ImageImporter
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.repository.isOffline
import vn.nhom2.lokap.feature.auth.AuthValidators
import vn.nhom2.lokap.feature.map.MapCameraState

/**
 * Hồ sơ: người dùng từ AuthRepository (mình) hoặc SocialRepository (người khác), bài qua PostRepository
 * (server đã lọc theo luật hiển thị), quan hệ bạn bè qua SocialRepository.graph.
 */
@HiltViewModel
class ProfileViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val auth: AuthRepository,
    private val messages: MessagingRepository,
    private val social: SocialRepository,
    private val posts: PostRepository,
    private val landmarks: LandmarkRepository,
    private val imageImporter: ImageImporter
) : ViewModel() {

    constructor(
        savedStateHandle: SavedStateHandle,
        auth: AuthRepository,
        messages: MessagingRepository,
        social: SocialRepository,
        posts: PostRepository,
        landmarks: LandmarkRepository
    ) : this(
        savedStateHandle = savedStateHandle,
        auth = auth,
        messages = messages,
        social = social,
        posts = posts,
        landmarks = landmarks,
        imageImporter = object : ImageImporter {
            override suspend fun importImage(uri: String): Result<String> =
                Result.failure(UnsupportedOperationException("Test stub"))
        }
    )

    private val routeUserId: String? = runCatching {
        savedStateHandle.toRoute<Route.Profile>().userId
    }.getOrElse {
        savedStateHandle.get<String?>("userId")
    }

    private val _uiState = MutableStateFlow(ProfileUiState(isLoading = true))
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ProfileEffect>(Channel.BUFFERED)
    val effects: Flow<ProfileEffect> = _effects.receiveAsFlow()

    private var loadJob: Job? = null

    private data class Photos(val items: List<Post>, val refresh: Result<Unit>?)

    // Hiện ngay ảnh đã có từ bảng tin. Khi tải xong, đọc lại Room trước khi kết luận hồ sơ trống:
    // refreshUserPosts có thể trả về trước khi Room phát thay đổi cho lượt quan sát ban đầu.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun profilePhotos(userId: String) = flow<Result<Unit>?> {
        emit(null)
        emit(posts.refreshUserPosts(userId))
    }.flatMapLatest { result ->
        posts.observeUserPosts(userId).map { Photos(it, result) }
    }

    private data class Snapshot(
        val photos: Photos,
        val graph: SocialGraph,
        val user: User?,
        val saved: List<Post>,
        val reposted: List<Post>
    )

    init {
        load()
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val me = auth.currentUser.value
            val targetId = routeUserId ?: me?.id
            if (targetId == null) {
                _uiState.update { it.copy(isLoading = false, errorMessage = "Bạn cần đăng nhập lại") }
                return@launch
            }
            val isMe = targetId == me?.id

            // Người khác: tải hồ sơ + số bạn một lần; lỗi mạng thì báo và cho Thử lại
            var otherUser: User? = null
            var otherFriendCount = 0
            if (!isMe) {
                val loaded = social.getUser(targetId)
                val error = loaded.exceptionOrNull()
                if (error != null) {
                    _uiState.update {
                        it.copy(isLoading = false, isOffline = error.isOffline, errorMessage = error.message)
                    }
                    return@launch
                }
                otherUser = loaded.getOrNull()
                if (otherUser == null) {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null, isUserNotFound = true, user = null) }
                    return@launch
                }
                otherFriendCount = social.getFriendCount(targetId).getOrDefault(0)
            }

            launch { landmarks.refresh(force = false) }
            val userFlow: Flow<User?> = if (isMe) auth.currentUser else flowOf(otherUser)
            combine(
                profilePhotos(targetId),
                social.graph,
                userFlow,
                // "Đã lưu" là danh sách riêng của chính mình: không nghe khi xem hồ sơ người khác
                if (isMe) posts.savedPosts else flowOf(emptyList()),
                // Ảnh đăng lại đến từ listener server: phát rỗng trước để hồ sơ hiện ngay, không chờ lần trả lời đầu
                posts.observeRepostedPosts(targetId).onStart { emit(emptyList()) }
            ) { photos, graph, user, saved, reposted ->
                Snapshot(photos, graph, user, saved, reposted)
            }.combine(landmarks.landmarks) { snap, active -> snap to active }.collect { (snap, active) ->
                val user = snap.user ?: return@collect // đã đăng xuất
                val provinces = ProvinceCatalog.allProvinces
                val provinceByCode = provinces.associateBy { it.code }

                val status = if (isMe) FriendStatus.NONE else snap.graph.statusOf(user.id)
                val userPosts = snap.photos.items
                val photoError = snap.photos.refresh?.exceptionOrNull()
                val photoStatus = when {
                    userPosts.isNotEmpty() -> ProfilePhotoStatus.READY
                    photoError != null -> ProfilePhotoStatus.ERROR
                    snap.photos.refresh == null || (!isMe && !snap.graph.isLoaded) -> ProfilePhotoStatus.LOADING
                    else -> ProfilePhotoStatus.READY
                }
                val showFootprints = isMe || status == FriendStatus.FRIENDS
                // Dấu chân: chỉ bài đã gửi, không tính bài gửi riêng; người lạ không thấy
                val published = if (showFootprints) userPosts.filter {
                    it.sendState == PostSendState.SENT && it.audience != Audience.DIRECT
                } else emptyList()
                val now = posts.now()
                val postsByProvince = published
                    .mapNotNull { post -> post.location.provinceCode?.let(provinceByCode::get)?.let { it to post } }
                    .groupBy({ it.first }, { it.second })

                val visitedProvinces = postsByProvince.map { (province, postsInProvince) ->
                    val cover = pickCover(postsInProvince, now)
                    VisitedProvinceUi(
                        code = province.code,
                        name = province.name,
                        postCount = postsInProvince.size,
                        photoUrls = (listOfNotNull(cover) + postsInProvince.filterNot { it.id == cover?.id })
                            .take(4).map { it.imageUrl },
                        lat = province.lat,
                        lng = province.lng
                    )
                }.sortedByDescending { it.postCount }

                val initialCamera = visitedProvinces.firstOrNull()?.let { first ->
                    MapCameraState(centerLat = first.lat, centerLng = first.lng, zoom = 6.2f)
                } ?: MapCameraState(centerLat = 16.047079, centerLng = 108.206230, zoom = 5.3f)

                _uiState.update { prev ->
                    prev.copy(
                        isLoading = false,
                        isOffline = photoError?.isOffline == true,
                        errorMessage = null,
                        isUserNotFound = false,
                        isMe = isMe,
                        user = user,
                        friendStatus = status,
                        showFootprints = showFootprints,
                        selectedTab = if ((!showFootprints && prev.selectedTab == ProfileTab.FOOTPRINTS) ||
                            (!isMe && prev.selectedTab == ProfileTab.SAVED)
                        ) ProfileTab.PHOTOS else prev.selectedTab,
                        visitedProvincesCount = visitedProvinces.size,
                        totalProvincesCount = provinces.size,
                        postCount = userPosts.size,
                        friendCount = if (isMe) snap.graph.friendCount else otherFriendCount,
                        isFriendLimitReached = snap.graph.friendCount >= social.maxFriends,
                        bio = user.bio,
                        photoStatus = photoStatus,
                        visiblePosts = userPosts,
                        savedPosts = snap.saved,
                        repostedPosts = snap.reposted,
                        visitedProvinces = visitedProvinces,
                        mapBubbles = visitedProvinces.map { province ->
                            MapBubble(
                                id = "profile_prov_${province.code}", type = MapBubbleType.PROVINCE,
                                code = province.code, label = province.name, lat = province.lat, lng = province.lng,
                                postCount = province.postCount, coverImageUrl = province.photoUrls.firstOrNull(),
                                hasFriendPosts = true
                            )
                        },
                        landmarks = landmarksForMap(active, published, now).filter { it.postCount > 0 },
                        mapCamera = if (prev.isLoading || prev.showFootprints != showFootprints) initialCamera else prev.mapCamera
                    )
                }
            }
        }
    }

    fun onAction(action: ProfileAction) {
        when (action) {
            ProfileAction.Retry -> {
                _uiState.update { it.copy(isLoading = true, errorMessage = null, isOffline = false) }
                load()
            }

            ProfileAction.NavigateBack -> {
                _effects.trySend(ProfileEffect.NavigateBack)
            }

            ProfileAction.OpenSettings -> {
                _effects.trySend(ProfileEffect.NavigateToSettings)
            }

            ProfileAction.OpenFriends -> {
                _effects.trySend(ProfileEffect.NavigateToFriends)
            }

            ProfileAction.OpenFootprints -> {
                _effects.trySend(ProfileEffect.NavigateToFootprints)
            }

            ProfileAction.OpenStamps -> {
                _effects.trySend(ProfileEffect.NavigateToStamps)
            }

            ProfileAction.OpenAddFriend -> {
                _effects.trySend(ProfileEffect.NavigateToAddFriend)
            }

            is ProfileAction.SelectTab -> {
                _uiState.update {
                    if ((action.tab == ProfileTab.FOOTPRINTS && !it.showFootprints) ||
                        (action.tab == ProfileTab.SAVED && !it.isMe)
                    ) it
                    else it.copy(selectedTab = action.tab)
                }
            }

            is ProfileAction.ClickPost -> {
                _effects.trySend(ProfileEffect.NavigateToPostDetail(action.postId))
            }

            is ProfileAction.ClickProvinceCard -> openProvince(action.provinceCode, moveCamera = true)

            is ProfileAction.ClickMapBubble -> action.bubble.code?.let { openProvince(it, moveCamera = false) }

            is ProfileAction.UpdateMapCamera -> {
                _uiState.update { it.copy(mapCamera = action.camera) }
            }

            ProfileAction.OpenEditProfileSheet -> {
                val user = _uiState.value.user
                _uiState.update {
                    it.copy(
                        isEditSheetOpen = true,
                        editDisplayNameInput = user?.displayName.orEmpty(),
                        editUsernameInput = user?.username.orEmpty(),
                        editBioInput = user?.bio.orEmpty(),
                        editAvatarPath = user?.avatarUrl,
                        editAvatarChanged = false,
                        isImportingAvatar = false,
                        editDisplayNameError = null,
                        editUsernameError = null
                    )
                }
            }

            ProfileAction.DismissEditProfileSheet -> {
                _uiState.update {
                    it.copy(
                        isEditSheetOpen = false,
                        editAvatarPath = null,
                        editAvatarChanged = false,
                        isImportingAvatar = false,
                        editDisplayNameError = null,
                        editUsernameError = null,
                        isSavingProfile = false
                    )
                }
            }

            is ProfileAction.ChangeEditDisplayName -> {
                val trimmed = action.value.trim()
                val error = validateDisplayName(trimmed)
                _uiState.update {
                    it.copy(
                        editDisplayNameInput = action.value,
                        editDisplayNameError = error
                    )
                }
            }

            is ProfileAction.ChangeEditUsername -> {
                // Cùng luật với màn Thiết lập hồ sơ: chữ thường, 3–20 ký tự a–z 0–9 . _
                val clean = action.value.trim().removePrefix("@").lowercase()
                _uiState.update {
                    it.copy(
                        editUsernameInput = clean,
                        editUsernameError = AuthValidators.validateUsernameFormat(clean)
                    )
                }
            }

            is ProfileAction.ChangeEditBio -> {
                // Cùng giới hạn với màn Thiết lập hồ sơ và ràng buộc bio.size() <= 60 trong rules:
                // đếm theo code point, không cắt đôi emoji như take(60)
                _uiState.update {
                    it.copy(editBioInput = AuthValidators.limitBio(action.value))
                }
            }

            is ProfileAction.PickEditAvatar -> {
                _uiState.update { it.copy(isImportingAvatar = true) }
                viewModelScope.launch {
                    imageImporter.importImage(action.uri).fold(
                        onSuccess = { localPath ->
                            _uiState.update {
                                it.copy(
                                    editAvatarPath = localPath,
                                    editAvatarChanged = true,
                                    isImportingAvatar = false
                                )
                            }
                        },
                        onFailure = { err ->
                            _uiState.update { it.copy(isImportingAvatar = false) }
                            _effects.trySend(ProfileEffect.ShowMessage(err.message ?: "Không đọc được ảnh này"))
                        }
                    )
                }
            }

            ProfileAction.RemoveEditAvatar -> {
                _uiState.update {
                    it.copy(
                        editAvatarPath = null,
                        editAvatarChanged = true
                    )
                }
            }

            ProfileAction.SaveEditProfile -> saveProfile()

            ProfileAction.OpenNoteSheet -> {
                val activeNote = _uiState.value.user?.note?.takeIf { it.isActive() }
                _uiState.update {
                    it.copy(
                        isNoteSheetOpen = true,
                        noteTextInput = activeNote?.text.orEmpty(),
                        noteTrackTitleInput = activeNote?.trackTitle.orEmpty(),
                        noteTrackArtistInput = activeNote?.trackArtist.orEmpty(),
                        noteMusicAppInput = activeNote?.musicApp,
                        isSavingNote = false
                    )
                }
            }

            ProfileAction.DismissNoteSheet -> {
                _uiState.update { it.copy(isNoteSheetOpen = false, isSavingNote = false) }
            }

            is ProfileAction.ChangeNoteText -> {
                _uiState.update { it.copy(noteTextInput = action.value.take(ProfileNote.MAX_TEXT_LENGTH)) }
            }

            is ProfileAction.ChangeNoteTrackTitle -> {
                _uiState.update {
                    it.copy(
                        noteTrackTitleInput = action.value.take(ProfileNote.MAX_TRACK_LENGTH),
                        noteMusicAppInput = it.noteMusicAppInput ?: "Nhập tay"
                    )
                }
            }

            is ProfileAction.ChangeNoteTrackArtist -> {
                _uiState.update { it.copy(noteTrackArtistInput = action.value.take(ProfileNote.MAX_TRACK_LENGTH)) }
            }

            is ProfileAction.ApplyDetectedTrack -> {
                _uiState.update {
                    it.copy(
                        noteTrackTitleInput = action.title.take(ProfileNote.MAX_TRACK_LENGTH),
                        noteTrackArtistInput = action.artist.orEmpty().take(ProfileNote.MAX_TRACK_LENGTH),
                        noteMusicAppInput = action.appName
                    )
                }
            }

            ProfileAction.ClearNoteMusic -> {
                _uiState.update {
                    it.copy(
                        noteTrackTitleInput = "",
                        noteTrackArtistInput = "",
                        noteMusicAppInput = null
                    )
                }
            }

            ProfileAction.SaveNote -> saveNote(clear = false)

            ProfileAction.DeleteNote -> saveNote(clear = true)

            is ProfileAction.PickCoverImage -> updateCoverFromUri(action.uri)

            ProfileAction.RemoveCoverImage -> clearCover()

            ProfileAction.SendFriendRequest -> withTarget(FriendStatus.NONE) { user ->
                social.sendFriendRequest(user.id).map { status ->
                    if (status == FriendStatus.FRIENDS) "Hai bạn đã trở thành bạn bè!" else "Đã gửi lời mời kết bạn"
                }
            }

            ProfileAction.CancelFriendRequest -> withTarget(FriendStatus.REQUEST_SENT) { user ->
                social.cancelFriendRequest(user.id).map { "Đã huỷ lời mời kết bạn" }
            }

            ProfileAction.AcceptFriendRequest -> withTarget(FriendStatus.REQUEST_RECEIVED) { user ->
                social.acceptFriendRequest(user.id).map { "Hai bạn đã trở thành bạn bè!" }
            }

            ProfileAction.DeclineFriendRequest -> withTarget(FriendStatus.REQUEST_RECEIVED) { user ->
                social.declineFriendRequest(user.id).map { "Đã từ chối lời mời" }
            }

            ProfileAction.Unfriend -> withTarget(FriendStatus.FRIENDS) { user ->
                social.unfriend(user.id).map { "Đã huỷ kết bạn với ${user.displayName}" }
            }

            ProfileAction.Unblock -> withTarget(FriendStatus.BLOCKED) { user ->
                social.unblock(user.id).map { "Đã bỏ chặn ${user.displayName}" }
            }

            ProfileAction.OpenBlockDialog -> _uiState.update { it.copy(isBlockDialogOpen = true) }

            ProfileAction.DismissBlockDialog -> _uiState.update { it.copy(isBlockDialogOpen = false) }

            // Chặn: xoá quan hệ bạn, rút tên khỏi viewerIds hai phía, bỏ bài của họ khỏi máy (SocialRepository)
            ProfileAction.ConfirmBlock -> {
                _uiState.update { it.copy(isBlockDialogOpen = false) }
                withTarget { user -> social.block(user.id).map { "Đã chặn ${user.displayName}" } }
            }

            ProfileAction.MessageUser -> {
                val targetUser = _uiState.value.user ?: return
                viewModelScope.launch { messages.openConversation(targetUser.id).fold(
                    onSuccess = { _effects.send(ProfileEffect.NavigateToChat(it)) },
                    onFailure = { _effects.send(ProfileEffect.ShowMessage(it.message ?: "Không mở được cuộc trò chuyện")) }) }
            }
        }
    }

    private fun openProvince(code: String, moveCamera: Boolean) {
        val state = _uiState.value
        val userId = state.user?.id ?: return
        if (!state.showFootprints) return
        val province = state.visitedProvinces.firstOrNull { it.code == code } ?: return
        if (moveCamera) {
            _uiState.update {
                it.copy(mapCamera = MapCameraState(centerLat = province.lat, centerLng = province.lng, zoom = 8.5f))
            }
        }
        _effects.trySend(ProfileEffect.NavigateToRegionAlbum(code, userId))
    }

    /** Thao tác bạn bè với người đang xem: thành công hay lỗi đều báo một câu; trạng thái mới tự về qua graph. */
    private fun withTarget(expected: FriendStatus? = null, block: suspend (User) -> Result<String>) {
        val state = _uiState.value
        val targetUser = state.user ?: return
        if (state.isMe || state.isUpdatingFriendship) return
        if (expected != null && social.graph.value.statusOf(targetUser.id) != expected) return
        _uiState.update { it.copy(isUpdatingFriendship = true) }
        viewModelScope.launch {
            try {
                block(targetUser).onFailure { _effects.trySend(ProfileEffect.ShowMessage(it.message ?: "Không thực hiện được")) }
            } finally {
                _uiState.update { it.copy(isUpdatingFriendship = false) }
            }
        }
    }

    private fun saveProfile() {
        val state = _uiState.value
        if (state.isSavingProfile) return
        val trimmedName = state.editDisplayNameInput.trim()
        val nameError = validateDisplayName(trimmedName)
        if (nameError != null) {
            _uiState.update { it.copy(editDisplayNameError = nameError) }
            return
        }
        val cleanUsername = state.editUsernameInput.trim().removePrefix("@").lowercase()
        val usernameError = AuthValidators.validateUsernameFormat(cleanUsername)
        if (usernameError != null) {
            _uiState.update { it.copy(editUsernameError = usernameError) }
            return
        }
        val bioError = AuthValidators.validateBio(state.editBioInput)
        if (bioError != null) {
            _effects.trySend(ProfileEffect.ShowMessage(bioError))
            return
        }
        _uiState.update { it.copy(isSavingProfile = true) }
        viewModelScope.launch {
            auth.updateProfile(
                displayName = trimmedName,
                username = cleanUsername,
                bio = state.editBioInput,
                avatarUrl = state.editAvatarPath,
                updateAvatar = state.editAvatarChanged
            ).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isEditSheetOpen = false,
                            isSavingProfile = false,
                            user = if (it.isMe) updated else it.user,
                            bio = updated.bio,
                            editAvatarPath = null,
                            editAvatarChanged = false,
                            editDisplayNameError = null,
                            editUsernameError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            editUsernameError = if (error is AuthStoreException.UsernameAlreadyTaken) error.message else it.editUsernameError
                        )
                    }
                    if (error !is AuthStoreException.UsernameAlreadyTaken) {
                        _effects.trySend(ProfileEffect.ShowMessage(error.message ?: "Không lưu được, thử lại sau"))
                    }
                }
            )
        }
    }

    private fun updateCoverFromUri(uri: String) {
        if (_uiState.value.isUpdatingCover) return
        _uiState.update { it.copy(isUpdatingCover = true) }
        viewModelScope.launch {
            imageImporter.importImage(uri).fold(
                onSuccess = { localPath ->
                    auth.updateCover(localPath).fold(
                        onSuccess = { updated ->
                            _uiState.update {
                                it.copy(
                                    isUpdatingCover = false,
                                    user = if (it.isMe) updated else it.user
                                )
                            }
                            _effects.trySend(ProfileEffect.ShowMessage("Đã cập nhật ảnh bìa"))
                        },
                        onFailure = { error ->
                            _uiState.update { it.copy(isUpdatingCover = false) }
                            _effects.trySend(ProfileEffect.ShowMessage(error.message ?: "Không cập nhật được ảnh bìa"))
                        }
                    )
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isUpdatingCover = false) }
                    _effects.trySend(ProfileEffect.ShowMessage(error.message ?: "Không đọc được ảnh đã chọn"))
                }
            )
        }
    }

    private fun clearCover() {
        if (_uiState.value.isUpdatingCover) return
        _uiState.update { it.copy(isUpdatingCover = true) }
        viewModelScope.launch {
            auth.updateCover(null).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isUpdatingCover = false,
                            user = if (it.isMe) updated else it.user
                        )
                    }
                    _effects.trySend(ProfileEffect.ShowMessage("Đã xoá ảnh bìa"))
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isUpdatingCover = false) }
                    _effects.trySend(ProfileEffect.ShowMessage(error.message ?: "Không xoá được ảnh bìa"))
                }
            )
        }
    }

    private fun saveNote(clear: Boolean) {
        val state = _uiState.value
        if (state.isSavingNote) return
        val noteToSave = if (clear) {
            null
        } else {
            val text = state.noteTextInput.trim()
            val title = state.noteTrackTitleInput.trim().takeIf { it.isNotEmpty() }
            val artist = state.noteTrackArtistInput.trim().takeIf { it.isNotEmpty() }
            if (text.isEmpty() && title == null) null
            else ProfileNote(
                text = text,
                trackTitle = title,
                trackArtist = artist,
                musicApp = if (title != null) state.noteMusicAppInput else null,
                updatedAtMillis = System.currentTimeMillis()
            )
        }
        _uiState.update { it.copy(isSavingNote = true) }
        viewModelScope.launch {
            auth.updateNote(noteToSave).fold(
                onSuccess = { updated ->
                    _uiState.update {
                        it.copy(
                            isNoteSheetOpen = false,
                            isSavingNote = false,
                            user = if (it.isMe) updated else it.user
                        )
                    }
                    _effects.trySend(
                        ProfileEffect.ShowMessage(
                            if (noteToSave == null) "Đã xoá ghi chú" else "Đã cập nhật ghi chú (hiển thị 24h)"
                        )
                    )
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSavingNote = false) }
                    _effects.trySend(ProfileEffect.ShowMessage(err.message ?: "Không lưu được ghi chú"))
                }
            )
        }
    }

    private fun validateDisplayName(trimmed: String): String? {
        return when {
            trimmed.length < 2 -> "Tên hiển thị phải từ 2 đến 30 ký tự"
            trimmed.length > 30 -> "Tên hiển thị tối đa 30 ký tự"
            else -> null
        }
    }
}
