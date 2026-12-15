package vn.nhom2.lokap.data.twinshot

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShotDraft
import vn.nhom2.lokap.domain.twinshot.TwinTime

/**
 * Quyết định thuần của phòng chụp và worker gửi ảnh (CONTRACT §2.4–2.5), tách khỏi Firestore/WorkManager để test trên JVM.
 * Mọi điều kiện ở đây phản chiếu rules §3.6; rules vẫn là chốt chặn cuối.
 */
internal object TwinRoomPlan {

    private val LIVE = setOf(TwinSessionStatus.WAITING, TwinSessionStatus.ARMED)
    fun live(s: TwinSession): Boolean = s.status in LIVE

    // ------------------------------------------------------------ session.create (§2.4)

    /** Giá trị doc buổi hẹn mới, khớp rules validNew (sao chép từ lịch đã chốt + ngoại lệ đã đồng ý). */
    data class NewSession(
        val generation: Long, val scheduleVersion: Int, val activity: TwinActivity, val title: String, val mode: TwinMode,
        val startAt: Instant, val durationMin: Int, val relayHours: Int, val deadline: Instant
    )

    /** Ném [AppException] khi lịch/cặp không cho tạo buổi (huỷ lần này, không phải ngày hẹn, lịch đổi, liên kết đóng). */
    fun newSession(pair: TwinPair?, schedule: TwinSchedule?, override: TwinOverride?, day: LocalDate): NewSession {
        if (pair == null || pair.status != TwinPairStatus.ACTIVE) throw AppException("Liên kết đã kết thúc")
        if (schedule == null || schedule.status != TwinScheduleStatus.AGREED || schedule.generation != pair.generation)
            throw AppException("Lịch đã thay đổi")
        val version = schedule.acceptedVersion ?: throw AppException("Lịch đã thay đổi")
        val start = TwinTime.occurrenceStart(schedule, day, override)
            ?: throw AppException(if (override?.cancelled == true) "Lần hẹn này đã huỷ" else "Lịch đã thay đổi")
        val t = schedule.terms
        return NewSession(
            generation = schedule.generation, scheduleVersion = version, activity = t.activity, title = t.title, mode = t.mode,
            startAt = start, durationMin = t.durationMin, relayHours = t.relayHours,
            deadline = TwinTime.deadline(start, t.mode, t.durationMin, t.relayHours)
        )
    }

    /** Bản [TwinSession] vừa tạo (chưa đọc lại từ server). */
    fun created(n: NewSession, pairId: String, sessionId: String): TwinSession? {
        val (scheduleId, day) = TwinIds.parseSessionId(sessionId) ?: return null
        return TwinSession(
            id = sessionId, pairId = pairId, scheduleId = scheduleId, day = day, generation = n.generation,
            scheduleVersion = n.scheduleVersion, activity = n.activity, title = n.title, mode = n.mode,
            windowSec = TwinConst.WINDOW_SEC, startAt = n.startAt, durationMin = n.durationMin, relayHours = n.relayHours,
            deadline = n.deadline, ready = emptyMap(), armedAt = null, submitted = emptySet(), withdrawn = emptySet(),
            switchVotes = emptyMap(), status = TwinSessionStatus.WAITING
        )
    }

    /** Rules từ chối tạo buổi: đoán lý do theo giờ (§2.4). */
    fun openDeniedMessage(now: Instant, start: Instant?, deadline: Instant?): String = when {
        start != null && now < start.minus(Duration.ofMinutes(TwinTime.ROOM_OPEN_MIN)) -> "Chưa tới giờ mở phòng"
        deadline != null && now > deadline -> "Buổi hẹn đã hết hạn"
        else -> "Lịch đã thay đổi"
    }

    // ------------------------------------------------------------ ready / arm (§2.4)

    /** null = được gửi nhịp sẵn sàng; khác null = câu báo vì sao không. */
    fun readyProblem(s: TwinSession, serverNow: Instant): String? = when {
        !live(s) -> "Buổi hẹn đã kết thúc"
        serverNow < s.startAt.minus(Duration.ofMinutes(TwinTime.READY_OPEN_MIN)) -> "Chưa tới giờ"
        serverNow > s.deadline -> "Buổi hẹn đã hết hạn"
        else -> null
    }

    enum class ArmStep { ARM, ALREADY, NOT_YET }

    /** arm chỉ ở Đồng thời, khi buổi đang chờ, chưa có mốc chung và nhịp của bạn kia còn trong 60 s (rules arm()). */
    fun armStep(s: TwinSession, other: String, serverNow: Instant): ArmStep {
        if (s.armedAt != null) return ArmStep.ALREADY
        if (s.mode != TwinMode.SIMULTANEOUS || s.status != TwinSessionStatus.WAITING) return ArmStep.NOT_YET
        val theirs = s.ready[other] ?: return ArmStep.NOT_YET
        if (theirs < serverNow.minusSeconds(TwinTime.READY_FRESH_SEC)) return ArmStep.NOT_YET
        if (readyProblem(s, serverNow) != null) return ArmStep.NOT_YET
        return ArmStep.ARM
    }

    // ------------------------------------------------------------ vote / applyMode (§2.5, D19)

    sealed interface VoteStep {
        data class Apply(val mode: TwinMode, val deadline: Instant) : VoteStep
        data class Vote(val mode: TwinMode) : VoteStep
        data object Retract : VoteStep
        data object Noop : VoteStep
        data class Reject(val message: String) : VoteStep
    }

    fun voteStep(s: TwinSession, me: String, other: String, mode: TwinMode?, serverNow: Instant): VoteStep {
        if (mode == null) return if (me in s.switchVotes) VoteStep.Retract else VoteStep.Noop
        if (mode == s.mode) return VoteStep.Noop
        if (s.status == TwinSessionStatus.DONE) {
            // D19: chỉ đổi nhãn Đồng thời → Tiếp nối sau khi đã đủ hai ảnh, không ghi lại mode
            if (s.mode != TwinMode.SIMULTANEOUS || mode != TwinMode.RELAY) return VoteStep.Reject("Buổi hẹn đã kết thúc")
            return if (s.switchVotes[me] == mode) VoteStep.Noop else VoteStep.Vote(mode)
        }
        if (!live(s)) return VoteStep.Reject("Buổi hẹn đã kết thúc")
        if (serverNow > s.deadline) return VoteStep.Reject("Buổi hẹn đã hết hạn")
        if (mode == TwinMode.SIMULTANEOUS && s.submitted.isNotEmpty())
            return VoteStep.Reject("Đã có ảnh gửi, không đổi sang Đồng thời được")
        if (s.switchVotes[other] == mode) {
            val deadline = TwinTime.deadline(s.startAt, mode, s.durationMin, s.relayHours)
            if (!deadline.isAfter(serverNow)) return VoteStep.Reject("Đổi kiểu này thì buổi hẹn đã hết hạn")
            return VoteStep.Apply(mode, deadline)
        }
        return if (s.switchVotes[me] == mode) VoteStep.Noop else VoteStep.Vote(mode)
    }

    // ------------------------------------------------------------ withdraw (§2.5)

    enum class WithdrawStep { WITHDRAW, ALREADY }

    fun withdrawStep(s: TwinSession?, me: String, myShotExists: Boolean): WithdrawStep = when {
        s == null -> throw AppException("Liên kết đã kết thúc")
        myShotExists && me in s.submitted -> WithdrawStep.WITHDRAW
        !myShotExists && me in s.withdrawn -> WithdrawStep.ALREADY
        else -> throw AppException("Bạn chưa gửi ảnh ở buổi này")
    }

    // ------------------------------------------------------------ queueShot (§2.5)

    /** Kiểm và chuẩn hoá ảnh nháp trước khi xếp hàng. [liveSessions] = buổi đang có ảnh chờ gửi, [sentSessions] = đã gửi. */
    fun cleanDraft(draft: TwinShotDraft, me: String, liveSessions: Set<String>, sentSessions: Set<String>): TwinShotDraft {
        if (draft.ownerUid != me) throw AppException("Hãy đăng nhập lại", AppException.Reason.NOT_SIGNED_IN)
        if (TwinIds.parseSessionId(draft.sessionId) == null || TwinIds.members(draft.pairId)?.contains(me) != true)
            throw AppException("Buổi hẹn không hợp lệ")
        if (draft.sessionId in liveSessions) throw AppException("Ảnh trước đang chờ gửi")
        if (draft.sessionId in sentSessions) throw AppException("Bạn đã gửi ảnh cho buổi này")
        val message = draft.message.trim()
        if (message.length > TwinConst.MESSAGE_MAX) throw AppException("Lời nhắn tối đa ${TwinConst.MESSAGE_MAX} ký tự")
        val city = draft.cityLabel?.trim()?.takeIf { it.isNotEmpty() }
        if (city != null && city.length > TwinConst.CITY_MAX) throw AppException("Tên thành phố tối đa ${TwinConst.CITY_MAX} ký tự")
        if (draft.utcOffsetMin !in TwinConst.UTC_OFFSET_MIN..TwinConst.UTC_OFFSET_MAX) throw AppException("Múi giờ của máy không hợp lệ")
        val offset = draft.clockOffsetMs?.takeIf { it in -TwinConst.CLOCK_OFFSET_MAX_MS..TwinConst.CLOCK_OFFSET_MAX_MS }
        return draft.copy(message = message, cityLabel = city, clockOffsetMs = offset)
    }

    // ------------------------------------------------------------ upload worker (§2.5, §5.5, D6)

    /** Sau hạn bao lâu thì worker coi chắc chắn là hết hạn mà không cần thử ghi (giờ máy có thể lệch). */
    val EXPIRE_GRACE: Duration = Duration.ofMinutes(2)

    enum class PreStep { GO, SKIP, BLOCKED, EXPIRED }

    /**
     * Trước khi tải ảnh: đúng chủ, cặp active, cùng generation, còn là bạn như lúc mời (canSendAs). Buổi đã rút / khác
     * generation → BLOCKED; quá hạn rõ ràng → EXPIRED (khỏi tải ảnh vô ích). Hàng đã ở trạng thái cuối → SKIP.
     */
    fun preflight(
        signedInUid: String?, ownerUid: String, generation: Long, state: TwinPendingState,
        pair: TwinPair?, friend: FriendLink?, session: TwinSession?, serverNow: Instant
    ): PreStep = when {
        state != TwinPendingState.QUEUED && state != TwinPendingState.UPLOADING -> PreStep.SKIP
        !TwinGuards.canSendAs(signedInUid, ownerUid, pair, friend, generation) -> PreStep.BLOCKED
        session != null && (session.status == TwinSessionStatus.WITHDRAWN || session.generation != generation) -> PreStep.BLOCKED
        session != null && live(session) && serverNow > session.deadline.plus(EXPIRE_GRACE) -> PreStep.EXPIRED
        else -> PreStep.GO
    }

    /** URL + public id Cloudinary trả về phải đúng `lokap/twinshot/<uid>/<requestId>` (rules validShot). */
    fun uploadMatches(uid: String, requestId: String, publicId: String, url: String): Boolean {
        val expected = TwinIds.imagePublicId(uid, requestId)
        if (publicId != expected) return false
        return Regex("^https://res[.]cloudinary[.]com/[A-Za-z0-9_-]+/image/upload/(v[0-9]+/)?" + Regex.escape(expected) + "[.]jpg$")
            .matches(url)
    }

    sealed interface SubmitStep {
        data object AlreadySent : SubmitStep
        data class Closed(val status: TwinSessionStatus?) : SubmitStep
        data object First : SubmitStep
        /** Bạn kia đã gửi: lượt này đóng buổi (done) và tạo nhật ký cùng giao dịch. */
        data object Second : SubmitStep
    }

    /** §2.5 shot.submit: lượt thứ hai chỉ dựa vào `submitted` của bạn kia, không bao giờ đọc ảnh của bạn kia. */
    fun submitStep(session: TwinSession?, myShotExists: Boolean, other: String): SubmitStep = when {
        myShotExists -> SubmitStep.AlreadySent
        session == null -> SubmitStep.Closed(null)
        !live(session) -> SubmitStep.Closed(session.status)
        other in session.submitted -> SubmitStep.Second
        else -> SubmitStep.First
    }

    /** Nộp bị từ chối vì bạn kia vừa nộp cùng lúc: buổi còn nhận, mình chưa có lượt, bạn kia đã có → nộp lại là lượt hai. */
    fun raceLost(s: TwinSession, me: String, other: String): Boolean = live(s) && me !in s.submitted && other in s.submitted

    /** Lỗi không phải PERMISSION_DENIED: lỗi tạm thời thử lại tới [TwinGuards.MAX_ATTEMPTS] lần rồi FAILED (giữ ảnh). */
    fun afterError(retryable: Boolean, attempt: Int, maxAttempts: Int = TwinGuards.MAX_ATTEMPTS): TwinPendingState? =
        if (retryable && attempt + 1 < maxAttempts) null else TwinPendingState.FAILED

    /** Giờ server ước lượng của worker: giờ máy + độ lệch đã đo lúc chụp (không có thì coi như 0). */
    fun serverNow(wall: Instant, clockOffsetMs: Long?): Instant = wall.plusMillis(clockOffsetMs ?: 0L)
}
