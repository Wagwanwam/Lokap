package vn.nhom2.lokap.collab

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.R
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.feature.trip.CoverImage
import vn.nhom2.lokap.domain.collab.TripHome
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.feature.trip.TripList
import vn.nhom2.lokap.feature.trip.tripDates

/** 15/12: danh sách Album chung có nút tạo, thẻ album có tên, khoảng ngày và trạng thái. */
@RunWith(AndroidJUnit4::class)
class TripListUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun logoFollowsCoverChanges() {
        val url = mutableStateOf<String?>(null)
        rule.setContent { LokapTheme { CoverImage(url.value, Modifier.size(160.dp, 90.dp), thumbnail = true) } }
        rule.onNodeWithContentDescription("Lokap Logo").assertIsDisplayed()
        rule.runOnIdle { url.value = "android.resource://vn.nhom2.lokap/${R.drawable.ic_widget_camera}" }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithContentDescription("Lokap Logo").fetchSemanticsNodes().isEmpty()
        }
        rule.onNodeWithContentDescription("Ảnh chuyến đi").assertIsDisplayed()
        rule.runOnIdle { url.value = "" }
        rule.onNodeWithContentDescription("Ảnh chuyến đi").assertDoesNotExist()
        rule.onNodeWithContentDescription("Lokap Logo").assertIsDisplayed()
    }

    @Test
    fun albumCardShowsCoverTitleDatesStatus() {
        val today = LocalDate.now()
        val trip = TripInfo("a", "Đà Lạt", today.plusDays(1).toString(), today.plusDays(3).toString(),
            ZoneId.systemDefault().id)
        rule.setContent { LokapTheme { TripList(TripHome(albums = listOf(trip)), false, {}, {}, {}) } }

        rule.onNodeWithContentDescription("Lokap Logo", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Đà Lạt").assertIsDisplayed()
        rule.onNodeWithText(tripDates(trip.start, trip.end)).assertIsDisplayed()
        rule.onNodeWithText("Sắp tới").assertIsDisplayed()
        rule.onNodeWithContentDescription("Tạo album").assertIsDisplayed()
    }

    /** Thông báo lỗi dài phải đọc được hết, không bị cắt "…" ở bề rộng 370dp. */
    @Test
    fun noticeIsNotCut() {
        val notice = "Không có quyền hoặc lời mời không còn hiệu lực"
        rule.setContent {
            LokapTheme { Box(Modifier.width(370.dp)) { TripList(TripHome(notices = listOf(notice)), false, {}, {}, {}) } }
        }
        rule.onNodeWithText(notice, useUnmergedTree = true).assertTextNotCut()
    }
}
