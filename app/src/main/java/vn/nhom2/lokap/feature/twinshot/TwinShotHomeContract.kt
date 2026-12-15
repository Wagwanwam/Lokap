package vn.nhom2.lokap.feature.twinshot

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOccurrence
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPhase
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinTerms
import vn.nhom2.lokap.domain.twinshot.TwinTime

/** Màn con bên trong TwinShotRoute (không thêm route mới, CONTRACT §5.6). */
enum class TwinPanel { HOME, SCOPE, EDITOR, JOURNAL }

/** Người trong cặp, đã tra tên từ đồ thị bạn bè. */
@Immutable
data class TwinPerson(val id: String, val name: String, val avatarUrl: String?) {
    companion object {
        fun of(id: String, user: User?) = TwinPerson(id, user?.displayName?.takeIf { it.isNotBlank() } ?: "Bạn", user?.avatarUrl)
    }
}

/** Trạng thái liên kết của chính mình. */
sealed interface TwinLinkView {
    data object None : TwinLinkView
    /** Mình đã mời, đang chờ bạn kia trả lời. */
    data class Pending(val pair: TwinPair, val partner: TwinPerson) : TwinLinkView
    data class Active(val pair: TwinPair, val partner: TwinPerson) : TwinLinkView
    data class Ended(val pair: TwinPair, val partner: TwinPerson) : TwinLinkView
}

@Immutable
data class TwinInviteCard(val pair: TwinPair, val from: TwinPerson)

/** Panel "Thông tin sẽ dùng chung": trước khi mời hoặc trước khi nhận lời mời. */
sealed interface TwinScope {
    data class Invite(val friend: TwinPerson) : TwinScope
    data class Accept(val invite: TwinInviteCard) : TwinScope
}

/** Một lần hẹn đã chốt trong mục "Lịch hẹn". */
@Immutable
data class TwinAgendaItem(
    val schedule: TwinSchedule,
    val occurrence: TwinOccurrence,
    val phase: TwinPhase,
    /** Đề xuất "Chỉ lần này" đang chờ cho ngày này (nếu có). */
    val pendingOverride: TwinOverride?
) {
    val canEdit: Boolean get() = !occurrence.cancelled && pendingOverride == null && phase == TwinPhase.UPCOMING
}

/** Một đề xuất đang chờ: lịch mới / đề xuất lại, hoặc "Chỉ lần này" ([override] khác null). */
@Immutable
data class TwinProposalItem(
    val schedule: TwinSchedule,
    val override: TwinOverride? = null,
    /** Giờ bắt đầu của đề xuất (lịch: startAt; ngoại lệ: startAt mới). */
    val startAt: Instant,
    /** false khi giờ trong lịch không khớp múi giờ trên máy này (CONTRACT §2.2 agree). */
    val canAgree: Boolean = true
) {
    val version: Int get() = override?.version ?: schedule.version
}

enum class TwinDialogKind { STOP, CANCEL_SCHEDULE, CANCEL_OCCURRENCE }

@Immutable
data class TwinDialog(val kind: TwinDialogKind, val scheduleId: String? = null, val day: LocalDate? = null)

/** Mở trình sửa lịch để làm gì. */
enum class TwinEditorMode { NEW, REPROPOSE, REPLACE, ONCE }

@Immutable
data class TwinEditorState(
    val kind: TwinEditorMode = TwinEditorMode.NEW,
    /** Sinh một lần mỗi lần mở trình sửa, giữ nguyên khi thử lại (scheduleId = requestId, CONTRACT §2.2). */
    val requestId: String,
    val scheduleId: String? = null,
    val seenVersion: Int? = null,
    /** REPLACE: ngày lịch mới bắt đầu thay; ONCE: ngày của lần hẹn được đổi. */
    val day: LocalDate? = null,
    /** ONCE: giờ mới được ghi theo múi giờ của lịch gốc. */
    val scheduleZone: ZoneId? = null,
    val activity: TwinActivity = TwinActivity.DINNER,
    val title: String = TwinActivity.DINNER.title,
    val prompt: String = TwinActivity.DINNER.prompt,
    val date: LocalDate,
    val time: LocalTime,
    val durationText: String = TwinActivity.DINNER.durationMin.toString(),
    val mode: TwinMode = TwinMode.SIMULTANEOUS,
    val relayHoursText: String = TwinConst.DEFAULT_RELAY_HOURS.toString(),
    val repeat: TwinRepeat = TwinRepeat.NONE,
    val error: String? = null
) {
    /** Chỉ đổi ngày giờ ("Chỉ lần này"). */
    val timeOnly: Boolean get() = kind == TwinEditorMode.ONCE

    val heading: String get() = when (kind) {
        TwinEditorMode.NEW -> "Lên lịch"
        TwinEditorMode.REPROPOSE -> "Đề xuất giờ khác"
        TwinEditorMode.REPLACE -> "Từ hôm nay"
        TwinEditorMode.ONCE -> "Chỉ lần này"
    }

    /** Kiểm tra và dựng điều khoản theo múi giờ [zone] của máy; trả lỗi tiếng Việt nếu chưa hợp lệ. */
    fun validate(zone: ZoneId, now: Instant): Result<TwinTerms> {
        val start = LocalDateTime.of(date, time)
        if (!start.atZone(zone).toInstant().isAfter(now)) return fail("Chọn giờ trong tương lai")
        if (kind == TwinEditorMode.REPLACE && day != null && date.isBefore(day)) return fail("Chọn từ ngày ${day.format(DAY)} trở đi")
        val name = title.trim()
        if (name.isEmpty() || name.length > TwinConst.TITLE_MAX) return fail("Tên hoạt động 1–${TwinConst.TITLE_MAX} ký tự")
        val question = prompt.trim()
        if (question.length > TwinConst.PROMPT_MAX) return fail("Câu hỏi tối đa ${TwinConst.PROMPT_MAX} ký tự")
        val minutes = durationText.trim().toIntOrNull()
        if (minutes == null || minutes !in TwinConst.DURATION_MIN..TwinConst.DURATION_MAX) {
            return fail("Thời lượng ${TwinConst.DURATION_MIN}–${TwinConst.DURATION_MAX} phút")
        }
        val typedHours = relayHoursText.trim().toIntOrNull()
            ?.takeIf { it in TwinConst.RELAY_HOURS_MIN..TwinConst.RELAY_HOURS_MAX }
        // Ô "Hạn Tiếp nối" chỉ hiện ở kiểu Tiếp nối; kiểu khác giữ mặc định 24 giờ.
        val hours = when {
            typedHours != null -> typedHours
            this.mode == TwinMode.RELAY -> return fail("Hạn Tiếp nối ${TwinConst.RELAY_HOURS_MIN}–${TwinConst.RELAY_HOURS_MAX} giờ")
            else -> TwinConst.DEFAULT_RELAY_HOURS
        }
        return Result.success(TwinTerms(activity, name, question, this.mode, start, zone, minutes, hours, repeat))
    }

    private fun fail(message: String): Result<TwinTerms> = Result.failure(IllegalArgumentException(message))
}

@Immutable
data class TwinShotHomeUiState(
    val meId: String? = null,
    val isLoading: Boolean = true,
    val link: TwinLinkView = TwinLinkView.None,
    val incoming: List<TwinInviteCard> = emptyList(),
    val friends: List<User> = emptyList(),
    val friendsLoaded: Boolean = false,
    /** Lịch hẹn đã chốt (các lần sắp tới, kể cả lần đã huỷ). */
    val agenda: List<TwinAgendaItem> = emptyList(),
    /** Mình cần trả lời. */
    val toAnswer: List<TwinProposalItem> = emptyList(),
    /** Đang chờ bạn kia trả lời. */
    val waiting: List<TwinProposalItem> = emptyList(),
    val leadMin: Int = TwinConst.DEFAULT_LEAD_MIN,
    /** Máy này còn ảnh mình đã gửi (D9): vẫn mở được "Nhật ký đôi" khi không còn liên kết. */
    val hasSent: Boolean = false,
    val panel: TwinPanel = TwinPanel.HOME,
    val isPickerOpen: Boolean = false,
    val scope: TwinScope? = null,
    val editor: TwinEditorState? = null,
    val dialog: TwinDialog? = null,
    val isBusy: Boolean = false,
    val isOffline: Boolean = false,
    val message: String? = null
) {
    val partner: TwinPerson? get() = when (val l = link) {
        is TwinLinkView.Pending -> l.partner
        is TwinLinkView.Active -> l.partner
        is TwinLinkView.Ended -> l.partner
        TwinLinkView.None -> null
    }

    /** Đã có liên kết đang mở (chờ trả lời hoặc đang hoạt động): không nhận thêm lời mời. */
    val isLinked: Boolean get() = link is TwinLinkView.Pending || link is TwinLinkView.Active
}

sealed interface TwinShotHomeAction {
    data object Back : TwinShotHomeAction
    data object Tick : TwinShotHomeAction
    data object MessageShown : TwinShotHomeAction

    // ghép đôi
    data object OpenPicker : TwinShotHomeAction
    data object ClosePicker : TwinShotHomeAction
    data class PickFriend(val friendId: String) : TwinShotHomeAction
    data class OpenInvite(val pairId: String) : TwinShotHomeAction
    data object SendInvite : TwinShotHomeAction
    data object AcceptInvite : TwinShotHomeAction
    data class DeclineInvite(val pairId: String) : TwinShotHomeAction
    data object RevokeInvite : TwinShotHomeAction
    data object DismissEnded : TwinShotHomeAction
    data object AskStop : TwinShotHomeAction
    data object OpenJournal : TwinShotHomeAction

    // lịch
    data object NewSchedule : TwinShotHomeAction
    data class Repropose(val scheduleId: String) : TwinShotHomeAction
    /** [seenVersion] = phiên bản đang hiện trên thẻ: đề xuất lại tới ngay trước khi bấm thì không được đồng ý thay (C02). */
    data class Answer(val scheduleId: String, val seenVersion: Int, val agree: Boolean) : TwinShotHomeAction
    data class AskCancelSchedule(val scheduleId: String) : TwinShotHomeAction
    data class OnceOnly(val scheduleId: String, val day: LocalDate) : TwinShotHomeAction
    data class FromToday(val scheduleId: String, val day: LocalDate) : TwinShotHomeAction
    data class AskCancelOccurrence(val scheduleId: String, val day: LocalDate) : TwinShotHomeAction
    data class AnswerOverride(val scheduleId: String, val day: LocalDate, val seenVersion: Int, val agree: Boolean) : TwinShotHomeAction
    data class SetLead(val minutes: Int) : TwinShotHomeAction

    // hộp thoại xác nhận
    data object ConfirmDialog : TwinShotHomeAction
    data object DismissDialog : TwinShotHomeAction

    // trình sửa lịch
    data class PickActivity(val activity: TwinActivity) : TwinShotHomeAction
    data class SetTitle(val value: String) : TwinShotHomeAction
    data class SetPrompt(val value: String) : TwinShotHomeAction
    data class SetDate(val date: LocalDate) : TwinShotHomeAction
    data class SetTime(val time: LocalTime) : TwinShotHomeAction
    data class SetDuration(val value: String) : TwinShotHomeAction
    data class SetMode(val mode: TwinMode) : TwinShotHomeAction
    data class SetRelayHours(val value: String) : TwinShotHomeAction
    data class SetRepeat(val repeat: TwinRepeat) : TwinShotHomeAction
    data object SubmitEditor : TwinShotHomeAction
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")

private val CLOCK_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm · dd/MM")

/**
 * Giờ của một lần hẹn trên hai đồng hồ (docx §10, §11): giờ trên máy này và "{HH:mm} theo giờ {zoneId}"
 * của múi giờ tạo lịch. Đổi múi giờ máy chỉ đổi dòng đầu, không dời cuộc hẹn.
 */
object TwinClockText {
    fun device(at: Instant, deviceZone: ZoneId): String = at.atZone(deviceZone).format(CLOCK_DAY)

    fun original(at: Instant, scheduleZone: ZoneId): String = TwinTime.zoneLine(at, scheduleZone)

    fun day(day: LocalDate): String = day.format(DAY)
}
