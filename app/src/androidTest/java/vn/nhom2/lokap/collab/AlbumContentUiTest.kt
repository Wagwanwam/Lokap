package vn.nhom2.lokap.collab

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripDates
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.feature.trip.AlbumHeader

/** 15/12: đầu album có ảnh bìa, thẻ thông tin và ô thao tác; chỉ chủ album sửa album, chủ/chủ biên thêm chặng. */
@RunWith(AndroidJUnit4::class)
class AlbumContentUiTest {
    @get:Rule val rule = createComposeRule()

    private fun album(role: String): TripAlbum {
        val today = LocalDate.now()
        val me = TripMember("me", "j1", role, Instant.EPOCH, name = "Thuận")
        return TripAlbum(TripInfo("t", "Đà Lạt", today.toString(), today.plusDays(2).toString(), ZoneId.systemDefault().id),
            me, listOf(me), emptyList(), emptyList())
    }

    @Test
    fun ownerSeesAllActions() {
        rule.setContent { LokapTheme { AlbumHeader(album("owner"), {}, {}, {}, {}, {}) } }
        for (label in listOf("Góp ảnh", "Chụp", "Thành viên", "Thêm chặng")) rule.onNodeWithText(label).assertIsDisplayed()
        rule.onNodeWithContentDescription("Sửa album").assertIsDisplayed()
    }

    /** Khoảng ngày nằm cạnh nhãn vai trò: ở bề rộng 370dp phải hiện đủ ngày kết thúc (Honor từng cắt "17/1…"). */
    @Test
    fun dateRangeIsNotCutBesideRoleChip() {
        val group = album("contributor")
        rule.setContent { LokapTheme { Box(Modifier.width(370.dp)) { AlbumHeader(group, {}, {}, {}, {}, {}) } } }
        rule.onNodeWithText(TripDates.range(group.info.start, group.info.end), useUnmergedTree = true).assertTextNotCut()
    }

    @Test
    fun contributorCannotEditOrAddStage() {
        rule.setContent { LokapTheme { AlbumHeader(album("contributor"), {}, {}, {}, {}, {}) } }
        rule.onNodeWithText("Góp ảnh").assertIsDisplayed()
        rule.onNodeWithText("Thêm chặng").assertDoesNotExist()
        rule.onNodeWithContentDescription("Sửa album").assertDoesNotExist()
    }
}
