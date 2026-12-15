package vn.nhom2.lokap.studio

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.studio.PdfWriter
import vn.nhom2.lokap.domain.studio.Pixels

class PdfWriterTest {
    private fun pdf(pages: Int): String = ByteArrayOutputStream().also { out ->
        PdfWriter(out).use { writer ->
            repeat(pages) { writer.page(byteArrayOf(-1, -40, 10, 13, it.toByte(), -1, -39), Pixels(2363, 1749), 200f, 148f) }
        }
    }.toString("ISO-8859-1")

    @Test fun everyOffsetPointsAtItsObject() {
        val text = pdf(3)
        assertTrue(text.startsWith("%PDF-1.4\n"))
        assertTrue(text.endsWith("%%EOF\n"))
        val table = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref\n", table))
        val rows = text.substring(table).lines()
        val size = rows[1].substringAfter(" ").toInt()
        assertTrue("/Size $size" in text)
        for (i in 1 until size) {
            val row = rows[2 + i]
            assertEquals("mỗi dòng xref dài 20 byte", 19, row.length)
            assertTrue("đối tượng $i", text.startsWith("$i 0 obj\n", row.take(10).toInt()))
        }
    }

    @Test fun pageKeepsRealPaperSizeAndImage() {
        val text = pdf(2)
        assertTrue("/Count 2" in text)
        assertEquals("200 × 148 mm tính bằng point", 2, Regex("/MediaBox \\[0 0 566\\.93 419\\.53\\]").findAll(text).count())
        assertEquals(2, Regex("/Width 2363 /Height 1749").findAll(text).count())
        assertEquals(2, Regex("/Filter /DCTDecode /Length 7").findAll(text).count())
    }
}
