package vn.nhom2.lokap.core.notifications

import vn.nhom2.lokap.domain.model.NotificationType

/** Small, validated routing payload shared by FCM reception and notification taps. */
data class PushNotificationPayload(
    val recipientId: String,
    val notificationId: String,
    val type: NotificationType,
    val title: String,
    val body: String,
    val conversationId: String? = null,
    val postId: String? = null
) {
    val destination: PushDestination
        get() = when (type) {
            NotificationType.NEW_MESSAGE -> if (conversationId == null) PushDestination.INBOX else PushDestination.CHAT
            NotificationType.FRIEND_REQUEST, NotificationType.FRIEND_ACCEPTED -> PushDestination.FRIENDS
            else -> if (postId == null) PushDestination.NOTIFICATIONS else PushDestination.POST
        }

    fun isForUser(userId: String?): Boolean = userId != null && recipientId == userId

    fun toData(): Map<String, String> = buildMap {
        put("recipientId", recipientId)
        put("notificationId", notificationId)
        put("type", type.name)
        put("title", title)
        put("body", body)
        conversationId?.let { put("conversationId", it) }
        postId?.let { put("postId", it) }
    }

    companion object {
        fun fromData(data: Map<String, String>): PushNotificationPayload? {
            val recipientId = validId(data["recipientId"]) ?: return null
            val notificationId = validId(data["notificationId"]) ?: return null
            val type = data["type"]?.let { raw -> NotificationType.entries.find { it.name == raw } } ?: return null
            val conversationId = data["conversationId"]?.takeIf(String::isNotEmpty)?.let { validId(it) ?: return null }
            val postId = data["postId"]?.takeIf(String::isNotEmpty)?.let { validId(it) ?: return null }
            return PushNotificationPayload(
                recipientId = recipientId,
                notificationId = notificationId,
                type = type,
                title = cleanText(data["title"], 100).ifEmpty { "Lokap" },
                body = cleanText(data["body"], 500).ifEmpty { "Bạn có thông báo mới" },
                conversationId = conversationId,
                postId = postId
            )
        }

        private fun validId(value: String?): String? = value?.takeIf {
            it.isNotBlank() && it.length <= 512 && it != "." && it != ".." &&
                it.none { c -> c == '/' || c.isISOControl() } && it == it.trim()
        }

        private fun cleanText(value: String?, limit: Int): String = value.orEmpty()
            .map { if (it.isISOControl()) ' ' else it }
            .joinToString("")
            .trim()
            .take(limit)
    }
}

enum class PushDestination { CHAT, INBOX, FRIENDS, POST, NOTIFICATIONS }

/** Keep retries from alerting again after dismissal, without an unbounded on-device ledger. */
internal object PushDeliveryHistory {
    const val RETENTION_MS = 48L * 60 * 60 * 1_000
    const val MAX_ENTRIES = 512

    fun recent(entries: Map<String, Long>, now: Long): Map<String, Long> = entries
        .filterValues { it >= now - RETENTION_MS && it <= now + RETENTION_MS }
        .entries.sortedByDescending { it.value }.take(MAX_ENTRIES)
        .associate { it.key to it.value }

    fun record(entries: Map<String, Long>, key: String, now: Long): Map<String, Long> =
        // Put the new item first so it survives a full ledger when timestamps are equal.
        recent(linkedMapOf(key to now).apply { putAll(entries - key) }, now)
}
