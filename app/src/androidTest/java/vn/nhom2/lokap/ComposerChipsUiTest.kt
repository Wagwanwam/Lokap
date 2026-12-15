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

/** Chỉ bài công khai có hẹn giờ. Chỉ ảnh chụp từ đoạn chat có người nhận riêng. */
@RunWith(AndroidJUnit4::class)
class ComposerChipsUiTest {
    @get:Rule val rule = createComposeRule()

    private val state = mutableStateOf(ComposerUiState(friendCount = 1))

    private fun reduce(s: ComposerUiState, a: ComposerAction): ComposerUiState = when (a) {
        is ComposerAction.OnSelectAudience -> s.copy(audience = a.audience)
        is ComposerAction.OnSelectPublishDelay -> s.copy(publishDelay = a.delay)
        else -> s
    }

    private fun show() = rule.setContent {
        LokapTheme { ComposerScreen(state = state.value, onAction = { state.value = reduce(state.value, it) }) }
    }

    @Test
    fun delayChipOnlyForPublic() {
        show()
        rule.onNodeWithText("Bạn bè (1)").assertIsDisplayed()
        rule.onNodeWithText("Gửi riêng").assertDoesNotExist()
        rule.onNodeWithContentDescription("Hẹn giờ").assertDoesNotExist()
        rule.onNodeWithText("Công khai").performClick()
        rule.onNodeWithText("Gửi riêng").assertDoesNotExist()
        rule.onNodeWithContentDescription("Hẹn giờ").assertIsDisplayed().performClick()
        rule.onNodeWithText("3 ngày").performClick()
        rule.onNodeWithText("Công khai sau 3 ngày").assertIsDisplayed()
        rule.onNodeWithContentDescription("Hẹn giờ").assertTextContains("3 ngày")
    }

    @Test
    fun chatPhotoHasOnlyItsOriginalRecipient() {
        state.value = ComposerUiState(audience = Audience.DIRECT, directRecipient = DirectRecipient("u_binh", "Bình"))
        show()
        rule.onNodeWithText("Riêng: Bình").assertIsDisplayed()
        rule.onNodeWithText("Bạn bè").assertDoesNotExist()
        rule.onNodeWithText("Công khai").assertDoesNotExist()
        rule.onNodeWithText("Gửi riêng").assertDoesNotExist()
        rule.onNodeWithContentDescription("Bỏ gửi riêng").assertDoesNotExist()
        rule.onNodeWithContentDescription("Hẹn giờ").assertDoesNotExist()
    }

    /** LK-26: tên dài không bị cắt và có username để phân biệt người trùng phần đầu tên. */
    @Test
    fun chatPhotoShowsFullRecipientNameAndUsername() {
        state.value = ComposerUiState(
            audience = Audience.DIRECT,
            directRecipient = DirectRecipient("u_khoi", "Nguyễn Hoàng Khôi Nguyên"),
            directRecipientUsername = "khoinguyen2026"
        )
        show()
        rule.onNodeWithText("Riêng: Nguyễn Hoàng Khôi Nguyên").assertIsDisplayed()
        rule.onNodeWithText("@khoinguyen2026").assertIsDisplayed()
    }
}
