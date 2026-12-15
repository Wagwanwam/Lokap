package vn.nhom2.lokap.twinshot

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.studio.Book
import vn.nhom2.lokap.domain.studio.Issue
import vn.nhom2.lokap.domain.studio.Layout
import vn.nhom2.lokap.domain.studio.Page
import vn.nhom2.lokap.domain.studio.Permit
import vn.nhom2.lokap.domain.studio.PhotoRef
import vn.nhom2.lokap.domain.studio.Placed
import vn.nhom2.lokap.domain.studio.Template
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinPhoto
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinStudio
import vn.nhom2.lokap.domain.twinshot.TwinUse
import vn.nhom2.lokap.domain.twinshot.toPair
import vn.nhom2.lokap.domain.studio.check
import vn.nhom2.lokap.feature.studio.twinVerdicts
import vn.nhom2.lokap.feature.studio.twinSessions
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.SID
import vn.nhom2.lokap.twinshot.TwinMathFixtures.z

/** Mẫu 05 "Yêu xa": tham chiếu ảnh TwinShot, giờ địa phương hai bên, lỗi chặn xuất (5c, C08). */
class TwinStudioTest {
    private val s1 = "${SID}_2026-12-19"
    private val s2 = "${SID}_2026-12-20"

    private fun entry(sid: String = s1) = TwinEntry(
        sid, PAIR, LocalDate.parse(sid.substringAfter('_')), TwinActivity.DINNER, "Bữa tối thứ Bảy",
        TwinPhoto(A, "https://a.jpg", z("2026-12-19T12:00:00Z"), 420, "Phở nè", null),
        TwinPhoto(B, "https://b.jpg", z("2026-12-19T12:00:01Z"), 60, "Bánh mì", "Berlin"),
        emptyMap()
    )

    private fun twinPage(sid: String) =
        Page(sid, Layout.TWIN, mapOf(0 to Placed(TwinStudio.ref(sid, A)), 1 to Placed(TwinStudio.ref(sid, B))))

    private val own = PhotoRef("local-1")
    private val book = Book(
        "Yêu xa", Template.DISTANCE,
        pages = listOf(Page("c", Layout.COVER, mapOf(0 to Placed(own))), twinPage(s1), twinPage(s2))
    )

    @Test fun `tham chiếu ảnh TwinShot và tách lại sessionId`() {
        val ref = TwinStudio.ref(s1, A)
        assertEquals(PhotoRef("$s1:$A", "twin:$s1"), ref)
        assertEquals(s1, TwinStudio.sessionOf(ref))
        assertNull(TwinStudio.sessionOf(own))
        assertNull(TwinStudio.sessionOf(PhotoRef("x", "join-cua-album")))
        assertNull(TwinStudio.sessionOf(PhotoRef("x", "twin:khong-hop-le")))
    }

    @Test fun `trang TWIN dùng tiêu đề lịch và giờ địa phương mỗi bên`() {
        val pair = entry().toPair()
        assertEquals("Bữa tối thứ Bảy", pair.activity)
        assertEquals("Phở nè", pair.myNote)
        assertEquals("Bánh mì", pair.theirNote)
        assertEquals(TwinStudio.ref(s1, A), pair.mine)
        assertEquals(TwinStudio.ref(s1, B), pair.theirs)
        assertEquals("19:00 19/12 (UTC+7)", pair.myTime)
        assertEquals("13:00 19/12 (UTC+1)", pair.theirTime)
    }

    @Test fun `nhãn múi giờ lẻ, âm và UTC`() {
        assertEquals("UTC", TwinStudio.offsetLabel(0))
        assertEquals("UTC+5:30", TwinStudio.offsetLabel(330))
        assertEquals("UTC-3:30", TwinStudio.offsetLabel(-210))
        assertEquals("UTC-10", TwinStudio.offsetLabel(-600))
        assertEquals("06:30 20/12 (UTC+5:30)", TwinStudio.localTime(z("2026-12-20T01:00:00Z"), 330))
    }

    @Test fun `sách biết những buổi nào nó dùng`() {
        assertEquals(setOf(s1, s2), book.twinSessions())
    }

    @Test fun `C08 buổi thiếu đồng ý hoặc không còn thì chặn xuất, buổi OK thì không`() {
        val standing = mapOf(
            s1 to TwinStanding(TwinUse.OK, mapOf(TwinStudio.ref(s1, A) to "https://a.jpg", TwinStudio.ref(s1, B) to "https://b.jpg")),
            s2 to TwinStanding(TwinUse.NEEDS_CONSENT)
        )
        fun denied(st: Map<String, TwinStanding>) =
            book.check(book.twinVerdicts(st), { null }) { _, _ -> false }.filterIsInstance<Issue.Denied>()
        val issues = denied(standing)
        assertEquals(listOf(Issue.Denied(2, s2, Permit.REFUSED)), issues)
        assertTrue(issues.all { it.blocks })
        assertEquals(setOf(Permit.GONE), denied(emptyMap()).map { it.state }.toSet())
        val allOk = standing + (s2 to TwinStanding(TwinUse.OK, mapOf(
            TwinStudio.ref(s2, A) to "https://a.jpg", TwinStudio.ref(s2, B) to "https://b.jpg"
        )))
        assertTrue(denied(allOk).isEmpty())
    }
}
