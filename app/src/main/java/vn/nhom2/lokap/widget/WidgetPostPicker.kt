package vn.nhom2.lokap.widget

import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostSendState

/**
 * Các bài widget được phép hiện (mục 1): ảnh gốc đã gửi của những người đang là bạn.
 * Bỏ bài của mình, bài chưa gửi xong, bản đăng lại, và tác giả không còn trong [friendIds]
 * (vừa huỷ kết bạn mà Room chưa kịp dọn). Chưa đăng nhập thì không có bài nào.
 */
fun eligibleWidgetPosts(posts: List<Post>, meId: String?, friendIds: Set<String>): List<Post> =
    if (meId == null) emptyList() else posts.filter {
        it.repostedBy == null && it.sendState == PostSendState.SENT &&
            it.author.id != meId && it.author.id in friendIds
    }

/** Bài mới nhất trong [eligibleWidgetPosts]. */
fun pickWidgetPost(posts: List<Post>, meId: String?, friendIds: Set<String>): Post? =
    eligibleWidgetPosts(posts, meId, friendIds).maxWithOrNull(compareBy<Post> { it.takenAt }.thenBy { it.id })
