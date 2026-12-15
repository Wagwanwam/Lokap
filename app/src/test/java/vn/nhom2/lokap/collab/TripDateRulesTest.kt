package vn.nhom2.lokap.collab

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.collab.TripDateRules
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripStatus

/** Lịch Album chung (15/12): ngày album và chặng từ hôm nay trở đi, ngày chụp không quá hôm nay. */
class TripDateRulesTest {
    private val today = LocalDate.of(2026, 12, 15)
    private fun dec(day: Int) = LocalDate.of(2026, 12, day)
    private fun info(from: LocalDate, to: LocalDate) = TripInfo("t", "T", from.toString(), to.toString(), "Asia/Ho_Chi_Minh")

    @Test fun statusFollowsDates() {
        assertEquals(TripStatus.UPCOMING, TripDateRules.status(info(dec(16), dec(18)), today))
        assertEquals(TripStatus.ONGOING, TripDateRules.status(info(dec(14), dec(15)), today))
        assertEquals(TripStatus.DONE, TripDateRules.status(info(dec(10), dec(14)), today))
    }

    @Test fun startFromToday() {
        assertFalse(TripDateRules.startAllowed(dec(14), today, saved = null))
        assertTrue(TripDateRules.startAllowed(dec(15), today, saved = null))
        assertTrue(TripDateRules.startAllowed(dec(20), today, saved = null))
    }

    @Test fun endNotBeforeStartOrToday() {
        assertFalse(TripDateRules.endAllowed(dec(15), start = dec(16), today = today, saved = null))
        assertTrue(TripDateRules.endAllowed(dec(16), start = dec(16), today = today, saved = null))
        assertFalse(TripDateRules.endAllowed(dec(12), start = dec(10), today = today, saved = null))
        assertTrue(TripDateRules.endAllowed(dec(15), start = dec(10), today = today, saved = null))
    }

    @Test fun savedPastDatesStayValid() {
        assertTrue(TripDateRules.startAllowed(dec(10), today, saved = dec(10)))
        assertFalse(TripDateRules.startAllowed(dec(11), today, saved = dec(10)))
        assertTrue(TripDateRules.endAllowed(dec(12), start = dec(10), today = today, saved = dec(12)))
    }

    @Test fun stageRangeNullAfterEnd() {
        assertEquals(dec(15)..dec(20), TripDateRules.stageRange(info(dec(10), dec(20)), today))
        assertEquals(dec(16)..dec(18), TripDateRules.stageRange(info(dec(16), dec(18)), today))
        assertNull(TripDateRules.stageRange(info(dec(10), dec(14)), today))
        assertTrue(TripDateRules.stageAllowed(dec(12), info(dec(10), dec(20)), today, saved = dec(12)))
        assertFalse(TripDateRules.stageAllowed(dec(12), info(dec(10), dec(20)), today, saved = null))
    }

    @Test fun takenRangeNullBeforeStart() {
        assertEquals(dec(10)..dec(15), TripDateRules.takenRange(info(dec(10), dec(20)), today))
        assertEquals(dec(1)..dec(5), TripDateRules.takenRange(info(dec(1), dec(5)), today))
        assertNull(TripDateRules.takenRange(info(dec(16), dec(18)), today))
    }

    @Test fun pickerMillisRoundTrip() {
        val day = dec(15)
        val millis = TripDateRules.toPickerMillis(day)
        assertEquals(day, TripDateRules.fromPickerMillis(millis))
        assertEquals(0L, millis % 86_400_000L)
        assertEquals(day, TripDateRules.fromPickerMillis(millis + 23 * 3_600_000L))
    }

    /** Lịch Material 3 văng nếu ngày đã chọn/tháng mở nằm ngoài yearRange; album qua năm mới phải lùi được năm cũ. */
    @Test fun pickerYearsCoverEverySelectableDay() {
        assertEquals(2026..2031, TripDateRules.pickerYears(null, today, earliest = null))
        assertEquals(2025..2031, TripDateRules.pickerYears(null, LocalDate.of(2026, 1, 5), LocalDate.of(2025, 12, 20)))
        assertEquals(2024..2031, TripDateRules.pickerYears(LocalDate.of(2024, 3, 1), today, earliest = null))
        assertEquals(2026..2035, TripDateRules.pickerYears(LocalDate.of(2035, 1, 1), today, earliest = null))
    }
}
