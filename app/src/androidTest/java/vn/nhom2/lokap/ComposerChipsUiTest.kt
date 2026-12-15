package vn.nhom2.lokap

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.feature.composer.ComposerAction
import vn.nhom2.lokap.feature.composer.ComposerScreen
import vn.nhom2.lokap.feature.composer.ComposerUiState
import vn.nhom2.lokap.feature.composer.DirectRecipient

/** Mục 14: chip Hẹn giờ chỉ khi Công khai; chip Gửi riêng mở danh sách bạn. Chạy trên điện thoại. */
@RunWith(AndroidJUnit4::class)
class ComposerChipsUiTest {
    @get:Rule val rule = createComposeRule()

    private val state = mutableStateOf(
        ComposerUiState(friendOptions = listOf(DirectRecipient("u_binh", "Bình")))
    )

    private fun reduce(s: ComposerUiState, a: ComposerAction): ComposerUiState = when (a) {
        is ComposerAction.OnSelectAudience -> s.copy(audience = a.audience)
        is ComposerAction.OnSelectPublishDelay -> s.copy(publishDelay = a.delay)
        is ComposerAction.OnSelectDirectRecipient ->
            s.copy(directRecipient = a.recipient, audience = if (a.recipient != null) Audience.DIRECT else Audience.FRIENDS)
        else -> s
    }

    private fun show() = rule.setContent {
        LokapTheme { ComposerScreen(state = state.value, onAction = { state.value = reduce(state.value, it) }) }
    }

    @Test
    fun delayChipOnlyForPublic() {
        show()
        rule.onNodeWithText("Bạn bè (1)").assertIsDisplayed()
        rule.onNodeWithContentDescription("Hẹn giờ").assertDoesNotExist()
        rule.onNodeWithText("Công khai").performClick()
        rule.onNodeWithContentDescription("Hẹn giờ").assertIsDisplayed().performClick()
        rule.onNodeWithText("3 ngày").performClick()
        rule.onNodeWithText("Công khai sau 3 ngày").assertIsDisplayed()
        rule.onNodeWithContentDescription("Hẹn giờ").assertTextContains("3 ngày")
    }

    @Test
    fun directChipOpensFriendList() {
        show()
        rule.onNodeWithText("Gửi riêng").performClick()
        rule.onNodeWithText("Bình").assertIsDisplayed().performClick()
        rule.onNodeWithText("Riêng: Bình").assertIsDisplayed()
    }
}
