package vn.nhom2.lokap.domain.collab

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

enum class TripStatus { UPCOMING, ONGOING, DONE }

/**
 * Lịch Album chung (15/12): ngày album và ngày chặng chỉ chọn từ hôm nay trở đi; ngày chụp không quá hôm nay.
 * Ngày đã lưu từ trước vẫn hợp lệ khi sửa (chỉ đổi tên album không bị khoá). Rules không ép luật này.
 */
object TripDateRules {
    fun status(info: TripInfo, today: LocalDate): TripStatus = when {
        today < LocalDate.parse(info.start) -> TripStatus.UPCOMING
        today > LocalDate.parse(info.end) -> TripStatus.DONE
        else -> TripStatus.ONGOING
    }

    fun startAllowed(day: LocalDate, today: LocalDate, saved: LocalDate?): Boolean = day >= today || day == saved

    fun endAllowed(day: LocalDate, start: LocalDate, today: LocalDate, saved: LocalDate?): Boolean =
        day >= start && (day >= today || day == saved)

    /** null khi album đã qua ngày kết thúc: không còn ngày nào cho chặng mới. */
    fun stageRange(info: TripInfo, today: LocalDate): ClosedRange<LocalDate>? {
        val from = maxOf(LocalDate.parse(info.start), today)
        val to = LocalDate.parse(info.end)
        return if (from <= to) from..to else null
    }

    fun stageAllowed(day: LocalDate, info: TripInfo, today: LocalDate, saved: LocalDate?): Boolean =
        stageRange(info, today)?.contains(day) == true ||
            (day == saved && day in LocalDate.parse(info.start)..LocalDate.parse(info.end))

    /** null khi album chưa bắt đầu: chưa có ảnh nào chụp trong chuyến được. */
    fun takenRange(info: TripInfo, today: LocalDate): ClosedRange<LocalDate>? {
        val from = LocalDate.parse(info.start)
        val to = minOf(LocalDate.parse(info.end), today)
        return if (from <= to) from..to else null
    }

    /** DatePicker của Material 3 đếm ngày bằng mili-giây lúc nửa đêm UTC. */
    /**
     * Khoảng năm của cuốn lịch: phủ ngày đang chọn, ngày mở và [earliest] (ngày sớm nhất được chọn, ví dụ ngày bắt
     * đầu album khi chọn ngày chụp), thêm 5 năm tới. Material 3 văng nếu ngày đã chọn nằm ngoài khoảng này.
     */
    fun pickerYears(day: LocalDate?, opensAt: LocalDate, earliest: LocalDate?): IntRange {
        val known = listOfNotNull(day, opensAt, earliest)
        return known.minOf { it.year }..maxOf(known.maxOf { it.year }, opensAt.year + 5)
    }

    fun toPickerMillis(day: LocalDate): Long = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun fromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
}
