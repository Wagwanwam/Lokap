package vn.nhom2.lokap.domain.repository

import kotlinx.coroutines.flow.StateFlow
import vn.nhom2.lokap.domain.model.ProfileNote
import vn.nhom2.lokap.domain.model.User

/** Trạng thái phiên đăng nhập, dùng để chọn màn đầu tiên khi mở app. */
sealed interface AuthSession {
    /** Đang khôi phục phiên đã lưu (chưa biết đã đăng nhập hay chưa). */
    data object Loading : AuthSession
    data object SignedOut : AuthSession
    /** Đã có tài khoản nhưng chưa tạo hồ sơ (username, tên hiển thị) — server đã xác nhận. */
    data class NeedsProfile(val userId: String, val email: String?) : AuthSession
    /**
     * Đã đăng nhập nhưng chưa tải được hồ sơ (mất mạng, máy chưa lưu hồ sơ): chưa biết có hồ sơ hay chưa,
     * nên KHÔNG cho tạo hồ sơ mới; màn Thiết lập hồ sơ hiện nút Thử lại ([AuthRepository.retryProfile]).
     */
    data class ProfileUnavailable(val userId: String, val email: String?) : AuthSession
    data class SignedIn(val user: User) : AuthSession
}

sealed interface RegisterResult {
    /** Đăng ký xong và đã đăng nhập: sang Thiết lập hồ sơ. */
    data object SignedIn : RegisterResult
    /** Firebase đã gửi link xác nhận tới email: bấm link rồi quay lại app mới tạo hồ sơ được. */
    data class NeedsEmailVerification(val email: String) : RegisterResult
}

/** Thông tin ở màn Thiết lập hồ sơ (bước 2 của đăng ký). */
data class ProfileDraft(
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val bio: String = "",
    val birthYear: Int? = null,
    val homeProvinceCode: String? = null,
    val turnedThirteen: Boolean = false
)

interface AuthRepository {
    val session: StateFlow<AuthSession>

    /** Người đang đăng nhập đã có hồ sơ; null khi chưa đăng nhập hoặc chưa tạo hồ sơ. */
    val currentUser: StateFlow<User?>

    val onboardingDone: StateFlow<Boolean>

    fun markOnboardingDone()

    /** Thành công → User; username rỗng nghĩa là chưa tạo hồ sơ. */
    suspend fun login(email: String, password: String): Result<User>

    /**
     * Đăng nhập bằng ID token Google (màn Đăng nhập lấy qua Credential Manager).
     * Lần đầu thì Firebase tự tạo tài khoản → username rỗng → sang Thiết lập hồ sơ.
     */
    suspend fun loginWithGoogle(idToken: String): Result<User>

    suspend fun register(email: String, password: String): Result<RegisterResult>

    /**
     * Người dùng báo đã bấm link xác nhận: tải lại tài khoản, đã xác nhận thì vào bước hồ sơ.
     * Chưa xác nhận → AuthStoreException.EmailNotConfirmed.
     */
    suspend fun confirmEmailVerified(): Result<Unit>

    suspend fun resendVerificationEmail(email: String): Result<Unit>

    /** Bản Firebase không hỏi được (chống dò email) → trả lỗi Unsupported, lúc gửi form sẽ báo trùng. */
    suspend fun isEmailAvailable(email: String): Result<Boolean>

    suspend fun isUsernameAvailable(username: String): Result<Boolean>

    suspend fun completeProfile(draft: ProfileDraft): Result<User>

    /**
     * Tải lại hồ sơ khi đang ở [AuthSession.ProfileUnavailable]. Thành công thì phiên thành SignedIn hoặc
     * NeedsProfile; vẫn mất mạng thì trả lỗi mạng. Mặc định không làm gì (repo giả trong test).
     */
    suspend fun retryProfile(): Result<Unit> = Result.success(Unit)

    /** Sửa hồ sơ (màn Hồ sơ / Cài đặt). Username trùng → AuthStoreException.UsernameAlreadyTaken. */
    suspend fun updateProfile(
        displayName: String,
        username: String,
        bio: String,
        avatarUrl: String? = null,
        updateAvatar: Boolean = false
    ): Result<User>

    /** Cập nhật hoặc xoá ảnh bìa hồ sơ công khai. */
    suspend fun updateCover(coverUrl: String?): Result<User> =
        currentUser.value?.let { Result.success(it.copy(coverUrl = coverUrl)) }
            ?: Result.failure(AuthStoreException.Unknown("Chưa đăng nhập"))

    /** Cập nhật hoặc xoá ghi chú (Note + nhạc đang nghe) trên hồ sơ công khai (tự ẩn sau 24h). */
    suspend fun updateNote(note: ProfileNote?): Result<User> =
        currentUser.value?.let { Result.success(it.copy(note = note)) }
            ?: Result.failure(AuthStoreException.Unknown("Chưa đăng nhập"))

    /** Xác thực lại mật khẩu hiện tại trước khi đổi; không tự thêm mật khẩu cho tài khoản Google. */
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit>

    suspend fun resetPassword(email: String): Result<Unit>

    suspend fun logout()

    /** Xoá tài khoản và toàn bộ dữ liệu trên Firestore (không hoàn tác). */
    suspend fun deleteAccount(): Result<Unit>

    /** Cảnh báo dọn dữ liệu chưa hoàn tất của lần xóa thành công vừa rồi. */
    val deletionWarning: String? get() = null

    /** Tài khoản đang đăng nhập xác thực lại bằng gì trước việc nhạy cảm (xoá tài khoản). */
    fun reauthMethod(): ReauthMethod = ReauthMethod.PASSWORD

    /**
     * Nhập lại mật khẩu ngay trước khi xoá tài khoản: Firebase (và relay) chỉ cho xoá khi vừa đăng nhập.
     * Mặc định từ chối: chỉ bản Firebase thật mới xác thực được.
     */
    suspend fun reauthenticate(password: String): Result<Unit> =
        Result.failure(AuthStoreException.Unsupported("Chưa hỗ trợ xác thực lại"))

    /** Như [reauthenticate] cho tài khoản Google: [idToken] lấy từ hộp chọn tài khoản của hệ thống. */
    suspend fun reauthenticateWithGoogle(idToken: String): Result<Unit> =
        Result.failure(AuthStoreException.Unsupported("Chưa hỗ trợ xác thực lại"))
}

/** Cách xác thực lại: tài khoản có mật khẩu thì hỏi mật khẩu, chỉ có Google thì mở hộp chọn tài khoản Google. */
enum class ReauthMethod { PASSWORD, GOOGLE }
