package vn.nhom2.lokap.domain.twinshot

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose

/** Hằng số chung của rules, app và test (CONTRACT §0). */
object TwinConst {
    const val WINDOW_SEC = 30
    const val SCOPE_VERSION = 1
    const val DEFAULT_LEAD_MIN = 15
    const val DEFAULT_RELAY_HOURS = 24
    const val LABEL_SUBMIT_MAX_SEC = 120L
    const val LABEL_TOL_MS = 2_000L
    const val TITLE_MAX = 60
    const val PROMPT_MAX = 200
    const val MESSAGE_MAX = 300
    const val CITY_MAX = 40
    const val DURATION_MIN = 5
    const val DURATION_MAX = 180
    const val RELAY_HOURS_MIN = 1
    const val RELAY_HOURS_MAX = 72
    const val UTC_OFFSET_MIN = -720
    const val UTC_OFFSET_MAX = 840
    const val CLOCK_OFFSET_MAX_MS = 86_400_000L
    val LEAD_CHOICES = listOf(5, 15, 30, 60)
}

enum class TwinPairStatus(val wire: String) {
    INVITED("invited"), ACTIVE("active"), ENDED("ended");
    companion object { fun of(wire: String?): TwinPairStatus? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinEndReason(val wire: String) {
    REVOKED("revoked"), DECLINED("declined"), STOPPED("stopped"), UNFRIENDED("unfriended");
    companion object { fun of(wire: String?): TwinEndReason? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinMode(val wire: String, val label: String) {
    SIMULTANEOUS("simultaneous", "Đồng thời"), SECRET("secret", "Bí mật"), RELAY("relay", "Tiếp nối");
    companion object { fun of(wire: String?): TwinMode? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinRepeat(val wire: String, val label: String) {
    NONE("none", "Một lần"), DAILY("daily", "Hằng ngày"), WEEKLY("weekly", "Hằng tuần");
    companion object { fun of(wire: String?): TwinRepeat? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinScheduleStatus(val wire: String) {
    PROPOSED("proposed"), AGREED("agreed"), DECLINED("declined"), CANCELLED("cancelled");
    companion object { fun of(wire: String?): TwinScheduleStatus? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinOverrideStatus(val wire: String) {
    PROPOSED("proposed"), AGREED("agreed"), DECLINED("declined");
    companion object { fun of(wire: String?): TwinOverrideStatus? = entries.firstOrNull { it.wire == wire } }
}

enum class TwinSessionStatus(val wire: String) {
    WAITING("waiting"), ARMED("armed"), DONE("done"), WITHDRAWN("withdrawn");
    companion object { fun of(wire: String?): TwinSessionStatus? = entries.firstOrNull { it.wire == wire } }
}

/** 5 thẻ hoạt động (docx §11). Biểu tượng mỗi thẻ đặt ở feature (Icons.Rounded.*), không kèm ảnh mẫu. */
enum class TwinActivity(val wire: String, val title: String, val prompt: String, val durationMin: Int, val howTo: String) {
    DINNER("dinner", "Cùng ăn tối", "Hôm nay bạn ăn món gì?", 45, "Chụp đĩa ăn từ trên xuống"),
    STUDY("study", "Một giờ học chung", "Bạn đang học gì?", 60, "Chụp bàn học và tay bạn"),
    SKY("sky", "Bầu trời lúc tan ca", "Trời chỗ bạn thế nào?", 15, "Ngước lên, chụp bầu trời"),
    COFFEE("coffee", "Hai tách cà phê", "Bạn đang uống gì?", 20, "Chụp tách cà phê trên tay"),
    DRAW("draw", "Cùng vẽ một vật", "Cùng vẽ một chiếc cốc", 30, "Chụp bức vẽ trên giấy");
    companion object { fun of(wire: String?): TwinActivity? = entries.firstOrNull { it.wire == wire } }
}

/** Mục đích xuất của nhật ký đôi được ghi trong `exportConsent` (D10′). */
val TWIN_EXPORT_PURPOSES: List<UsagePurpose> = listOf(UsagePurpose.PRINT, UsagePurpose.EXPORT_FILE)

data class TwinLock(val pairId: String, val generation: Long)

data class TwinPair(
    val id: String, val members: List<String>, val inviterId: String, val status: TwinPairStatus, val generation: Long,
    val friendSince: Instant?, val invitedAt: Instant?, val acceptedAt: Instant?, val endedAt: Instant?, val endedBy: String?,
    val endReason: TwinEndReason?
) {
    fun other(me: String) = members.first { it != me }
}

/** Quan hệ bạn bè đang thấy của cặp: [accepted] = `status == accepted`; null ở Flow = không có doc. */
data class FriendLink(val accepted: Boolean, val acceptedAt: Instant?)

/** Bạn bè còn đúng như lúc mời (mirror rules friendOk). */
fun TwinPair.friendOk(link: FriendLink?): Boolean = link != null && link.accepted && link.acceptedAt == friendSince

data class TwinTerms(
    val activity: TwinActivity, val title: String, val prompt: String, val mode: TwinMode,
    val startLocal: LocalDateTime, val zoneId: ZoneId, val durationMin: Int, val relayHours: Int, val repeat: TwinRepeat
)

data class TwinSchedule(
    val id: String, val pairId: String, val generation: Long, val terms: TwinTerms, val startAt: Instant,
    val version: Int, val proposedBy: String, val awaiting: String, val acceptedVersion: Int?, val status: TwinScheduleStatus,
    val replaces: String?, val fromDay: LocalDate?, val endDay: LocalDate?, val replacedBy: String?, val updatedBy: String?
)

data class TwinReplace(val scheduleId: String, val fromDay: LocalDate)

data class TwinOverride(
    val scheduleId: String, val day: LocalDate, val startLocal: LocalDateTime?, val startAt: Instant?,
    val cancelled: Boolean, val version: Int, val proposedBy: String, val awaiting: String, val acceptedVersion: Int?,
    val status: TwinOverrideStatus
)

data class TwinSession(
    val id: String, val pairId: String, val scheduleId: String, val day: LocalDate, val generation: Long,
    val scheduleVersion: Int, val activity: TwinActivity, val title: String, val mode: TwinMode, val windowSec: Int,
    val startAt: Instant, val durationMin: Int, val relayHours: Int, val deadline: Instant, val ready: Map<String, Instant>,
    val armedAt: Instant?, val submitted: Set<String>, val withdrawn: Set<String>, val switchVotes: Map<String, TwinMode>,
    val status: TwinSessionStatus
)

data class TwinShot(
    val uid: String, val sessionId: String, val imageUrl: String, val imagePublicId: String,
    val capturedAtDevice: Instant, val clockOffsetMs: Long?, val utcOffsetMin: Int, val submittedAt: Instant?,
    val message: String, val cityLabel: String?
)

data class TwinConsent(val state: ConsentState, val scopeVersion: Int, val updatedAt: Instant?)

data class TwinJournalDoc(
    val sessionId: String, val pairId: String, val generation: Long, val day: LocalDate,
    val activity: TwinActivity, val title: String, val members: List<String>,
    val consent: Map<String, Map<UsagePurpose, TwinConsent>>
)

sealed interface TwinLoad<out T> {
    data object Loading : TwinLoad<Nothing>
    data class Loaded<T>(val value: T) : TwinLoad<T>
    data object Gone : TwinLoad<Nothing>
}

sealed interface InviteOutcome {
    data class Sent(val pairId: String, val generation: Long) : InviteOutcome
    data class AlreadyInvited(val pair: TwinPair) : InviteOutcome
    data class Incoming(val pair: TwinPair) : InviteOutcome
    data class AlreadyActive(val pair: TwinPair) : InviteOutcome
}

data class TwinShotDraft(
    val ownerUid: String, val pairId: String, val generation: Long, val sessionId: String,
    val capturePath: String, val capturedAtDeviceMs: Long, val clockOffsetMs: Long?, val utcOffsetMin: Int,
    val message: String, val cityLabel: String?
)

enum class TwinPendingState {
    QUEUED, UPLOADING, EXPIRED, BLOCKED, FAILED;
    companion object { fun of(name: String?): TwinPendingState? = entries.firstOrNull { it.name == name } }
}

/** Ảnh đang chờ gửi trên máy (bảng `twin_pending_shots`). */
data class TwinPendingShot(
    val requestId: String, val ownerUid: String, val pairId: String, val generation: Long, val sessionId: String,
    val filePath: String, val capturedAtDeviceMs: Long, val clockOffsetMs: Long?, val utcOffsetMin: Int,
    val message: String, val cityLabel: String?, val state: TwinPendingState, val imageUrl: String?, val attempt: Int,
    val createdAt: Instant, val updatedAt: Instant
)

/** Ảnh đã gửi của chính mình (bảng `twin_sent_shots`, D9): tác giả vẫn giữ sau khi ngừng liên kết. */
data class TwinSentShot(
    val ownerUid: String, val sessionId: String, val pairId: String, val generation: Long, val requestId: String,
    val imageUrl: String, val localPath: String?, val capturedAt: Instant, val sentAt: Instant, val withdrawn: Boolean
)
