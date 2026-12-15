package vn.nhom2.lokap.feature.twinshot.session

import java.time.Duration
import java.time.Instant
import vn.nhom2.lokap.domain.twinshot.ShotTiming
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinStudio
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.domain.twinshot.corrected
import vn.nhom2.lokap.domain.twinshot.displayMode
import vn.nhom2.lokap.domain.twinshot.simultaneousLabel

/** Đếm ngược của kiểu Đồng thời (§2.4): bắt đầu ở armedAt + 5 s, cửa sổ 30 s, theo giờ server ước lượng. */
sealed interface TwinCountdown {
    /** Còn [seconds] giây (làm tròn lên) tới lúc bắt đầu. */
    data class Starting(val seconds: Long) : TwinCountdown
    /** Đang trong cửa sổ chụp, còn [seconds] giây. */
    data class Window(val seconds: Long) : TwinCountdown
    data object Over : TwinCountdown
}

/** Toán thuần của phòng chụp, không dùng kiểu Android (test trên JVM). */
object TwinRoomLogic {
    /** Phiếu "đã sẵn sàng" của bạn kia coi là còn tươi trong 55 s (chừa 5 s cho rules 60 s). */
    const val ARM_FRESH_SEC = 55L

    fun countdown(armedAt: Instant, windowSec: Int, serverNow: Instant): TwinCountdown {
        val start = TwinTime.windowStart(armedAt)
        val end = TwinTime.windowEnd(armedAt, windowSec)
        return when {
            serverNow < start -> TwinCountdown.Starting(ceilSeconds(Duration.between(serverNow, start)))
            serverNow <= end -> TwinCountdown.Window(ceilSeconds(Duration.between(serverNow, end)))
            else -> TwinCountdown.Over
        }
    }

    private fun ceilSeconds(d: Duration): Long = (d.toMillis() + 999) / 1000

    fun fresh(beat: Instant?, serverNow: Instant, maxSec: Long = ARM_FRESH_SEC): Boolean =
        beat != null && Duration.between(beat, serverNow).seconds <= maxSec && !beat.isAfter(serverNow.plusSeconds(maxSec))

    /**
     * Một lượt chụp còn khớp cửa sổ Đồng thời không (cùng điều kiện từng ảnh của §4.3).
     * Ảnh chưa nộp ([ShotTiming.submittedAt] null) còn khớp nếu vẫn kịp nộp trong 120 s tính theo [serverNow].
     */
    fun fits(armedAt: Instant?, windowSec: Int, t: ShotTiming, serverNow: Instant): Boolean {
        if (armedAt == null) return false
        val c = t.corrected() ?: return false
        val lo = TwinTime.windowStart(armedAt).minusMillis(TwinConst.LABEL_TOL_MS)
        val hi = TwinTime.windowEnd(armedAt, windowSec).plusMillis(TwinConst.LABEL_TOL_MS)
        if (c < lo || c > hi) return false
        val sub = t.submittedAt ?: serverNow
        val lag = Duration.between(c, sub).toMillis()
        return lag + TwinConst.LABEL_TOL_MS >= 0 && lag <= TwinConst.LABEL_SUBMIT_MAX_SEC * 1_000L
    }

    /**
     * C06: hỏi đổi sang Tiếp nối khi buổi Đồng thời có ít nhất một lượt mà không xác nhận được chụp đồng thời.
     * [timings] = lượt đã biết giờ chụp theo uid (ảnh đã nộp đọc được, hoặc ảnh chờ gửi của mình).
     * Người chưa có lượt nào mà cửa sổ đã qua (+2 s) cũng tính là trễ.
     */
    fun askRelay(session: TwinSession, members: List<String>, timings: Map<String, ShotTiming>, serverNow: Instant): Boolean {
        if (session.mode != TwinMode.SIMULTANEOUS || session.displayMode(members) == TwinMode.RELAY) return false
        if (session.status == TwinSessionStatus.WITHDRAWN) return false
        if (session.submitted.isEmpty() && timings.isEmpty()) return false
        val armedAt = session.armedAt ?: return true
        if (session.status == TwinSessionStatus.DONE) {
            val a = timings[members.getOrNull(0)]
            val b = timings[members.getOrNull(1)]
            return a != null && b != null && !simultaneousLabel(armedAt, session.windowSec, a, b)
        }
        val windowOver = serverNow > TwinTime.windowEnd(armedAt, session.windowSec).plusMillis(TwinConst.LABEL_TOL_MS)
        return members.any { uid ->
            val t = timings[uid]
            when {
                t != null -> !fits(armedAt, session.windowSec, t, serverNow)
                uid in session.submitted -> false // đã nộp nhưng chưa đọc được giờ: chờ đọc
                else -> windowOver
            }
        }
    }

    /** Ảnh chờ gửi duy nhất hiển thị cho buổi này: bỏ qua khi lượt của mình đã lên server (gửi lại không tạo cặp thứ hai). */
    fun pendingFor(rows: List<TwinPendingShot>, sessionId: String, generation: Long?, submittedByMe: Boolean): TwinPendingShot? {
        if (submittedByMe) return null
        return rows.filter { it.sessionId == sessionId && (generation == null || it.generation == generation) }
            .maxByOrNull { it.createdAt }
    }

    fun TwinPendingShot.isLive(): Boolean = state != TwinPendingState.EXPIRED

    fun TwinPendingShot.timing(): ShotTiming = ShotTiming(Instant.ofEpochMilli(capturedAtDeviceMs), clockOffsetMs, null)

    fun localTime(capturedAt: Instant, utcOffsetMin: Int) = TwinStudio.localTime(capturedAt, utcOffsetMin)
}
