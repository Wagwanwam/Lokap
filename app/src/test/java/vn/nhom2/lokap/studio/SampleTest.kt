package vn.nhom2.lokap.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.studio.*

class SampleTest {
    private val source = Source(
        legs = listOf(Leg("l", "Huế", "2026-12-15")),
        shots = List(4) { Shot(PhotoRef("$it"), "$it", "2026-12-1$it", "l") }, words = listOf("w")
    )

    @Test fun sampleShowsAPageTheTemplateReallyMakes() {
        for (template in Template.entries) {
            val made = draftBook(template, "Huế", Paper.SQUARE, source).pages.map { it.layout } - setOf(Layout.COVER, Layout.END)
            assertTrue("$template", template.sample().layout in made)
        }
    }

    @Test fun samplesAreAllDifferentAndFillEveryTextBox() {
        assertEquals(Template.entries.size, Template.entries.map { it.sample().layout }.toSet().size)
        for (template in Template.entries) {
            val page = template.sample()
            assertEquals("$template", page.texts().indices.toSet(), page.lines.filterValues { !it.blank }.keys)
            assertTrue("$template", page.frames().isNotEmpty())
        }
    }

    @Test fun datesInTheBookReadTheVietnameseWay() {
        val text = draftBook(Template.PASSPORT, "Huế", Paper.SQUARE, source.copy(start = "2026-12-15", end = "2026-12-18"))
            .pages.flatMap { it.lines.values }.map { it.text }
        assertTrue("bìa", "15/12/2026 – 18/12/2026" in text)
        assertTrue("tem chặng", "15/12/2026" in text)
        assertTrue("ngày lạ thì giữ nguyên", draftBook(Template.PASSPORT, "Huế", Paper.SQUARE, source.copy(start = "hè 2016"))
            .pages[0].lines[1]?.text == "hè 2016")
    }
}
