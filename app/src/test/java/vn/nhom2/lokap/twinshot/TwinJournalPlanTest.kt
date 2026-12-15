package vn.nhom2.lokap.twinshot

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.twinshot.TwinJournalPlan
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinConsent
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinStudio
import vn.nhom2.lokap.domain.twinshot.TwinUse
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** Nhật ký đôi → Studio (5c, CONTRACT §2.6, §5.3, C08): chỉ buổi đã xong, chỉ khi CẢ HAI đồng ý đúng mục đích. */
class TwinJournalPlanTest {
    private val since = z("2026-12-01T00:00:00Z")
    private val friend = FriendLink(accepted = true, acceptedAt = since)
    private fun pair(status: TwinPairStatus = TwinPairStatus.ACTIVE, generation: Long = 1) =
        TwinPair(PAIR, listOf(A, B), A, status, generation, since, null, null, null, null, null)

    private val start = z("2026-12-19T12:00:00Z")
    private val done = session(start, z("2026-12-19T12:45:00Z"), TwinSessionStatus.DONE, submitted = setOf(A, B))
    private val sid = done.id

    private fun consent(state: ConsentState, version: Int = 1) = TwinConsent(state, version, z("2026-12-19T13:00:00Z"))
    private fun journal(
        consent: Map<String, Map<UsagePurpose, TwinConsent>> = emptyMap(), generation: Long = 1
    ) = TwinJournalDoc(sid, PAIR, generation, LocalDate.parse("2026-12-19"), TwinActivity.DINNER, "Cùng ăn tối", listOf(A, B), consent)

    private fun shot(uid: String, offsetMs: Long? = 1_500, utcOffsetMin: Int = 420, message: String = "Chào $uid") = TwinShot(
        uid, sid, "https://res.cloudinary.com/demo/image/upload/lokap/twinshot/$uid/r.jpg", "lokap/twinshot/$uid/r",
        z("2026-12-19T12:00:10Z"), offsetMs, utcOffsetMin, z("2026-12-19T12:00:20Z"), message, null
    )

    private fun both(state: ConsentState, purpose: UsagePurpose = UsagePurpose.PRINT) =
        mapOf(A to mapOf(purpose to consent(state)), B to mapOf(purpose to consent(state)))

    private fun entry(j: TwinJournalDoc = journal(), s: TwinSession? = done) =
        TwinJournalPlan.entry(A, pair(), j, s, shot(A), shot(B, utcOffsetMin = 540))

    @Test fun `buổi đã xong đủ hai ảnh thành mục, ảnh của mình và của bạn đúng chỗ`() {
        val e = entry()!!
        assertEquals(sid, e.sessionId)
        assertEquals(A, e.mine.owner)
        assertEquals(B, e.theirs.owner)
        assertEquals("Chào $B", e.theirs.message)
        assertEquals(540, e.theirs.utcOffsetMin)
        // Giờ chụp đã chỉnh theo giờ server
        assertEquals(Instant.parse("2026-12-19T12:00:11.500Z"), e.mine.capturedAt)
        assertEquals("19:00 19/12 (UTC+7)", TwinStudio.localTime(e.mine))
        assertEquals("21:00 19/12 (UTC+9)", TwinStudio.localTime(e.theirs))
    }

    @Test fun `không có độ lệch giờ thì giữ giờ máy`() {
        val e = TwinJournalPlan.entry(A, pair(), journal(), done, shot(A, offsetMs = null), shot(B))!!
        assertEquals(z("2026-12-19T12:00:10Z"), e.mine.capturedAt)
    }

    @Test fun `chỉ buổi đã hoàn tất - chờ, đang chụp, rút ảnh, thiếu một lượt đều bị loại`() {
        for (status in listOf(TwinSessionStatus.WAITING, TwinSessionStatus.ARMED, TwinSessionStatus.WITHDRAWN)) {
            assertNull(status.name, entry(s = done.copy(status = status)))
        }
        assertNull(entry(s = done.copy(submitted = setOf(A))))
        assertNull(entry(s = done.copy(withdrawn = setOf(B))))
        assertNull(entry(s = null))
        assertNull(TwinJournalPlan.entry(A, pair(), journal(), done, shot(A), null))
        assertNull(TwinJournalPlan.entry(A, pair(), journal(), done, null, shot(B)))
        // Ảnh sai chủ (đọc nhầm) không thành mục
        assertNull(TwinJournalPlan.entry(A, pair(), journal(), done, shot(B), shot(A)))
    }

    @Test fun `khác generation hoặc người ngoài cặp thì không có mục`() {
        assertNull(entry(j = journal(generation = 2)))
        assertNull(TwinJournalPlan.entry(A, pair(generation = 2), journal(), done, shot(A), shot(B)))
        assertNull(TwinJournalPlan.entry("chi", pair(), journal(), done, shot(A), shot(B)))
    }

    @Test fun `cả hai đồng ý đúng mục đích thì OK kèm URL mới của hai ảnh`() {
        val e = entry(j = journal(both(ConsentState.GRANTED)))
        val st = TwinJournalPlan.standing(e, listOf(A, B), UsagePurpose.PRINT)
        assertEquals(TwinUse.OK, st.use)
        assertEquals(e!!.mine.url, st.urls[TwinStudio.ref(sid, A)])
        assertEquals(e.theirs.url, st.urls[TwinStudio.ref(sid, B)])
        assertEquals("twin:$sid", TwinStudio.ref(sid, A).join)
    }

    @Test fun `C08 một người không đồng ý thì không xuất`() {
        val declined = mapOf(
            A to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED)),
            B to mapOf(UsagePurpose.PRINT to consent(ConsentState.DECLINED))
        )
        val st = TwinJournalPlan.standing(entry(j = journal(declined)), listOf(A, B), UsagePurpose.PRINT)
        assertEquals(TwinUse.NEEDS_CONSENT, st.use)
        assertTrue(st.urls.isEmpty())
        // Bạn ấy chưa trả lời
        val onlyMine = mapOf(A to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED)))
        assertEquals(TwinUse.NEEDS_CONSENT, TwinJournalPlan.standing(entry(j = journal(onlyMine)), listOf(A, B), UsagePurpose.PRINT).use)
    }

    @Test fun `đồng ý in không suy ra đồng ý xuất PDF, sai phiên bản không tính`() {
        val e = entry(j = journal(both(ConsentState.GRANTED, UsagePurpose.PRINT)))
        assertEquals(TwinUse.NEEDS_CONSENT, TwinJournalPlan.standing(e, listOf(A, B), UsagePurpose.EXPORT_FILE).use)
        assertEquals(TwinUse.NEEDS_CONSENT, TwinJournalPlan.standing(e, listOf(A, B), UsagePurpose.PUBLISH).use)
        val old = mapOf(A to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED, 2)), B to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED)))
        assertEquals(TwinUse.NEEDS_CONSENT, TwinJournalPlan.standing(entry(j = journal(old)), listOf(A, B), UsagePurpose.PRINT).use)
    }

    @Test fun `rút lại đồng ý hoặc rút ảnh thì buổi bị loại`() {
        val withdrawnConsent = mapOf(
            A to mapOf(UsagePurpose.PRINT to consent(ConsentState.DECLINED)),
            B to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED))
        )
        assertEquals(TwinUse.NEEDS_CONSENT, TwinJournalPlan.standing(entry(j = journal(withdrawnConsent)), listOf(A, B), UsagePurpose.PRINT).use)
        // Rút ảnh: nhật ký bị xoá / buổi withdrawn → không có mục → GONE
        val gone = TwinJournalPlan.standing(entry(j = journal(both(ConsentState.GRANTED)), s = done.copy(status = TwinSessionStatus.WITHDRAWN)), listOf(A, B), UsagePurpose.PRINT)
        assertEquals(TwinUse.GONE, gone.use)
        assertEquals(TwinUse.GONE, TwinJournalPlan.standing(null, listOf(A, B), UsagePurpose.PRINT).use)
    }

    @Test fun `liên kết đã kết thúc, hết bạn hoặc khoá trỏ chỗ khác thì không có cặp mở`() {
        val lock = TwinLock(PAIR, 1)
        assertNotNull(TwinJournalPlan.openPair(A, lock, pair(), friend))
        assertNull(TwinJournalPlan.openPair(A, lock, pair(TwinPairStatus.ENDED), friend))
        assertNull(TwinJournalPlan.openPair(A, lock, pair(TwinPairStatus.INVITED), friend))
        assertNull(TwinJournalPlan.openPair(A, lock, pair(), null))
        assertNull(TwinJournalPlan.openPair(A, lock, pair(), FriendLink(true, z("2026-12-10T00:00:00Z"))))
        assertNull(TwinJournalPlan.openPair(A, null, pair(), friend))
        assertNull(TwinJournalPlan.openPair(A, TwinLock(PAIR, 2), pair(), friend))
        assertNull(TwinJournalPlan.openPair(A, TwinLock("alice_chi", 1), pair(), friend))
        assertNull(TwinJournalPlan.openPair("chi", lock, pair(), friend))
        assertNull(TwinJournalPlan.openPair(A, lock, null, friend))
    }

    @Test fun `đồng ý trong nhật ký thành UsageConsent đúng chủ, chỉ hai mục đích`() {
        val j = journal(mapOf(A to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED), UsagePurpose.PUBLISH to consent(ConsentState.GRANTED))))
        val c = TwinJournalPlan.consent(j)
        assertEquals(setOf(UsagePurpose.PRINT), c.getValue(A).keys)
        val u = c.getValue(A).getValue(UsagePurpose.PRINT)
        assertEquals(sid, u.mediaId)
        assertEquals(A, u.ownerId)
        assertEquals(ConsentState.GRANTED, u.state)
    }

    @Test fun `đã đúng lựa chọn thì không ghi lại`() {
        val j = journal(mapOf(A to mapOf(UsagePurpose.PRINT to consent(ConsentState.GRANTED))))
        assertTrue(TwinJournalPlan.consentIs(j, A, UsagePurpose.PRINT, true))
        assertFalse(TwinJournalPlan.consentIs(j, A, UsagePurpose.PRINT, false))
        assertFalse(TwinJournalPlan.consentIs(j, A, UsagePurpose.EXPORT_FILE, true))
        assertFalse(TwinJournalPlan.consentIs(j, B, UsagePurpose.PRINT, true))
        assertFalse(TwinJournalPlan.consentIs(null, A, UsagePurpose.PRINT, true))
    }

    @Test fun `mới nhất trước`() {
        val e = entry()!!
        val older = e.copy(sessionId = "x_2026-12-18", day = LocalDate.parse("2026-12-18"))
        val newer = e.copy(sessionId = "x_2026-12-20", day = LocalDate.parse("2026-12-20"))
        assertEquals(listOf(newer, e, older), TwinJournalPlan.newestFirst(listOf(older, newer, e)))
    }

}
