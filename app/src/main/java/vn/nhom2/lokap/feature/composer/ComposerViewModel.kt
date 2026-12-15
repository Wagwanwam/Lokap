package vn.nhom2.lokap.feature.composer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlin.math.floor
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.core.audio.VoiceRecorder
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.data.location.PublicPlaceSearch
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.POST_VOICE_MAX_MS
import vn.nhom2.lokap.domain.model.POST_VOICE_MIN_MS
import vn.nhom2.lokap.domain.model.limitPostCaption
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PublishDelay
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SettingsRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

/**
 * Soạn bài: gửi qua PostRepository.createPost (lưu bài "Đang gửi" vào máy rồi upload nền).
 * Vị trí: Fused Location Provider → VietMap đổi ra tỉnh/phường; địa điểm tìm bằng VietMap Autocomplete.
 * Toạ độ hiển thị luôn là điểm cố định đã làm mờ (tâm tỉnh / ô lưới ~2 km / toạ độ địa điểm công khai),
 * toạ độ GPS gốc chỉ đi vào chỗ riêng của bài (chỉ tác giả đọc được).
 */
@HiltViewModel
class ComposerViewModel @Inject constructor(
    private val posts: PostRepository,
    private val location: LocationRepository,
    private val landmarks: LandmarkRepository,
    private val settings: SettingsRepository,
    private val social: SocialRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ComposerUiState(locationStatus = LocationAcquisitionState.FETCHING, filteredPlaces = emptyList())
    )
    val uiState: StateFlow<ComposerUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ComposerEffect>(Channel.BUFFERED)
    val effects: Flow<ComposerEffect> = _effects.receiveAsFlow()

    /** Toạ độ GPS gốc, không đưa vào UiState (không cần hiện, tránh lộ qua log/preview). */
    private var deviceLocation: DeviceLocation? = null
    private var placeSearchJob: Job? = null
    private var placeDetailJob: Job? = null
    private var landmarkJob: Job? = null
    private var locationJob: Job? = null
    /** Mức vị trí muốn dùng: mặc định đọc ở lần đầu, hoặc mức người dùng vừa chọn trong menu. Thử lại không hỏi server. */
    private var preferredLevel: LocationLevel? = null
    private var voiceCache: File? = null

    internal fun initVoiceCache(cacheDir: File) {
        voiceCache = cacheDir
    }

    private fun discardClip(path: String?) {
        val cache = voiceCache ?: return
        if (path != null) VoiceRecorder.discardClip(cache, path)
    }

    private fun removeVoice() {
        discardClip(_uiState.value.voicePath)
        _uiState.update { it.copy(voicePath = null, voiceDurationMs = null) }
    }

    override fun onCleared() {
        discardClip(_uiState.value.voicePath)
        super.onCleared()
    }

    init {
        loadLocation()
        viewModelScope.launch {
            social.graph.collect { graph ->
                val known = graph.usersWith(FriendStatus.FRIENDS).size
                val count = known.takeIf { it > 0 || (graph.isLoaded && graph.friendCount == 0) }
                _uiState.update { state ->
                    // Người nhận riêng luôn là bạn: username có trong danh sách bạn khi danh sách tải xong
                    val username = state.directRecipient?.let { graph.users[it.id]?.username }?.takeIf { it.isNotBlank() }
                    state.copy(friendCount = count, directRecipientUsername = username ?: state.directRecipientUsername)
                }
            }
        }
    }

    /** [userInitiated]: người dùng chạm nhãn vị trí để thử lại → báo lỗi nếu vẫn không lấy được. */
    private fun loadLocation(userInitiated: Boolean = false) {
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            // Chờ cài đặt của phiên hiện tại. Nếu không xác nhận được, không lấy GPS hay đính kèm tỉnh.
            val preferred = preferredLevel ?: (withTimeoutOrNull(SETTINGS_TIMEOUT_MS) {
                settings.refresh().getOrNull()?.let { settings.settings.value.defaultLocationLevel }
            } ?: LocationLevel.COUNTRY).also { preferredLevel = it }
            if (_uiState.value.isLandmarkMode) return@launch
            if (preferred == LocationLevel.COUNTRY) {
                // Người dùng chọn "Việt Nam": không lấy GPS, không có gì để thử lại
                _uiState.update {
                    it.copy(
                        locationStatus = LocationAcquisitionState.UNAVAILABLE,
                        locationLevel = if (it.isLandmarkMode) LocationLevel.PLACE else LocationLevel.COUNTRY,
                        canRetryLocation = false
                    )
                }
                return@launch
            }
            // Áp mức trước khi gọi GPS: nhãn và menu đã đúng mức trong lúc định vị
            _uiState.update { if (it.isLandmarkMode) it else it.copy(locationLevel = preferred) }
            val located = location.currentLocation()
            val loc = located.getOrNull()
            val resolved = loc?.let { location.resolveRegion(it.lat, it.lng) }
            val region = resolved?.getOrNull()
            if (loc == null || region == null) {
                // Không có vị trí (chưa cấp quyền, tắt GPS): tạm đăng ở mức "Việt Nam", chạm nhãn để thử lại
                _uiState.update {
                    it.copy(
                        locationStatus = LocationAcquisitionState.UNAVAILABLE,
                        locationLevel = if (it.isLandmarkMode) LocationLevel.PLACE else LocationLevel.COUNTRY,
                        canRetryLocation = !it.isLandmarkMode
                    )
                }
                if (userInitiated) {
                    val error = located.exceptionOrNull() ?: resolved?.exceptionOrNull()
                    sendEffect(ComposerEffect.ShowMessage(error?.message ?: "Không lấy được vị trí"))
                }
                return@launch
            }
            if (_uiState.value.isLandmarkMode) return@launch
            deviceLocation = loc
            // Người dùng có thể đã đổi mức trong lúc định vị
            val wanted = preferredLevel ?: preferred
            val level = if (wanted == LocationLevel.WARD && region.wardCode.isNullOrBlank()) {
                LocationLevel.PROVINCE
            } else wanted
            _uiState.update { state ->
                state.copy(
                    locationStatus = LocationAcquisitionState.READY,
                    currentProvinceCode = region.provinceCode,
                    currentProvinceName = region.provinceName,
                    currentWardCode = region.wardCode.orEmpty(),
                    currentWardName = region.wardName.orEmpty(),
                    locationLevel = level,
                    canRetryLocation = false,
                    isPlaceSheetOpen = level == LocationLevel.PLACE
                )
            }
            if (level == LocationLevel.PLACE) searchPlaces("")
            if (userInitiated && preferred == LocationLevel.WARD && level != preferred) {
                sendEffect(ComposerEffect.ShowMessage("Chưa xác định được phường, xã. Ảnh chỉ hiện tỉnh, thành phố."))
            }
        }
    }

    fun initImagePath(path: String) {
        if (_uiState.value.imagePath.isEmpty()) {
            _uiState.update { it.copy(imagePath = path) }
        }
    }

    fun initDirectRecipient(recipient: DirectRecipient) {
        _uiState.update { state ->
            if (state.isLandmarkMode || state.directRecipient != null) state
            else state.copy(directRecipient = recipient, audience = Audience.DIRECT)
        }
        if (_uiState.value.directRecipient == recipient) resolveRecipientUsername(recipient.id)
    }

    /** "@username" dưới tên người nhận: lấy từ danh sách bạn, chưa có thì đọc hồ sơ một lần. */
    private fun resolveRecipientUsername(recipientId: String) {
        if (recipientId.isBlank() || _uiState.value.directRecipientUsername != null) return
        fun setUsername(username: String?) {
            val value = username?.takeIf { it.isNotBlank() } ?: return
            _uiState.update {
                if (it.directRecipient?.id == recipientId && it.directRecipientUsername == null) {
                    it.copy(directRecipientUsername = value)
                } else it
            }
        }
        val known = social.graph.value.users[recipientId]?.username
        if (!known.isNullOrBlank()) {
            setUsername(known)
            return
        }
        viewModelScope.launch { setUsername(social.getUser(recipientId).getOrNull()?.username) }
    }

    /**
     * Đưa ảnh lên địa danh [landmarkId] (mở từ màn Địa danh): khoá Công khai, vị trí = điểm của địa danh.
     * Rules chỉ nhận bài gắn địa danh khi là bài public có toạ độ hiển thị trùng toạ độ địa danh.
     */
    fun initLandmark(landmarkId: String?) {
        if (landmarkId.isNullOrBlank() || _uiState.value.isLandmarkMode || _uiState.value.directRecipient != null) return
        placeSearchJob?.cancel()
        placeDetailJob?.cancel()
        _uiState.update {
            it.copy(isLandmarkMode = true, audience = Audience.PUBLIC, locationLevel = LocationLevel.PLACE,
                isPlaceSheetOpen = false)
        }
        landmarkJob = viewModelScope.launch {
            launch {
                landmarks.refreshLandmark(landmarkId)
                if (landmarks.observeLandmark(landmarkId).first() == null) {
                    sendEffect(ComposerEffect.ShowMessage("Địa danh này không còn"))
                }
            }
            landmarks.observeLandmark(landmarkId).collect { landmark ->
                _uiState.update { it.copy(landmark = landmark) }
            }
        }
    }

    fun onAction(action: ComposerAction) {
        when (action) {
            is ComposerAction.OnCaptionChange -> {
                val trimmed = action.text.limitPostCaption()
                _uiState.update { it.copy(caption = trimmed) }
            }

            is ComposerAction.OnSelectAudience -> {
                if (_uiState.value.directRecipient != null) return
                if (_uiState.value.isLandmarkMode && action.audience != Audience.PUBLIC) {
                    sendEffect(ComposerEffect.ShowMessage("Ảnh ở địa danh luôn công khai"))
                    return
                }
                if (action.audience == Audience.FRIENDS || action.audience == Audience.PUBLIC) {
                    _uiState.update { it.copy(audience = action.audience) }
                }
            }

            is ComposerAction.OnSelectTemplate -> {
                _uiState.update { it.copy(selectedTemplate = action.template) }
            }

            is ComposerAction.OnSelectStamp -> {
                _uiState.update { it.copy(selectedStamp = action.stamp) }
            }

            is ComposerAction.OnSelectLocationLevel -> {
                _uiState.update { it.copy(isLevelMenuOpen = false) }
                val current = _uiState.value
                if (current.isLandmarkMode || current.isSubmitting) return
                placeDetailJob?.cancel()
                placeSearchJob?.cancel()
                // Chỉ đổi mức của ảnh này, giữ nguyên cài đặt mặc định cho ảnh tiếp theo.
                preferredLevel = action.level
                if (action.level == LocationLevel.COUNTRY) {
                    locationJob?.cancel()
                    deviceLocation = null
                    _uiState.update {
                        it.copy(locationStatus = LocationAcquisitionState.UNAVAILABLE,
                            locationLevel = LocationLevel.COUNTRY, canRetryLocation = false,
                            currentProvinceCode = "", currentProvinceName = "",
                            currentWardCode = "", currentWardName = "",
                            selectedPlace = null, selectedPlaceRegion = null, isPlaceSheetOpen = false,
                            placeSearchQuery = "", filteredPlaces = emptyList())
                    }
                    return
                }
                if (current.locationStatus != LocationAcquisitionState.READY ||
                    (action.level == LocationLevel.WARD && current.currentWardCode.isBlank())) {
                    _uiState.update {
                        it.copy(locationStatus = LocationAcquisitionState.FETCHING,
                            canRetryLocation = false, isPlaceSheetOpen = false)
                    }
                    loadLocation(userInitiated = true)
                    return
                }
                val openSheet = action.level == LocationLevel.PLACE
                _uiState.update { it.copy(locationLevel = action.level, isPlaceSheetOpen = openSheet) }
                if (openSheet) searchPlaces(current.placeSearchQuery)
            }

            ComposerAction.OnOpenLevelMenu -> {
                _uiState.update { if (it.isLandmarkMode) it else it.copy(isLevelMenuOpen = true) }
            }

            ComposerAction.OnDismissLevelMenu -> {
                _uiState.update { it.copy(isLevelMenuOpen = false) }
            }

            ComposerAction.OnOpenPlaceSheet -> {
                _uiState.update { it.copy(isPlaceSheetOpen = true, placeSearchQuery = "") }
                searchPlaces("")
            }

            ComposerAction.OnDismissPlaceSheet -> {
                placeDetailJob?.cancel()
                placeSearchJob?.cancel()
                _uiState.update { it.copy(isPlaceSheetOpen = false) }
            }

            is ComposerAction.OnPlaceSearchQueryChange -> {
                placeDetailJob?.cancel()
                _uiState.update { it.copy(placeSearchQuery = action.query, filteredPlaces = emptyList()) }
                searchPlaces(action.query, debounce = true)
            }

            is ComposerAction.OnSelectPlace -> selectPlace(action.place)

            is ComposerAction.OnSelectPublishDelay -> {
                _uiState.update { it.copy(publishDelay = action.delay) }
            }

            ComposerAction.OnRetryLocation -> {
                val current = _uiState.value
                if (!current.canRetryLocation || current.isLandmarkMode || current.isSubmitting) return
                _uiState.update {
                    it.copy(locationStatus = LocationAcquisitionState.FETCHING, canRetryLocation = false)
                }
                loadLocation(userInitiated = true)
            }

            ComposerAction.OnCancelClick -> {
                if (_uiState.value.isSubmitting) return
                if (_uiState.value.caption.isNotBlank() || _uiState.value.voicePath != null) {
                    _uiState.update { it.copy(showDiscardDialog = true) }
                } else {
                    sendEffect(ComposerEffect.NavigateBackToCamera)
                }
            }

            ComposerAction.OnDismissDiscardDialog -> {
                _uiState.update { it.copy(showDiscardDialog = false) }
            }

            ComposerAction.OnConfirmDiscard -> {
                if (_uiState.value.isSubmitting) return
                removeVoice()
                _uiState.update { it.copy(showDiscardDialog = false) }
                sendEffect(ComposerEffect.NavigateBackToCamera)
            }

            ComposerAction.OnSendClick -> send()

            is ComposerAction.OnRecordingChanged -> {
                _uiState.update { it.copy(isRecordingVoice = action.recording) }
            }

            is ComposerAction.OnVoiceRecorded -> {
                val state = _uiState.value
                val duration = action.durationMs.coerceAtMost(POST_VOICE_MAX_MS)
                if (state.isSubmitting || duration < POST_VOICE_MIN_MS) {
                    if (state.voicePath != action.path) discardClip(action.path)
                    return
                }
                if (state.voicePath != action.path) discardClip(state.voicePath)
                _uiState.update { it.copy(voicePath = action.path, voiceDurationMs = duration) }
            }

            ComposerAction.OnRemoveVoice -> {
                if (_uiState.value.isSubmitting) return
                removeVoice()
            }
        }
    }

    /**
     * Tìm địa điểm quanh vị trí hiện tại (VietMap); gõ liên tục thì chỉ gọi sau khi ngừng 300 ms.
     * Chỉ lấy địa điểm công khai (POI), bỏ địa chỉ số nhà: toạ độ địa điểm sẽ hiện công khai trên bài.
     */
    private fun searchPlaces(query: String, debounce: Boolean = false) {
        placeSearchJob?.cancel()
        placeSearchJob = viewModelScope.launch {
            if (debounce) delay(300)
            val result = (location as? PublicPlaceSearch)?.searchPublicPlaces(query, deviceLocation)
                ?: location.searchPlaces(query, deviceLocation)
            result.onSuccess { places ->
                _uiState.update { if (it.placeSearchQuery == query) it.copy(filteredPlaces = places) else it }
            }
        }
    }

    /**
     * Kết quả tìm kiếm chưa có toạ độ: hỏi VietMap Place rồi mới chọn.
     * Tỉnh/phường của bài lấy theo toạ độ ĐỊA ĐIỂM (không theo GPS, tránh lộ phường người chụp đang đứng).
     * Không xác định được thì không chọn, không rơi về phường của GPS.
     */
    private fun selectPlace(place: Place) {
        placeDetailJob?.cancel()
        placeDetailJob = viewModelScope.launch {
            val detailed = location.placeDetail(place).getOrElse { error ->
                sendEffect(ComposerEffect.ShowMessage(error.message ?: "Không chọn được địa điểm này"))
                return@launch
            }
            val region = location.resolveRegion(detailed.lat, detailed.lng).getOrNull()
                ?.takeIf { it.provinceCode.isNotBlank() }
            if (region == null) {
                sendEffect(ComposerEffect.ShowMessage("Không xác định được tỉnh của địa điểm này"))
                return@launch
            }
            _uiState.update {
                // Người dùng có thể đã đổi sang Toàn quốc trong lúc chờ phản hồi.
                if (it.locationLevel != LocationLevel.PLACE || it.isLandmarkMode || it.isSubmitting) it
                else it.copy(selectedPlace = detailed, selectedPlaceRegion = region, isPlaceSheetOpen = false)
            }
        }
    }

    private fun send() {
        val state = _uiState.value
        if (!state.canSend) return
        _uiState.update { it.copy(isSubmitting = true) }

        val draft = PostDraft(
            imagePath = state.imagePath,
            decoration = state.decoration(),
            caption = state.caption.trim().ifEmpty { null },
            audience = state.audience,
            recipientId = state.directRecipient?.id,
            location = buildPostLocation(state),
            placeId = state.selectedPlace?.id?.takeIf { state.locationLevel == LocationLevel.PLACE && !state.isLandmarkMode },
            // Hẹn giờ chỉ có nghĩa với bài public
            publishDelay = if (state.audience == Audience.PUBLIC) state.publishDelay else PublishDelay.NOW,
            // Chọn "Việt Nam" thì không lưu cả toạ độ gốc
            exactLocation = deviceLocation.takeIf { !state.isLandmarkMode && state.locationLevel != LocationLevel.COUNTRY },
            audioPath = state.voicePath?.takeIf { state.voiceDurationMs != null },
            audioDurationMs = state.voiceDurationMs.takeIf { state.voicePath != null }
        )

        viewModelScope.launch {
            val result = posts.createPost(draft)
            result.fold(
                onSuccess = {
                    // Hàng đợi đã có bản sao riêng. Nếu lưu thất bại thì giữ bản gốc để thử lại.
                    removeVoice()
                    sendEffect(ComposerEffect.PostSent)
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isSubmitting = false) }
                    sendEffect(ComposerEffect.ShowMessage(error.message ?: "Không gửi được bài, thử lại sau"))
                }
            )
        }
    }

    private fun buildPostLocation(state: ComposerUiState): PostLocation {
        state.landmark?.takeIf { state.isLandmarkMode }?.let { landmark ->
            // Điểm công khai của địa danh (không phải toạ độ người chụp), cùng tỉnh với địa danh
            return PostLocation(
                level = LocationLevel.PLACE,
                provinceCode = landmark.provinceCode,
                provinceName = landmark.provinceName.ifBlank { null },
                wardCode = landmark.wardCode,
                wardName = landmark.wardName,
                placeName = landmark.name,
                landmarkId = landmark.id,
                lat = landmark.lat,
                lng = landmark.lng
            )
        }
        val province = ProvinceCatalog.findByCode(state.currentProvinceCode)
        return when (state.locationLevel) {
            LocationLevel.PLACE -> {
                val place = state.selectedPlace
                // Tỉnh/phường của địa điểm (canSend đã bắt buộc có), không phải nơi người chụp đang đứng
                val region = state.selectedPlaceRegion
                PostLocation(
                    level = LocationLevel.PLACE,
                    provinceCode = region?.provinceCode,
                    provinceName = region?.provinceName,
                    wardCode = region?.wardCode?.ifBlank { null },
                    wardName = region?.wardName?.ifBlank { null },
                    placeName = place?.name,
                    landmarkId = null,
                    // Địa điểm công khai (quán, công viên…): toạ độ của địa điểm, không phải của người chụp
                    lat = place?.lat,
                    lng = place?.lng
                )
            }

            LocationLevel.WARD -> {
                val (lat, lng) = deviceLocation?.let { snapToGrid(it.lat, it.lng) } ?: (province?.lat to province?.lng)
                PostLocation(
                    level = LocationLevel.WARD,
                    provinceCode = state.currentProvinceCode,
                    provinceName = state.currentProvinceName,
                    wardCode = state.currentWardCode,
                    wardName = state.currentWardName,
                    placeName = null,
                    landmarkId = null,
                    lat = lat,
                    lng = lng
                )
            }

            LocationLevel.PROVINCE -> PostLocation(
                level = LocationLevel.PROVINCE,
                provinceCode = state.currentProvinceCode,
                provinceName = state.currentProvinceName,
                wardCode = null,
                wardName = null,
                placeName = null,
                landmarkId = null,
                // Tâm tỉnh cố định: mọi bài cùng tỉnh chung 1 điểm
                lat = province?.lat,
                lng = province?.lng
            )

            LocationLevel.COUNTRY -> PostLocation(
                level = LocationLevel.COUNTRY,
                provinceCode = null,
                provinceName = null,
                wardCode = null,
                wardName = null,
                placeName = null,
                landmarkId = null,
                lat = null,
                lng = null
            )
        }
    }

    /**
     * Mức phường: chưa có dữ liệu tâm phường/xã mới, nên dùng tâm ô lưới 0,02° (~2 km) chứa vị trí.
     * Cố định (cùng ô → cùng điểm), không cộng nhiễu ngẫu nhiên nên đăng nhiều bài cũng không lần ra được.
     */
    private fun snapToGrid(lat: Double, lng: Double): Pair<Double, Double> =
        (floor(lat / WARD_GRID) * WARD_GRID + WARD_GRID / 2) to (floor(lng / WARD_GRID) * WARD_GRID + WARD_GRID / 2)

    private fun sendEffect(effect: ComposerEffect) {
        viewModelScope.launch {
            _effects.send(effect)
        }
    }

    private companion object {
        const val SETTINGS_TIMEOUT_MS = 3_000L
        const val WARD_GRID = 0.02
    }
}
