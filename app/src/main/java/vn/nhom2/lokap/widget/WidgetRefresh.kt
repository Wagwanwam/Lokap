package vn.nhom2.lokap.widget

import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.repository.AuthSession
import vn.nhom2.lokap.domain.repository.SocialGraph

/** Ảnh đang nằm trên widget: lưu cho tài khoản nào, bài nào, của ai. */
internal data class ShownPhoto(val ownerId: String, val postId: String, val authorId: String)

/** Dữ liệu để chọn ảnh; chỉ có khi danh sách bạn đã được server xác nhận. */
internal class WidgetFeed(val friendIds: Set<String>, val posts: List<Post>)

/** Phần chạm tới file và Glance, tách ra để thử được thứ tự xoá → tải → ghi. */
internal interface WidgetSurface<T : Any> {
    fun shown(): ShownPhoto?
    suspend fun clear()
    suspend fun load(post: Post): T?
    /** Trả về false, không ghi gì, nếu lúc ghi [allowed] không còn đúng. */
    suspend fun show(ownerId: String, post: Post, photo: T, allowed: () -> Boolean): Boolean
    suspend fun redraw()
}

/**
 * Ảnh đang hiện có phải gỡ ngay không: đã đăng xuất, đổi tài khoản, huỷ kết bạn hoặc chặn.
 * Danh sách bạn chưa tải xong thì chưa kết luận được là hết bạn.
 */
internal fun photoRevoked(shown: ShownPhoto, session: AuthSession, graph: SocialGraph): Boolean = when (session) {
    AuthSession.Loading -> false
    is AuthSession.SignedIn -> shown.ownerId != session.user.id ||
        (graph.isLoaded && graph.statusOf(shown.authorId) != FriendStatus.FRIENDS)
    is AuthSession.ProfileUnavailable -> shown.ownerId != session.userId
    AuthSession.SignedOut, is AuthSession.NeedsProfile -> true
}

/**
 * Một lượt làm mới widget. Ảnh không còn được xem bị gỡ trước khi tải ảnh thay thế, nên tải lỗi
 * thì widget trống chứ không giữ ảnh cũ. Trả về false khi cần thử lại.
 */
internal suspend fun <T : Any> refreshWidget(
    session: AuthSession,
    surface: WidgetSurface<T>,
    loadFeed: suspend () -> WidgetFeed?,
    allowed: (Post) -> Boolean
): Boolean {
    val me = when (session) {
        is AuthSession.SignedIn -> session.user.id
        is AuthSession.ProfileUnavailable -> session.userId
        AuthSession.Loading -> return false
        AuthSession.SignedOut, is AuthSession.NeedsProfile -> {
            surface.clear()
            return true
        }
    }
    if (surface.shown()?.let { it.ownerId != me } == true) surface.clear()
    // Đã đăng nhập nhưng chưa tải được hồ sơ (mất mạng): giữ ảnh của đúng tài khoản này
    if (session !is AuthSession.SignedIn) return true

    val feed = loadFeed() ?: return false
    val shown = surface.shown()
    val stillAllowed = shown != null &&
        eligibleWidgetPosts(feed.posts, me, feed.friendIds).any { it.id == shown.postId }
    if (shown != null && !stillAllowed) surface.clear()

    val pick = pickWidgetPost(feed.posts, me, feed.friendIds)
    if (pick != null && !(stillAllowed && shown?.postId == pick.id)) {
        val photo = surface.load(pick) ?: return false
        // Trong lúc tải có thể đã đăng xuất hoặc huỷ kết bạn
        if (!surface.show(me, pick, photo) { allowed(pick) }) return false
    }
    surface.redraw()
    return true
}
