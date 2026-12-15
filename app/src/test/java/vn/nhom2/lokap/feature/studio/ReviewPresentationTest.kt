package vn.nhom2.lokap.feature.studio

import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.studio.*

class ReviewPresentationTest {
    private val ui = BookUi(book = Book("Huế", Template.PASSPORT))

    @Test fun blockersPrecedeEarlierWarnings() {
        val rows = ui.copy(issues = listOf(Issue.Blurry(0, 0, 171, 800), Issue.Overflow(2, 0))).findings()
        assertEquals(listOf(2, 0), rows.map { it.page })
        assertTrue(rows.first().blocks)
    }

    @Test fun blurrySlotsGroupedByPageWithOptionalDetails() {
        val rows = ui.copy(issues = listOf(Issue.Blurry(0, 0, 120, 800), Issue.Blurry(0, 1, 160, 640))).findings()
        assertEquals(1, rows.size)
        assertTrue(rows.single().text.startsWith("2 ảnh"))
        assertFalse(rows.single().text.contains("120"))
        assertTrue(rows.single().detail.orEmpty().contains("120"))
    }

    @Test fun freshDenialFromExportIsNotLostOrDuplicated() {
        val denied = ui.copy(issues = listOf(Issue.Denied(0, "a", Permit.REFUSED)))
        assertTrue(denied.findings().single().blocks)
        val verdict = Verdict(0, Item(ItemKind.PHOTO, "a", "j"), Permit.REFUSED)
        assertEquals(1, denied.copy(verdicts = listOf(verdict)).findings().size)
    }
}
