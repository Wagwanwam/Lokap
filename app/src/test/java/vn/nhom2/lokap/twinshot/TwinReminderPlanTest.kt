package vn.nhom2.lokap.twinshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinReminderPlan
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.twinshot.TwinMathFixtures.BERLIN
import vn.nhom2.lokap.twinshot.TwinMathFixtures.HCM
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.override
import vn.nhom2.lokap.twinshot.TwinMathFixtures.schedule
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

class TwinReminderPlanTest {
    private val daily = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)

    @Test fun nextOccurrenceWithDefaultLead() {
        val plan = TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), emptyMap())
        val r = plan.single()
        assertEquals("${SID}_2026-12-19", r.sessionId)
        assertEquals(z("2026-12-19T12:00:00Z"), r.startAt)
        assertEquals(z("2026-12-19T11:45:00Z"), r.fireAt)
    }

    @Test fun leadFromPrefs_andPastFireTimeMovesToNextDay() {
        assertEquals(z("2026-12-19T11:00:00Z"), TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), emptyMap(), leadMin = 60).single().fireAt)
        // 11:50Z: giờ nhắc 15 phút (11:45Z) đã qua → nhắc buổi ngày mai.
        val next = TwinReminderPlan.plan(z("2026-12-19T11:50:00Z"), listOf(daily), emptyMap()).single()
        assertEquals("${SID}_2026-12-20", next.sessionId)
        // Nhắc 5 phút thì vẫn kịp buổi hôm nay.
        assertEquals("${SID}_2026-12-19", TwinReminderPlan.plan(z("2026-12-19T11:50:00Z"), listOf(daily), emptyMap(), leadMin = 5).single().sessionId)
    }

    @Test fun overrideMovedOrCancelled_C03() {
        val moved = override(daily, "2026-12-19", "2026-12-19T21:00")
        assertEquals(z("2026-12-19T13:45:00Z"),
            TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), mapOf(SID to mapOf(moved.day to moved))).single().fireAt)
        val cancelled = override(daily, "2026-12-19", null, cancelled = true)
        val r = TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), mapOf(SID to mapOf(cancelled.day to cancelled))).single()
        assertEquals("lần bị huỷ không nhắc", "${SID}_2026-12-20", r.sessionId)
    }

    @Test fun endDayAndStatusAndStop() {
        val ended = daily.copy(endDay = java.time.LocalDate.parse("2026-12-20"))
        assertTrue(TwinReminderPlan.plan(z("2026-12-20T00:00:00Z"), listOf(ended), emptyMap()).isEmpty())
        assertTrue(TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily.copy(status = TwinScheduleStatus.CANCELLED)), emptyMap()).isEmpty())
        assertTrue(TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily.copy(status = TwinScheduleStatus.PROPOSED)), emptyMap()).isEmpty())
        assertTrue("ngừng liên kết → không nhắc", TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), emptyMap(), open = false).isEmpty())
        assertTrue("generation cũ", TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), emptyMap(), generation = 2).isEmpty())
    }

    @Test fun onePerScheduleWithinHorizon() {
        val weekly = schedule("2027-03-27T19:00", BERLIN, TwinRepeat.WEEKLY, id = "e".repeat(32))
        val plan = TwinReminderPlan.plan(z("2027-03-28T00:00:00Z"), listOf(daily, weekly), emptyMap())
        // daily đã kết thúc? Không: daily từ 2026 vẫn chạy → lần kế tiếp ngày 28/03; weekly → 03/04 17:00Z (sau giờ mùa hè).
        assertEquals(2, plan.size)
        assertEquals(z("2027-04-03T16:45:00Z"), plan.single { it.scheduleId == weekly.id }.fireAt)
        val none = schedule("2027-05-01T19:00", HCM, TwinRepeat.NONE, id = "d".repeat(32))
        assertTrue("ngoài 8 ngày", TwinReminderPlan.plan(z("2027-03-28T00:00:00Z"), listOf(none), emptyMap()).isEmpty())
    }

    @Test fun diffSchedulesNewAndChanged_cancelsGone() {
        val planned = TwinReminderPlan.plan(z("2026-12-19T09:00:00Z"), listOf(daily), emptyMap())
        val sid = planned.single().sessionId
        val same = TwinReminderPlan.diff(mapOf(sid to planned.single().fireAt), planned)
        assertTrue(same.schedule.isEmpty() && same.cancel.isEmpty())
        val changed = TwinReminderPlan.diff(mapOf(sid to z("2026-12-19T11:00:00Z"), "old_x" to z("2026-12-18T11:00:00Z")), planned)
        assertEquals(planned, changed.schedule)
        assertEquals(listOf("old_x"), changed.cancel)
        assertEquals(listOf(sid), TwinReminderPlan.diff(mapOf(sid to planned.single().fireAt), emptyList()).cancel)
    }
}
