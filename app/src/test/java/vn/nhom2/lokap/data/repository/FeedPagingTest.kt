package vn.nhom2.lokap.data.repository

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm thử 14/12: mục 4 (bạn mới trước lúc đồng bộ), mục 8 (lùi 2 phút), mục 10 (số lượt đọc feed). */
class FeedPagingTest {

    private data class Doc(val author: String, val at: Long)

    /** Mỗi tác giả có bài tại các mốc cho sẵn; đếm số bài đã đọc như Firestore tính tiền. */
    private class FakeServer(val posts: Map<String, List<Long>>) {
        var reads = 0
        fun fetch(author: String, after: Doc?, size: Int): List<Doc> {
            val sorted = posts.getValue(author).sortedDescending().map { Doc(author, it) }
            val from = if (after == null) 0 else sorted.indexOfFirst { it.at < after.at }.let { if (it < 0) sorted.size else it }
            return sorted.drop(from).take(size).also { reads += maxOf(1, it.size) }
        }

        /** Cách cũ: mỗi tác giả đọc đủ limit bài. */
        fun oldWay(limit: Int): List<Doc> {
            val all = posts.keys.flatMap { fetch(it, null, limit) }
            return all.sortedByDescending { it.at }.take(limit)
        }
    }

    private fun newest(server: FakeServer, limit: Int = 50, firstPage: Int = 10) = runBlocking {
        newestAcross<Doc>(server.posts.keys, limit, firstPage, { it.at }) { a, after, size -> server.fetch(a, after, size) }
    }

    @Test fun `ket qua giong het cach doc du 50 bai moi nguoi`() {
        val cases = listOf(
            // Một người đăng dồn dập, người khác ít bài
            mapOf("a" to (1L..120L).toList(), "b" to listOf(5L, 60L), "c" to emptyList()),
            // Đều nhau
            (1..20).associate { i -> "u$i" to (0 until 15).map { (it * 20 + i).toLong() } },
            // Tổng ít hơn 50 bài
            mapOf("a" to listOf(3L, 2L), "b" to listOf(10L)),
            // Mốc trùng nhau ở biên trang
            (1..8).associate { i -> "t$i" to List(12) { 100L - it } }
        )
        for (posts in cases) {
            val expected = FakeServer(posts).oldWay(50).map { it.at }
            val actual = newest(FakeServer(posts)).map { it.at }
            assertEquals(expected, actual)
        }
    }

    @Test fun `nhieu ban moi nguoi vai bai thi doc it hon han`() {
        val posts = (1..40).associate { i -> "u$i" to (0 until 60).map { (it * 40 + i).toLong() } }
        val old = FakeServer(posts).also { it.oldWay(50) }.reads
        val server = FakeServer(posts)
        newest(server)
        assertEquals(2000, old)
        assertTrue("đọc ${server.reads} bài", server.reads <= 450)
    }

    @Test fun `ban ket sau luc bam gui khong nam trong nguoi xem`() {
        val composedAt = 1_000L
        val viewers = viewersAtCompose(
            me = "me",
            friendsSince = mapOf("old" to 500L, "legacy" to null, "new" to 1_500L, "same" to 1_000L),
            composedAt = composedAt
        )
        assertEquals(listOf("me", "old", "legacy", "same"), viewers)
    }

    @Test fun `le cat khoi diem nho roi noi dan khi rules tu choi`() {
        val margin = PublicCutoffMargin()
        assertEquals(10.seconds, margin.current)
        assertTrue(margin.widen())
        assertEquals(2.minutes, margin.current)
        assertTrue(margin.widen())
        assertEquals(30.minutes, margin.current)
        assertFalse(margin.widen())
        assertEquals(30.minutes, margin.current)
    }
}
