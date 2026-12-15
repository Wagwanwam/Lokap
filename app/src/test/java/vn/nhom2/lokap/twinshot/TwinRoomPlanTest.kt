package vn.nhom2.lokap.twinshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan.ArmStep
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan.VoteStep
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan.WithdrawStep
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShotDraft
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.HCM
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.d
import vn.nhom2.lokap.twinshot.TwinMathFixtures.override
import vn.nhom2.lokap.twinshot.TwinMathFixtures.schedule
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** Phòng chụp 5b: giá trị buổi mới, cửa sổ sẵn sàng, arm, đổi kiểu, rút ảnh, ảnh nháp (CONTRACT §2.4–2.5). */
class TwinRoomPlanTest {
    private fun pair(status: TwinPairStatus = TwinPairStatus.ACTIVE, generation: Long = 1) = TwinPair(
        PAIR, listOf(A, B), A, status, generation, null, null, null, null, null, null
    )

    private val start = z("2026-12-19T12:00:00Z")
    private val end = z("2026-12-19T12:45:00Z")
    private fun waiting() = session(start, end, TwinSessionStatus.WAITING)

    // ---------------------------------------------------------------- session.create

    @Test fun `new session copies agreed schedule V1`() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        val n = TwinRoomPlan.newSession(pair(), s, null, d("2026-12-19"))
        assertEquals(start, n.startAt)
        assertEquals(end, n.deadline)
        assertEquals(TwinMode.SIMULTANEOUS, n.mode)
        assertEquals(1, n.scheduleVersion)
        assertEquals(1L, n.generation)
        assertEquals(45, n.durationMin)
    }

    @Test fun `relay session deadline uses relay hours`() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE, mode = TwinMode.RELAY)
        val n = TwinRoomPlan.newSession(pair(), s, null, d("2026-12-19"))
        assertEquals(z("2026-12-20T12:00:00Z"), n.deadline)
    }

    @Test fun `agreed override moves the start V5, proposed override does not`() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val agreed = override(s, "2026-12-21", "2026-12-21T20:30")
        assertEquals(z("2026-12-21T13:30:00Z"), TwinRoomPlan.newSession(pair(), s, agreed, d("2026-12-21")).startAt)
        val proposed = override(s, "2026-12-21", "2026-12-21T20:30", status = TwinOverrideStatus.PROPOSED)
        assertEquals(z("2026-12-21T12:00:00Z"), TwinRoomPlan.newSession(pair(), s, proposed, d("2026-12-21")).startAt)
    }

    @Test fun `cancelled occurrence, wrong day, unagreed schedule or closed pair refuse V6`() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY)
        val cancelled = override(s, "2026-12-22", null, cancelled = true)
        assertEquals("Lần hẹn này đã huỷ",
            assertThrows(AppException::class.java) { TwinRoomPlan.newSession(pair(), s, cancelled, d("2026-12-22")) }.message)
        assertThrows(AppException::class.java) { TwinRoomPlan.newSession(pair(), s, null, d("2026-12-18")) }
        val proposed = schedule("2026-12-19T19:00", HCM, TwinRepeat.DAILY, status = TwinScheduleStatus.PROPOSED)
        assertThrows(AppException::class.java) { TwinRoomPlan.newSession(pair(), proposed, null, d("2026-12-19")) }
        assertEquals("Liên kết đã kết thúc", assertThrows(AppException::class.java) {
            TwinRoomPlan.newSession(pair(TwinPairStatus.ENDED), s, null, d("2026-12-19"))
        }.message)
        assertThrows(AppException::class.java) { TwinRoomPlan.newSession(pair(generation = 2), s, null, d("2026-12-19")) }
    }

    @Test fun `created session is waiting and empty`() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE)
        val sid = "${SID}_2026-12-19"
        val created = TwinRoomPlan.created(TwinRoomPlan.newSession(pair(), s, null, d("2026-12-19")), PAIR, sid)
        assertNotNull(created)
        assertEquals(TwinSessionStatus.WAITING, created!!.status)
        assertEquals(30, created.windowSec)
        assertTrue(created.ready.isEmpty() && created.submitted.isEmpty() && created.armedAt == null)
        assertNull(TwinRoomPlan.created(TwinRoomPlan.newSession(pair(), s, null, d("2026-12-19")), PAIR, "bad"))
    }

    @Test fun `open denied message by time`() {
        assertEquals("Chưa tới giờ mở phòng", TwinRoomPlan.openDeniedMessage(z("2026-12-19T10:59:00Z"), start, end))
        assertEquals("Buổi hẹn đã hết hạn", TwinRoomPlan.openDeniedMessage(z("2026-12-19T12:46:00Z"), start, end))
        assertEquals("Lịch đã thay đổi", TwinRoomPlan.openDeniedMessage(z("2026-12-19T12:00:00Z"), start, end))
        assertEquals("Lịch đã thay đổi", TwinRoomPlan.openDeniedMessage(z("2026-12-19T12:00:00Z"), null, null))
    }

    // ---------------------------------------------------------------- ready / arm

    @Test fun `ready window is startAt minus 10 min to deadline`() {
        assertEquals("Chưa tới giờ", TwinRoomPlan.readyProblem(waiting(), z("2026-12-19T11:49:59Z")))
        assertNull(TwinRoomPlan.readyProblem(waiting(), z("2026-12-19T11:50:00Z")))
        assertNull(TwinRoomPlan.readyProblem(waiting(), end))
        assertEquals("Buổi hẹn đã hết hạn", TwinRoomPlan.readyProblem(waiting(), end.plusSeconds(1)))
        assertEquals("Buổi hẹn đã kết thúc", TwinRoomPlan.readyProblem(waiting().copy(status = TwinSessionStatus.DONE), start))
    }

    @Test fun `arm needs fresh partner beat, simultaneous and not armed yet`() {
        val now = z("2026-12-19T12:00:00Z")
        val s = waiting().copy(ready = mapOf(B to now.minusSeconds(30)))
        assertEquals(ArmStep.ARM, TwinRoomPlan.armStep(s, B, now))
        assertEquals(ArmStep.NOT_YET, TwinRoomPlan.armStep(s.copy(ready = mapOf(B to now.minusSeconds(61))), B, now))
        assertEquals(ArmStep.NOT_YET, TwinRoomPlan.armStep(waiting(), B, now))
        assertEquals(ArmStep.NOT_YET, TwinRoomPlan.armStep(s.copy(mode = TwinMode.SECRET), B, now))
        assertEquals(ArmStep.ALREADY, TwinRoomPlan.armStep(s.copy(armedAt = now, status = TwinSessionStatus.ARMED), B, now))
        assertEquals(ArmStep.NOT_YET, TwinRoomPlan.armStep(s, B, end.plusSeconds(1)))
    }

    // ---------------------------------------------------------------- vote / applyMode

    @Test fun `first vote records, matching partner vote applies with recomputed deadline`() {
        val now = z("2026-12-19T12:10:00Z")
        assertEquals(VoteStep.Vote(TwinMode.RELAY), TwinRoomPlan.voteStep(waiting(), A, B, TwinMode.RELAY, now))
        val voted = waiting().copy(switchVotes = mapOf(B to TwinMode.RELAY))
        assertEquals(VoteStep.Apply(TwinMode.RELAY, z("2026-12-20T12:00:00Z")), TwinRoomPlan.voteStep(voted, A, B, TwinMode.RELAY, now))
        assertEquals(VoteStep.Noop, TwinRoomPlan.voteStep(waiting().copy(switchVotes = mapOf(A to TwinMode.RELAY)), A, B, TwinMode.RELAY, now))
        assertEquals(VoteStep.Noop, TwinRoomPlan.voteStep(waiting(), A, B, TwinMode.SIMULTANEOUS, now))
    }

    @Test fun `retract only when I voted`() {
        val now = z("2026-12-19T12:10:00Z")
        assertEquals(VoteStep.Retract, TwinRoomPlan.voteStep(waiting().copy(switchVotes = mapOf(A to TwinMode.SECRET)), A, B, null, now))
        assertEquals(VoteStep.Noop, TwinRoomPlan.voteStep(waiting(), A, B, null, now))
    }

    @Test fun `switch to simultaneous refused once a shot exists, expired or deadline in the past refused`() {
        val now = z("2026-12-19T12:10:00Z")
        val relay = waiting().copy(mode = TwinMode.RELAY, deadline = z("2026-12-20T12:00:00Z"), submitted = setOf(B))
        assertTrue(TwinRoomPlan.voteStep(relay, A, B, TwinMode.SIMULTANEOUS, now) is VoteStep.Reject)
        assertTrue(TwinRoomPlan.voteStep(waiting(), A, B, TwinMode.RELAY, end.plusSeconds(1)) is VoteStep.Reject)
        // Tiếp nối → Bí mật sau 45 phút: hạn mới đã qua
        val lateRelay = waiting().copy(mode = TwinMode.RELAY, deadline = z("2026-12-20T12:00:00Z"), switchVotes = mapOf(B to TwinMode.SECRET))
        assertEquals(VoteStep.Reject("Đổi kiểu này thì buổi hẹn đã hết hạn"),
            TwinRoomPlan.voteStep(lateRelay, A, B, TwinMode.SECRET, z("2026-12-19T13:00:00Z")))
    }

    @Test fun `done simultaneous session accepts only a relay relabel vote D19`() {
        val done = waiting().copy(status = TwinSessionStatus.DONE, submitted = setOf(A, B), switchVotes = mapOf(B to TwinMode.RELAY))
        val later = z("2026-12-19T15:00:00Z")
        assertEquals(VoteStep.Vote(TwinMode.RELAY), TwinRoomPlan.voteStep(done, A, B, TwinMode.RELAY, later))
        assertTrue(TwinRoomPlan.voteStep(done, A, B, TwinMode.SECRET, later) is VoteStep.Reject)
        assertTrue(TwinRoomPlan.voteStep(done.copy(status = TwinSessionStatus.WITHDRAWN), A, B, TwinMode.RELAY, later) is VoteStep.Reject)
    }

    // ---------------------------------------------------------------- withdraw

    @Test fun `withdraw needs my submitted shot, repeated withdraw is success`() {
        val sent = waiting().copy(submitted = setOf(A))
        assertEquals(WithdrawStep.WITHDRAW, TwinRoomPlan.withdrawStep(sent, A, myShotExists = true))
        val gone = sent.copy(status = TwinSessionStatus.WITHDRAWN, withdrawn = setOf(A))
        assertEquals(WithdrawStep.ALREADY, TwinRoomPlan.withdrawStep(gone, A, myShotExists = false))
        assertThrows(AppException::class.java) { TwinRoomPlan.withdrawStep(waiting(), A, myShotExists = false) }
        assertThrows(AppException::class.java) { TwinRoomPlan.withdrawStep(null, A, myShotExists = true) }
    }

    // ---------------------------------------------------------------- queueShot

    private fun draft(message: String = " Chào ", city: String? = "  ", offset: Long? = 300, utc: Int = 420) = TwinShotDraft(
        ownerUid = A, pairId = PAIR, generation = 1, sessionId = "${SID}_2026-12-19", capturePath = "/cache/x.jpg",
        capturedAtDeviceMs = 1_000, clockOffsetMs = offset, utcOffsetMin = utc, message = message, cityLabel = city
    )

    @Test fun `draft is trimmed, blank city dropped, absurd clock offset dropped`() {
        val clean = TwinRoomPlan.cleanDraft(draft(), A, emptySet(), emptySet())
        assertEquals("Chào", clean.message)
        assertNull(clean.cityLabel)
        assertEquals(300L, clean.clockOffsetMs)
        assertNull(TwinRoomPlan.cleanDraft(draft(offset = 90_000_000), A, emptySet(), emptySet()).clockOffsetMs)
        assertEquals("Huế", TwinRoomPlan.cleanDraft(draft(city = " Huế "), A, emptySet(), emptySet()).cityLabel)
    }

    @Test fun `only one live pending shot per session, none after sent, wrong owner refused`() {
        val sid = "${SID}_2026-12-19"
        assertEquals("Ảnh trước đang chờ gửi",
            assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(), A, setOf(sid), emptySet()) }.message)
        assertEquals("Bạn đã gửi ảnh cho buổi này",
            assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(), A, emptySet(), setOf(sid)) }.message)
        assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(), B, emptySet(), emptySet()) }
        assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft().copy(sessionId = "x_2026-12-19"), A, emptySet(), emptySet()) }
    }

    @Test fun `message over 300, city over 40, utc offset out of range refused`() {
        assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(message = "a".repeat(301)), A, emptySet(), emptySet()) }
        TwinRoomPlan.cleanDraft(draft(message = "a".repeat(300)), A, emptySet(), emptySet())
        assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(city = "b".repeat(41)), A, emptySet(), emptySet()) }
        assertThrows(AppException::class.java) { TwinRoomPlan.cleanDraft(draft(utc = 900), A, emptySet(), emptySet()) }
        TwinRoomPlan.cleanDraft(draft(utc = -720), A, emptySet(), emptySet())
    }

}
