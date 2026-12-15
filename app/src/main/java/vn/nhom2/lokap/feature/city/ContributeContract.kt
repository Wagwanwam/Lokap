package vn.nhom2.lokap.feature.city

import androidx.compose.runtime.Immutable
import vn.nhom2.lokap.domain.city.HistoryContent

enum class ContributeStep { PICK, INFO, CONFIRM }

@Immutable
data class ContributeUiState(
    val landmarkName: String = "",
    val step: ContributeStep = ContributeStep.PICK,
    val isLoading: Boolean = false,
    /** Ảnh nháp trên máy (đã bỏ EXIF/GPS) hoặc ảnh đã gửi khi đang bổ sung. */
    val image: String? = null,
    val content: HistoryContent = HistoryContent(),
    val yearFromText: String = "",
    val yearToText: String = "",
    /** Đang bổ sung tư liệu "Cần bổ sung": giữ ảnh, gửi phiên bản mới. */
    val isResubmit: Boolean = false,
    val reviewNote: String? = null,
    val consent: Boolean = false,
    val problem: String? = null,
    val isBusy: Boolean = false,
    val error: String? = null
)

sealed interface ContributeAction {
    data class PickImage(val uri: String?) : ContributeAction
    data class Update(val content: HistoryContent) : ContributeAction
    data class YearFrom(val text: String) : ContributeAction
    data class YearTo(val text: String) : ContributeAction
    data object Next : ContributeAction
    data object Back : ContributeAction
    data class Consent(val value: Boolean) : ContributeAction
    data object Submit : ContributeAction
    data object DeleteDraft : ContributeAction
    data object DismissError : ContributeAction
}

sealed interface ContributeEffect {
    data object Close : ContributeEffect
    /** Đã gửi: chờ duyệt, chưa ai khác thấy. */
    data object Submitted : ContributeEffect
}
