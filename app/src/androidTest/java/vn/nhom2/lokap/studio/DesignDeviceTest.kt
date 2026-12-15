package vn.nhom2.lokap.studio

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.data.studio.AndroidPress
import vn.nhom2.lokap.domain.studio.*

class DesignDeviceTest {
    @Test fun sampleTextFitsAndEachPagePrints() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val press = AndroidPress(context)
        val examples = mapOf(
            Template.LOVE to listOf("Lần đầu gặp", "Trời mưa, mình quên ô.", "Tớ nhớ ly trà đào."),
            Template.YOUTH to listOf("Năm 2026", "Hẹn gặp lại nhé!"),
            Template.PASSPORT to listOf("Huế", "Đại Nội", "15/12/2026", "Huế mùa mưa"),
            Template.DAYS to listOf("Tháng 12/2026"),
            Template.DISTANCE to listOf("18:30", "12:30", "Bữa tối", "Hẹn mai", "Nhớ bạn"),
            Template.PARALLEL to listOf("15/12/2025", "15/12/2026", "Một năm đã qua")
        )
        for (paper in Paper.entries) for ((template, labels) in examples) {
            val page = Page("p", template.mainLayout(), month = "2026-12",
                lines = labels.indices.associateWith { Line(labels[it]) })
            val book = Book("Huế", template, 2, paper, listOf(page))
            labels.indices.forEach { assertFalse("$template $paper $it", press.overflows(book, page, it, Material())) }
            val out = File.createTempFile("design", ".pdf", context.cacheDir)
            try {
                press.print(book, Material(), out)
                PdfRenderer(ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY)).use {
                    assertEquals(1, it.pageCount)
                }
            } finally {
                out.delete()
            }
        }
    }
}
