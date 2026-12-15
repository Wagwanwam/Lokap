package vn.nhom2.lokap.feature.auth.setup

import kotlinx.serialization.Serializable
import vn.nhom2.lokap.feature.auth.AuthValidators

@Serializable
data object SetupProfileRoute

enum class UsernameAvailability {
    IDLE,
    CHECKING,
    AVAILABLE,
    TAKEN,
    INVALID
}

data class SetupProfileUiState(
    val selectedAvatarUrl: String? = null,
    val presetAvatars: List<String> = emptyList(),
    val displayName: String = "",
    val username: String = "",
    val birthYear: Int? = null,
    val turnedThirteen: Boolean = false,
    val homeProvince: String = "",
    val bio: String = "",
    val displayNameTouched: Boolean = false,
    val usernameTouched: Boolean = false,
    val displayNameError: String? = null,
    val usernameError: String? = null,
    val birthYearError: String? = null,
    val bioError: String? = null,
    val isProvincePickerOpen: Boolean = false,
    val usernameAvailability: UsernameAvailability = UsernameAvailability.IDLE,
    val isSubmitting: Boolean = false,
    val serverError: String? = null,
    val isOffline: Boolean = false,
    /** Chưa tải được hồ sơ trên server (mất mạng): chỉ hiện nút Thử lại, không cho điền hồ sơ mới. */
    val profileUnavailable: Boolean = false,
    val isReloadingProfile: Boolean = false
) {
    val needsBirthdayConfirmation: Boolean
        get() = birthYear == AuthValidators.yearTurningThirteen

    val isFormValid: Boolean
        get() = displayName.trim().length in 2..30 &&
            displayNameError == null &&
            usernameError == null &&
            (usernameAvailability == UsernameAvailability.AVAILABLE || (username.isNotEmpty() && usernameError == null)) &&
            // Bắt buộc năm sinh (kiểm tra đủ 13 tuổi); rules cũng bắt buộc khi tạo hồ sơ riêng
            birthYear != null &&
            birthYearError == null &&
            (!needsBirthdayConfirmation || turnedThirteen) &&
            bioError == null &&
            !isSubmitting
}

sealed interface SetupProfileAction {
    data class AvatarSelected(val avatarUrl: String?) : SetupProfileAction
    data class DisplayNameChanged(val value: String) : SetupProfileAction
    data class UsernameChanged(val value: String) : SetupProfileAction
    data class BirthYearChanged(val year: Int?) : SetupProfileAction
    data class ConfirmBirthday(val confirmed: Boolean) : SetupProfileAction
    data class HomeProvinceChanged(val province: String) : SetupProfileAction
    data object ToggleProvincePicker : SetupProfileAction
    data class BioChanged(val bio: String) : SetupProfileAction
    data object DisplayNameFocusLost : SetupProfileAction
    data object UsernameFocusLost : SetupProfileAction
    data object SubmitClicked : SetupProfileAction
    data object RetryClicked : SetupProfileAction
    /** Tải lại hồ sơ khi mở app lúc mất mạng (AuthSession.ProfileUnavailable). */
    data object ReloadProfileClicked : SetupProfileAction
}

sealed interface SetupProfileEffect {
    data object NavigateToCamera : SetupProfileEffect
}
