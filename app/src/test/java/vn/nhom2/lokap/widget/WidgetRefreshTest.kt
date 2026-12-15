package vn.nhom2.lokap.widget

import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.SocialGraph

/** Widget không được giữ ảnh của người mà tài khoản này không còn quyền xem. */
class WidgetRefreshTest {

    private fun user(id: String) = User(id = id, username = id, displayName = id, avatarUrl = null)

    private fun post(id: String, author: String, at: Long) = Post(
        id = id, author = user(author), imageUrl = "https://example.test/$id.jpg", caption = null,
        audience = Audience.FRIENDS,
        location = PostLocation(
            level = LocationLevel.COUNTRY, provinceCode = null, provinceName = null, wardCode = null,
            wardName = null, placeName = null, landmarkId = null, lat = null, lng = null
        ),
        takenAt = Instant.ofEpochSecond(at), publicVisibleAt = null, reactions = emptyList(),
        myReaction = null, sendState = PostSendState.SENT
    )

    private class FakeSurface(
        var photo: ShownPhoto?,
        private val loads: Boolean = true,
        private val whileLoading: () -> Unit = {}
    ) : WidgetSurface<String> {
        val log = mutableListOf<String>()
        override fun shown() = photo
        override suspend fun clear() { photo = null; log += "clear" }
        override suspend fun load(post: Post): String? {
            log += "load ${post.id}"
            whileLoading()
            return if (loads) "bytes" else null
        }
        override suspend fun show(ownerId: String, post: Post, photo: String, allowed: () -> Boolean): Boolean {
            if (!allowed()) return false
            this.photo = ShownPhoto(ownerId, post.id, post.author.id)
            log += "show ${post.id}"
            return true
        }
        override suspend fun redraw() { log += "redraw" }
    }

    private val alice = AuthSession.SignedIn(user("alice"))
    private val bobPhoto = ShownPhoto(ownerId = "alice", postId = "b1", authorId = "bob")
    private fun feed(friends: Set<String>, vararg posts: Post): suspend () -> WidgetFeed? =
        { WidgetFeed(friends, posts.toList()) }
    private fun graph(vararg statuses: Pair<String, FriendStatus>) =
        SocialGraph(statuses = mapOf(*statuses), isLoaded = true)

    @Test
    fun unfriendedAuthorClearedBeforeReplacementLoads() = runTest {
        val surface = FakeSurface(bobPhoto, loads = false)
        val done = refreshWidget(alice, surface, feed(setOf("carol"), post("c1", "carol", 5))) { true }
        assertEquals(listOf("clear", "load c1"), surface.log)
        assertNull("tải lỗi thì widget trống, không còn ảnh của bob", surface.photo)
        assertFalse("tải lỗi thì thử lại", done)
    }

    @Test
    fun replacementFailureKeepsStillAllowedPhoto() = runTest {
        val surface = FakeSurface(bobPhoto, loads = false)
        val posts = feed(setOf("bob", "carol"), post("b1", "bob", 1), post("c1", "carol", 5))
        assertFalse(refreshWidget(alice, surface, posts) { true })
        assertEquals(bobPhoto, surface.photo)
    }

    @Test
    fun removedPostClearedEvenWithoutReplacement() = runTest {
        // bob vẫn là bạn nhưng đã xoá bài b1; bài cũ hơn của bob tải lỗi
        val surface = FakeSurface(bobPhoto, loads = false)
        refreshWidget(alice, surface, feed(setOf("bob"), post("b0", "bob", 0))) { true }
        assertNull(surface.photo)
        val empty = FakeSurface(bobPhoto)
        assertTrue(refreshWidget(alice, empty, feed(setOf("bob"))) { true })
        assertNull(empty.photo)
    }

    @Test
    fun newerPostReplacesPhoto() = runTest {
        val surface = FakeSurface(bobPhoto)
        val posts = feed(setOf("bob", "carol"), post("b1", "bob", 1), post("c1", "carol", 5))
        assertTrue(refreshWidget(alice, surface, posts) { true })
        assertEquals(ShownPhoto("alice", "c1", "carol"), surface.photo)
        assertFalse("ảnh cũ còn hợp lệ thì không chớp trống", "clear" in surface.log)
    }

    @Test
    fun profileUnavailableOfAnotherUserClearsPhoto() = runTest {
        val other = FakeSurface(bobPhoto)
        refreshWidget(AuthSession.ProfileUnavailable("dave", null), other, { error("không đọc feed") }) { true }
        assertNull(other.photo)
        val same = FakeSurface(bobPhoto)
        refreshWidget(AuthSession.ProfileUnavailable("alice", null), same, { error("không đọc feed") }) { true }
        assertEquals(bobPhoto, same.photo)
    }

    @Test
    fun signedOutAndSwitchedAccountClearPhoto() = runTest {
        val signedOut = FakeSurface(bobPhoto)
        assertTrue(refreshWidget(AuthSession.SignedOut, signedOut, { error("không đọc feed") }) { true })
        assertNull(signedOut.photo)
        // dave vừa đăng nhập, chưa tải được danh sách bạn: ảnh của alice vẫn phải biến mất
        val switched = FakeSurface(bobPhoto)
        refreshWidget(AuthSession.SignedIn(user("dave")), switched, { null }) { true }
        assertNull(switched.photo)
    }

    @Test
    fun unknownFriendListKeepsPhotoAndRetries() = runTest {
        // Tiến trình vừa khởi động ở nền hoặc mất mạng: chưa có danh sách bạn, không phải là hết bạn
        val surface = FakeSurface(bobPhoto)
        assertFalse(refreshWidget(alice, surface, { null }) { true })
        assertEquals(bobPhoto, surface.photo)
    }

    @Test
    fun revokedWhileLoadingIsNotShown() = runTest {
        var friends = true
        val surface = FakeSurface(photo = null, whileLoading = { friends = false })
        assertFalse(refreshWidget(alice, surface, feed(setOf("bob"), post("b1", "bob", 1))) { friends })
        assertNull(surface.photo)
    }

    @Test
    fun blockAndUnfriendRequestWidgetRefresh() {
        assertFalse(photoRevoked(bobPhoto, alice, graph("bob" to FriendStatus.FRIENDS)))
        assertTrue(photoRevoked(bobPhoto, alice, graph()))
        assertTrue(photoRevoked(bobPhoto, alice, graph("bob" to FriendStatus.BLOCKED)))
        assertTrue(photoRevoked(bobPhoto, AuthSession.SignedOut, SocialGraph()))
        assertTrue(photoRevoked(bobPhoto, AuthSession.SignedIn(user("dave")), SocialGraph()))
    }

    @Test
    fun unloadedGraphDoesNotDropPhoto() {
        assertFalse(photoRevoked(bobPhoto, alice, SocialGraph()))
        assertFalse(photoRevoked(bobPhoto, AuthSession.Loading, SocialGraph()))
    }
}
