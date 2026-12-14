package vn.nhom2.lokap.feature.addfriend

import org.junit.Assert.assertEquals
import org.junit.Test

/** Cạnh khung quét QR theo cạnh ngắn của màn: 62%, kẹp 200–260dp (Compact) hoặc 200–320dp. */
class ScanFrameTest {

    @Test
    fun `máy 320dp kẹp lên 200dp`() {
        assertEquals(200f, scanFrameSizeDp(320f), 0f)
    }

    @Test
    fun `máy 448dp giữ 260dp như cũ`() {
        assertEquals(260f, scanFrameSizeDp(448f, maxDp = 260f), 0f)
    }

    @Test
    fun `màn rộng không trần Compact lấy 62 phần trăm`() {
        assertEquals(277.76f, scanFrameSizeDp(448f), 0.01f)
    }

    @Test
    fun `tablet 800dp kẹp xuống 320dp`() {
        assertEquals(320f, scanFrameSizeDp(800f), 0f)
    }
}
