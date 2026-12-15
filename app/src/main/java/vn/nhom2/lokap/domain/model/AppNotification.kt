package vn.nhom2.lokap.domain.model

import androidx.compose.runtime.Immutable
import java.time.Instant
enum class NotificationType {
    COMMENT,
    NEW_POST,
    REACTION,
    FRIEND_REQUEST,
    FRIEND_ACCEPTED,
    NEW_MESSAGE,
    POST_HIDDEN,
    TWINSHOT_INVITE,
    TWINSHOT_SCHEDULE,
    TWINSHOT_READY
}

@Immutable
data class AppNotification(
    val id: String,
    val type: NotificationType,
    val actor: User?,
    val postId: String?,
    val text: String,
    val createdAt: Instant,
    val isRead: Boolean,
    val conversationId: String? = null
)
