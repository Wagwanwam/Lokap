package vn.nhom2.lokap.feature.chat

import java.time.Instant
import vn.nhom2.lokap.domain.model.*

/** Độ dài tối đa của một tin nhắn (khớp kiểm tra của repository và rules). */
const val MESSAGE_MAX_LENGTH = 1000

/**
 * LK-33: ô Nhắn tin nhận tối đa [max] ký tự thay vì bỏ cả lần dán.
 * Phần chữ đã có trước và sau chỗ dán được giữ nguyên, chỉ phần mới thêm bị cắt bớt cho vừa;
 * không cắt đôi emoji (cặp surrogate).
 */
fun clampMessageInput(old: String, new: String, max: Int = MESSAGE_MAX_LENGTH): String {
    if (new.length <= max) return new
    if (old.length > max) return new.take(max).dropDanglingSurrogate()
    // old = A + X + C, new = A + Y + C: chỉ Y (phần vừa gõ/dán) bị cắt
    val prefix = old.commonPrefixWith(new).length
    val suffix = old.substring(prefix).commonSuffixWith(new.substring(prefix)).length
    val inserted = new.substring(prefix, new.length - suffix)
    val room = max - (prefix + suffix)
    return new.substring(0, prefix) + inserted.take(room).dropDanglingSurrogate() + new.substring(new.length - suffix)
}

private fun String.dropDanglingSurrogate(): String =
    if (isNotEmpty() && last().isHighSurrogate()) dropLast(1) else this

sealed interface ChatTimelineItem {
    val key: String

    data class MessageNode(
        val message: Message,
        val isMine: Boolean,
        val isLatestMyMessage: Boolean
    ) : ChatTimelineItem {
        override val key: String = "msg_${message.id}"
    }

    data class DateHeader(
        val id: String,
        val label: String
    ) : ChatTimelineItem {
        override val key: String = "date_$id"
    }
}

data class ChatUiState(
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val editingMessage: Message? = null,
    val editText: String = "",
    val deletingMessageId: String? = null,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    /** Lỗi thao tác (gửi, sửa, xoá, đổi nền…): hiện thông báo ngắn rồi xoá, không thay khung chat. */
    val actionError: String? = null,
    val conversationId: String = "",
    val friend: User? = null,
    val isFriendStatusValid: Boolean = false,
    val timelineItems: List<ChatTimelineItem> = emptyList(),
    val inputText: String = "",
    /** Lần gõ/dán gần nhất vượt [MESSAGE_MAX_LENGTH] ký tự và phần dư đã bị bỏ: báo cho người dùng biết. */
    val isInputTruncated: Boolean = false,
    val isFriendTyping: Boolean = false,
    val now: Instant = Instant.now(),
    val themeConfig: ChatThemeConfig = ChatThemeConfig(),
    val isThemeSheetVisible: Boolean = false
) {
    val canSend: Boolean
        get() = !isLoading && !isSaving && isFriendStatusValid && inputText.trim().isNotEmpty() && inputText.length <= MESSAGE_MAX_LENGTH
}

sealed interface ChatAction {
    data class VisibilityChanged(val visible: Boolean) : ChatAction
    data class InputChanged(val text: String) : ChatAction
    data class EditMessage(val message: Message) : ChatAction
    data class EditTextChanged(val text: String) : ChatAction
    data object DismissEdit : ChatAction
    data object SaveEdit : ChatAction
    data class DeleteMessage(val id: String) : ChatAction
    data object DismissDelete : ChatAction
    data object ConfirmDelete : ChatAction
    data object SendMessage : ChatAction
    data class RetryMessage(val messageId: String) : ChatAction
    data object OpenCameraForDirectShot : ChatAction
    data class OpenPostDetail(val postId: String) : ChatAction
    data object OpenFriendProfile : ChatAction
    data object RetryLoad : ChatAction
    data object DismissActionError : ChatAction
    data object NavigateBack : ChatAction
    data object OpenThemeSheet : ChatAction
    data object DismissThemeSheet : ChatAction
    data class SelectThemePreset(val presetId: String) : ChatAction
    data class SetCustomWallpaper(val uri: String, val alignment: String = "CENTER") : ChatAction
    data object RemoveCustomWallpaper : ChatAction
}

sealed interface ChatEffect {
    data object NavigateBack : ChatEffect
    data class NavigateToCamera(val recipientId: String, val recipientName: String) : ChatEffect
    data class NavigateToPostDetail(val postId: String) : ChatEffect
    data class NavigateToProfile(val userId: String) : ChatEffect
}
