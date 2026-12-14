package vn.nhom2.lokap.data.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hết 10 giây chưa có vị trí mới thì chỉ dùng vị trí đã biết nếu nó còn mới (≤ 10 phút). */
class LastLocationAgeTest {
    @Test fun `vi tri vua biet van dung duoc`() {
        assertTrue(FusedLocationRepository.isFreshFix(0))
        assertTrue(FusedLocationRepository.isFreshFix(9 * 60_000L))
        assertTrue(FusedLocationRepository.isFreshFix(FusedLocationRepository.MAX_LAST_LOCATION_AGE_MS))
    }

    @Test fun `vi tri cu hon 10 phut hoac dong ho lech thi bo qua`() {
        assertFalse(FusedLocationRepository.isFreshFix(FusedLocationRepository.MAX_LAST_LOCATION_AGE_MS + 1))
        assertFalse(FusedLocationRepository.isFreshFix(5 * 60 * 60_000L))
        assertFalse(FusedLocationRepository.isFreshFix(-1))
    }
}
