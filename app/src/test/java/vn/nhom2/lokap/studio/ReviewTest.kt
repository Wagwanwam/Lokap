package vn.nhom2.lokap.studio

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*

class ReviewTest {
    private fun page(id: String, photo: String, join: String) =
        Page(id, Layout.SOLO, mapOf(0 to Placed(PhotoRef(photo, join))))
    private val book = Book("Huế", Template.PASSPORT, pages = listOf(
        page("bia", "cua-binh", "j-binh"), page("a", "cua-an", "j-an"),
        Page("loi", Layout.WORDS, lines = mapOf(1 to Line(word = "j-binh")))))
    private val people = setOf("j-an", "j-binh")
    private val owners = mapOf("cua-binh" to "binh", "cua-an" to "an")
    private val live = Live(owners, mapOf("j-binh" to "binh"))
    private fun asks(b: Book = book, purpose: UsagePurpose = UsagePurpose.PRINT, to: Set<String> = people, state: ConsentState = ConsentState.GRANTED) =
        b.missing("sach", purpose, to, live, emptyList(), "chi").map { it.copy(state = state, updatedAt = Instant.EPOCH) }
    private fun Book.bad(asks: List<Ask>, purpose: UsagePurpose = UsagePurpose.PRINT, to: Set<String> = people, now: Live = live) =
        verdicts(purpose, to, now, asks).filterNot { it.state == Permit.OK }

    @Test fun eachAuthorIsAskedOnlyForTheirOwnItems() {
        val list = asks(state = ConsentState.PENDING)
        assertEquals(mapOf("binh" to 2, "an" to 1), list.groupingBy { it.owner }.eachCount())
        assertEquals(setOf(1, 2, 3), list.map { it.number }.toSet())
        assertEquals(3, list.map { it.id }.toSet().size)
        assertTrue(list.all { it.id.matches(Regex("[0-9a-f]{64}")) })
    }

    @Test fun sendersOwnPhotosCountAsAgreedWhenTheySend() {
        val list = book.missing("sach", UsagePurpose.PRINT, people, live, emptyList(), "an")
        assertEquals(setOf("an"), list.filter { it.state == ConsentState.GRANTED }.map { it.owner }.toSet())
    }

    @Test fun B05_declinedPhotoBlocksOnlyItsPage() {
        val list = asks().map { if (it.item == "cua-binh") it.copy(state = ConsentState.DECLINED) else it }
        val bad = book.bad(list).single()
        assertEquals(0, bad.page)
        assertEquals(Permit.REFUSED, bad.state)
        val issues = book.check(book.verdicts(UsagePurpose.PRINT, people, live, list), { Pixels(5000, 5000) }) { _, _ -> false }
        assertEquals(listOf(0), issues.filter { it.blocks }.map { it.page })
    }

    @Test fun nothingIsAllowedWithoutAnAnswer() {
        assertEquals(3, book.bad(emptyList()).size)
        assertEquals(setOf(Permit.WAITING), book.bad(asks(state = ConsentState.PENDING)).map { it.state }.toSet())
        assertEquals(setOf(Permit.REFUSED), book.bad(asks(state = ConsentState.REVOKED)).map { it.state }.toSet())
        assertTrue(book.bad(asks()).isEmpty())
    }

    @Test fun permissionDoesNotCarryToAnotherPurposePaperOrWiderAudience() {
        val list = asks()
        assertEquals(3, book.bad(list, purpose = UsagePurpose.EXPORT_FILE).size)
        assertEquals(3, book.copy(paper = Paper.A5).bad(list).size)
        assertEquals("thêm người nhận thì xin lại", 3, book.bad(list, to = people + "j-dung").size)
        assertTrue("bớt người nhận thì không phải xin lại", book.bad(list, to = setOf("j-an")).isEmpty())
    }

    @Test fun D09_reopenRechecksOnlyChangedPage() {
        val list = asks()
        val edited = book.write("bia", 0, Line("Tiêu đề mới"))
        assertEquals(listOf(0), edited.bad(list).map { it.page })
        val again = edited.missing("sach", UsagePurpose.PRINT, people, live, list, "chi")
        assertEquals(listOf("cua-binh"), again.map { it.item })
        assertTrue("đổi thứ tự trang không phải xin lại", book.move("a", 1).bad(list).isEmpty())
        assertTrue("trang nhân bản giữ nguyên nội dung", book.duplicate("a").bad(list).isEmpty())
    }

    @Test fun declinedScopeCannotBeAskedAgainButAChangedPageCan() {
        val declined = asks(state = ConsentState.DECLINED)
        assertTrue(book.missing("sach", UsagePurpose.PRINT, people, live, declined, "chi").isEmpty())
        val swapped = book.place("bia", 0, PhotoRef("cua-an", "j-an")).write("bia", 0, Line("Bìa mới"))
        val next = swapped.missing("sach", UsagePurpose.PRINT, people, live, declined, "chi").single()
        assertEquals("an", next.owner)
        assertNotEquals(declined.first { it.item == "cua-an" }.id, next.id)
    }

    @Test fun latestAnswerWins() {
        val old = asks().map { it.copy(id = "cu", updatedAt = Instant.ofEpochSecond(1)) }
        val revoked = asks(state = ConsentState.REVOKED).map { it.copy(updatedAt = Instant.ofEpochSecond(2)) }
        assertEquals(3, book.bad(old + revoked).size)
    }

    @Test fun withdrawnPhotoOrRemovedWordsAreGoneEvenIfOnceAllowed() {
        val bad = book.bad(asks(), now = Live(mapOf("cua-an" to "an"), emptyMap()))
        assertEquals(setOf(Permit.GONE), bad.map { it.state }.toSet())
        assertEquals(listOf(0, 2), bad.map { it.page })
        assertTrue(book.missing("sach", UsagePurpose.PRINT, people, Live(), emptyList(), "chi").isEmpty())
    }

    @Test fun answerForAnotherPhotoOwnerDoesNotCount() {
        val list = asks()
        val moved = Live(owners + ("cua-binh" to "chi"), mapOf("j-binh" to "binh"))
        assertEquals(listOf(0), book.bad(list, now = moved).map { it.page })
    }

    @Test fun personalBookNeedsNoPermission() {
        val mine = Book("Tôi", Template.PARALLEL, pages = listOf(page("a", "x", "")))
        assertTrue(mine.verdicts(UsagePurpose.PRINT, emptySet(), Live(), emptyList()).isEmpty())
    }

    @Test fun B07_1080pxInto15cmNeeds1772() {
        assertEquals(1772, pixelsFor(150f))
        assertEquals(183, ppi(Pixels(1080, 1080), 150f, 150f, Crop()))
        assertEquals("phóng to thì càng mờ", 91, ppi(Pixels(1080, 1080), 150f, 150f, Crop(zoom = 2f)))
        assertEquals("khung ngang chỉ dùng một phần chiều cao", 183, ppi(Pixels(1080, 1080), 150f, 75f, Crop()))
        assertEquals(301, ppi(Pixels(1775, 4000), 150f, 150f, Crop()).coerceAtMost(301))
    }

    @Test fun B07_overflowIsReportedNotCut() {
        val text = book.write("a", 1, Line("rất dài"))
        val issues = text.check(emptyList(), { Pixels(400, 400) }) { page, line -> page.id == "a" && line == 1 }
        val over = issues.filterIsInstance<Issue.Overflow>().single()
        assertEquals(1, over.page)
        assertTrue(over.blocks)
        val blurry = issues.filterIsInstance<Issue.Blurry>()
        assertEquals(setOf(0, 1), blurry.map { it.page }.toSet())
        assertFalse(blurry.any { it.blocks })
        assertEquals("rất dài", text.page("a")?.lines?.get(1)?.text)
    }

    @Test fun emptySlotsWarnExceptInCalendar() {
        val b = Book("x", Template.DAYS, pages = listOf(Page("m", Layout.MONTH, month = "2028-02"), Page("p", Layout.PAIR)))
        val empty = b.check(emptyList(), { null }) { _, _ -> false }.filterIsInstance<Issue.Empty>()
        assertEquals(listOf(1, 1), empty.map { it.page })
        assertFalse(empty.any { it.blocks })
    }
}
