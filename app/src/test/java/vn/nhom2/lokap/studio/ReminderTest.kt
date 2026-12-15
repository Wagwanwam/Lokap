package vn.nhom2.lokap.studio

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import vn.nhom2.lokap.domain.studio.Every
import vn.nhom2.lokap.domain.studio.nextDue

class ReminderTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun at(day: String) = LocalDate.parse(day).atTime(9, 0).atZone(zone).toInstant()
    private fun due(start: String, every: Every, now: String) = nextDue(LocalDate.parse(start), every, at(now), zone)

    @Test fun B04_missedRemindersAreNotPiledUp() {
        assertEquals(at("2027-12-15"), due("2026-12-15", Every.YEAR, "2026-12-15"))
        assertEquals("bỏ lỡ 2027 và 2028 thì chỉ nhắc kỳ tới", at("2029-12-15"), due("2026-12-15", Every.YEAR, "2029-01-01"))
        assertEquals(at("2026-12-22"), due("2026-12-15", Every.WEEK, "2026-12-15"))
    }

    @Test fun monthEndsAndLeapDaysKeepTheOriginalDay() {
        assertEquals(at("2027-02-28"), due("2027-01-31", Every.MONTH, "2027-02-01"))
        assertEquals("không trượt về ngày 28", at("2027-03-31"), due("2027-01-31", Every.MONTH, "2027-03-01"))
        assertEquals(at("2029-02-28"), due("2028-02-29", Every.YEAR, "2028-03-01"))
        assertEquals(at("2032-02-29"), due("2028-02-29", Every.YEAR, "2031-03-01"))
    }
}
