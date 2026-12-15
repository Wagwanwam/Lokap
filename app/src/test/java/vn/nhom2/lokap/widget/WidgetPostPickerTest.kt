package vn.nhom2.lokap.widget

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.User

/** Mục 1: widget chỉ hiện ảnh mới nhất đã gửi của người đang là bạn. */
class WidgetPostPickerTest {

    private val now = Instant.parse("2026-12-14T10:00:00Z")

    private fun post(
        id: String,
        author: String,
        hoursAgo: Long = 1,
        sendState: PostSendState = PostSendState.SENT,
        repostedBy: String? = null
    ) = Post(
        id = id,
        author = User(id = author, username = author, displayName = author.uppercase(), avatarUrl = null),
        imageUrl = "https://res.cloudinary.com/demo/image/upload/lokap/posts/$author/$id.jpg",
        caption = null,
        audience = Audience.FRIENDS,
        location = PostLocation(
            level = LocationLevel.COUNTRY, provinceCode = null, provinceName = null, wardCode = null,
            wardName = null, placeName = null, landmarkId = null, lat = null, lng = null
        ),
        takenAt = now.minus(Duration.ofHours(hoursAgo)),
        publicVisibleAt = null,
        reactions = emptyList(),
        myReaction = null,
        sendState = sendState,
        repostedBy = repostedBy?.let { User(id = it, username = it, displayName = it, avatarUrl = null) }
    )

    @Test
    fun picksNewestSentFriendPost() {
        val posts = listOf(post("old", "bob", hoursAgo = 5), post("new", "carol", hoursAgo = 1), post("mid", "bob", hoursAgo = 3))
        assertEquals("new", pickWidgetPost(posts, meId = "alice", friendIds = setOf("bob", "carol"))?.id)
    }

    @Test
    fun skipsOwnAndPendingPosts() {
        val posts = listOf(
            post("mine", "alice", hoursAgo = 0),
            post("pending", "bob", hoursAgo = 0, sendState = PostSendState.PENDING),
            post("failed", "bob", hoursAgo = 0, sendState = PostSendState.FAILED),
            post("sent", "bob", hoursAgo = 2)
        )
        assertEquals("sent", pickWidgetPost(posts, meId = "alice", friendIds = setOf("bob"))?.id)
    }

    @Test
    fun widgetSkipsNonFriendAuthors() {
        val posts = listOf(post("exFriend", "dave", hoursAgo = 0), post("friend", "bob", hoursAgo = 4))
        assertEquals("friend", pickWidgetPost(posts, meId = "alice", friendIds = setOf("bob"))?.id)
        assertNull(pickWidgetPost(listOf(post("exFriend", "dave")), meId = "alice", friendIds = setOf("bob")))
    }

    @Test
    fun skipsRepostedCopies() {
        // Tab Bạn bè có bản đăng lại ảnh người lạ; widget chỉ lấy ảnh gốc của bạn bè
        val posts = listOf(post("repost", "stranger", hoursAgo = 0, repostedBy = "bob"), post("own", "bob", hoursAgo = 2))
        assertEquals("own", pickWidgetPost(posts, meId = "alice", friendIds = setOf("bob"))?.id)
    }

    @Test
    fun nullWhenSignedOut() {
        assertNull(pickWidgetPost(listOf(post("p", "bob")), meId = null, friendIds = setOf("bob")))
    }
}
