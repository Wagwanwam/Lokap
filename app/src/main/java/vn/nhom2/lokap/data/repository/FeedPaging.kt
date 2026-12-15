package vn.nhom2.lokap.data.repository

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Người xem của bài bạn bè / công khai = tác giả + những người ĐÃ là bạn lúc bấm Gửi.
 * Bài soạn lúc mất mạng có thể đồng bộ sau khi kết bạn mới: người đó không được nhận ảnh cũ
 * (cùng nguyên tắc "không chia sẻ ngược cho bạn mới" của FirestoreGraph). Mốc kết bạn null (dữ liệu cũ) coi là bạn cũ.
 */
internal fun viewersAtCompose(me: String, friendsSince: Map<String, Long?>, composedAt: Long): List<String> =
    listOf(me) + friendsSince.filter { (id, since) -> id != me && (since == null || since <= composedAt) }.keys

/**
 * Trang [limit] bài mới nhất của nhiều tác giả, mỗi tác giả một truy vấn (Rules chỉ chứng minh được quyền khi
 * truy vấn khoá theo từng tác giả). Trước đây mỗi người đọc đủ [limit] bài; giờ đọc [firstPage] bài rồi chỉ
 * đọc thêm (gấp đôi mỗi vòng) ở người mà bài cũ nhất đã đọc vẫn còn nằm trong trang. Kết quả giống hệt cách cũ.
 *
 * [fetch] trả bài của tác giả, mới nhất trước, sau bài [after] (null = từ đầu), tối đa [size] bài.
 */
internal suspend fun <T> newestAcross(
    authors: Collection<String>,
    limit: Int,
    firstPage: Int,
    time: (T) -> Long,
    fetch: suspend (author: String, after: T?, size: Int) -> List<T>
): List<T> {
    if (authors.isEmpty() || limit <= 0) return emptyList()
    val pages = authors.associateWith { mutableListOf<T>() }
    val done = HashSet<String>()

    suspend fun load(batch: Map<String, Int>) = coroutineScope {
        batch.map { (author, size) ->
            async { author to (size to fetch(author, pages.getValue(author).lastOrNull(), size)) }
        }.awaitAll().forEach { (author, result) ->
            val (size, docs) = result
            pages.getValue(author) += docs
            if (docs.size < size || pages.getValue(author).size >= limit) done += author
        }
    }

    load(authors.associateWith { minOf(firstPage, limit) })
    repeat(MAX_ROUNDS) {
        val merged = pages.values.flatten().sortedByDescending(time).take(limit)
        val boundary = if (merged.size >= limit) time(merged.last()) else Long.MIN_VALUE
        // Bài chưa đọc của tác giả này cũ hơn bài cuối đã đọc; chỉ cần đọc tiếp khi bài cuối còn trong trang.
        val more = pages.filter { (author, docs) ->
            author !in done && docs.isNotEmpty() && time(docs.last()) >= boundary
        }.mapValues { (_, docs) -> minOf(docs.size, limit - docs.size) }
        if (more.isEmpty()) return merged
        load(more)
    }
    return pages.values.flatten().sortedByDescending(time).take(limit)
}

private const val MAX_ROUNDS = 8

/**
 * Lề an toàn cho mốc `publicVisibleAt <= giờ máy - lề` của truy vấn Khám phá: Rules chỉ cho truy vấn khi mốc
 * không vượt giờ máy chủ. Bắt đầu từ lề nhỏ (bài vừa đăng hiện gần như ngay); đồng hồ máy chạy nhanh làm Rules
 * từ chối thì nới dần và nhớ mức đã nới trong phiên.
 */
internal class PublicCutoffMargin(private val steps: List<Duration> = listOf(10.seconds, 2.minutes, 30.minutes)) {
    @Volatile private var index = 0

    val current: Duration get() = steps[index]

    /** false khi đã ở mức lớn nhất. */
    fun widen(): Boolean {
        if (index >= steps.lastIndex) return false
        index++
        return true
    }
}
