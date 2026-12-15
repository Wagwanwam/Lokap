package vn.nhom2.lokap.twinshot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinEndReason
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinNoticeIds
import vn.nhom2.lokap.domain.twinshot.TwinNoticeTarget
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.twinId
import vn.nhom2.lokap.domain.twinshot.twinPairId
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.d

class TwinIdsTest {
    private val uidA = "Zx9kQ2mT7vYb3LpR8sWc1NdE4fGh"   // 28 ký tự như uid Firebase
    private val uidB = "aB3dE5fG7hJ9kL1mN3pQ5rS7tU9v"
    private val valid = Regex("^[A-Za-z0-9_-]{1,150}$")

    @Test fun twinIdIs32Hex() {
        val ids = (1..50).map { twinId() }
        ids.forEach { assertTrue(it, Regex("^[0-9a-f]{32}$").matches(it)); assertTrue(TwinIds.isId(it)) }
        assertEquals(50, ids.toSet().size)
    }

    @Test fun pairIdSortedLikeFriendships() {
        assertEquals("${uidA}_$uidB", twinPairId(uidB, uidA))
        assertEquals(twinPairId(uidA, uidB), twinPairId(uidB, uidA))
        assertEquals(listOf(uidA, uidB), TwinIds.members("${uidA}_$uidB"))
        assertNull(TwinIds.members("${uidB}_$uidA"))
        assertNull(TwinIds.members("${uidA}_${uidA}"))
        assertNull(TwinIds.members("a_b_c"))
        assertNull(TwinIds.members("a-a_b"))
        assertNull(TwinNoticeIds.target("twin_invite_a_b-b_1"))
        assertEquals("lokap/twinshot/$uidA/$SID", TwinIds.imagePublicId(uidA, SID))
    }

    @Test fun noticeIdsAreValidAndShort() {
        val pair = twinPairId(uidA, uidB)
        val sid = TwinIds.sessionId(SID, d("2027-03-28"))
        val ids = listOf(
            TwinNoticeIds.invite(pair, 12), TwinNoticeIds.schedule(SID, 3),
            TwinNoticeIds.override(SID, d("2027-03-28"), 2), TwinNoticeIds.ready(sid), TwinNoticeIds.remind(sid)
        )
        assertEquals("twin_invite_${pair}_12", ids[0])
        assertEquals("twin_sched_${SID}_3", ids[1])
        assertEquals("twin_over_${SID}_2027-03-28_2", ids[2])
        assertEquals("twin_ready_${SID}_2027-03-28", ids[3])
        assertEquals("${SID}_2027-03-28", TwinNoticeIds.overrideSource(SID, d("2027-03-28")))
        ids.forEach { assertTrue(it, valid.matches(it)) }
        assertTrue(ids.maxOf { it.length } <= 80)
    }

    @Test fun targetParsesEveryShape() {
        val pair = twinPairId(uidA, uidB)
        val sid = TwinIds.sessionId(SID, d("2027-03-28"))
        assertEquals(TwinNoticeTarget.Pair(pair, 12), TwinNoticeIds.target(TwinNoticeIds.invite(pair, 12)))
        assertEquals(TwinNoticeTarget.Schedule(SID, 3), TwinNoticeIds.target(TwinNoticeIds.schedule(SID, 3)))
        assertEquals(TwinNoticeTarget.Override(SID, d("2027-03-28"), 2), TwinNoticeIds.target(TwinNoticeIds.override(SID, d("2027-03-28"), 2)))
        assertEquals(TwinNoticeTarget.Session(sid, SID, d("2027-03-28")), TwinNoticeIds.target(TwinNoticeIds.ready(sid)))
        assertEquals(TwinNoticeTarget.Session(sid, SID, d("2027-03-28")), TwinNoticeIds.target(TwinNoticeIds.remind(sid)))
    }

    @Test fun targetRejectsGarbage() {
        listOf(
            "", "abc", "friend_x_y", "twin_invite_", "twin_invite_${uidA}_$uidB", "twin_invite_${uidB}_${uidA}_1",
            "twin_invite_${uidA}_${uidB}_0", "twin_invite_${uidA}_${uidB}_x", "twin_sched_${SID}", "twin_sched_${SID}_01",
            "twin_sched_abc_1", "twin_over_${SID}_2027-02-30_1", "twin_over_${SID}_2027-03-28", "twin_ready_${SID}",
            "twin_ready_${SID}_2027-03-28_1", "twin_remind_x_2027-03-28"
        ).forEach { assertNull(it, TwinNoticeIds.target(it)) }
    }

    @Test fun enumWireStringsRoundTrip() {
        assertEquals(listOf("invited", "active", "ended"), TwinPairStatus.entries.map { it.wire })
        assertEquals(listOf("revoked", "declined", "stopped", "unfriended"), TwinEndReason.entries.map { it.wire })
        assertEquals(listOf("simultaneous", "secret", "relay"), TwinMode.entries.map { it.wire })
        assertEquals(listOf("Đồng thời", "Bí mật", "Tiếp nối"), TwinMode.entries.map { it.label })
        assertEquals(listOf("none", "daily", "weekly"), TwinRepeat.entries.map { it.wire })
        assertEquals(listOf("proposed", "agreed", "declined", "cancelled"), TwinScheduleStatus.entries.map { it.wire })
        assertEquals(listOf("proposed", "agreed", "declined"), TwinOverrideStatus.entries.map { it.wire })
        assertEquals(listOf("waiting", "armed", "done", "withdrawn"), TwinSessionStatus.entries.map { it.wire })
        TwinMode.entries.forEach { assertEquals(it, TwinMode.of(it.wire)) }
        TwinSessionStatus.entries.forEach { assertEquals(it, TwinSessionStatus.of(it.wire)) }
        assertNull(TwinMode.of("expired"))
        assertNull(TwinSessionStatus.of("expired"))
        assertNull(TwinPairStatus.of(null))
    }

    @Test fun fiveActivityCards() {
        assertEquals(listOf("dinner", "study", "sky", "coffee", "draw"), TwinActivity.entries.map { it.wire })
        assertEquals(
            listOf("Cùng ăn tối", "Một giờ học chung", "Bầu trời lúc tan ca", "Hai tách cà phê", "Cùng vẽ một vật"),
            TwinActivity.entries.map { it.title }
        )
        TwinActivity.entries.forEach {
            assertTrue(it.title.length in 1..60 && it.prompt.length <= 200 && it.durationMin in 5..180 && it.howTo.isNotBlank())
            assertEquals(it, TwinActivity.of(it.wire))
        }
    }
}
