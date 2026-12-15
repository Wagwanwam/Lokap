package vn.nhom2.lokap.domain.studio

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Every(val label: String, private val months: Long, private val weeks: Long = 0) {
    WEEK("Mỗi tuần", 0, 1), MONTH("Mỗi tháng", 1), QUARTER("Mỗi 3 tháng", 3), YEAR("Mỗi năm", 12);

    internal fun after(start: LocalDate, times: Long): LocalDate = start.plusMonths(months * times).plusWeeks(weeks * times)
}

private const val HOUR = 9

/** Kỳ nhắc đầu tiên sau [now], tính từ ngày gốc nên không trượt ngày. Kỳ đã lỡ thì bỏ qua, không dồn. */
fun nextDue(start: LocalDate, every: Every, now: Instant, zone: ZoneId): Instant =
    generateSequence(1L) { it + 1 }.map { every.after(start, it).atTime(HOUR, 0).atZone(zone).toInstant() }.first { it > now }
