package vn.nhom2.lokap.domain.twinshot

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Một nhắc hẹn cục bộ cần có (bảng `twin_reminders`). */
data class TwinReminder(
    val pairId: String, val generation: Long, val scheduleId: String, val sessionId: String,
    val startAt: Instant, val fireAt: Instant
)

data class TwinReminderDiff(val schedule: List<TwinReminder>, val cancel: List<String>)

/** Lập lịch nhắc thuần (§5.5 TwinReminderSync). */
object TwinReminderPlan {
    val HORIZON: Duration = Duration.ofDays(8)

    fun fireAt(startAt: Instant, leadMin: Int): Instant = startAt.minus(Duration.ofMinutes(leadMin.toLong()))

    /**
     * Lần kế tiếp chưa tới giờ nhắc của mỗi lịch `agreed` (đúng [generation] nếu có), với `startAt − lead > now`.
     * Lần bị huỷ không được nhắc. Cặp không mở ([open] = false) → không nhắc gì.
     * [overrides]: scheduleId → (ngày → ngoại lệ).
     */
    fun plan(
        now: Instant, schedules: List<TwinSchedule>, overrides: Map<String, Map<LocalDate, TwinOverride>>,
        leadMin: Int = TwinConst.DEFAULT_LEAD_MIN, horizon: Duration = HORIZON, open: Boolean = true, generation: Long? = null
    ): List<TwinReminder> {
        if (!open) return emptyList()
        val lead = Duration.ofMinutes(leadMin.toLong())
        return schedules.asSequence()
            .filter { it.status == TwinScheduleStatus.AGREED && (generation == null || it.generation == generation) }
            .mapNotNull { s ->
                TwinTime.occurrences(s, overrides[s.id].orEmpty(), now.plus(lead), now.plus(horizon).plus(lead))
                    .firstOrNull { !it.cancelled && fireAt(it.startAt, leadMin) > now }
                    ?.let { TwinReminder(s.pairId, s.generation, s.id, it.sessionId, it.startAt, fireAt(it.startAt, leadMin)) }
            }
            .sortedBy { it.fireAt }
            .toList()
    }

    /** So với nhắc đang có ([existing]: sessionId → fireAt): xếp mới/đổi giờ, huỷ cái không còn. */
    fun diff(existing: Map<String, Instant>, planned: List<TwinReminder>): TwinReminderDiff {
        val wanted = planned.associateBy { it.sessionId }
        return TwinReminderDiff(
            schedule = planned.filter { existing[it.sessionId] != it.fireAt },
            cancel = existing.keys.filter { it !in wanted }.sorted()
        )
    }
}
