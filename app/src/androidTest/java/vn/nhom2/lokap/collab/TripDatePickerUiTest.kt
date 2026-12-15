package vn.nhom2.lokap.collab

import android.text.format.DateFormat
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.feature.trip.DatePickField

/** 15/12: ô ngày Album chung mở cuốn lịch, ngày không hợp lệ (trước hôm nay) không bấm được. Chạy trên điện thoại. */
@RunWith(AndroidJUnit4::class)
class TripDatePickerUiTest {
    @get:Rule val rule = createComposeRule()
    private val today = LocalDate.of(2026, 12, 15)

    /** Mô tả DatePicker gắn cho từng ô ngày: cùng skeleton "yMMMMEEEEd" và locale của máy như Material 3. */
    private fun dayLabel(day: LocalDate): String {
        val locale = Locale.getDefault()
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMMEEEEd"), locale).format(day)
    }

    @Test
    fun pastDaysCannotBePicked() {
        var picked: LocalDate? = null
        rule.setContent {
            LokapTheme { DatePickField("Từ ngày", null, { it >= today }, today, { picked = it }) }
        }

        rule.onNode(hasText("Từ ngày") and hasClickAction()).performClick()
        rule.onNode(hasText(dayLabel(today.minusDays(1)), substring = true) and hasClickAction()).assertIsNotEnabled()
        rule.onNode(hasText(dayLabel(today.plusDays(1)), substring = true) and hasClickAction())
            .assertIsEnabled().performClick()
        rule.onNodeWithText("Chọn").performClick()

        assertEquals(today.plusDays(1), picked)
    }
}
