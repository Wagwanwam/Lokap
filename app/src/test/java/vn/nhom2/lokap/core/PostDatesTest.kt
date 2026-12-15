package vn.nhom2.lokap.core

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import vn.nhom2.lokap.core.common.postDateLines

/** Chi tiết bài: ngày chụp và ngày đăng (Nền tảng, docx). */
class PostDatesTest {

    private val vn = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test
    fun sameDayShowsOneDate() {
        val taken = Instant.parse("2026-12-14T01:00:00Z") // 08:00 giờ VN
        val created = Instant.parse("2026-12-14T09:30:00Z") // 16:30 giờ VN
        assertEquals(listOf("14/12/2026"), postDateLines(taken, created, vn))
    }

    @Test
    fun differentDaysShowTakenAndPosted() {
        val taken = Instant.parse("2026-12-10T03:00:00Z")
        val created = Instant.parse("2026-12-14T03:00:00Z")
        assertEquals(listOf("Chụp 10/12/2026", "Đăng 14/12/2026"), postDateLines(taken, created, vn))
    }

    @Test
    fun midnightInVietnamSplitsDaysEvenIfUtcIsSameDay() {
        val taken = Instant.parse("2026-12-13T16:30:00Z") // 23:30 ngày 13 giờ VN
        val created = Instant.parse("2026-12-13T17:10:00Z") // 00:10 ngày 14 giờ VN
        assertEquals(listOf("Chụp 13/12/2026", "Đăng 14/12/2026"), postDateLines(taken, created, vn))
    }
}
