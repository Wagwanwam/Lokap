package vn.nhom2.lokap.domain.twinshot

import java.time.Duration
import java.time.Instant

/** Trạng thái hiển thị của một lần hẹn, suy ra trên máy (D6: không ai ghi `expired`). */
enum class TwinPhase(val label: String) {
    UPCOMING("Sắp tới"), OPEN("Mở phòng"), WAITING("Đang chờ bạn cùng hẹn"), ARMED("Đang chụp"), DONE("Hoàn tất"),
    WITHDRAWN("Đã rút ảnh"), EXPIRED("Đã hết hạn"), MISSED("Bỏ lỡ"), CANCELLED("Đã huỷ")
}

/**
 * §4.2. [scheduleCancelled] = lịch đã `cancelled`: chỉ các lần CHƯA có buổi và chưa bắt đầu thành CANCELLED,
 * lần đã qua giữ nguyên (C03).
 */
fun phase(occ: TwinOccurrence, session: TwinSession?, serverNow: Instant, scheduleCancelled: Boolean = false): TwinPhase {
    if (occ.cancelled) return TwinPhase.CANCELLED
    if (session == null) {
        if (scheduleCancelled && serverNow < occ.startAt) return TwinPhase.CANCELLED
        return when {
            serverNow < occ.startAt.minus(Duration.ofMinutes(TwinTime.ROOM_OPEN_MIN)) -> TwinPhase.UPCOMING
            serverNow <= occ.deadline -> TwinPhase.OPEN
            else -> TwinPhase.MISSED
        }
    }
    return when (session.status) {
        TwinSessionStatus.DONE -> TwinPhase.DONE
        TwinSessionStatus.WITHDRAWN -> TwinPhase.WITHDRAWN
        TwinSessionStatus.WAITING, TwinSessionStatus.ARMED -> when {
            serverNow <= session.deadline ->
                if (session.status == TwinSessionStatus.ARMED) TwinPhase.ARMED else TwinPhase.WAITING
            session.submitted.isEmpty() -> TwinPhase.MISSED
            else -> TwinPhase.EXPIRED
        }
    }
}
