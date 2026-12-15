package vn.nhom2.lokap.collab

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.domain.collab.TripDates

/** Album chung hiện và nhập ngày dd/MM/yyyy, lưu yyyy-MM-dd. */
class TripDatesTest {
    @Test fun showsDayMonthYear() {
        assertEquals("15/12/2026", TripDates.show("2026-12-15"))
        assertEquals("05/01/2027", TripDates.show("2027-01-05"))
        assertEquals("không phải ngày", TripDates.show("không phải ngày"))
        assertEquals("15/12/2026 – 18/12/2026", TripDates.range("2026-12-15", "2026-12-18"))
        assertEquals("15/12/2026", TripDates.range("2026-12-15", "2026-12-15"))
        assertEquals("15/12/2026 07:05",
            TripDates.show(Instant.parse("2026-12-15T00:05:00Z"), ZoneId.of("Asia/Ho_Chi_Minh")))
    }

    @Test fun parsesTypedDatesStrictly() {
        assertEquals("2026-12-15", TripDates.parse("15/12/2026"))
        assertEquals("2026-01-05", TripDates.parse("05/01/2026"))
        assertEquals("2026-01-05", TripDates.parse(" 5/1/2026 "))
        assertEquals("2028-02-29", TripDates.parse("29/02/2028"))
        for (wrong in listOf("31/02/2026", "29/02/2027", "2026-12-15", "15/13/2026", "15/12", "", "1512/2026"))
            assertNull(wrong, TripDates.parse(wrong))
    }

    /** Ngày vào nhóm chỉ hiện ngày (giờ làm dòng vai trò bị cắt), theo múi giờ máy: 17:05Z ngày 14 = 15/12 ở UTC+7. */
    @Test fun instantShowsDayOnly() {
        assertEquals("15/12/2026", TripDates.showDay(Instant.parse("2026-12-14T17:05:00Z"), ZoneId.of("Asia/Ho_Chi_Minh")))
    }
}
