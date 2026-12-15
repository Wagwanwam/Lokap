package vn.nhom2.lokap.studio

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.studio.*

class BookTest {
    private val legs = (1..3).map { Leg("s$it", "Chặng $it", "2026-12-1${4 + it}", if (it == 1) "Đại Nội" else "") }
    private fun shot(n: Int, leg: Int, author: String = "binh", day: String? = "2026-12-1${4 + leg}") =
        Shot(PhotoRef("p$n", "j-$author"), author, day, "s$leg")
    private val twelve = (0..11).map { shot(it, it / 4 + 1, if (it % 2 == 0) "an" else "binh") }
    private val trip = Source(legs, twelve, words = listOf("j-an", "j-binh"), start = "2026-12-15", end = "2026-12-18")
    private fun draft(template: Template, source: Source = trip) = draftBook(template, "Huế", Paper.SQUARE, source)
    private fun Book.ids() = photos().map { it.id }.toSet()
    private val Book.layouts get() = pages.map { it.layout }

    @Test fun B01_everyTemplateCreatesAndReopens() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6), Template.entries.map { it.code })
        assertEquals(6, Template.PARALLEL.code)
        for (template in Template.entries) {
            val book = draft(template)
            assertEquals(template, book.template)
            assertEquals(TEMPLATE_VERSION, book.templateVersion)
            assertEquals(Layout.COVER, book.pages.first().layout)
            assertEquals(Layout.END, book.pages.last().layout)
            assertEquals(book, Book.parse(book.json()))
            assertEquals("mẫu ${template.code} không được mất ảnh", twelve.map { it.ref.id }.toSet(), book.ids())
            assertEquals(Layout.COVER, draft(template, Source()).pages.first().layout)
        }
    }

    @Test fun datesInTheBookReadTheVietnameseWay() {
        val text = draft(Template.PASSPORT).pages.flatMap { it.lines.values }.map { it.text }
        assertTrue("bìa", "15/12/2026 – 18/12/2026" in text)
        assertTrue("tem chặng", "15/12/2026" in text)
        assertEquals("ngày lạ thì giữ nguyên", "hè 2016",
            draft(Template.PASSPORT, Source(start = "hè 2016")).pages[0].lines[1]?.text)
    }

    @Test fun passportGivesSixPagesForTwelvePhotosInThreeStages() {
        val book = draft(Template.PASSPORT)
        assertEquals(listOf(Layout.COVER, Layout.STAGE, Layout.STAGE, Layout.STAGE, Layout.WORDS, Layout.END), book.layouts)
        assertEquals(listOf("p0", "p1", "p2", "p3"), book.pages[1].photos.toSortedMap().values.map { it.photo.id })
        assertEquals("Đại Nội", book.pages[1].lines[1]?.text)
        assertTrue(book.tray.isEmpty())
        val extra = draft(Template.PASSPORT, trip.copy(shots = twelve + shot(12, 1)))
        assertEquals(listOf("p12"), extra.tray.map { it.id })
        val bare = draft(Template.PASSPORT, trip.copy(shots = twelve.filter { it.leg != "s2" }))
        assertEquals("chặng không có ảnh vẫn có trang", 6, bare.pages.size)
    }

    @Test fun wordsAreReferencesNeverCopies() {
        val page = draft(Template.PASSPORT).pages.first { it.layout == Layout.WORDS }
        assertEquals(listOf("j-an", "j-binh"), page.lines.toSortedMap().values.map { it.word }.filter { it.isNotEmpty() })
        val many = draft(Template.YOUTH, trip.copy(words = (1..7).map { "j$it" }))
        assertEquals(2, many.layouts.count { it == Layout.WORDS })
    }

    @Test fun loveStoryPairsDifferentAuthorsAndLeavesOneOnItsOwnPage() {
        val shots = listOf(shot(0, 1, "an"), shot(1, 1, "an"), shot(2, 1, "binh"))
        val book = draft(Template.LOVE, trip.copy(shots = shots, words = emptyList()))
        assertEquals(listOf(Layout.COVER, Layout.PAIR, Layout.SOLO, Layout.END), book.layouts)
        assertEquals(listOf("p0", "p2"), book.pages[1].photos.toSortedMap().values.map { it.photo.id })
    }

    @Test fun youthHasOneChapterPerYear() {
        val shots = listOf(shot(0, 1, day = "2024-05-01"), shot(1, 1, day = "2025-05-01"), shot(2, 1, day = null))
        val chapters = draft(Template.YOUTH, Source(shots = shots)).pages.filter { it.layout == Layout.CHAPTER }
        assertEquals(listOf("2024", "2025", ""), chapters.map { it.lines[0]?.text.orEmpty() })
    }

    @Test fun B03_leapFebruary() {
        val source = Source(shots = listOf(
            Shot(PhotoRef("a"), "an", "2028-02-29"), Shot(PhotoRef("b"), "an", "2028-02-29"),
            Shot(PhotoRef("c"), "an", "2028-02-03"), Shot(PhotoRef("khong-ngay"), "an", null)),
            start = "2028-02-01", end = "2028-02-29")
        val book = draft(Template.DAYS, source)
        val month = book.pages.single { it.layout == Layout.MONTH }
        assertEquals("2028-02", month.month)
        assertEquals(29, month.frames().size)
        assertEquals("a", month.photos[28]?.photo?.id)
        assertEquals(setOf(2, 28), month.photos.keys)
        assertEquals("ảnh dư còn trong khay", listOf("b", "khong-ngay"), book.tray.map { it.id })
        val swapped = book.place(month.id, 2, PhotoRef("b"))
        assertTrue("đổi ảnh trong ô thì ảnh cũ về khay", PhotoRef("c") in swapped.tray && PhotoRef("b") !in swapped.tray)
        assertEquals(28, Page("x", Layout.MONTH, month = "2027-02").frames().size)
    }

    @Test fun calendarCellsStartOnTheRightWeekday() {
        // 01/02/2028 là thứ ba: cột thứ hai khi tuần bắt đầu từ thứ hai.
        val cells = Page("x", Layout.MONTH, month = "2028-02").frames()
        assertEquals("cách một tuần thì cùng cột", cells[0].x, cells[7].x, 0.001f)
        assertTrue("chủ nhật 06/02 ở cuối hàng, thứ hai 07/02 xuống hàng đầu cột", cells[6].y > cells[5].y && cells[6].x < cells[0].x)
    }

    @Test fun aFullYearHasTwelveMonths() {
        val book = draft(Template.DAYS, Source(start = "2028-01-01", end = "2028-12-31"))
        assertEquals(12, book.layouts.count { it == Layout.MONTH })
        assertEquals("2029-01", book.add(Layout.MONTH, null).pages.last().month)
    }

    @Test fun distanceUsesOnlyFinishedSessions() {
        val pair = TwinPair("Nấu ăn", PhotoRef("x"), PhotoRef("y"), "19:00 Hà Nội", "13:00 Paris")
        val book = draft(Template.DISTANCE, Source(pairs = listOf(pair)))
        assertEquals(1, book.layouts.count { it == Layout.TWIN })
        assertEquals("19:00 Hà Nội", book.pages[1].lines[0]?.text)
        val none = draft(Template.DISTANCE, Source())
        assertEquals(1, none.layouts.count { it == Layout.TWIN })
        assertTrue(none.photos().isEmpty())
    }

    @Test fun B02_cancelKeepsLayout_applyLosesNoPhoto() {
        val before = draft(Template.PASSPORT)
        val trial = before.retemplate(Template.YOUTH, trip)
        assertEquals(Template.YOUTH, trial.template)
        assertEquals("Huế", trial.title)
        assertEquals(before.ids(), trial.ids())
        assertEquals("bản gốc không bị sửa", draft(Template.PASSPORT).pages.map { it.copy(id = "") }, before.pages.map { it.copy(id = "") })
        val back = trial.retemplate(Template.PASSPORT, trip)
        assertEquals(before.pages.map { it.copy(id = "") }, back.pages.map { it.copy(id = "") })
    }

    @Test fun switchingUsesOnlyPhotosAlreadyChosen() {
        val small = draft(Template.PASSPORT, trip.copy(shots = twelve.take(4)))
        assertEquals(4, small.retemplate(Template.YOUTH, trip).ids().size)
    }

    @Test fun switchingKeepsPhotosTheAlbumNoLongerLists() {
        val trial = draft(Template.PASSPORT).retemplate(Template.YOUTH, trip.copy(shots = twelve.drop(2)))
        assertEquals(12, trial.ids().size)
        assertEquals(setOf("p0", "p1"), trial.tray.map { it.id }.toSet())
    }

    @Test fun noOperationLosesAPhoto() {
        val book = draft(Template.PASSPORT)
        val stage = book.pages[1]
        val all = book.ids()
        assertEquals(all, book.remove(stage.id).ids())
        assertEquals("ảnh bìa dùng lại thì không vào khay", listOf("p1", "p2", "p3"), book.remove(stage.id).tray.map { it.id })
        assertEquals(all, book.clear(stage.id, 1).ids())
        assertEquals(listOf("p1"), book.clear(stage.id, 1).tray.map { it.id })
        assertEquals(all, book.place(stage.id, 0, PhotoRef("p11", "j-binh")).ids())
        val again = book.clear(stage.id, 1).place(stage.id, 1, PhotoRef("p1", "j-binh"))
        assertTrue(again.tray.isEmpty())
    }

    @Test fun pagesMoveDuplicateAndAdd() {
        val book = draft(Template.PASSPORT)
        val (cover, first, second) = book.pages
        assertEquals(listOf(second.id, first.id), book.move(first.id, 1).pages.slice(1..2).map { it.id })
        assertEquals("không ra ngoài sách", book, book.move(cover.id, -1))
        val copied = book.duplicate(first.id)
        assertEquals(7, copied.pages.size)
        assertEquals(first.photos, copied.pages[2].photos)
        assertNotEquals(first.id, copied.pages[2].id)
        assertEquals(Layout.SOLO, book.add(Layout.SOLO, first.id).pages[2].layout)
        assertEquals("trang cuối cùng không xoá được", 1, Book("x", Template.LOVE, pages = listOf(cover)).remove(cover.id).pages.size)
    }

    @Test fun writingAndCroppingTouchOnePage() {
        val book = draft(Template.PASSPORT)
        val page = book.pages[1]
        val next = book.write(page.id, 3, Line("Nắng")).crop(page.id, 0, Crop(0.2f, 0.9f, 2f))
        assertEquals("Nắng", next.pages[1].lines[3]?.text)
        assertEquals(Crop(0.2f, 0.9f, 2f), next.pages[1].photos[0]?.crop)
        assertEquals(book.pages.filterNot { it.id == page.id }, next.pages.filterNot { it.id == page.id })
        assertNull(next.write(page.id, 3, Line()).pages[1].lines[3])
    }

    @Test fun everyFrameStaysInsideTheSafeEdge() {
        for (paper in Paper.entries) for (layout in Layout.entries) {
            val page = Page("x", layout, month = "2028-02")
            for (box in page.frames() + page.texts().map { it.box }) {
                assertTrue("$layout", box.x * paper.width >= 5 && (box.x + box.w) * paper.width <= paper.width - 5 + 0.01)
                assertTrue("$layout", box.y * paper.height >= 5 && (box.y + box.h) * paper.height <= paper.height - 5 + 0.01)
            }
        }
    }

    @Test fun similarShotsAreGroupedNotRemoved() {
        fun at(id: String, author: String, second: Long?) = Shot(PhotoRef(id), author, "2026-12-15", at = second)
        val shots = listOf(at("a", "an", 0), at("b", "an", 20), at("c", "binh", 21), at("d", "an", 500), at("e", "an", null))
        assertEquals(listOf(setOf("a", "b")), similar(shots).map { group -> group.map { it.id }.toSet() })
        assertEquals(5, shots.size)
    }

    @Test fun B04_changingAnchorKeepsOldPages() {
        val anchor = PhotoRef("moc"); val first = PhotoRef("lan-1")
        val start = draftBook(Template.PARALLEL, "Sinh nhật", Paper.SQUARE, Source(shots = listOf(Shot(anchor, "an", "2026-12-15"))))
        val one = start.retake(anchor, "2026-12-15", first, LocalDate.parse("2028-01-20"))
        val two = one.retake(first, "2028-01-20", PhotoRef("lan-2"), LocalDate.parse("2029-12-15"))
        val compares = two.pages.filter { it.layout == Layout.COMPARE }
        assertEquals(listOf("moc", "lan-1"), compares.map { it.photos[0]?.photo?.id })
        assertEquals("ngày chụp thật, không phải ngày hẹn", "20/01/2028", compares[0].lines[1]?.text)
        assertEquals(one.pages.filter { it.layout == Layout.COMPARE }, compares.take(1))
        assertEquals(Layout.END, two.pages.last().layout)
    }

    @Test fun bookHoldsNoNamesLinksOrWords() {
        val text = draft(Template.PASSPORT).json()
        for (secret in listOf("http", "\"an\"", "\"binh\"")) assertFalse(secret, secret in text)
    }

    @Test fun B08_qrCarriesOnlyIds() {
        val trip = "11111111-1111-4111-8111-111111111111"; val book = "66666666-6666-4666-8666-666666666666"
        val raw = BookQr.text(trip, book)
        assertEquals("lokap:book:$trip:$book", raw)
        assertEquals(trip to book, BookQr.read(raw))
        for (bad in listOf("", "lokap:trip:abc", "$raw/x", "lokap:book:../../x:$book")) assertNull(bad, BookQr.read(bad))
    }
}
