package vn.nhom2.lokap.core.designsystem.adaptive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lớp cỡ cửa sổ, cờ bố cục và cách chia cột lưới ảnh. */
class WindowClassTest {

    // ---------- Lớp bề rộng, chiều cao ----------

    @Test
    fun `widthClassOf chia ngưỡng 600 và 840dp`() {
        mapOf(
            599f to WidthClass.COMPACT,
            600f to WidthClass.MEDIUM,
            839f to WidthClass.MEDIUM,
            840f to WidthClass.EXPANDED
        ).forEach { (dp, expected) ->
            assertEquals("Bề rộng ${dp}dp phải là $expected", expected, widthClassOf(dp))
        }
    }

    @Test
    fun `heightClassOf chia ngưỡng 480 và 900dp`() {
        mapOf(
            479f to HeightClass.COMPACT,
            480f to HeightClass.MEDIUM,
            899f to HeightClass.MEDIUM,
            900f to HeightClass.EXPANDED
        ).forEach { (dp, expected) ->
            assertEquals("Chiều cao ${dp}dp phải là $expected", expected, heightClassOf(dp))
        }
    }

    // ---------- Cờ bố cục ----------

    @Test
    fun `useRail khi không Compact hoặc màn thấp`() {
        listOf(
            Triple(448f, 997f, false),
            Triple(320f, 568f, false),
            Triple(600f, 997f, true),
            Triple(997f, 448f, true),
            Triple(568f, 320f, true),
            Triple(896f, 1995f, true)
        ).forEach { (w, h, expected) ->
            val wc = WindowClass(w, h)
            assertEquals("Cửa sổ ${w}×${h}dp: useRail phải là $expected", expected, wc.useRail)
        }
    }

    @Test
    fun `isNarrow dưới 360dp`() {
        assertTrue("Bề rộng 359dp phải là máy hẹp", WindowClass(359f, 640f).isNarrow)
        assertFalse("Bề rộng 360dp không phải máy hẹp", WindowClass(360f, 640f).isNarrow)
    }

    @Test
    fun `isLargeFontScale từ 1_3 lần`() {
        assertFalse("Chữ 1.29 không phải chữ lớn", isLargeFontScale(1.29f))
        assertTrue("Chữ 1.3 phải là chữ lớn", isLargeFontScale(1.3f))
    }

    // ---------- Lưới ảnh ----------

    @Test
    fun `photoGridColumns mỗi ô từ 122dp, kẹp 3 đến 6 cột`() {
        mapOf(
            296f to 3,
            448f to 3,
            480f to 3,
            487f to 3,
            488f to 4,
            520f to 4,
            731f to 5,
            732f to 6,
            1200f to 6
        ).forEach { (dp, expected) ->
            assertEquals("Lưới rộng ${dp}dp phải có $expected cột", expected, photoGridColumns(dp))
        }
    }

    @Test
    fun `photoGridCellSizes không âm khi lưới rộng 0`() {
        val sizes = photoGridCellSizes(availablePx = 0, spacingPx = 8, columns = 3)
        assertEquals("Phải đủ 3 ô, nhận $sizes", 3, sizes.size)
        assertTrue("Không ô nào được âm, nhận $sizes", sizes.all { it >= 0 })
    }

    @Test
    fun `photoGridCellSizes chia đều phần còn lại sau khoảng cách`() {
        val sizes = photoGridCellSizes(availablePx = 100, spacingPx = 2, columns = 3)
        assertEquals("Tổng bề rộng ô phải là 96px, nhận $sizes", 96, sizes.sum())
        assertTrue("Các ô lệch nhau tối đa 1px, nhận $sizes", sizes.max() - sizes.min() <= 1)
    }

    @Test
    fun `photoGridCellSizes cộng phần dư cho các ô đầu`() {
        val sizes = photoGridCellSizes(availablePx = 101, spacingPx = 0, columns = 3)
        assertEquals("101px chia 3 cột phải là [34, 34, 33], nhận $sizes", listOf(34, 34, 33), sizes)
    }
}
