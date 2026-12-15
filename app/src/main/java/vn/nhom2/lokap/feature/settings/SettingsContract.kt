package vn.nhom2.lokap.feature.settings

import vn.nhom2.lokap.feature.auth.GoogleSignInResult
import vn.nhom2.lokap.domain.repository.ReauthMethod
import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.core.designsystem.theme.ThemeMode
import vn.nhom2.lokap.domain.model.*
@Immutable
data class SettingsUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val currentUser: User? = null,
    val isEditProfileSheetOpen: Boolean = false,
    val editDisplayNameInput: String = "",
    val editUsernameInput: String = "",
    val editBioInput: String = "",
    val editDisplayNameError: String? = null,
    val editUsernameError: String? = null,
    val cacheSizeLabel: String = "",
    val isClearingCache: Boolean = false,
    val dataSaverEnabled: Boolean = false,
    val autoSaveToGallery: Boolean = false,
    val highQualityUpload: Boolean = true,
    val defaultLocationLevel: LocationLevel = LocationLevel.PROVINCE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val blockedUsers: List<User> = emptyList(),
    val notifyNewPhotos: Boolean = true,
    val notifyReactions: Boolean = true,
    val notifyMessages: Boolean = true,
    val notifyFriendRequests: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val hasCameraPermission: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val showLogoutDialog: Boolean = false,
    /** Ảnh đang chờ gửi (sẽ huỷ) và đang chờ xoá (xoá tiếp khi đăng nhập lại) lúc mở hộp thoại Đăng xuất. */
    val logoutPendingSends: Int = 0,
    val logoutPendingDeletes: Int = 0,
    /** Đã bấm Đăng xuất, đang chờ xoá nốt bài (tối đa vài giây): chặn bấm lần hai. */
    val isLoggingOut: Boolean = false,
    /** Số ảnh chưa gửi khi mở hộp thoại đăng xuất; khác 0 thì hỏi "Đợi gửi xong" hay bỏ. null = không đếm được. */
    val unsentCount: Int? = 0,
    val tripCount: Int? = 0,
    val showDeleteAccountDialog: Boolean = false,
    val deleteConfirmTextInput: String = "",
    /** Xoá tài khoản phải xác thực lại ngay trước đó: mật khẩu, hoặc chọn lại tài khoản Google. */
    val deleteReauthMethod: ReauthMethod = ReauthMethod.PASSWORD,
    val deletePasswordInput: String = "",
    val isDeletingAccount: Boolean = false,
    val deleteAccountError: String? = null,
    /** Còn làm chủ các album này thì chưa xoá được tài khoản. Rỗng là không chặn. */
    val ownedTrips: List<vn.nhom2.lokap.domain.collab.TripInfo> = emptyList(),
    val appVersionLabel: String = "",
    val recoveryPhone: String? = null,
    val linkedEmails: List<String> = emptyList(),
    val isOnlineStatusVisible: Boolean = true,
    val showThemeDialog: Boolean = false,
    val showLocationLevelDialog: Boolean = false,
    val showBlockedUsersDialog: Boolean = false,
    val showRecoveryPhoneDialog: Boolean = false,
    val showLinkedEmailsDialog: Boolean = false,
    val showChangePasswordDialog: Boolean = false,
    val isChangingPassword: Boolean = false,
    val changePasswordError: String? = null,
    val showPrivacyPolicy: Boolean = false
) {
    val isDeleteConfirmEnabled: Boolean
        get() = !isDeletingAccount &&
            java.text.Normalizer.normalize(deleteConfirmTextInput.trim(), java.text.Normalizer.Form.NFC) in setOf("XOÁ", "XÓA") &&
            (deleteReauthMethod == ReauthMethod.GOOGLE || deletePasswordInput.isNotBlank())
}

sealed interface SettingsAction {
    data object NavigateBack : SettingsAction
    data class SelectThemeMode(val mode: ThemeMode) : SettingsAction
    data class SelectLocationLevel(val level: LocationLevel) : SettingsAction
    data class UnblockUser(val userId: String) : SettingsAction

    data class ToggleOnlineStatus(val enabled: Boolean) : SettingsAction

    data object OpenThemeDialog : SettingsAction
    data object DismissThemeDialog : SettingsAction
    data object OpenLocationLevelDialog : SettingsAction
    data object DismissLocationLevelDialog : SettingsAction
    data object OpenBlockedUsersDialog : SettingsAction
    data object DismissBlockedUsersDialog : SettingsAction

    data object OpenRecoveryPhoneDialog : SettingsAction
    data object DismissRecoveryPhoneDialog : SettingsAction
    data class SaveRecoveryPhone(val phone: String) : SettingsAction
    data object RemoveRecoveryPhone : SettingsAction
    data object OpenLinkedEmailsDialog : SettingsAction
    data object DismissLinkedEmailsDialog : SettingsAction
    data class AddLinkedEmail(val email: String) : SettingsAction
    data class RemoveLinkedEmail(val email: String) : SettingsAction
    data object OpenChangePasswordDialog : SettingsAction
    data object DismissChangePasswordDialog : SettingsAction
    data class ConfirmChangePassword(val oldPass: String, val newPass: String) : SettingsAction

    data object OpenEditProfileSheet : SettingsAction
    data object DismissEditProfileSheet : SettingsAction
    data class ChangeEditDisplayName(val value: String) : SettingsAction
    data class ChangeEditUsername(val value: String) : SettingsAction
    data class ChangeEditBio(val value: String) : SettingsAction
    data object SaveEditProfile : SettingsAction

    data object ClearCache : SettingsAction
    data object OpenPrivacyPolicy : SettingsAction
    data object DismissPrivacyPolicy : SettingsAction
    data class ToggleDataSaver(val enabled: Boolean) : SettingsAction
    data class ToggleAutoSave(val enabled: Boolean) : SettingsAction
    data class ToggleHighQuality(val enabled: Boolean) : SettingsAction

    data class ToggleNotifyNewPhotos(val enabled: Boolean) : SettingsAction
    data class ToggleNotifyReactions(val enabled: Boolean) : SettingsAction
    data class ToggleNotifyMessages(val enabled: Boolean) : SettingsAction
    data class ToggleNotifyFriendRequests(val enabled: Boolean) : SettingsAction
    data class UpdateNotificationPermissionState(val granted: Boolean) : SettingsAction
    data class UpdateAllPermissionsState(
        val cameraGranted: Boolean,
        val locationGranted: Boolean,
        val notificationGranted: Boolean
    ) : SettingsAction
    data object ClickGrantNotificationPermission : SettingsAction
    data object ClickOpenAppSettings : SettingsAction

    data object OpenLogoutDialog : SettingsAction
    data object DismissLogoutDialog : SettingsAction
    data object ConfirmLogout : SettingsAction
    /** Còn ảnh chưa gửi: đóng hộp thoại, giữ phiên để ảnh gửi nốt. */
    data object WaitForUnsent : SettingsAction

    data object OpenDeleteAccountDialog : SettingsAction
    data object DismissDeleteAccountDialog : SettingsAction
    data class ChangeDeleteConfirmText(val text: String) : SettingsAction
    data class ChangeDeletePassword(val text: String) : SettingsAction
    data object ConfirmDeleteAccount : SettingsAction
    data object DismissOwnedTrips : SettingsAction
    data class OpenOwnedTrip(val id: String) : SettingsAction
    /** Kết quả hộp chọn tài khoản Google khi xác thực lại để xoá tài khoản. */
    data class DeleteGoogleReauthFinished(val result: GoogleSignInResult) : SettingsAction
}

sealed interface SettingsEffect {
    data object NavigateBack : SettingsEffect
    data object NavigateToLogin : SettingsEffect
    data object RequestNotificationPermissionOrOpenSettings : SettingsEffect
    data object OpenAppSettings : SettingsEffect
    data class ShowMessage(val message: String) : SettingsEffect
    /** Mở hộp chọn tài khoản Google (cần Activity nên làm ở màn hình) để xác thực lại trước khi xoá. */
    data object LaunchGoogleReauth : SettingsEffect
    data class OpenTrip(val id: String) : SettingsEffect
}

internal fun logoutWarning(posts: Int?, trips: Int?): String = listOfNotNull(
    when (posts) {
        0 -> null
        null -> "Có thể còn bài chưa gửi. Khi đăng xuất, các bài này sẽ bị xoá."
        else -> "$posts bài chưa gửi sẽ bị xoá."
    },
    when (trips) {
        0 -> null
        null -> "Có thể còn ảnh chuyến đi. Máy giữ nháp riêng cho tài khoản này."
        else -> "$trips ảnh chuyến đi được giữ trên máy. Đăng nhập lại cùng tài khoản để tiếp tục."
    }
).joinToString("\n")
