package vn.nhom2.lokap.collab

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse

/**
 * 15/12: chữ hiện đủ, không bị cắt thành "…". Đo bằng TextLayoutResult của chính node Text (dùng useUnmergedTree).
 * Bọc nội dung trong Box rộng 370dp: app phóng mọi điện thoại về ~370dp (UiScale), nên đo ở đúng bề rộng đó.
 */
internal fun SemanticsNodeInteraction.assertTextNotCut() {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    val cut = layout.hasVisualOverflow || (0 until layout.lineCount).any { layout.isLineEllipsized(it) }
    assertFalse("Chữ bị cắt: ${layout.layoutInput.text}", cut)
}
