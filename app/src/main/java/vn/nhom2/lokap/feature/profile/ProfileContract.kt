package vn.nhom2.lokap.feature.profile

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.feature.map.MapCameraState
enum class ProfileTab(val titleVi: String) {
    PHOTOS("Ảnh"),
    FOOTPRINTS("Dấu chân"),
    SAVED("Đã lưu"),
    REPOSTS("Đăng lại")
}

enum class ProfilePhotoStatus { LOADING, READY, ERROR }

@Immutable
data class VisitedProvinceUi(
    val code: String,
    val name: String,
    val postCount: Int,
    val photoUrls: List<String>,
    val lat: Double,
    val lng: Double
)

@Immutable
data class ProfileUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isUserNotFound: Boolean = false,
    val isOffline: Boolean = false,
    val isMe: Boolean = true,
    val user: User? = null,
    val friendStatus: FriendStatus = FriendStatus.NONE,
    val showFootprints: Boolean = false,
    val isUpdatingFriendship: Boolean = false,
    val visitedProvincesCount: Int = 0,
    val totalProvincesCount: Int = 34,
    val postCount: Int = 0,
    val friendCount: Int = 0,
    val bio: String = "",
    val isFriendLimitReached: Boolean = false,
    val selectedTab: ProfileTab = ProfileTab.PHOTOS,
    val photoStatus: ProfilePhotoStatus = ProfilePhotoStatus.READY,
    val visiblePosts: List<Post> = emptyList(),
    val savedPosts: List<Post> = emptyList(),
    val repostedPosts: List<Post> = emptyList(),
    val visitedProvinces: List<VisitedProvinceUi> = emptyList(),
    val mapBubbles: List<MapBubble> = emptyList(),
    val landmarks: List<Landmark> = emptyList(),
    val mapCamera: MapCameraState = MapCameraState(
        centerLat = 16.047079,
        centerLng = 108.206230,
        zoom = 5.3f
    ),
    val isEditSheetOpen: Boolean = false,
    val editDisplayNameInput: String = "",
    val editUsernameInput: String = "",
    val editBioInput: String = "",
    val editAvatarPath: String? = null,
    val editAvatarChanged: Boolean = false,
    val isImportingAvatar: Boolean = false,
    val editDisplayNameError: String? = null,
    val editUsernameError: String? = null,
    val isSavingProfile: Boolean = false,
    val isNoteSheetOpen: Boolean = false,
    val noteTextInput: String = "",
    val noteTrackTitleInput: String = "",
    val noteTrackArtistInput: String = "",
    val noteMusicAppInput: String? = null,
    val isSavingNote: Boolean = false,
    val isUpdatingCover: Boolean = false,
    val isBlockDialogOpen: Boolean = false
)

sealed interface ProfileAction {
    data object Retry : ProfileAction
    data object NavigateBack : ProfileAction
    data object OpenSettings : ProfileAction
    data object OpenFriends : ProfileAction
    data object OpenFootprints : ProfileAction
    data object OpenStamps : ProfileAction
    data object OpenAddFriend : ProfileAction
    data class SelectTab(val tab: ProfileTab) : ProfileAction
    data class ClickPost(val postId: String) : ProfileAction
    data class ClickProvinceCard(val provinceCode: String) : ProfileAction
    data class ClickMapBubble(val bubble: MapBubble) : ProfileAction
    data class UpdateMapCamera(val camera: MapCameraState) : ProfileAction

    data object OpenEditProfileSheet : ProfileAction
    data object DismissEditProfileSheet : ProfileAction
    data class ChangeEditDisplayName(val value: String) : ProfileAction
    data class ChangeEditUsername(val value: String) : ProfileAction
    data class ChangeEditBio(val value: String) : ProfileAction
    data class PickEditAvatar(val uri: String) : ProfileAction
    data object RemoveEditAvatar : ProfileAction
    data object SaveEditProfile : ProfileAction

    data object OpenNoteSheet : ProfileAction
    data object DismissNoteSheet : ProfileAction
    data class ChangeNoteText(val value: String) : ProfileAction
    data class ChangeNoteTrackTitle(val value: String) : ProfileAction
    data class ChangeNoteTrackArtist(val value: String) : ProfileAction
    data class ApplyDetectedTrack(val title: String, val artist: String?, val appName: String) : ProfileAction
    data object ClearNoteMusic : ProfileAction
    data object SaveNote : ProfileAction
    data object DeleteNote : ProfileAction

    data class PickCoverImage(val uri: String) : ProfileAction
    data object RemoveCoverImage : ProfileAction

    data object SendFriendRequest : ProfileAction
    data object CancelFriendRequest : ProfileAction
    data object AcceptFriendRequest : ProfileAction
    data object DeclineFriendRequest : ProfileAction
    data object Unfriend : ProfileAction
    data object Unblock : ProfileAction
    data object OpenBlockDialog : ProfileAction
    data object DismissBlockDialog : ProfileAction
    data object ConfirmBlock : ProfileAction
    data object MessageUser : ProfileAction
}

sealed interface ProfileEffect {
    data object NavigateBack : ProfileEffect
    data object NavigateToSettings : ProfileEffect
    data object NavigateToFriends : ProfileEffect
    data object NavigateToFootprints : ProfileEffect
    data object NavigateToStamps : ProfileEffect
    data object NavigateToAddFriend : ProfileEffect
    data class NavigateToPostDetail(val postId: String) : ProfileEffect
    data class NavigateToChat(val conversationId: String) : ProfileEffect
    data class NavigateToRegionAlbum(val provinceCode: String, val userId: String?) : ProfileEffect
    data class ShowMessage(val message: String) : ProfileEffect
}
