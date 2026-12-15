package vn.nhom2.lokap.widget

import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostSendState

/**
 * Bài cho widget (mục 1): ảnh gốc mới nhất đã gửi của một người đang là bạn.
 * Bỏ bài của mình, bài chưa gửi xong, bản đăng lại, và tác giả không còn trong [friendIds]
 * (vừa huỷ kết bạn mà Room chưa kịp dọn). Chưa đăng nhập thì không có bài nào.
 */
fun pickWidgetPost(posts: List<Post>, meId: String?, friendIds: Set<String>): Post? {
    if (meId == null) return null
    return posts.asSequence()
        .filter { it.repostedBy == null && it.sendState == PostSendState.SENT }
        .filter { it.author.id != meId && it.author.id in friendIds }
        .maxWithOrNull(compareBy<Post> { it.takenAt }.thenBy { it.id })
}
