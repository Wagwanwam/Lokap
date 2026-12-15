package vn.nhom2.lokap.core.common

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/**
 * Ngày trên chi tiết bài: chụp và đăng cùng ngày (theo múi giờ [zone]) thì một dòng ngày;
 * khác ngày thì hai dòng "Chụp …" và "Đăng …".
 */
fun postDateLines(takenAt: Instant, createdAt: Instant, zone: ZoneId): List<String> {
    val taken = takenAt.atZone(zone).toLocalDate()
    val created = createdAt.atZone(zone).toLocalDate()
    return if (taken == created) {
        listOf(DATE.format(taken))
    } else {
        listOf("Chụp ${DATE.format(taken)}", "Đăng ${DATE.format(created)}")
    }
}
