package vn.nhom2.lokap.domain

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.ExploreViewer
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.Reaction
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.model.exploreScore
import vn.nhom2.lokap.domain.model.rankExplore

/** Mục 13: điểm Khám phá = W_gần · W_địa danh · (c + 1) / (h + 2)^1.5, chấm trên máy. */
class ExploreRankingTest {

    private val now = Instant.parse("2026-12-14T12:00:00Z")
    private val viewer = ExploreViewer(provinceCode = "da-nang", wardCode = "dn-hai-chau")

    private fun user(id: String) = User(id = id, username = id, displayName = id.uppercase(), avatarUrl = null)

    private fun post(
        id: String,
        author: String = "a-$id",
        province: String = "ha-noi",
        ward: String? = null,
        landmarkId: String? = null,
        hoursAgo: Long = 3,
        reactions: Int = 0
    ) = Post(
        id = id,
        author = user(author),
        imageUrl = "https://res.cloudinary.com/demo/image/upload/lokap/posts/$author/$id.jpg",
        caption = null,
        audience = Audience.PUBLIC,
        location = PostLocation(
            level = if (ward != null) LocationLevel.WARD else LocationLevel.PROVINCE,
            provinceCode = province, provinceName = province, wardCode = ward, wardName = ward,
            placeName = null, landmarkId = landmarkId, lat = 16.0, lng = 108.0
        ),
        takenAt = now.minus(Duration.ofHours(hoursAgo)),
        publicVisibleAt = now.minus(Duration.ofHours(hoursAgo)),
        reactions = if (reactions == 0) emptyList() else listOf(Reaction(emoji = "❤️", count = reactions)),
        myReaction = null,
        sendState = PostSendState.SENT
    )

    @Test
    fun sameWardBeatsSameProvinceBeatsOther() {
        val ward = post("ward", province = "da-nang", ward = "dn-hai-chau")
        val province = post("province", province = "da-nang", ward = "dn-son-tra")
        val other = post("other", province = "ha-noi")
        val ranked = rankExplore(listOf(other, province, ward), viewer, now)
        assertEquals(listOf("ward", "province", "other"), ranked.map { it.id })
        assertEquals(3.0, exploreScore(ward, viewer, now) / exploreScore(other, viewer, now), 1e-9)
        assertEquals(2.0, exploreScore(province, viewer, now) / exploreScore(other, viewer, now), 1e-9)
    }

    @Test
    fun landmarkBoost() {
        val plain = post("plain")
        val landmark = post("landmark", landmarkId = "cau-rong")
        assertEquals(1.5, exploreScore(landmark, viewer, now) / exploreScore(plain, viewer, now), 1e-9)
    }

    @Test
    fun newerBeatsOlderWithSameReactions() {
        val newer = post("newer", hoursAgo = 1, reactions = 4)
        val older = post("older", hoursAgo = 20, reactions = 4)
        assertTrue(exploreScore(newer, viewer, now) > exploreScore(older, viewer, now))
        assertEquals(listOf("newer", "older"), rankExplore(listOf(older, newer), viewer, now).map { it.id })
    }

    @Test
    fun scheduledPostHoursClampedToZero() {
        // publicVisibleAt sau now 5 giờ: h = 0, điểm không vọt lên vì h âm
        val scheduled = post("scheduled").copy(publicVisibleAt = now.plus(Duration.ofHours(5)))
        val justNow = post("justNow", hoursAgo = 0)
        assertEquals(exploreScore(justNow, viewer, now), exploreScore(scheduled, viewer, now), 1e-9)
        assertEquals(1.0 / Math.pow(2.0, 1.5), exploreScore(scheduled, viewer, now), 1e-9)
    }

    @Test
    fun atMostTwoPerAuthorPerPage() {
        val star = (1..5).map { post("star$it", author = "star", province = "da-nang", ward = "dn-hai-chau", reactions = 100) }
        val others = (1..25).map { post("o$it", reactions = it) }
        val ranked = rankExplore(star + others, viewer, now, perAuthorPerPage = 2, pageSize = 20)
        assertEquals(30, ranked.size)
        assertEquals(2, ranked.take(20).count { it.author.id == "star" })
        // Bài thứ 3–5 của người đó không mất, chỉ dời sang trang sau
        assertEquals(5, ranked.count { it.author.id == "star" })
    }

    @Test
    fun stableAcrossPagesWithSnapshot() {
        val posts = (1..30).map { post("p$it", hoursAgo = it.toLong(), reactions = 30 - it) }
        val shown = rankExplore(posts, viewer, now)
        val firstPage = shown.take(20).map { it.id }
        // Bài ở trang 2 có thêm nhiều cảm xúc: xếp tự do thì nó nhảy lên trang 1
        val bumped = posts.map { if (it.id == "p28") it.copy(reactions = listOf(Reaction(emoji = "❤️", count = 999))) else it }
        assertTrue("p28" in rankExplore(bumped, viewer, now).take(20).map { it.id })
        // Giữ thứ tự đang hiện (cùng snapshotAt): trang 1 không đổi
        val again = rankExplore(bumped, viewer, now, keepOrder = shown.map { it.id })
        assertEquals(firstPage, again.take(20).map { it.id })
    }

    @Test
    fun olderPageAppendsAfterKeptOrder() {
        val page1 = (1..3).map { post("n$it", hoursAgo = it.toLong()) }
        val shown = rankExplore(page1, viewer, now).map { it.id }
        // Bài cũ hơn tải thêm, dù điểm cao, nối sau phần đang hiện
        val older = post("old-hot", hoursAgo = 30, reactions = 10_000)
        val again = rankExplore(page1 + older, viewer, now, keepOrder = shown)
        assertEquals(shown + "old-hot", again.map { it.id })
    }
}
