package vn.nhom2.lokap.feature.composer

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.ResolvedRegion
enum class LocationAcquisitionState {
    READY,
    FETCHING,
    UNAVAILABLE
}

typealias PostFilterTemplate = vn.nhom2.lokap.domain.model.PostFilterTemplate
typealias PhotoWatermarkStamp = vn.nhom2.lokap.domain.model.PhotoWatermarkStamp

@Immutable
data class DirectRecipient(val id: String, val name: String)

@Immutable
data class ComposerUiState(
    val imagePath: String = "",
    val openedAt: java.time.Instant = java.time.Instant.now(),
    val caption: String = "",
    val audience: Audience = Audience.FRIENDS,
    val directRecipient: DirectRecipient? = null,
    /** Người nhận đến từ màn Chat (ảnh gửi riêng): không đổi được trên màn soạn. */
    val isDirectLocked: Boolean = false,
    /** Bạn bè hiện tại để chọn "Gửi riêng" (mục 14). */
    val friendOptions: List<DirectRecipient> = emptyList(),
    /** Danh sách bạn đã tải xong: lúc này [friendOptions] rỗng mới có nghĩa là không có bạn nào. */
    val friendsLoaded: Boolean = false,
    val locationLevel: LocationLevel = LocationLevel.PROVINCE,
    val locationStatus: LocationAcquisitionState = LocationAcquisitionState.READY,
    val currentProvinceCode: String = "",
    val currentProvinceName: String = "",
    val currentWardCode: String = "",
    val currentWardName: String = "",
    val selectedPlace: Place? = null,
    /** Tỉnh/phường của ĐỊA ĐIỂM đã chọn (theo toạ độ địa điểm, không theo GPS); null thì chưa gửi được mức Địa điểm. */
    val selectedPlaceRegion: ResolvedRegion? = null,
    /** Không lấy được vị trí vì quyền/GPS (không phải do chọn "Việt Nam"): chạm nhãn vị trí để thử lại. */
    val canRetryLocation: Boolean = false,
    val isPlaceSheetOpen: Boolean = false,
    /** Menu chọn mức vị trí (Toàn quốc / Tỉnh / Phường / Địa điểm) mở từ chip vị trí. */
    val isLevelMenuOpen: Boolean = false,
    val placeSearchQuery: String = "",
    val filteredPlaces: List<Place> = emptyList(),
    val publishDelay: PublishDelay = PublishDelay.NOW,
    val showDiscardDialog: Boolean = false,
    val isSubmitting: Boolean = false,
    val selectedTemplate: PostFilterTemplate = PostFilterTemplate.NONE,
    val selectedStamp: PhotoWatermarkStamp = PhotoWatermarkStamp.NONE,
    /** Mở từ màn Địa danh: ảnh luôn Công khai, vị trí = điểm công khai của địa danh. */
    val isLandmarkMode: Boolean = false,
    /** Địa danh đã tải (null khi đang tải hoặc địa danh không còn). */
    val landmark: Landmark? = null,
    /** Voice tự ghi kèm ảnh (file .m4a trong cache) và độ dài; null = chưa ghi. */
    val voicePath: String? = null,
    val voiceDurationMs: Long? = null,
    val isRecordingVoice: Boolean = false
) {
    /** Không in vị trí GPS cũ khi chọn Toàn quốc hay địa điểm khác. */
    fun decoration(stamp: PhotoWatermarkStamp = selectedStamp) = PhotoDecoration(
        selectedTemplate, stamp, when {
            isLandmarkMode -> landmark?.name
            locationLevel == LocationLevel.COUNTRY -> null
            locationLevel == LocationLevel.PLACE -> selectedPlace?.name
            locationStatus != LocationAcquisitionState.READY -> null
            else -> locationLabel
        }?.takeIf { it.isNotBlank() } ?: "Việt Nam", openedAt,
        if (stamp == PhotoWatermarkStamp.TRAVEL_PASSPORT) visaStamp() else null
    )

    /** Tên địa điểm chỉ đi kèm khi người dùng chia sẻ đúng địa điểm đó, vì nó quyết định hình phong cảnh trên dấu. */
    private fun visaStamp(): VisaStamp {
        val province = when {
            isLandmarkMode -> landmark?.provinceName
            locationLevel == LocationLevel.COUNTRY -> null
            locationLevel == LocationLevel.PLACE -> selectedPlaceRegion?.provinceName
            locationStatus == LocationAcquisitionState.READY -> currentProvinceName
            else -> null
        }.orEmpty().ifBlank { "Việt Nam" }
        return when {
            isLandmarkMode && landmark != null -> VisaStamp(province, landmark.name, landmark.id)
            locationLevel == LocationLevel.PLACE && selectedPlace != null && selectedPlaceRegion != null ->
                VisaStamp(province, selectedPlace.name, selectedPlace.id)
            else -> VisaStamp(province)
        }
    }

    val canSend: Boolean
        get() = !isSubmitting && !isRecordingVoice && when {
            directRecipient != null && (directRecipient.id.isBlank() || directRecipient.name.isBlank() ||
                audience != Audience.DIRECT || isLandmarkMode) -> false
            audience == Audience.DIRECT && directRecipient == null -> false
            // Vị trí lấy từ địa danh nên không cần chờ GPS
            isLandmarkMode -> landmark != null
            else -> locationStatus != LocationAcquisitionState.FETCHING &&
                (locationLevel != LocationLevel.PLACE ||
                    (selectedPlace?.lat?.isNaN() == false && selectedPlaceRegion != null))
        }

    /** Ai sẽ thấy ảnh, một dòng ngắn (nút Gửi đọc to cho trình đọc màn hình). */
    val audienceSummary: String
        get() = when {
            directRecipient != null -> "Riêng: ${directRecipient.name}"
            audience == Audience.PUBLIC && publishDelay != PublishDelay.NOW -> "Công khai sau ${publishDelay.days} ngày"
            audience == Audience.PUBLIC -> "Công khai"
            friendOptions.isEmpty() && !friendsLoaded -> "Bạn bè"
            else -> "Bạn bè (${friendOptions.size})"
        }

    /** Tên vị trí sẽ gắn vào bài, đúng mức đang chọn (mặc định: tỉnh). */
    val locationLabel: String
        get() = when {
            isLandmarkMode -> landmark?.name ?: "Đang tải…"
            locationStatus == LocationAcquisitionState.FETCHING -> "Đang định vị…"
            locationStatus == LocationAcquisitionState.UNAVAILABLE ||
                locationLevel == LocationLevel.COUNTRY -> "Việt Nam"
            locationLevel == LocationLevel.PLACE -> selectedPlace?.name ?: "Chọn địa điểm"
            locationLevel == LocationLevel.WARD ->
                listOf(currentWardName, currentProvinceName).filter { it.isNotBlank() }.joinToString(", ")
            else -> currentProvinceName
        }.ifBlank { "Việt Nam" }
}

sealed interface ComposerAction {
    data class OnCaptionChange(val text: String) : ComposerAction
    data class OnSelectAudience(val audience: Audience) : ComposerAction
    data class OnSelectLocationLevel(val level: LocationLevel) : ComposerAction
    data class OnSelectTemplate(val template: PostFilterTemplate) : ComposerAction
    data class OnSelectStamp(val stamp: PhotoWatermarkStamp) : ComposerAction
    data object OnOpenPlaceSheet : ComposerAction
    data object OnOpenLevelMenu : ComposerAction
    /** Chọn một bạn để gửi riêng; null = bỏ gửi riêng, về Bạn bè. */
    data class OnSelectDirectRecipient(val recipient: DirectRecipient?) : ComposerAction
    data object OnDismissLevelMenu : ComposerAction
    data object OnDismissPlaceSheet : ComposerAction
    data class OnPlaceSearchQueryChange(val query: String) : ComposerAction
    data class OnSelectPlace(val place: Place) : ComposerAction
    data class OnSelectPublishDelay(val delay: PublishDelay) : ComposerAction
    /** Vừa cấp quyền vị trí (hoặc bật lại GPS): lấy vị trí lần nữa. */
    data object OnRetryLocation : ComposerAction
    data class OnRecordingChanged(val recording: Boolean) : ComposerAction
    /** Ghi âm xong (UI giữ MediaRecorder, ViewModel chỉ nhận kết quả). */
    data class OnVoiceRecorded(val path: String, val durationMs: Long) : ComposerAction
    data object OnRemoveVoice : ComposerAction
    data object OnCancelClick : ComposerAction
    data object OnDismissDiscardDialog : ComposerAction
    data object OnConfirmDiscard : ComposerAction
    data object OnSendClick : ComposerAction
}

sealed interface ComposerEffect {
    /** Huỷ: quay lại camera (hoặc màn Địa danh nếu chọn ảnh từ thư viện). */
    data object NavigateBackToCamera : ComposerEffect
    /** Đã lưu bài vào hàng đợi gửi. */
    data object PostSent : ComposerEffect
    /** Gửi thất bại (mất mạng, ảnh hỏng…): hiện lỗi, nút Gửi mở lại. */
    data class ShowMessage(val message: String) : ComposerEffect
}
