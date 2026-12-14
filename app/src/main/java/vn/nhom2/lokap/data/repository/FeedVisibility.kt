package vn.nhom2.lokap.data.repository

import vn.nhom2.lokap.data.local.PostEntity
import vn.nhom2.lokap.domain.model.Audience

/** null nghĩa là phiên này chưa nhận đủ quan hệ từ máy chủ. Chỉ hiện bài của chính mình. */
internal data class FeedVisibility(
    val uid: String?,
    val friendsSince: Map<String, Long?>?,
    val excluded: Set<String>
) {
    val ready: Boolean get() = friendsSince != null

    fun canSeeReposter(id: String): Boolean =
        ready && id !in excluded && (id == uid || id in friendsSince.orEmpty())

    fun canSee(post: PostEntity, friendFeed: Boolean = false): Boolean =
        canSee(post.authorId, post.createdAt, post.audience == Audience.PUBLIC.name, post.publicVisibleAt, friendFeed)

    fun canSee(
        author: String, createdAt: Long, public: Boolean, visibleAt: Long?,
        friendFeed: Boolean, now: Long = System.currentTimeMillis()
    ): Boolean {
        if (uid == null) return false
        if (author == uid) return true
        if (friendsSince == null || author in excluded) return false
        if (!friendFeed && public && visibleAt != null && visibleAt <= now) return true
        // Sau khi kết bạn lại, bài riêng của lần kết bạn trước không tự xuất hiện lại từ Room.
        return author in friendsSince && (friendsSince[author] ?: Long.MIN_VALUE) <= createdAt
    }
}
