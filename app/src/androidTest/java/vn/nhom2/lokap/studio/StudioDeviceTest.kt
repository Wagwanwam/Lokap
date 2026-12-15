package vn.nhom2.lokap.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.studio.*
import vn.nhom2.lokap.domain.studio.*

/** Phần chỉ chạy được trên máy thật: Room, bộ vẽ và PDF. */
class StudioDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, StudioDatabase::class.java).build()
    private val dao = db.dao()
    @After fun close() = db.close()

    @Test fun versionsAreNeverOverwritten() = runBlocking {
        dao.create(BookRow("a", "b", "Huế", 3, 1, 1), "bản 1")
        assertNull(dao.advance("a", "b", 1, "Huế 2", 3, "bản 2", 2))
        assertEquals(2, dao.advance("a", "b", 1, "x", 3, "ghi đè", 3))
        assertEquals("bản 1", dao.content("a", "b", 1))
        assertEquals("bản 2", dao.content("a", "b", 2))
    }

    @Test fun wipeTouchesOnlyOneAccount() = runBlocking {
        for (uid in listOf("a", "c")) {
            dao.create(BookRow(uid, "b", "Huế", 3, 1, 1), "x")
            dao.insert(PhotoRow(uid, "p-$uid", "b", null, null, 10, 10))
            dao.keep(BookDraftRow(uid, "b", 1, "x"))
        }
        dao.wipe("a")
        assertTrue(dao.books("a").first().isEmpty() && dao.photos("a", "b").first().isEmpty())
        assertNull(dao.draft("a", "b"))
        assertEquals(1, dao.books("c").first().size)
        assertEquals("x", dao.draft("c", "b")?.content)
    }

    @Test fun photosComeInCaptureOrderAndUndatedOnesKeepTheirPickOrder() = runBlocking {
        for ((id, at) in listOf("z" to null, "m" to 20L, "a" to null, "t" to 10L)) dao.insert(PhotoRow("u", id, "b", null, at, 10, 10))
        assertEquals(listOf("t", "m", "z", "a"), dao.photos("u", "b").first().map { it.id })
    }

    @Test fun longTextOverflowsAndShortTextFitsOnBothPapers() {
        for (paper in Paper.entries) {
            val page = Page("a", Layout.SOLO, lines = mapOf(1 to Line("Ngắn")))
            assertFalse(BookPainter.overflows(paper, page, 1, emptyMap()))
            assertTrue(BookPainter.overflows(paper, page.copy(lines = mapOf(1 to Line("Rất dài ".repeat(300)))), 1, emptyMap()))
        }
    }

    @Test fun sampleTextFitsOnBothPapers() {
        for (paper in Paper.entries) for (template in Template.entries) {
            val page = template.sample()
            for (line in page.lines.keys) assertFalse("$template $paper $line", BookPainter.overflows(paper, page, line, emptyMap()))
        }
    }

    @Test fun androidReadsThePrintedFile() = runBlocking {
        val photo = File.createTempFile("anh", ".jpg", context.cacheDir)
        Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).run {
            eraseColor(Color.RED)
            photo.outputStream().use { compress(Bitmap.CompressFormat.JPEG, 95, it) }
        }
        val ref = PhotoRef("p")
        val book = draftBook(Template.LOVE, "Huế", Paper.A5, Source(shots = listOf(Shot(ref, "", "2026-12-15"))))
        val out = File.createTempFile("sach", ".pdf", context.cacheDir)
        AndroidPress(context).print(book, Material(mapOf(ref to photo.absolutePath)), out)
        PdfRenderer(ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            assertEquals(book.pages.size, pdf.pageCount)
            pdf.openPage(0).use { page ->
                assertTrue("A5 rộng 148 mm", page.width in 419..420)
                val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                Canvas(image).drawColor(Color.WHITE)
                page.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                assertTrue("ảnh bìa nằm giữa khung", Color.red(image.getPixel(210, 200)) > 200 && Color.blue(image.getPixel(210, 200)) < 60)
            }
        }
        photo.delete()
        out.delete()
        Unit
    }
}
