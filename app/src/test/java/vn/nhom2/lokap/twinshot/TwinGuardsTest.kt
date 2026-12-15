package vn.nhom2.lokap.twinshot

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TwinGuards
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.friendOk
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.HCM
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.schedule
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

class TwinGuardsTest {
    private val since: Instant = z("2026-01-01T00:00:00Z")
    private val friend = FriendLink(accepted = true, acceptedAt = since)
    private val pair = TwinPair(PAIR, listOf(A, B), A, TwinPairStatus.ACTIVE, 2, since, since, since, null, null, null)

    @Test fun canSendAs_onlyOwnerOnOpenPairSameGeneration() {
        assertTrue(TwinGuards.canSendAs(A, A, pair, friend, 2))
        assertFalse("sai người đăng nhập", TwinGuards.canSendAs(B, A, pair, friend, 2))
        assertFalse("đã đăng xuất", TwinGuards.canSendAs(null, A, pair, friend, 2))
        assertFalse("cặp đã kết thúc", TwinGuards.canSendAs(A, A, pair.copy(status = TwinPairStatus.ENDED), friend, 2))
        assertFalse("generation đổi", TwinGuards.canSendAs(A, A, pair, friend, 1))
        assertFalse("huỷ bạn", TwinGuards.canSendAs(A, A, pair, null, 2))
        assertFalse("kết bạn lại", TwinGuards.canSendAs(A, A, pair, FriendLink(true, z("2026-06-01T00:00:00Z")), 2))
        assertFalse("không có cặp", TwinGuards.canSendAs(A, A, null, friend, 2))
        assertFalse("không là thành viên", TwinGuards.canSendAs("carol", "carol", pair, friend, 2))
    }

    @Test fun legacyFriendshipWithoutAcceptedAt() {
        val legacy = pair.copy(friendSince = null)
        assertTrue(legacy.friendOk(FriendLink(true, null)))
        assertFalse(legacy.friendOk(FriendLink(false, null)))
    }

    @Test fun expiredKeepsFile_C09() {
        val s = session(z("2026-12-19T12:00:00Z"), z("2026-12-19T12:45:00Z"), TwinSessionStatus.WAITING).copy(generation = 2)
        assertEquals(TwinPendingState.EXPIRED, TwinGuards.afterDenied(z("2026-12-19T12:45:01Z"), s, pair, friend, 2, attempt = 0))
    }

    @Test fun blockedWhenWithdrawnClosedOrMoved() {
        val now = z("2026-12-19T12:10:00Z")
        val s = session(z("2026-12-19T12:00:00Z"), z("2026-12-19T12:45:00Z"), TwinSessionStatus.WAITING).copy(generation = 2)
        assertEquals(TwinPendingState.BLOCKED, TwinGuards.afterDenied(now, s.copy(status = TwinSessionStatus.WITHDRAWN), pair, friend, 2, 0))
        assertEquals(TwinPendingState.BLOCKED, TwinGuards.afterDenied(now, s, pair.copy(status = TwinPairStatus.ENDED), friend, 2, 0))
        assertEquals(TwinPendingState.BLOCKED, TwinGuards.afterDenied(now, s, pair, null, 2, 0))
        assertEquals(TwinPendingState.BLOCKED, TwinGuards.afterDenied(now, s, pair.copy(generation = 3), friend, 2, 0))
        assertNull("lỗi khác → thử lại", TwinGuards.afterDenied(now, s, pair, friend, 2, 0))
        assertEquals(TwinPendingState.FAILED, TwinGuards.afterDenied(now, s, pair, friend, 2, attempt = 4))
    }

    @Test fun lockStale() {
        assertFalse(TwinGuards.lockStale(null, null))
        assertTrue(TwinGuards.lockStale(TwinLock(PAIR, 2), null))
        assertFalse(TwinGuards.lockStale(TwinLock(PAIR, 2), pair))
        assertTrue(TwinGuards.lockStale(TwinLock(PAIR, 1), pair))
        assertTrue(TwinGuards.lockStale(TwinLock(PAIR, 2), pair.copy(status = TwinPairStatus.ENDED)))
    }

    @Test fun agreeDisabledOnMismatchedStartAt() {
        val s = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE, status = TwinScheduleStatus.PROPOSED)
        assertTrue(TwinGuards.canAgree(B, s))
        assertFalse("người đề xuất không tự đồng ý", TwinGuards.canAgree(A, s))
        assertFalse(TwinGuards.canAgree(B, s.copy(startAt = s.startAt.plusSeconds(3600))))
        assertFalse(TwinGuards.canAgree(B, s.copy(status = TwinScheduleStatus.AGREED)))
    }

    @Test fun readyNeedsCameraAndClock_C04() {
        assertTrue(TwinGuards.canReady(true, ClockEstimate(0, 50)))
        assertFalse(TwinGuards.canReady(false, ClockEstimate(0, 50)))
        assertFalse(TwinGuards.canReady(true, null))
    }

    @Test fun termsValidation() {
        val t = schedule("2026-12-19T19:00", HCM, TwinRepeat.NONE).terms
        assertTrue(TwinGuards.termsValid(t))
        assertFalse(TwinGuards.termsValid(t.copy(title = " ")))
        assertFalse(TwinGuards.termsValid(t.copy(durationMin = 4)))
        assertFalse(TwinGuards.termsValid(t.copy(relayHours = 73)))
        assertFalse(TwinGuards.termsValid(t.copy(prompt = "x".repeat(201))))
    }
}
