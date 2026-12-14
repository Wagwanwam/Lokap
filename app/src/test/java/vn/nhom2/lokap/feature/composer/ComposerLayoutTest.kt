package vn.nhom2.lokap.feature.composer

import org.junit.Assert.assertEquals
import org.junit.Test

/** Cạnh ảnh của màn Soạn bài theo bề ngang và chiều cao đo trước bàn phím. */
class ComposerLayoutTest {

    @Test
    fun `màn thấp 320x480 thì ảnh kẹp tối thiểu 160dp`() {
        assertEquals(160f, composerPhotoSide(320f, 480f), 0.001f)
    }

    @Test
    fun `máy 320x568 thì ảnh theo chiều cao còn lại`() {
        assertEquals(248f, composerPhotoSide(320f, 568f), 0.001f)
    }

    @Test
    fun `điện thoại 411x891 thì ảnh theo bề ngang trừ lề`() {
        assertEquals(379f, composerPhotoSide(411f, 891f), 0.001f)
    }

    @Test
    fun `tablet 1280x800 thì ảnh không quá 480dp`() {
        assertEquals(480f, composerPhotoSide(1280f, 800f), 0.001f)
    }

    @Test
    fun `máy hẹp 200x1000 thì ảnh theo bề ngang trừ lề`() {
        assertEquals(168f, composerPhotoSide(200f, 1000f), 0.001f)
    }
}
