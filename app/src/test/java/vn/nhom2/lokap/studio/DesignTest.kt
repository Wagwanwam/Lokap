package vn.nhom2.lokap.studio

import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.studio.*

class DesignTest {
    @Test fun legacyBookKeepsEveryFrameAndText() {
        val old = Book.parse("""{"title":"Huế","template":"LOVE"}""")
        assertEquals(1, old.templateVersion)
        for (template in Template.entries) for (paper in Paper.entries) for (layout in Layout.entries) {
            val book = old.copy(template = template, paper = paper)
            val page = Page("p", layout, month = "2026-03")
            assertEquals(page.originalFrames(), page.frames(book))
            assertEquals(page.originalTexts(), page.texts(book))
        }
    }

    @Test fun switchingDesignDoesNotReusePermissionForAnotherComposition() {
        val page = Page("one", Layout.PAIR, photos = mapOf(0 to Placed(PhotoRef("pic", "join"))))
        val old = Book("Huế", Template.LOVE, pages = listOf(page))
        val fresh = old.copy(templateVersion = 2)
        val purpose = vn.nhom2.lokap.domain.model.UsagePurpose.PRINT
        val live = Live(mapOf("pic" to "author"))
        val to = setOf("join")
        val asks = old.missing("book", purpose, to, live, emptyList(), "author")
        assertEquals(Permit.OK, old.verdicts(purpose, to, live, asks).single().state)
        assertEquals(Permit.NOT_ASKED, fresh.verdicts(purpose, to, live, asks).single().state)
        val next = fresh.missing("book", purpose, to, live, asks, "author").single()
        assertEquals(Template.LOVE, Page.parse(next.page.json()).proof)
        assertEquals(Permit.OK, fresh.verdicts(purpose, to, live, listOf(next)).single().state)
    }

    @Test fun rotatedEdgesAndCalendarCornersRespectTheVisibleFrame() {
        val book = Book("Huế", Template.LOVE, 2)
        val page = Page("p", Layout.PAIR)
        val box = page.frames(book).first()
        assertNull(page.hit(book, box.x + .001f, box.y + .001f))
        assertEquals(0, page.hit(book, box.x - .002f, box.y + .02f))
        val days = book.copy(template = Template.DAYS)
        val month = Page("m", Layout.MONTH, month = "2028-02")
        val cells = month.frames(days)
        assertEquals(29, cells.size)
        assertNull(month.hit(days, cells.first().x, cells.first().y))
    }

    @Test fun sparseSourcesStillOfferEditablePagesWithoutInventingPhotoDates() {
        val shot = Shot(PhotoRef("one"), "author", null)
        for (template in Template.entries.filter { it != Template.PARALLEL }) {
            val book = draftBook(template, "Huế", Paper.SQUARE, Source(shots = listOf(shot)))
            val page = book.pages.first { it.design(book) != null }
            if (template == Template.DAYS) assertTrue(page.photos.isEmpty())
        }
    }

    @Test fun designsSurviveSavingAndFitAllSlots() {
        val shots = List(5) { Shot(PhotoRef("p$it"), "me", "2026-03-0${it+1}", "s") }
        val source = Source(legs = listOf(Leg("s","Huế","2026-03-01")), shots = shots)
        for (template in Template.entries) for (paper in Paper.entries) {
            val book = draftBook(template, "Huế", paper, source)
            assertEquals(2, book.templateVersion)
            assertEquals(book, Book.parse(book.json()))
            assertEquals(2, book.copy(templateVersion = 1).retemplate(template, source).templateVersion)
            assertEquals(if (paper == Paper.SQUARE) 1 else 0, book.pages.filter { it.design(book) != null }.map { it.layout }.distinct().size)
            for (page in book.pages) {
                val boxes = page.frames(book)
                assertEquals(page.originalFrames().size, boxes.size)
                assertTrue(page.photos.keys.all { it in boxes.indices })
                assertEquals(page.originalTexts().size, page.texts(book).size)
                boxes.forEachIndexed { i, box -> assertEquals(i, page.hit(book, box.x + box.w/2, box.y + box.h/2)) }
            }
        }
    }
}

// Toạ độ gốc của phiên bản 1.
private const val L = 0.08f
private const val W = 0.84f
private const val HALF = 0.41f
private const val RIGHT = 0.51f

private fun Page.originalFrames(): List<Box> = when (layout) {
    Layout.COVER -> listOf(Box(0.1f, 0.08f, 0.8f, 0.6f))
    Layout.STAGE -> listOf(Box(L, 0.2f, W, 0.42f)) + List(3) { Box(L + it * 0.285f, 0.64f, 0.27f, 0.16f) }
    Layout.PAIR, Layout.COMPARE, Layout.TWIN -> listOf(Box(L, 0.1f, HALF, 0.46f), Box(RIGHT, 0.1f, HALF, 0.46f))
    Layout.SOLO -> listOf(Box(L, 0.08f, W, 0.62f))
    Layout.CHAPTER -> listOf(Box(L, 0.17f, W, 0.4f), Box(L, 0.59f, HALF, 0.24f), Box(RIGHT, 0.59f, HALF, 0.24f))
    Layout.MONTH -> monthCells(month)
    Layout.WORDS, Layout.END -> emptyList()
}

/** Đủ số ngày thật của tháng, tuần bắt đầu từ thứ hai. */
private fun monthCells(month: String): List<Box> {
    val ym = runCatching { YearMonth.parse(month) }.getOrNull() ?: return emptyList()
    val first = ym.atDay(1).dayOfWeek.value - 1
    val w = W / 7
    val h = 0.76f / 6
    return List(ym.lengthOfMonth()) { day ->
        val cell = first + day
        Box(L + cell % 7 * w, 0.17f + cell / 7 * h, w * 0.94f, h * 0.92f)
    }
}

private fun Page.originalTexts(): List<TextBox> = when (layout) {
    Layout.COVER -> listOf(TextBox(Box(0.1f, 0.71f, 0.8f, 0.14f), 26f, "Tên sách", bold = true, center = true),
        TextBox(Box(0.1f, 0.86f, 0.8f, 0.06f), 12f, "Thời gian", center = true))
    Layout.STAGE -> listOf(TextBox(Box(L, 0.05f, 0.56f, 0.09f), 18f, "Tên chặng", bold = true),
        TextBox(Box(L, 0.14f, 0.56f, 0.05f), 10f, "Địa điểm"),
        TextBox(Box(0.68f, 0.06f, 0.24f, 0.07f), 11f, "Ngày", bold = true, center = true, stamp = true),
        TextBox(Box(L, 0.82f, W, 0.1f), 11f, "Nếu quay lại, bạn muốn làm gì?"))
    Layout.PAIR -> listOf(TextBox(Box(L, 0.58f, W, 0.07f), 14f, "Một dòng chung", bold = true, center = true),
        TextBox(Box(L, 0.67f, HALF, 0.26f), 11f, "Bạn nhớ chi tiết nào trong lần gặp đầu?", member = true),
        TextBox(Box(RIGHT, 0.67f, HALF, 0.26f), 11f, "Góc nhìn của người kia", member = true))
    Layout.SOLO -> listOf(TextBox(Box(L, 0.72f, W, 0.07f), 14f, "Tiêu đề", bold = true),
        TextBox(Box(L, 0.8f, W, 0.13f), 11f, "Điều nhỏ nào khiến hôm nay đáng nhớ?"))
    Layout.CHAPTER -> listOf(TextBox(Box(L, 0.05f, W, 0.1f), 20f, "Năm học", bold = true),
        TextBox(Box(L, 0.85f, W, 0.09f), 11f, "Đêm chạy đồ án nào bạn nhớ nhất?"))
    Layout.MONTH -> listOf(TextBox(Box(L, 0.05f, W, 0.08f), 18f, "Tháng", bold = true))
    Layout.WORDS -> listOf(TextBox(Box(L, 0.05f, W, 0.08f), 18f, "Lưu bút", bold = true)) + List(WORDS_PER_PAGE) {
        TextBox(Box(if (it % 2 == 0) L else RIGHT, 0.16f + it / 2 * 0.26f, HALF, 0.24f), 10f, "Lời nhắn", member = true)
    }
    Layout.COMPARE -> listOf(TextBox(Box(L, 0.57f, HALF, 0.05f), 11f, "Ngày", bold = true, center = true),
        TextBox(Box(RIGHT, 0.57f, HALF, 0.05f), 11f, "Ngày", bold = true, center = true),
        TextBox(Box(L, 0.66f, W, 0.27f), 12f, "Bạn thay đổi điều gì từ lần trước?"))
    Layout.TWIN -> listOf(TextBox(Box(L, 0.57f, HALF, 0.05f), 11f, "Giờ bên này", center = true),
        TextBox(Box(RIGHT, 0.57f, HALF, 0.05f), 11f, "Giờ bên kia", center = true),
        TextBox(Box(L, 0.64f, W, 0.07f), 14f, "Hoạt động", bold = true, center = true),
        TextBox(Box(L, 0.73f, HALF, 0.2f), 11f, "Bữa tối bên bạn thế nào?", member = true),
        TextBox(Box(RIGHT, 0.73f, HALF, 0.2f), 11f, "Lời nhắn", member = true))
    Layout.END -> listOf(TextBox(Box(0.1f, 0.2f, 0.8f, 0.14f), 16f, "Nếu quay lại, bạn muốn làm gì?", bold = true, center = true),
        TextBox(Box(0.1f, 0.36f, 0.8f, 0.26f), 12f, "Viết cho lần sau", center = true))
}
