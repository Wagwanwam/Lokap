package vn.nhom2.lokap.collab

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripDates
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.feature.trip.Members
import vn.nhom2.lokap.feature.trip.TripUi

/** 15/12: màn Thành viên, dòng vai trò + ngày vào hiện đủ ngày cạnh nút "Rời nhóm" ở bề rộng 370dp. */
@RunWith(AndroidJUnit4::class)
class TripMembersUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun joinDateIsNotCutBesideLeaveButton() {
        val today = LocalDate.now()
        val owner = TripMember("o", "j0", "owner", Instant.parse("2026-12-15T13:00:00Z"), name = "wiwksk")
        val me = TripMember("me", "j1", "contributor", Instant.parse("2026-12-15T14:07:22Z"), name = "Nguyễn Duy Thuận")
        val group = TripAlbum(TripInfo("t", "Album hai may 1", today.toString(), today.plusDays(2).toString(),
            ZoneId.systemDefault().id), me, listOf(owner, me), emptyList(), emptyList())

        rule.setContent { LokapTheme { Box(Modifier.width(370.dp)) { Members(group, TripUi(), {}, {}) } } }

        rule.onNodeWithText("Người góp · vào ${TripDates.showDay(me.approved)}", useUnmergedTree = true)
            .assertTextNotCut()
        rule.onNodeWithContentDescription("Rời nhóm").assertHasClickAction()
    }
}
