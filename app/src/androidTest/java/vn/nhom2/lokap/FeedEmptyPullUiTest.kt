package vn.nhom2.lokap

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.feature.feed.FeedAction
import vn.nhom2.lokap.feature.feed.FeedScreen
import vn.nhom2.lokap.feature.feed.FeedTab
import vn.nhom2.lokap.feature.feed.FeedUiState

/**
 * Tab Bạn bè chưa có bài vẫn kéo để làm mới được (15/12: khối trống không cuộn nên PullToRefreshBox không nhận cử chỉ,
 * người chưa có bài trong feed không thấy ảnh mới của bạn tới khi tắt app). Chạy trên điện thoại.
 */
@RunWith(AndroidJUnit4::class)
class FeedEmptyPullUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun emptyFriendsFeedPullsToRefresh() {
        val actions = mutableListOf<FeedAction>()
        rule.setContent {
            LokapTheme { FeedScreen(state = FeedUiState(selectedTab = FeedTab.FRIENDS), onAction = { actions += it }) }
        }
        rule.onNodeWithText("Chưa có bài").assertIsDisplayed()

        rule.onRoot().performTouchInput { swipeDown(startY = centerY, endY = bottom, durationMillis = 600) }
        rule.waitForIdle()

        assertTrue("Kéo xuống ở tab Bạn bè trống phải làm mới, đã nhận: $actions", FeedAction.OnRefresh in actions)
    }
}
