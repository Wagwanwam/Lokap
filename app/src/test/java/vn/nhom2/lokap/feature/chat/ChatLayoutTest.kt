package vn.nhom2.lokap.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** Bề rộng tối đa của bong bóng chat theo bề ngang khung. */
class ChatLayoutTest {

    @Test
    fun `bubbleMaxWidthDp lấy 78 phần trăm khi khung hẹp`() {
        // Máy 320dp trừ đệm 12dp hai bên còn 296dp
        assertEquals(230.88f, bubbleMaxWidthDp(296f), 0.01f)
    }

    @Test
    fun `bubbleMaxWidthDp không vượt 420dp khi khung rộng`() {
        assertEquals(420f, bubbleMaxWidthDp(800f), 0f)
    }

    @Test
    fun `bubbleMaxWidthDp giữ trần 300dp như cũ ở máy thường`() {
        // Máy 448dp trừ đệm 12dp hai bên còn 424dp
        assertEquals(300f, bubbleMaxWidthDp(424f), 0f)
    }

    @Test
    fun `attachedPostMaxSideDp 220dp ở máy thường và 260dp khi khung rộng`() {
        assertEquals(220f, attachedPostMaxSideDp(424f), 0f)
        assertEquals(260f, attachedPostMaxSideDp(800f), 0f)
    }
}
