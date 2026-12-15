package vn.nhom2.lokap.feature.auth.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.repository.AuthStoreException
import vn.nhom2.lokap.feature.auth.AuthValidators
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.ProfileDraft
import vn.nhom2.lokap.data.location.ProvinceCatalog
@HiltViewModel
class SetupProfileViewModel @Inject constructor(
    private val auth: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupProfileUiState())
    val uiState: StateFlow<SetupProfileUiState> = _uiState.asStateFlow()

    private val _effect = Channel<SetupProfileEffect>(Channel.BUFFERED)
    val effect = _effect.receiveAsFlow()

    private var usernameCheckJob: Job? = null

    init {
        // Mở app lúc mất mạng mà máy chưa lưu hồ sơ: chỉ cho Thử lại, không cho tạo hồ sơ đè lên hồ sơ thật
        viewModelScope.launch {
            auth.session.collect { session ->
                val wasUnavailable = _uiState.value.profileUnavailable
                _uiState.update { it.copy(profileUnavailable = session is AuthSession.ProfileUnavailable) }
                // Tải lại được hồ sơ có sẵn: vào thẳng app (server xác nhận chưa có thì hiện biểu mẫu)
                if (wasUnavailable && session is AuthSession.SignedIn) {
                    _effect.send(SetupProfileEffect.NavigateToCamera)
                }
            }
        }
    }

    fun onAction(action: SetupProfileAction) {
        when (action) {
            is SetupProfileAction.AvatarSelected -> {
                _uiState.update { it.copy(selectedAvatarUrl = action.avatarUrl) }
            }

            is SetupProfileAction.DisplayNameChanged -> {
                _uiState.update { state ->
                    state.copy(
                        displayName = action.value,
                        displayNameError = if (state.displayNameTouched) {
                            AuthValidators.validateDisplayName(action.value)
                        } else {
                            null
                        },
                        serverError = null,
                        isOffline = false
                    )
                }
            }

            is SetupProfileAction.UsernameChanged -> {
                val lowered = action.value.lowercase()
                onUsernameInputChanged(lowered)
            }

            is SetupProfileAction.BirthYearChanged -> {
                _uiState.update { state ->
                    state.copy(
                        birthYear = action.year,
                        turnedThirteen = state.turnedThirteen && action.year == state.birthYear,
                        birthYearError = action.year?.let(AuthValidators::validateBirthYear)
                    )
                }
            }

            is SetupProfileAction.ConfirmBirthday -> {
                _uiState.update { it.copy(turnedThirteen = it.needsBirthdayConfirmation && action.confirmed) }
            }

            is SetupProfileAction.HomeProvinceChanged -> {
                _uiState.update { it.copy(homeProvince = action.province, isProvincePickerOpen = false) }
            }

            SetupProfileAction.ToggleProvincePicker -> {
                _uiState.update { it.copy(isProvincePickerOpen = !it.isProvincePickerOpen) }
            }

            is SetupProfileAction.BioChanged -> {
                // Tối đa 60 ký tự theo code point, không tách đôi emoji
                val bio = AuthValidators.limitBio(action.bio)
                _uiState.update { state ->
                    state.copy(
                        bio = bio,
                        bioError = AuthValidators.validateBio(bio)
                    )
                }
            }

            SetupProfileAction.DisplayNameFocusLost -> {
                _uiState.update { state ->
                    val err = if (state.displayName.isNotBlank()) AuthValidators.validateDisplayName(state.displayName) else null
                    state.copy(
                        displayNameTouched = state.displayName.isNotBlank(),
                        displayNameError = err
                    )
                }
            }

            SetupProfileAction.UsernameFocusLost -> {
                _uiState.update { state ->
                    val formatError = if (state.username.isNotBlank()) AuthValidators.validateUsernameFormat(state.username) else null
                    state.copy(
                        usernameTouched = state.username.isNotBlank(),
                        usernameError = formatError ?: if (state.usernameAvailability == UsernameAvailability.TAKEN) {
                            "Username này đã có người dùng"
                        } else {
                            null
                        }
                    )
                }
            }

            SetupProfileAction.SubmitClicked, SetupProfileAction.RetryClicked -> submitProfile()

            SetupProfileAction.ReloadProfileClicked -> reloadProfile()
        }
    }

    private fun reloadProfile() {
        if (_uiState.value.isReloadingProfile) return
        _uiState.update { it.copy(isReloadingProfile = true) }
        viewModelScope.launch {
            // Thành công: phiên đổi sang SignedIn / NeedsProfile, khối init ở trên lo phần còn lại
            auth.retryProfile()
            _uiState.update { it.copy(isReloadingProfile = false) }
        }
    }

    private fun onUsernameInputChanged(lowered: String) {
        usernameCheckJob?.cancel()

        val formatError = AuthValidators.validateUsernameFormat(lowered)
        if (formatError != null) {
            _uiState.update { state ->
                state.copy(
                    username = lowered,
                    usernameAvailability = if (lowered.isEmpty()) {
                        UsernameAvailability.IDLE
                    } else {
                        UsernameAvailability.INVALID
                    },
                    usernameError = if (state.usernameTouched) formatError else null,
                    serverError = null,
                    isOffline = false
                )
            }
            return
        }

        _uiState.update { state ->
            state.copy(
                username = lowered,
                usernameAvailability = UsernameAvailability.CHECKING,
                usernameError = null,
                serverError = null,
                isOffline = false
            )
        }

        usernameCheckJob = viewModelScope.launch {
            delay(400)
            val result = auth.isUsernameAvailable(lowered)
            result.fold(
                onSuccess = { available ->
                    _uiState.update { state ->
                        if (state.username != lowered) return@update state
                        state.copy(
                            usernameAvailability = if (available) {
                                UsernameAvailability.AVAILABLE
                            } else {
                                UsernameAvailability.TAKEN
                            },
                            usernameError = if (available) {
                                null
                            } else {
                                "Username này đã có người dùng"
                            }
                        )
                    }
                },
                onFailure = {
                    _uiState.update { state ->
                        state.copy(
                            usernameAvailability = UsernameAvailability.IDLE,
                            isOffline = true,
                            serverError = "Mất kết nối mạng khi kiểm tra username"
                        )
                    }
                }
            )
        }
    }

    private fun submitProfile() {
        val current = _uiState.value
        if (!current.isFormValid || current.isSubmitting || current.profileUnavailable) return

        val displayNameError = AuthValidators.validateDisplayName(current.displayName)
        val usernameFormatError = AuthValidators.validateUsernameFormat(current.username)
        if (displayNameError != null || usernameFormatError != null) {
            _uiState.update {
                it.copy(
                    displayNameTouched = true,
                    usernameTouched = true,
                    displayNameError = displayNameError,
                    usernameError = usernameFormatError
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSubmitting = true,
                serverError = null,
                isOffline = false
            )
        }

        viewModelScope.launch {
            val result = auth.completeProfile(
                ProfileDraft(
                    username = current.username,
                    displayName = current.displayName,
                    avatarUrl = current.selectedAvatarUrl,
                    bio = current.bio,
                    birthYear = current.birthYear,
                    turnedThirteen = current.turnedThirteen,
                    // Ô quê quán chọn theo tên trong ProvinceCatalog (34 tỉnh mới) → lưu mã tỉnh
                    homeProvinceCode = ProvinceCatalog.allProvinces.firstOrNull { it.name == current.homeProvince }?.code
                )
            )
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isSubmitting = false) }
                    _effect.send(SetupProfileEffect.NavigateToCamera)
                },
                onFailure = { error ->
                    val isOffline = error is AuthStoreException.NetworkError
                    val isTaken = error is AuthStoreException.UsernameAlreadyTaken
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            isOffline = isOffline,
                            usernameAvailability = if (isTaken) UsernameAvailability.TAKEN else it.usernameAvailability,
                            usernameError = if (isTaken) error.message else it.usernameError,
                            serverError = if (!isTaken) error.message else null
                        )
                    }
                }
            )
        }
    }
}
