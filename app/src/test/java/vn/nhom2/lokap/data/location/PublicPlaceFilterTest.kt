package vn.nhom2.lokap.data.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mức "Địa điểm" chỉ nhận chỗ công khai: bỏ số nhà, giữ địa danh không có mã POI (dữ liệu VietMap thật 14/12). */
class PublicPlaceFilterTest {
    @Test
    fun `bo dia chi so nha, kiet, hem`() {
        assertTrue(isPrivateAddress("12 Đường Bạch Đằng", emptyList()))
        assertTrue(isPrivateAddress("K12/3 Lê Duẩn", emptyList()))
        assertTrue(isPrivateAddress("Kiệt 45 Trần Phú", emptyList()))
        assertTrue(isPrivateAddress("hẻm 7A Nguyễn Trãi", emptyList()))
        assertTrue(isPrivateAddress("Số 3 Phan Châu Trinh", emptyList()))
    }

    @Test
    fun `giu dia danh, ten duong va POI`() {
        assertFalse(isPrivateAddress("Cầu Rồng", emptyList()))
        assertFalse(isPrivateAddress("Đường Bạch Đằng", emptyList()))
        assertFalse(isPrivateAddress("Công viên 29/3", emptyList()))
        // Quán có mã loại POI: tên bắt đầu bằng số vẫn là chỗ công khai
        assertFalse(isPrivateAddress("3T Coffee", listOf("2001")))
        assertFalse(isPrivateAddress("43 Factory Coffee", listOf("2001")))
    }
}
