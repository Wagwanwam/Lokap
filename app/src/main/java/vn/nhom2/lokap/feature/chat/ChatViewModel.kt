package vn.nhom2.lokap.feature.chat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.*

@HiltViewModel
class ChatViewModel @Inject constructor(savedStateHandle: SavedStateHandle,
    private val messages: MessagingRepository, private val auth: AuthRepository,
    private val social: SocialRepository
) : ViewModel() {
    private val conversationId = runCatching { savedStateHandle.toRoute<Route.Chat>().conversationId }
        .getOrElse { savedStateHandle.get<String>("conversationId").orEmpty() }
    private val _uiState = MutableStateFlow(ChatUiState(isLoading = true, conversationId = conversationId))
    val uiState = _uiState.asStateFlow()
    private val _effects = Channel<ChatEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()
    private var observer: Job? = null
    private var isVisible = false
    private var latestChat: ChatData? = null
    private var acknowledgedIncoming: String? = null
    private var isMarkingRead = false
    init {
        observe()
        viewModelScope.launch { social.refresh() }
        viewModelScope.launch { messages.observeTheme(conversationId).collect { theme -> _uiState.update { it.copy(themeConfig = theme) } } }
    }
    private fun observe() {
        observer?.cancel()
        observer = viewModelScope.launch {
            combine(messages.observeChat(conversationId), social.graph) { result, graph -> result to graph }.collect { (result, graph) ->
                latestChat = result.getOrNull()
                val conv = latestChat?.conversation
                val rawFriend = conv?.friend
                val friend = rawFriend?.let { graph.users[it.id] ?: it }
                val canMessage = friend != null && graph.canMessageUser(friend.id)
                val now = Instant.now()
                val uid = auth.currentUser.value?.id.orEmpty()
                val chatMessages = latestChat?.messages.orEmpty()
                val history = if (canMessage) chatMessages else chatMessages.map { it.withoutPhoto() }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message
                            ?: if (conv == null) "Không tìm thấy cuộc trò chuyện" else null,
                        friend = friend,
                        isFriendStatusValid = canMessage,
                        editingMessage = state.editingMessage.takeIf { canMessage },
                        editText = if (canMessage) state.editText else "",
                        timelineItems = buildReverseTimeline(history, uid, now),
                        now = now
                    )
                }
                markVisibleConversationRead()
            }
        }
    }

    // Giữ nội dung văn bản của lịch sử, không mở lại ảnh đã bị thu hồi qua bản chụp trong tin nhắn.
    private fun Message.withoutPhoto(): Message {
        if (replyToPost == null && attachedPost == null) return this
        val text = body?.takeUnless { it.isBlank() || it == attachedPost?.caption }
        return copy(body = text ?: "Ảnh không còn khả dụng", replyToPost = null, attachedPost = null)
    }

    // Kiểm tra lại tại lúc bấm để xử lý cả sự kiện đến trước khi giao diện kịp cập nhật.
    private fun canMessageNow(): Boolean {
        val state = _uiState.value
        val friendId = state.friend?.id ?: return false
        return state.isFriendStatusValid && social.graph.value.canMessageUser(friendId)
    }

    /** A retained ViewModel must not acknowledge messages while another screen or app is visible. */
    private fun markVisibleConversationRead() {
        if (!isVisible || isMarkingRead) return
        val chat = latestChat ?: return
        if ((chat.conversation?.unreadCount ?: 0) == 0) return
        val uid = auth.currentUser.value?.id ?: return
        val incoming = chat.messages.lastOrNull { it.senderId != uid } ?: return
        if (incoming.id == acknowledgedIncoming) return
        isMarkingRead = true
        viewModelScope.launch {
            var succeeded = false
            try {
                messages.markRead(conversationId, incoming.createdAt).fold(
                    onSuccess = { acknowledgedIncoming = incoming.id; succeeded = true },
                    onFailure = { error -> _uiState.update { it.copy(actionError = error.message) } }
                )
            } finally {
                isMarkingRead = false
            }
            // A second incoming message may have arrived while the first receipt was pending.
            if (succeeded) markVisibleConversationRead()
        }
    }
    // Lỗi thao tác ghi vào actionError (thông báo ngắn); errorMessage chỉ dành cho lỗi tải cuộc trò chuyện.
    private fun perform(block: suspend () -> Result<Unit>) {
        // Set before scheduling work so rapid events cannot enqueue two mutations.
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, actionError = null) }
        viewModelScope.launch {
            try {
                val result = block()
                _uiState.update { it.copy(actionError = result.exceptionOrNull()?.message) }
            } finally { _uiState.update { it.copy(isSaving = false) } }
        }
    }
    fun onAction(action: ChatAction) {
        when(action) {
            is ChatAction.VisibilityChanged -> {
                isVisible = action.visible
                if (isVisible) markVisibleConversationRead()
            }
            is ChatAction.InputChanged -> _uiState.update {
                val text = clampMessageInput(it.inputText, action.text)
                it.copy(inputText = text, isInputTruncated = text.length < action.text.length)
            }
            ChatAction.SendMessage -> if (_uiState.value.canSend && canMessageNow()) {
                val text = _uiState.value.inputText
                perform { messages.send(conversationId, text).onSuccess {
                    _uiState.update { if (it.inputText == text) it.copy(inputText = "", isInputTruncated = false) else it }
                } }
            }
            is ChatAction.EditMessage -> if (canMessageNow()) {
                _uiState.update { it.copy(editingMessage = action.message, editText = action.message.body.orEmpty()) }
            }
            is ChatAction.EditTextChanged -> _uiState.update { it.copy(editText = action.text.take(1000)) }
            ChatAction.DismissEdit -> if (!_uiState.value.isSaving) _uiState.update { it.copy(editingMessage = null) }
            ChatAction.SaveEdit -> _uiState.value.editingMessage?.let { msg ->
                if (!canMessageNow()) return
                val text = _uiState.value.editText
                perform { messages.edit(conversationId, msg.id, text).onSuccess { _uiState.update { it.copy(editingMessage = null) } } }
            }
            is ChatAction.DeleteMessage -> _uiState.update { it.copy(deletingMessageId = action.id) }
            ChatAction.DismissDelete -> _uiState.update { it.copy(deletingMessageId = null) }
            ChatAction.ConfirmDelete -> _uiState.value.deletingMessageId?.let { id ->
                perform { messages.delete(conversationId, id).onSuccess { _uiState.update { it.copy(deletingMessageId = null) } } }
            }
            is ChatAction.RetryMessage -> observe()
            ChatAction.RetryLoad -> { observe(); viewModelScope.launch { social.refresh() } }
            ChatAction.DismissActionError -> _uiState.update { it.copy(actionError = null) }
            ChatAction.NavigateBack -> _effects.trySend(ChatEffect.NavigateBack)
            ChatAction.OpenCameraForDirectShot -> {
                val state = _uiState.value
                val friend = state.friend ?: return
                if (canMessageNow() && friend.id.isNotBlank()) {
                    _effects.trySend(ChatEffect.NavigateToCamera(friend.id, friend.displayName.ifBlank { friend.username }))
                }
            }
            is ChatAction.OpenPostDetail -> if (canMessageNow()) {
                _effects.trySend(ChatEffect.NavigateToPostDetail(action.postId))
            }
            ChatAction.OpenFriendProfile -> _uiState.value.friend?.let { _effects.trySend(ChatEffect.NavigateToProfile(it.id)) }
            ChatAction.OpenThemeSheet -> _uiState.update { it.copy(isThemeSheetVisible = true) }
            ChatAction.DismissThemeSheet -> _uiState.update { it.copy(isThemeSheetVisible = false) }
            is ChatAction.SelectThemePreset -> perform { messages.saveTheme(conversationId, _uiState.value.themeConfig.copy(presetId = action.presetId)) }
            is ChatAction.SetCustomWallpaper -> perform { messages.saveTheme(conversationId, _uiState.value.themeConfig.copy(customWallpaperUri = action.uri, wallpaperAlignment = action.alignment)) }
            ChatAction.RemoveCustomWallpaper -> perform { messages.saveTheme(conversationId, _uiState.value.themeConfig.copy(customWallpaperUri = null)) }
        }
    }
    companion object {
        private val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")
        private val ZONE_ID: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

        fun buildReverseTimeline(
            messagesAscending: List<Message>,
            myUserId: String,
            now: Instant
        ): List<ChatTimelineItem> {
            if (messagesAscending.isEmpty()) return emptyList()

            val today: LocalDate = now.atZone(ZONE_ID).toLocalDate()
            val yesterday: LocalDate = today.minusDays(1)
            val latestMyMessageId: String? = messagesAscending
                .lastOrNull { it.senderId == myUserId }
                ?.id

            val groupedByDate: Map<LocalDate, List<Message>> = messagesAscending.groupBy { msg ->
                msg.createdAt.atZone(ZONE_ID).toLocalDate()
            }

            val chronologicalItems = mutableListOf<ChatTimelineItem>()
            groupedByDate.entries
                .sortedBy { it.key }
                .forEach { (date, dayMessages) ->
                    val label = when (date) {
                        today -> "Hôm nay"
                        yesterday -> "Hôm qua"
                        else -> date.format(DAY_FORMATTER)
                    }
                    chronologicalItems.add(
                        ChatTimelineItem.DateHeader(
                            id = date.toString(),
                            label = label
                        )
                    )
                    dayMessages.forEach { message ->
                        chronologicalItems.add(
                            ChatTimelineItem.MessageNode(
                                message = message,
                                isMine = message.senderId == myUserId,
                                isLatestMyMessage = message.id == latestMyMessageId
                            )
                        )
                    }
                }

            return chronologicalItems.asReversed()
        }
    }
}
