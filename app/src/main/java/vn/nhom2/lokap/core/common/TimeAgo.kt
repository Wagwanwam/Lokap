package vn.nhom2.lokap.core.common

import java.time.Duration
import java.time.Instant
import java.time.Period
import java.time.ZoneOffset

/** Tháng và năm đếm theo lịch giờ Việt Nam, cùng mốc với AuthValidators. */
private val CALENDAR_OFFSET: ZoneOffset = ZoneOffset.ofHours(7)

fun formatTimeAgo(
    instant: Instant,
    now: Instant,
    isDelayedShot: Boolean = false
): String {
    val duration = Duration.between(instant, now)
    if (duration.isNegative || duration.seconds < 60) {
        return "vừa xong"
    }
    val minutes = duration.toMinutes()
    if (minutes < 60) {
        return "$minutes phút trước"
    }
    val hours = duration.toHours()
    if (hours < 24) {
        return "$hours giờ trước"
    }
    val days = duration.toDays()
    if (days < 30) {
        return if (isDelayedShot) "chụp $days ngày trước" else "$days ngày trước"
    }
    // Đếm tháng/năm theo lịch thay vì quy đổi 30 ngày một tháng: 360–364 ngày vẫn là 11 tháng,
    // chỉ đủ 12 tháng lịch mới thành "1 năm" (năm nhuận cũng đúng).
    val period = Period.between(
        instant.atOffset(CALENDAR_OFFSET).toLocalDate(),
        now.atOffset(CALENDAR_OFFSET).toLocalDate()
    )
    val months = period.toTotalMonths()
    if (months < 12) {
        return "${months.coerceAtLeast(1)} tháng trước"
    }
    return "${period.years} năm trước"
}
