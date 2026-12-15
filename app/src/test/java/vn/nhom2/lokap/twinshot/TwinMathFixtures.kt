package vn.nhom2.lokap.twinshot

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinTerms
import vn.nhom2.lokap.domain.twinshot.TwinTime

/** Dữ liệu dựng sẵn cho test toán thời gian TwinShot. */
internal object TwinMathFixtures {
    val HCM: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    val TOKYO: ZoneId = ZoneId.of("Asia/Tokyo")
    val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
    const val A = "alice"
    const val B = "bob"
    const val PAIR = "alice_bob"
    const val SID = "0123456789abcdef0123456789abcdef"

    fun z(text: String): Instant = Instant.parse(text)
    fun d(text: String): LocalDate = LocalDate.parse(text)

    fun schedule(
        startLocal: String, zone: ZoneId, repeat: TwinRepeat, mode: TwinMode = TwinMode.SIMULTANEOUS,
        durationMin: Int = 45, relayHours: Int = 24, id: String = SID, endDay: String? = null,
        status: TwinScheduleStatus = TwinScheduleStatus.AGREED, generation: Long = 1
    ): TwinSchedule {
        val terms = TwinTerms(
            TwinActivity.DINNER, "Cùng ăn tối", "Hôm nay bạn ăn món gì?", mode,
            LocalDateTime.parse(startLocal), zone, durationMin, relayHours, repeat
        )
        return TwinSchedule(
            id, PAIR, generation, terms, TwinTime.startAt(terms), version = 1, proposedBy = A, awaiting = B,
            acceptedVersion = if (status == TwinScheduleStatus.AGREED) 1 else null, status = status,
            replaces = null, fromDay = null, endDay = endDay?.let(::d), replacedBy = null, updatedBy = B
        )
    }

    fun override(
        s: TwinSchedule, day: String, startLocal: String?, status: TwinOverrideStatus = TwinOverrideStatus.AGREED,
        cancelled: Boolean = false
    ): TwinOverride {
        val local = startLocal?.let(LocalDateTime::parse)
        return TwinOverride(
            s.id, d(day), local, local?.let { TwinTime.startAt(it, s.terms.zoneId) }, cancelled, version = 1,
            proposedBy = A, awaiting = B, acceptedVersion = if (status == TwinOverrideStatus.AGREED) 1 else null, status = status
        )
    }

    fun session(
        startAt: Instant, deadline: Instant, status: TwinSessionStatus, submitted: Set<String> = emptySet(),
        armedAt: Instant? = null, day: String = "2026-12-19"
    ) = TwinSession(
        TwinTime.sessionId(SID, d(day)), PAIR, SID, d(day), 1, 1, TwinActivity.DINNER, "Cùng ăn tối",
        TwinMode.SIMULTANEOUS, 30, startAt, 45, 24, deadline, emptyMap(), armedAt, submitted, emptySet(), emptyMap(), status
    )
}
