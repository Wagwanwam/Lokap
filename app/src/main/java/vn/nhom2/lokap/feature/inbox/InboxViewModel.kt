package vn.nhom2.lokap.feature.inbox
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.*
@HiltViewModel
class InboxViewModel @Inject constructor(private val messages: MessagingRepository, private val social: SocialRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(InboxUiState(isLoading = true))
    val uiState = _uiState.asStateFlow()
    private val _effects = Channel<InboxEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()
    private var observer: Job? = null
    private var refreshJob: Job? = null
    init { observe() }
    private fun observe() {
        observer?.cancel()
        observer = viewModelScope.launch {
            combine(messages.observeInbox(), social.graph) { result, graph -> result to graph }.collect { (result, graph) ->
                // Ẩn cuộc trò chuyện với người mình chặn hoặc đã chặn mình (graph giữ cả hai chiều)
                val visible = result.getOrDefault(emptyList()).filterNot { conv ->
                    conv.friend.id in graph.excludedUserIds || graph.statusOf(conv.friend.id) == FriendStatus.BLOCKED
                }
                _uiState.update { it.copy(isLoading = false, errorMessage = result.exceptionOrNull()?.message,
                    items = visible.map { conv -> InboxConversationItem(conv, conv.lastMessagePreview.ifBlank { "Bắt đầu cuộc trò chuyện" }) },
                    friends = graph.usersWith(FriendStatus.FRIENDS).filter { graph.canMessageUser(it.id) },
                    now = Instant.now()) }
            }
        }
        refreshFriends()
    }
    private fun refreshFriends() {
        // Refresh có thể chờ mạng. Tin nhắn/cache phải hiện độc lập,
        // còn Retry / mở danh sách bạn không được xếp thêm các lần refresh đang chờ.
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            // Graph giữ danh sách bạn gần nhất; lỗi refresh không được che inbox đang đọc được
            // hoặc ghi đè lỗi của chính listener tin nhắn.
            social.refresh()
        }
    }
    fun onAction(action: InboxAction) { when(action) {
        is InboxAction.OpenConversation -> _effects.trySend(InboxEffect.NavigateToChat(action.conversationId))
        is InboxAction.MarkAsRead -> viewModelScope.launch { messages.markRead(action.conversationId, action.through).onFailure { e -> _uiState.update { it.copy(errorMessage = e.message) } } }
        InboxAction.OpenNewMessageSheet -> { _uiState.update { it.copy(isNewMessageSheetOpen = true) }; refreshFriends() }
        InboxAction.DismissNewMessageSheet -> _uiState.update { it.copy(isNewMessageSheetOpen = false) }
        is InboxAction.SelectFriendToChat -> viewModelScope.launch {
            if (!social.graph.value.canMessageUser(action.friend.id)) return@launch
            messages.openConversation(action.friend.id).fold(onSuccess = { id ->
                if (!social.graph.value.canMessageUser(action.friend.id)) return@launch
                _uiState.update { it.copy(isNewMessageSheetOpen = false) }; _effects.send(InboxEffect.NavigateToChat(id))
            }, onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message) } })
        }
        InboxAction.Retry -> observe()
        InboxAction.NavigateBack -> _effects.trySend(InboxEffect.NavigateBack)
    } }
}
