package vn.nhom2.lokap.core.designsystem.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Co giãn giao diện theo tỉ lệ trên điện thoại: máy rộng hơn máy chuẩn thì phóng to, không bao giờ thu nhỏ. */
class UiScaleTest {

    @Test
    fun `máy chuẩn Honor 369dp không đổi`() {
        // Honor AMM-AN00: 1200 px, 520 dpi
        assertEquals(1f, uiScaleFactor(369), 0f)
        assertNull(scaledScreen(densityDpi = 520, widthDp = 369, heightDp = 819, smallestWidthDp = 369))
    }

    @Test
    fun `máy hẹp hơn máy chuẩn không bị thu nhỏ`() {
        listOf(320, 360, 368).forEach { sw ->
            assertEquals("sw ${sw}dp", 1f, uiScaleFactor(sw), 0f)
            assertNull("sw ${sw}dp", scaledScreen(480, sw, 800, sw))
        }
    }

    @Test
    fun `máy ảo Pixel 10 Pro 427dp phóng về gần bề rộng máy chuẩn`() {
        // 1280 px, 480 dpi → 426dp
        val s = scaledScreen(densityDpi = 480, widthDp = 426, heightDp = 952, smallestWidthDp = 426)
        assertNotNull(s)
        s!!
        assertEquals(553, s.densityDpi)
        assertEquals(369, s.widthDp)
        assertEquals(826, s.heightDp)
        assertEquals(369, s.smallestWidthDp)
    }

    @Test
    fun `máy rất rộng chỉ phóng tối đa 1,2 lần`() {
        // Pixel 10 Pro XL: 1344 px, 480 dpi → 448dp
        assertEquals(UiMaxScale, uiScaleFactor(448), 0f)
        val s = scaledScreen(densityDpi = 480, widthDp = 448, heightDp = 997, smallestWidthDp = 448)!!
        assertEquals(576, s.densityDpi)
        assertEquals(373, s.widthDp)
        assertEquals(373, s.smallestWidthDp)
    }

    @Test
    fun `máy tính bảng và màn gập mở không phóng`() {
        listOf(600, 800, 1280).forEach { sw ->
            assertEquals("sw ${sw}dp", 1f, uiScaleFactor(sw), 0f)
            assertNull("sw ${sw}dp", scaledScreen(320, sw * 2, sw, sw))
        }
    }

    @Test
    fun `điện thoại xoay ngang phóng theo cạnh ngắn, vẫn là màn thấp`() {
        val s = scaledScreen(densityDpi = 480, widthDp = 952, heightDp = 426, smallestWidthDp = 426)!!
        assertEquals(553, s.densityDpi)
        assertEquals(369, s.heightDp)
        assertTrue("Xoay ngang vẫn phải là màn thấp", WindowClass(s.widthDp.toFloat(), s.heightDp.toFloat()).isShort)
    }

    @Test
    fun `cấu hình chưa xác định thì không phóng`() {
        assertEquals(1f, uiScaleFactor(0), 0f)
        assertNull(scaledScreen(0, 426, 952, 426))
        assertNull(scaledScreen(480, 0, 952, 426))
        assertNull(scaledScreen(480, 426, 0, 426))
        assertNull(scaledScreen(480, 426, 952, 0))
    }

    @Test
    fun `hệ số luôn trong khoảng 1 đến 1,2`() {
        (1..700).forEach { sw ->
            val f = uiScaleFactor(sw)
            assertTrue("sw ${sw}dp → $f", f in 1f..UiMaxScale)
        }
    }
}
