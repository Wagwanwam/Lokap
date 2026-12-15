package vn.nhom2.lokap.domain.model

import java.time.Duration
import java.time.Instant
import kotlin.math.pow

/**
 * Người xem tab Khám phá, dùng để chấm điểm "gần" (mục 13). Lấy từ bộ lọc tỉnh hoặc tỉnh quê trong hồ sơ
 * riêng, không bao giờ từ GPS.
 */
data class ExploreViewer(val provinceCode: String?, val wardCode: String?)

/** Độ tuổi bài càng lớn thì điểm càng giảm theo (h + 2)^GRAVITY. */
private const val EXPLORE_GRAVITY = 1.5

/**
 * Điểm Khám phá = W_gần · W_địa danh · (c + 1) / (h + 2)^1.5, chấm trên máy (không có Cloud Functions).
 * - c: tổng cảm xúc; h: số giờ từ lúc bài hiện công khai tới [now], chặn dưới 0 (bài hẹn giờ không vọt lên).
 * - W_gần: 3 cùng phường, 2 cùng tỉnh, 1 khác tỉnh; W_địa danh: 1.5 khi bài gắn địa danh.
 */
fun exploreScore(post: Post, viewer: ExploreViewer, now: Instant): Double {
    val shownAt = post.publicVisibleAt ?: post.takenAt
    val hours = (Duration.between(shownAt, now).toMillis() / 3_600_000.0).coerceAtLeast(0.0)
    val location = post.location
    val near = when {
        viewer.wardCode != null && location.wardCode == viewer.wardCode -> 3.0
        viewer.provinceCode != null && location.provinceCode == viewer.provinceCode -> 2.0
        else -> 1.0
    }
    val landmark = if (location.landmarkId != null) 1.5 else 1.0
    return near * landmark * (post.reactionTotal + 1) / (hours + 2).pow(EXPLORE_GRAVITY)
}

/**
 * Xếp bài Khám phá theo [exploreScore] tính tại [snapshotAt] (mốc làm mới, không đổi khi cuộn).
 * - [keepOrder]: id các bài đang hiện theo đúng thứ tự cũ; giữ nguyên chúng ở đầu, bài mới (trang cũ hơn vừa
 *   tải) nối sau. Nhờ vậy cảm xúc mới hay trang mới không làm nhảy các bài người dùng đã lướt qua.
 * - Mỗi trang [pageSize] bài có tối đa [perAuthorPerPage] bài của một người; bài thừa dời sang trang sau.
 *   Hết bài của người khác thì cho vượt giới hạn, không bỏ bài nào.
 */
fun rankExplore(
    posts: List<Post>,
    viewer: ExploreViewer,
    snapshotAt: Instant,
    perAuthorPerPage: Int = 2,
    pageSize: Int = 20,
    keepOrder: List<String> = emptyList()
): List<Post> {
    val byId = posts.associateBy { it.id }
    val kept = keepOrder.mapNotNull { byId[it] }.distinctBy { it.id }
    val keptIds = kept.mapTo(HashSet()) { it.id }
    val pending = posts
        .filter { it.id !in keptIds }
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<Post> { exploreScore(it, viewer, snapshotAt) }
                .thenByDescending { it.publicVisibleAt ?: it.takenAt }
                .thenBy { it.id }
        )
        .toMutableList()
    val result = kept.toMutableList()
    while (pending.isNotEmpty()) {
        val pageStart = result.size / pageSize * pageSize
        val onPage = result.subList(pageStart, result.size).groupingBy { it.author.id }.eachCount()
        val index = pending.indexOfFirst { (onPage[it.author.id] ?: 0) < perAuthorPerPage }.coerceAtLeast(0)
        result += pending.removeAt(index)
    }
    return result
}
