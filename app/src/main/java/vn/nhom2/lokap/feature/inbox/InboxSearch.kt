package vn.nhom2.lokap.feature.inbox

import vn.nhom2.lokap.domain.city.GhostSearch
import vn.nhom2.lokap.domain.model.User

/**
 * Lọc ô tìm của Hộp thư và sheet Trò chuyện mới theo cùng một cách:
 * bỏ khoảng trắng hai đầu (LK-20), so cả username (LK-21), không phân biệt dấu và đ/d (LK-18).
 * Gõ "@ten" cũng tìm theo username.
 */
internal object InboxSearch {
    /** Chữ thường, bỏ dấu, đ → d, bỏ khoảng trắng hai đầu (cùng hàm với tìm "Nơi cũ": "danang" ra "Đà Nẵng"). */
    private fun key(text: String): String = GhostSearch.normalize(text)

    private fun queryKey(query: String): String = key(query).removePrefix("@").trim()

    private fun anyContains(q: String, vararg fields: String): Boolean = fields.any { key(it).contains(q) }

    fun filterConversations(items: List<InboxConversationItem>, query: String): List<InboxConversationItem> {
        val q = queryKey(query)
        if (q.isEmpty()) return items
        return items.filter { item ->
            val friend = item.conversation.friend
            anyContains(q, friend.displayName, friend.username, item.displayPreview)
        }
    }

    fun filterFriends(friends: List<User>, query: String): List<User> {
        val q = queryKey(query)
        if (q.isEmpty()) return friends
        return friends.filter { anyContains(q, it.displayName, it.username) }
    }
}
