package vn.nhom2.lokap.feature.twinshot.session

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPendingState

/** Giai đoạn màn phòng chụp, theo thứ tự ưu tiên ở [TwinShotSessionViewModel]. */
enum class RoomStage {
    LOADING,
    /** Không có khoá / cặp đã kết thúc / khác generation: "Liên kết đã kết thúc". */
    ENDED,
    /** Không mở được buổi hẹn (chưa tới giờ, lịch đổi, mất quyền). Lý do ở [TwinSessionUiState.unavailable]. */
    UNAVAILABLE,
    /** Chờ: hiện ai đã sẵn sàng, nút "Sẵn sàng". */
    WAITING,
    /** Đồng thời đã chốt mốc, đang đếm "Bắt đầu sau {n}". */
    COUNTDOWN,
    /** Khung ngắm + nút chụp. */
    CAPTURE,
    /** Xem lại ảnh vừa chụp: "Gửi" / "Chụp lại". */
    REVIEW,
    /** Ảnh đã xếp hàng trên máy, chưa lên server. */
    PENDING,
    /** Lượt của mình đã lên server, chờ bạn kia. */
    SENT,
    DONE,
    WITHDRAWN,
    EXPIRED
}

enum class ClockState { MEASURING, OK, NONE }

enum class CompositeLayout(val label: String) { VERTICAL("Dọc"), HORIZONTAL("Ngang") }

/** Hộp thoại xác nhận của phòng. */
sealed interface SessionDialog {
    data object Withdraw : SessionDialog
    /** Đổi kiểu chụp; [reveal] = ảnh Bí mật đã gửi sẽ hiện cho bạn kia ngay khi đổi. */
    data class Vote(val mode: TwinMode, val reveal: Boolean) : SessionDialog
    data object Discard : SessionDialog
}

@Immutable
data class TwinSessionUiState(
    val stage: RoomStage = RoomStage.LOADING,
    val unavailable: String? = null,
    val partnerName: String = "Bạn cùng hẹn",
    val title: String = "",
    val prompt: String = "",
    val activity: TwinActivity? = null,
    /** Kiểu đang hiển thị (D19: cả hai chọn Tiếp nối thì là Tiếp nối). */
    val mode: TwinMode? = null,
    /** "HH:mm" giờ bắt đầu và hạn trên máy này. */
    val startText: String = "",
    val deadlineText: String = "",
    val phaseLabel: String = "",
    val clock: ClockState = ClockState.MEASURING,
    // ---- sẵn sàng
    val cameraGranted: Boolean = false,
    val readyPressed: Boolean = false,
    val readyOpen: Boolean = false,
    val canReady: Boolean = false,
    /** "HH:mm" lúc được bấm Sẵn sàng / chụp (startAt − 10 phút). */
    val opensText: String = "",
    val meReady: Boolean = false,
    val partnerReady: Boolean = false,
    // ---- đếm ngược + camera
    val countdown: TwinCountdown? = null,
    val keepScreenOn: Boolean = false,
    val canCapture: Boolean = false,
    val shutter: Int = 0,
    val capturePath: String? = null,
    val note: String = "",
    val city: String = "",
    // ---- sau khi gửi
    val pendingState: TwinPendingState? = null,
    val partnerSubmitted: Boolean = false,
    /** Ảnh bạn kia: chỉ có khi được phép đọc (không Bí mật, hoặc cả hai đã gửi). */
    val partnerImage: String? = null,
    val myImage: String? = null,
    /** Ảnh của mình vẫn còn trên máy (chờ gửi / đã hết hạn). */
    val keptOnDevice: Boolean = false,
    // ---- đổi kiểu
    val askRelay: Boolean = false,
    val myVote: TwinMode? = null,
    val partnerVote: TwinMode? = null,
    val voteChoices: List<TwinMode> = emptyList(),
    // ---- hoàn tất
    val compositePath: String? = null,
    val layout: CompositeLayout = CompositeLayout.VERTICAL,
    val simultaneous: Boolean = false,
    val canWithdraw: Boolean = false,
    // ---- chung
    val dialog: SessionDialog? = null,
    val isBusy: Boolean = false,
    val isOffline: Boolean = false,
    val message: String? = null
)

sealed interface TwinSessionAction {
    data object Tick : TwinSessionAction
    data object MessageShown : TwinSessionAction
    data class Network(val available: Boolean) : TwinSessionAction
    data class CameraPermission(val granted: Boolean) : TwinSessionAction
    data object RetryClock : TwinSessionAction
    data object RetryOpen : TwinSessionAction
    data object Ready : TwinSessionAction
    data object Shoot : TwinSessionAction
    data class Captured(val path: String) : TwinSessionAction
    data class CaptureFailed(val message: String) : TwinSessionAction
    data object Retake : TwinSessionAction
    data class SetNote(val value: String) : TwinSessionAction
    data class SetCity(val value: String) : TwinSessionAction
    data object Send : TwinSessionAction
    data object AskDiscard : TwinSessionAction
    data class AskVote(val mode: TwinMode) : TwinSessionAction
    data object RetractVote : TwinSessionAction
    data object AskWithdraw : TwinSessionAction
    data object ConfirmDialog : TwinSessionAction
    data object DismissDialog : TwinSessionAction
    data class SetLayout(val layout: CompositeLayout) : TwinSessionAction
    data object Save : TwinSessionAction
}
