package vn.nhom2.lokap.collab

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripStage
import vn.nhom2.lokap.feature.trip.StageForm

/** 15/12: album qua năm mới (28/12 → 03/01), chặng đã đặt ngày 02/01 vẫn lùi lịch về tháng 12 để đổi ngày được. */
@RunWith(AndroidJUnit4::class)
class StageFormUiTest {
    @get:Rule val rule = createComposeRule()

    /** Nhãn nút "tháng trước" lấy từ chuỗi của Material 3 theo ngôn ngữ máy, không viết cứng. */
    private fun previousMonthLabel(): String {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = context.resources.getIdentifier("m3c_date_picker_switch_to_previous_month", "string", context.packageName)
        check(id != 0) { "Không thấy chuỗi tháng trước của Material 3" }
        return context.getString(id)
    }

    @Test
    fun stageCalendarReachesDecemberInNewYearAlbum() {
        val today = LocalDate.now()
        val year = if (today <= LocalDate.of(today.year, 12, 28)) today.year else today.year + 1
        val info = TripInfo("t", "Tết", LocalDate.of(year, 12, 28).toString(), LocalDate.of(year + 1, 1, 3).toString(),
            ZoneId.systemDefault().id)
        val me = TripMember("me", "j1", "owner", Instant.EPOCH, name = "Thuận")
        val leg = TripStage("s1", "Tết", LocalDate.of(year + 1, 1, 2).toString(), 1)
        rule.setContent { LokapTheme { StageForm(TripAlbum(info, me, listOf(me), listOf(leg), emptyList(), emptyList(), emptyList()), leg, {}, {}) } }

        rule.onNode(hasText("Ngày") and hasClickAction()).performClick()

        rule.onNode(hasContentDescription(previousMonthLabel()) and hasClickAction()).assertIsEnabled()
    }
}
