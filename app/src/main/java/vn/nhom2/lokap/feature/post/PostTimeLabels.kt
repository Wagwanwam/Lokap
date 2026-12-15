package vn.nhom2.lokap.feature.post

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.nhom2.lokap.core.common.formatTimeAgo

private val CAPTURE_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/**
 * Mốc thời gian trên thẻ bài: [posted] (dòng tác giả) là lúc đăng; [capturedOn] chỉ có khi ảnh chụp
 * khác ngày đăng (ảnh cũ trong máy), để góc ảnh không lặp lại đúng chữ "8 giờ trước" của dòng tác giả.
 */
internal data class PostTimeLabels(val posted: String, val capturedOn: String?)

/** [createdAt] null (nguồn cũ không có) thì coi như đăng lúc chụp. Ngày so theo múi giờ [zone]. */
internal fun postTimeLabels(takenAt: Instant, createdAt: Instant?, now: Instant, zone: ZoneId): PostTimeLabels {
    // Bài thiếu takenAt được đọc thành mốc 0: không in "Chụp 01/01/1970"
    val hasTakenAt = takenAt.isAfter(Instant.EPOCH)
    val postedAt = createdAt ?: takenAt
    val takenDay = takenAt.atZone(zone).toLocalDate()
    val capturedOn = if (createdAt != null && hasTakenAt && takenDay != createdAt.atZone(zone).toLocalDate()) {
        "Chụp ${CAPTURE_DATE.format(takenDay)}"
    } else {
        null
    }
    return PostTimeLabels(posted = formatTimeAgo(postedAt, now), capturedOn = capturedOn)
}
