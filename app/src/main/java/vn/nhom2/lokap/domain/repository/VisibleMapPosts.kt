package vn.nhom2.lokap.domain.repository

import kotlinx.coroutines.flow.combine
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.PostSendState

/** Chỉ gom bài đã được repository cho phép đọc, không đưa bài riêng lên bản đồ. */
fun PostRepository.observeMapPosts() = combine(friendFeed, publicPosts, ownPosts) { friends, public, mine ->
    // Bài của mình lấy cả phần đã rời feed 50 bài, để đăng nhiều ảnh không làm mất ảnh cũ trên bản đồ
    (friends + public + mine).distinctBy { it.id }.filter {
        it.sendState == PostSendState.SENT && it.audience != Audience.DIRECT &&
            it.location.level != LocationLevel.COUNTRY
    }
}
