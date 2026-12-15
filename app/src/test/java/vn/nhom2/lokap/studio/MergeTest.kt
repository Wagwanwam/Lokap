package vn.nhom2.lokap.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.studio.*

class MergeTest {
    private val base = Book("Huế", Template.PASSPORT, pages = listOf("bia", "a", "b", "ket").map {
        Page(it, Layout.SOLO, mapOf(0 to Placed(PhotoRef("anh-$it"))))
    })
    private fun merged(mine: Book, theirs: Book, prefer: Side? = null) = (merge(base, mine, theirs, prefer) as Merge.Done).book

    @Test fun D05_differentPagesMerge() {
        val mine = base.write("a", 0, Line("của tôi"))
        val theirs = base.write("b", 0, Line("của bạn")).move("a", 1)
        val book = merged(mine, theirs)
        assertEquals("của tôi", book.page("a")?.lines?.get(0)?.text)
        assertEquals("của bạn", book.page("b")?.lines?.get(0)?.text)
        assertEquals(listOf("bia", "b", "a", "ket"), book.pages.map { it.id })
    }

    @Test fun D05_samePageAsks_thenKeepsTheChosenSide() {
        val mine = base.write("a", 0, Line("của tôi")).write("ket", 0, Line("hết"))
        val theirs = base.write("a", 0, Line("của bạn"))
        assertEquals(setOf("a"), (merge(base, mine, theirs) as Merge.Clash).pages)
        val kept = merged(mine, theirs, Side.THEIRS)
        assertEquals("của bạn", kept.page("a")?.lines?.get(0)?.text)
        assertEquals("phần không trùng vẫn giữ", "hết", kept.page("ket")?.lines?.get(0)?.text)
        assertEquals("của tôi", merged(mine, theirs, Side.MINE).page("a")?.lines?.get(0)?.text)
    }

    @Test fun removingAPageTheOtherSideEditedAsks() {
        val mine = base.remove("a")
        val theirs = base.write("a", 0, Line("mới"))
        assertTrue(merge(base, mine, theirs) is Merge.Clash)
        val book = merged(mine, theirs, Side.MINE)
        assertEquals(null, book.page("a"))
        assertTrue("xoá trang không xoá ảnh", PhotoRef("anh-a") in book.tray)
    }

    @Test fun pagesAddedOnBothSidesStayAndNoPhotoIsLost() {
        val mine = base.add(Layout.SOLO, "a").let { it.place(it.pages[2].id, 0, PhotoRef("moi-toi")) }
        val theirs = base.add(Layout.SOLO, "b").let { it.place(it.pages[3].id, 0, PhotoRef("moi-ban")) }
        val book = merged(mine, theirs)
        assertEquals(6, book.pages.size)
        assertEquals(mine.photos().toSet() + theirs.photos(), book.photos().toSet())
        assertEquals("ket", book.pages.last().id)
    }

    @Test fun titleChangedOnBothSidesAsks() {
        val clash = merge(base, base.copy(title = "A"), base.copy(title = "B"))
        assertTrue(clash is Merge.Clash)
        assertEquals("A", merged(base.copy(title = "A"), base).title)
        assertEquals("B", merged(base, base.copy(title = "B")).title)
    }

    @Test fun sameChangeOnBothSidesIsNotAClash() {
        val both = base.write("a", 0, Line("giống"))
        assertEquals(both, merged(both, both))
    }
}
