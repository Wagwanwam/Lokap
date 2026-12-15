package vn.nhom2.lokap.domain.twinshot

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Toán thời gian của lịch hẹn (CONTRACT §4.1). Mọi lần lặp tính trong múi giờ GỐC của lịch bằng ZonedDateTime
 * (theo giờ mùa hè), rồi mới hiển thị theo múi giờ của máy. Đổi múi giờ máy không đổi startAt (C02).
 */
object TwinTime {
    const val WINDOW_SEC = 30
    const val ARM_DELAY_SEC = 5L
    const val READY_FRESH_SEC = 60L
    const val READY_BEAT_SEC = 20L
    const val READY_OPEN_MIN = 10L
    const val ROOM_OPEN_MIN = 60L
    const val DST_TOL_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    /** Giới hạn số ngày duyệt trong [occurrences] (chống vòng lặp quá dài khi khoảng thời gian lớn). */
    private const val MAX_SCAN_DAYS = 3_700L

    private val LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    /** Giờ tuyệt đối của một giờ đồng hồ trong [zone]. Khoảng trống (tiến giờ) → dời tới sau khoảng trống; chồng giờ → offset sớm hơn. */
    fun startAt(local: LocalDateTime, zone: ZoneId): Instant = ZonedDateTime.of(local, zone).toInstant()

    fun startAt(terms: TwinTerms): Instant = startAt(terms.startLocal, terms.zoneId)

    fun firstDay(s: TwinSchedule): LocalDate = s.terms.startLocal.toLocalDate()

    /** Mirror rules twinOccurs. */
    fun occurs(s: TwinSchedule, day: LocalDate): Boolean {
        val first = firstDay(s)
        if (day < first) return false
        if (s.endDay != null && day >= s.endDay) return false
        return when (s.terms.repeat) {
            TwinRepeat.NONE -> day == first
            TwinRepeat.DAILY -> true
            TwinRepeat.WEEKLY -> ChronoUnit.DAYS.between(first, day) % 7 == 0L
        }
    }

    /** Giờ bắt đầu danh nghĩa của lần lặp ngày [day] trong múi giờ của lịch (không xét ngoại lệ). */
    fun baseStart(s: TwinSchedule, day: LocalDate): Instant =
        startAt(LocalDateTime.of(day, s.terms.startLocal.toLocalTime()), s.terms.zoneId)

    /** null = không phải lần lặp, hoặc bị huỷ bởi ngoại lệ đã đồng ý. Chỉ dùng ngoại lệ khi status == AGREED. */
    fun occurrenceStart(s: TwinSchedule, day: LocalDate, override: TwinOverride?): Instant? {
        if (!occurs(s, day)) return null
        val o = override?.takeIf { it.status == TwinOverrideStatus.AGREED && it.day == day }
            ?: return baseStart(s, day)
        if (o.cancelled) return null
        return o.startAt ?: o.startLocal?.let { startAt(it, s.terms.zoneId) } ?: baseStart(s, day)
    }

    fun deadline(startAt: Instant, mode: TwinMode, durationMin: Int, relayHours: Int): Instant = when (mode) {
        TwinMode.RELAY -> startAt.plus(Duration.ofHours(relayHours.toLong()))
        TwinMode.SIMULTANEOUS, TwinMode.SECRET -> startAt.plus(Duration.ofMinutes(durationMin.toLong()))
    }

    fun deadline(s: TwinSchedule, startAt: Instant): Instant =
        deadline(startAt, s.terms.mode, s.terms.durationMin, s.terms.relayHours)

    /** Các lần lặp có giờ bắt đầu trong [from, to), theo thứ tự; lần bị huỷ vẫn có mặt với cancelled = true. */
    fun occurrences(s: TwinSchedule, overrides: Map<LocalDate, TwinOverride>, from: Instant, to: Instant): List<TwinOccurrence> {
        if (!from.isBefore(to)) return emptyList()
        val zone = s.terms.zoneId
        val first = firstDay(s)
        // Giờ danh nghĩa nằm trong ngày địa phương của nó ±1 ngày (giờ mùa hè); ngoại lệ có thể dời đi xa → thêm ngày của ngoại lệ.
        var lo = from.atZone(zone).toLocalDate().minusDays(1)
        if (lo < first) lo = first
        var hi = to.atZone(zone).toLocalDate().plusDays(1)
        s.endDay?.let { if (hi >= it) hi = it.minusDays(1) }
        if (ChronoUnit.DAYS.between(lo, hi) > MAX_SCAN_DAYS) hi = lo.plusDays(MAX_SCAN_DAYS)
        val days = sortedSetOf<LocalDate>()
        var d = lo
        while (d <= hi) {
            if (occurs(s, d)) days += d
            d = d.plusDays(if (s.terms.repeat == TwinRepeat.WEEKLY && occurs(s, d)) 7 else 1)
        }
        overrides.keys.filterTo(days) { occurs(s, it) }
        return days.mapNotNull { day ->
            val o = overrides[day]?.takeIf { it.status == TwinOverrideStatus.AGREED && it.day == day }
            val cancelled = o?.cancelled == true
            val start = if (cancelled) baseStart(s, day) else occurrenceStart(s, day, o) ?: return@mapNotNull null
            if (start < from || start >= to) return@mapNotNull null
            TwinOccurrence(s.id, day, start, deadline(s, start), overridden = o != null && !cancelled, cancelled = cancelled)
        }.sortedWith(compareBy({ it.startAt }, { it.scheduleId }, { it.day }))
    }

    /** Mirror rules twinOccurs + twinBaseStart (±1 giờ cho daily/weekly, đúng tuyệt đối cho none). */
    fun rulesAcceptStart(s: TwinSchedule, day: LocalDate, start: Instant): Boolean {
        if (!occurs(s, day)) return false
        if (s.terms.repeat == TwinRepeat.NONE) return start == s.startAt
        val k = ChronoUnit.DAYS.between(firstDay(s), day)
        return Math.abs(start.toEpochMilli() - s.startAt.toEpochMilli() - k * DAY_MS) <= DST_TOL_MS
    }

    /** Máy đồng ý kiểm: startAt lưu trong lịch phải đúng bằng startLocal + zoneId (§4.1). */
    fun startMatches(s: TwinSchedule): Boolean = startAt(s.terms) == s.startAt

    fun sessionId(scheduleId: String, day: LocalDate): String = TwinIds.sessionId(scheduleId, day)
    fun parseSessionId(id: String): Pair<String, LocalDate>? = TwinIds.parseSessionId(id)

    /** Hôm nay trong múi giờ [zone] theo giờ server [now]. */
    fun today(zone: ZoneId, now: Instant): LocalDate = now.atZone(zone).toLocalDate()

    /**
     * "Từ hôm nay": giờ địa phương lần đầu của điều khoản mới, vào hoặc sau [fromDay]. Hằng tuần giữ thứ trong tuần của
     * [TwinTerms.startLocal]; một lần / hằng ngày lấy ngày của startLocal nếu không sớm hơn [fromDay].
     */
    fun startLocalFrom(terms: TwinTerms, fromDay: LocalDate): LocalDateTime {
        val date = terms.startLocal.toLocalDate()
        val day = when {
            date >= fromDay -> date
            terms.repeat == TwinRepeat.WEEKLY -> fromDay.with(TemporalAdjusters.nextOrSame(date.dayOfWeek))
            else -> fromDay
        }
        return LocalDateTime.of(day, terms.startLocal.toLocalTime())
    }

    /** Phòng mở từ startAt − 60 phút tới hạn (§2.4 session.create). */
    fun roomOpen(occ: TwinOccurrence, serverNow: Instant): Boolean =
        !occ.cancelled && serverNow >= occ.startAt.minus(Duration.ofMinutes(ROOM_OPEN_MIN)) && serverNow <= occ.deadline

    /** Sẵn sàng / gửi ảnh được từ startAt − 10 phút tới hạn. */
    fun readyOpen(startAt: Instant, deadline: Instant, serverNow: Instant): Boolean =
        serverNow >= startAt.minus(Duration.ofMinutes(READY_OPEN_MIN)) && serverNow <= deadline

    /** Đếm ngược bắt đầu ở armedAt + 5 s; cửa sổ chụp [start, start + windowSec]. */
    fun windowStart(armedAt: Instant): Instant = armedAt.plusSeconds(ARM_DELAY_SEC)
    fun windowEnd(armedAt: Instant, windowSec: Int = WINDOW_SEC): Instant = windowStart(armedAt).plusSeconds(windowSec.toLong())

    /** Nhịp sẵn sàng còn tươi (≤ 60 s theo giờ server). */
    fun readyFresh(beat: Instant?, serverNow: Instant): Boolean =
        beat != null && !beat.isAfter(serverNow.plusSeconds(READY_FRESH_SEC)) &&
            Duration.between(beat, serverNow).seconds <= READY_FRESH_SEC

    // ---- hiển thị
    fun formatLocal(local: LocalDateTime): String = local.format(LOCAL)
    fun parseLocal(text: String): LocalDateTime? =
        if (text.length != 16) null else try { LocalDateTime.parse(text, LOCAL) } catch (_: Exception) { null }

    /** Giờ [at] trên đồng hồ của múi giờ [zone] (thường là ZoneId.systemDefault() của máy). */
    fun display(at: Instant, zone: ZoneId): ZonedDateTime = at.atZone(zone)

    fun hm(at: Instant, zone: ZoneId): String = at.atZone(zone).format(HM)

    /** "{HH:mm} theo giờ {zoneId}" cho dòng phụ của lịch. */
    fun zoneLine(at: Instant, zone: ZoneId): String = "${hm(at, zone)} theo giờ ${zone.id}"
}

data class TwinOccurrence(
    val scheduleId: String, val day: LocalDate, val startAt: Instant, val deadline: Instant,
    val overridden: Boolean, val cancelled: Boolean
) {
    val sessionId: String get() = TwinTime.sessionId(scheduleId, day)
}
