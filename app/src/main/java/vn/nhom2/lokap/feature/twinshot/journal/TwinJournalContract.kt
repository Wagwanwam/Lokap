package vn.nhom2.lokap.feature.twinshot.journal

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TWIN_EXPORT_PURPOSES

/** Nhật ký đôi đang mở (liên kết hoạt động) hay đã đóng (chỉ còn ảnh của mình, D9). */
enum class JournalStatus { LOADING, OPEN, CLOSED }

/** Một ảnh trong buổi: giờ địa phương nơi chụp (UTC±, D1), lời nhắn, thành phố tự gõ. */
@Immutable
data class TwinJournalPhoto(val url: String, val localTime: String, val message: String, val city: String?)

/** Hai mục đích xuất được hỏi trong nhật ký (D10′), theo thứ tự hiện trên màn. */
val JOURNAL_PURPOSES = TWIN_EXPORT_PURPOSES

fun UsagePurpose.journalLabel(): String = when (this) {
    UsagePurpose.PRINT -> "Cho phép in"
    UsagePurpose.EXPORT_FILE -> "Cho phép xuất PDF"
    else -> name
}

/** Một buổi đã xong của cặp đang mở. */
@Immutable
data class TwinJournalEntry(
    val sessionId: String,
    val day: LocalDate,
    val activity: TwinActivity,
    val title: String,
    /** null khi chưa tải xong (hoặc lỗi mạng, xem [photosFailed]). */
    val mine: TwinJournalPhoto? = null,
    val theirs: TwinJournalPhoto? = null,
    val photosFailed: Boolean = false,
    /** Đồng ý của CHÍNH MÌNH (chỉ khoá của mình được ghi). Đang gửi thì hiện giá trị vừa chọn. */
    val myConsent: Map<UsagePurpose, Boolean> = emptyMap(),
    /** Trạng thái của bạn kia, chỉ để xem. null = chưa trả lời. */
    val partnerConsent: Map<UsagePurpose, ConsentState?> = emptyMap(),
    /** Mục đích đang gửi lên server. */
    val sending: Set<UsagePurpose> = emptySet()
) {
    fun allows(purpose: UsagePurpose): Boolean = myConsent[purpose] == true

    fun partnerText(purpose: UsagePurpose): String = when (partnerConsent[purpose]) {
        ConsentState.GRANTED -> "Bạn ấy đã đồng ý"
        ConsentState.DECLINED, ConsentState.REVOKED -> "Bạn ấy không đồng ý"
        else -> "Bạn ấy chưa đồng ý"
    }
}

/** Ảnh mình đã gửi (bảng cục bộ `twin_sent_shots`, D9): còn xem và lưu được sau khi liên kết kết thúc. */
@Immutable
data class TwinSentItem(
    val sessionId: String,
    val localPath: String?,
    val imageUrl: String,
    val timeText: String
)

sealed interface JournalDialog {
    data class Withdraw(val sessionId: String) : JournalDialog
}

@Immutable
data class TwinJournalUiState(
    val status: JournalStatus = JournalStatus.LOADING,
    /** Hiện "Liên kết đã kết thúc" (cặp đã đóng, hoặc còn ảnh đã gửi của liên kết cũ). */
    val ended: Boolean = false,
    val entries: List<TwinJournalEntry> = emptyList(),
    val sent: List<TwinSentItem> = emptyList(),
    /** sessionId của ảnh đang được lưu vào máy. */
    val saving: String? = null,
    val dialog: JournalDialog? = null,
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val canMakeBook: Boolean get() = status == JournalStatus.OPEN && entries.any { entry ->
        entry.mine != null && entry.theirs != null && JOURNAL_PURPOSES.any { purpose ->
            purpose !in entry.sending && entry.allows(purpose) && entry.partnerConsent[purpose] == ConsentState.GRANTED
        }
    }
}

sealed interface TwinJournalAction {
    data class SetConsent(val sessionId: String, val purpose: UsagePurpose, val granted: Boolean) : TwinJournalAction
    data class AskWithdraw(val sessionId: String) : TwinJournalAction
    data object ConfirmDialog : TwinJournalAction
    data object DismissDialog : TwinJournalAction
    data class Save(val sessionId: String) : TwinJournalAction
    data object SaveDenied : TwinJournalAction
    data object RetryPhotos : TwinJournalAction
    data object MessageShown : TwinJournalAction
}
