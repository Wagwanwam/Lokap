package vn.nhom2.lokap.domain.collab

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * Album chung hiển thị và nhập ngày theo dd/MM/yyyy (15/12). Firestore vẫn lưu yyyy-MM-dd vì rules so sánh chuỗi.
 */
object TripDates {
    private val day = DateTimeFormatter.ofPattern("dd/MM/uuuu")
    private val time = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")
    private val typed = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)

    /** "2026-12-15" → "15/12/2026". Chuỗi không phải ngày thì giữ nguyên. */
    fun show(iso: String): String = runCatching { LocalDate.parse(iso).format(day) }.getOrDefault(iso)

    /** "15/12/2026" hoặc "5/1/2026" → "2026-12-15". Sai ngày (31/02) hoặc sai dạng thì null. */
    fun parse(text: String): String? = runCatching { LocalDate.parse(text.trim(), typed).toString() }.getOrNull()

    fun show(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String = at.atZone(zone).format(time)

    /** Chỉ ngày dd/MM/yyyy của một thời điểm (ngày vào nhóm), theo múi giờ máy. */
    fun showDay(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String = at.atZone(zone).format(day)

    fun range(start: String, end: String) = if (start == end) show(start) else "${show(start)} – ${show(end)}"
}
