package vn.nhom2.lokap.feature

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.hasRegionAlbum
import vn.nhom2.lokap.feature.post.commentMenuLabel
import vn.nhom2.lokap.feature.post.postTimeLabels

/** Kiểm thử 1.0.3 (16/12): bảng tin, thẻ bài, bình luận (LK-13, LK-15, LK-44). */
class KiemThu103FeedTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-12-16T10:00:00Z")

    private fun location(
        level: LocationLevel,
        provinceCode: String? = null,
        wardCode: String? = null
    ) = PostLocation(
        level = level,
        provinceCode = provinceCode,
        provinceName = provinceCode?.let { "Tỉnh $it" },
        wardCode = wardCode,
        wardName = wardCode?.let { "Phường $it" },
        placeName = null,
        landmarkId = null,
        lat = null,
        lng = null
    )

    // LK-13: thẻ bài không lặp "8 giờ trước" ở dòng tác giả và góc ảnh

    @Test
    fun `LK-13 chụp và đăng cùng ngày thì chỉ có một mốc thời gian`() {
        val at = now.minusSeconds(8 * 3_600)
        val labels = postTimeLabels(takenAt = at, createdAt = at, now = now, zone = zone)
        assertEquals("8 giờ trước", labels.posted)
        assertNull(labels.capturedOn)
    }

    @Test
    fun `LK-13 ảnh cũ chụp khác ngày đăng thì góc ảnh ghi ngày chụp, dòng tác giả ghi lúc đăng`() {
        val labels = postTimeLabels(
            takenAt = Instant.parse("2026-12-10T03:00:00Z"),
            createdAt = now.minusSeconds(2 * 3_600),
            now = now,
            zone = zone
        )
        assertEquals("2 giờ trước", labels.posted)
        assertEquals("Chụp 10/12/2026", labels.capturedOn)
        assertFalse(labels.capturedOn == labels.posted)
    }

    @Test
    fun `LK-13 so ngày theo múi giờ của máy, không theo UTC`() {
        // 01:00 và 08:00 ngày 16/12 giờ Việt Nam (UTC thì là hai ngày khác nhau)
        val labels = postTimeLabels(
            takenAt = Instant.parse("2026-12-15T18:00:00Z"),
            createdAt = Instant.parse("2026-12-16T01:00:00Z"),
            now = now,
            zone = zone
        )
        assertNull(labels.capturedOn)
    }

    @Test
    fun `LK-13 nguồn không có lúc đăng thì dùng lúc chụp, không thêm nhãn góc`() {
        val labels = postTimeLabels(takenAt = now.minusSeconds(3 * 86_400), createdAt = null, now = now, zone = zone)
        assertEquals("3 ngày trước", labels.posted)
        assertNull(labels.capturedOn)
    }

    @Test
    fun `LK-13 bài thiếu takenAt không in ngày chụp 1970`() {
        val labels = postTimeLabels(
            takenAt = Instant.EPOCH,
            createdAt = now.minusSeconds(5 * 60),
            now = now,
            zone = zone
        )
        assertEquals("5 phút trước", labels.posted)
        assertNull(labels.capturedOn)
    }

    // LK-44: nhãn vị trí chỉ là nút khi có album để mở

    @Test
    fun `LK-44 mức Việt Nam không có album nên nhãn không bấm được`() {
        assertFalse(location(LocationLevel.COUNTRY).hasRegionAlbum)
        // Mức tỉnh nhưng thiếu mã cũng không có đích
        assertFalse(location(LocationLevel.PROVINCE).hasRegionAlbum)
        assertFalse(location(LocationLevel.WARD).hasRegionAlbum)
    }

    @Test
    fun `LK-44 nhãn có album vẫn mở được`() {
        assertTrue(location(LocationLevel.PROVINCE, provinceCode = "48").hasRegionAlbum)
        assertTrue(location(LocationLevel.WARD, provinceCode = "48", wardCode = "20194").hasRegionAlbum)
        // Địa điểm chỉ có mã tỉnh: mở album tỉnh
        assertTrue(location(LocationLevel.PLACE, provinceCode = "48").hasRegionAlbum)
    }

    // LK-15: bong bóng bình luận chỉ bấm được khi có quyền sửa/xoá

    @Test
    fun `LK-15 bình luận người khác không có quyền xoá thì không có hành động chạm`() {
        assertNull(commentMenuLabel(isMine = false, canDelete = false))
    }

    @Test
    fun `LK-15 bình luận có quyền thì giữ hành động với nhãn đúng`() {
        assertEquals("Sửa hoặc xoá bình luận", commentMenuLabel(isMine = true, canDelete = true))
        // Tác giả bài xoá được bình luận của người khác
        assertEquals("Xoá bình luận", commentMenuLabel(isMine = false, canDelete = true))
    }
}
