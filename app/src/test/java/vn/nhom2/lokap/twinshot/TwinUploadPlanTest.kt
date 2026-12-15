package vn.nhom2.lokap.twinshot

import com.google.firebase.firestore.FieldValue
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.twinshot.TwinReminderCheck
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan.PreStep
import vn.nhom2.lokap.data.twinshot.TwinRoomPlan.SubmitStep
import vn.nhom2.lokap.data.twinshot.submitSessionUpdate
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** Worker gửi ảnh (§2.5, §5.5, D6, C07, C09) và kiểm nhắc hẹn (review F3). */
class TwinUploadPlanTest {
    private val since: Instant = z("2026-01-01T00:00:00Z")
    private val friend = FriendLink(accepted = true, acceptedAt = since)
    private fun pair(status: TwinPairStatus = TwinPairStatus.ACTIVE, generation: Long = 1) =
        TwinPair(PAIR, listOf(A, B), A, status, generation, since, null, null, null, null, null)

    private val start = z("2026-12-19T12:00:00Z")
    private val end = z("2026-12-19T12:45:00Z")
    private val live = session(start, end, TwinSessionStatus.WAITING)
    private val now = z("2026-12-19T12:10:00Z")

    private fun pre(
        signedIn: String? = A, state: TwinPendingState = TwinPendingState.QUEUED, pair: TwinPair? = pair(),
        friend: FriendLink? = this.friend, session: vn.nhom2.lokap.domain.twinshot.TwinSession? = live, at: Instant = now,
        generation: Long = 1
    ) = TwinRoomPlan.preflight(signedIn, A, generation, state, pair, friend, session, at)

    @Test fun `preflight goes only for the signed in owner of an open pair of the same generation`() {
        assertEquals(PreStep.GO, pre())
        assertEquals(PreStep.GO, pre(state = TwinPendingState.UPLOADING))
        assertEquals(PreStep.BLOCKED, pre(signedIn = B))
        assertEquals(PreStep.BLOCKED, pre(signedIn = null))
        assertEquals(PreStep.BLOCKED, pre(pair = pair(TwinPairStatus.ENDED)))
        assertEquals(PreStep.BLOCKED, pre(pair = pair(generation = 2)))
        assertEquals(PreStep.BLOCKED, pre(friend = null))
        assertEquals(PreStep.BLOCKED, pre(friend = FriendLink(true, z("2026-06-01T00:00:00Z"))))   // kết bạn lại
        assertEquals(PreStep.BLOCKED, pre(session = live.copy(status = TwinSessionStatus.WITHDRAWN)))
    }

    @Test fun `terminal rows are skipped`() {
        for (s in listOf(TwinPendingState.EXPIRED, TwinPendingState.BLOCKED, TwinPendingState.FAILED)) {
            assertEquals(PreStep.SKIP, pre(state = s))
        }
    }

    @Test fun `clearly past deadline expires without uploading C09, near deadline still tries`() {
        assertEquals(PreStep.EXPIRED, pre(at = end.plusSeconds(121)))
        assertEquals(PreStep.GO, pre(at = end.plusSeconds(60)))      // để rules quyết (giờ máy có thể lệch)
        assertEquals(PreStep.GO, pre(session = null))                // chưa đọc được buổi: thử nộp
    }

    @Test fun `upload must land on lokap twinshot uid requestId jpg`() {
        val req = "0123456789abcdef0123456789abcdef"
        val id = "lokap/twinshot/$A/$req"
        assertTrue(TwinRoomPlan.uploadMatches(A, req, id, "https://res.cloudinary.com/demo/image/upload/v17/$id.jpg"))
        assertTrue(TwinRoomPlan.uploadMatches(A, req, id, "https://res.cloudinary.com/demo/image/upload/$id.jpg"))
        assertFalse(TwinRoomPlan.uploadMatches(A, req, id, "https://res.cloudinary.com/demo/image/upload/$id.png"))
        assertFalse(TwinRoomPlan.uploadMatches(A, req, "lokap/twinshot/$B/$req", "https://res.cloudinary.com/demo/image/upload/lokap/twinshot/$B/$req.jpg"))
        assertFalse(TwinRoomPlan.uploadMatches(A, req, id, "http://res.cloudinary.com/demo/image/upload/$id.jpg"))
        assertFalse(TwinRoomPlan.uploadMatches(A, req, id, "https://evil.com/demo/image/upload/$id.jpg"))
    }

    @Test fun `submit first, second closes session, existing shot is already sent C07`() {
        assertEquals(SubmitStep.First, TwinRoomPlan.submitStep(live, myShotExists = false, other = B))
        assertEquals(SubmitStep.Second, TwinRoomPlan.submitStep(live.copy(submitted = setOf(B)), myShotExists = false, other = B))
        assertEquals(SubmitStep.AlreadySent, TwinRoomPlan.submitStep(live.copy(submitted = setOf(A)), myShotExists = true, other = B))
        assertEquals(SubmitStep.AlreadySent, TwinRoomPlan.submitStep(null, myShotExists = true, other = B))
        assertEquals(SubmitStep.Closed(TwinSessionStatus.WITHDRAWN),
            TwinRoomPlan.submitStep(live.copy(status = TwinSessionStatus.WITHDRAWN), myShotExists = false, other = B))
        assertEquals(SubmitStep.Closed(null), TwinRoomPlan.submitStep(null, myShotExists = false, other = B))
        assertEquals(SubmitStep.First, TwinRoomPlan.submitStep(live.copy(status = TwinSessionStatus.ARMED, armedAt = start), false, B))
    }

    @Test fun `first shot retracts only the sender's vote without closing the session`() {
        assertEquals(mapOf("submitted.$A" to true, "switchVotes.$A" to FieldValue.delete()),
            submitSessionUpdate(A, second = false))
    }

    @Test fun `second shot retracts the sender's vote and closes the session in one update`() {
        assertEquals(mapOf("submitted.$B" to true, "switchVotes.$B" to FieldValue.delete(), "status" to "done"),
            submitSessionUpdate(B, second = true))
    }

    @Test fun `losing a simultaneous submit race resubmits as the second shot`() {
        assertTrue(TwinRoomPlan.raceLost(live.copy(submitted = setOf(B)), A, B))
        assertFalse(TwinRoomPlan.raceLost(live, A, B))
        assertFalse(TwinRoomPlan.raceLost(live.copy(submitted = setOf(A, B)), A, B))
        assertFalse(TwinRoomPlan.raceLost(live.copy(submitted = setOf(B), status = TwinSessionStatus.WITHDRAWN), A, B))
    }

    @Test fun `transient errors retry up to 5 attempts, permanent errors fail at once`() {
        assertNull(TwinRoomPlan.afterError(retryable = true, attempt = 0))
        assertNull(TwinRoomPlan.afterError(retryable = true, attempt = 3))
        assertEquals(TwinPendingState.FAILED, TwinRoomPlan.afterError(retryable = true, attempt = 4))
        assertEquals(TwinPendingState.FAILED, TwinRoomPlan.afterError(retryable = false, attempt = 0))
    }

    @Test fun `worker server time uses the offset measured at capture`() {
        assertEquals(now.plusMillis(300), TwinRoomPlan.serverNow(now, 300))
        assertEquals(now, TwinRoomPlan.serverNow(now, null))
    }

    // ---------------------------------------------------------------- nhắc hẹn (F3)

    @Test fun `reminder fires only when the recomputed time matches the planned one`() {
        val fire = start.minusSeconds(15 * 60)
        assertEquals(TwinReminderCheck.Decision.NOTIFY, TwinReminderCheck.decide(true, start, fire, 15))
        assertEquals(TwinReminderCheck.Decision.NOTIFY, TwinReminderCheck.decide(true, start, null, 15))
        // "Chỉ lần này" đã dời giờ mà máy chưa đồng bộ
        assertEquals(TwinReminderCheck.Decision.RESYNC, TwinReminderCheck.decide(true, start.plusSeconds(5400), fire, 15))
        // "Huỷ lần này"
        assertEquals(TwinReminderCheck.Decision.RESYNC, TwinReminderCheck.decide(true, null, fire, 15))
        assertEquals(TwinReminderCheck.Decision.SKIP, TwinReminderCheck.decide(false, start, fire, 15))
    }
}
