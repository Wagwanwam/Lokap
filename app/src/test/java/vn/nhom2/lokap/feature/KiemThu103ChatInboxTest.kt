package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.AppNotification
import vn.nhom2.lokap.domain.model.Conversation
import vn.nhom2.lokap.domain.model.NotificationType
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.ChatData
import vn.nhom2.lokap.domain.repository.NotificationRepository
import vn.nhom2.lokap.feature.chat.ChatAction
import vn.nhom2.lokap.feature.chat.ChatViewModel
import vn.nhom2.lokap.feature.chat.MESSAGE_MAX_LENGTH
import vn.nhom2.lokap.feature.chat.clampMessageInput
import vn.nhom2.lokap.feature.inbox.InboxConversationItem
import vn.nhom2.lokap.feature.inbox.InboxSearch
import vn.nhom2.lokap.feature.notifications.NotificationFilter
import vn.nhom2.lokap.feature.notifications.NotificationsAction
import vn.nhom2.lokap.feature.notifications.NotificationsViewModel

/** Kiểm thử 1.0.3 (16/12): Hộp thư LK-18/20/21, Chat LK-33, Thông báo LK-22. */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103ChatInboxTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        SampleSocialData.resetAccountForDemo()
    }

    @After fun tearDown() = Dispatchers.resetMain()

    // ---------- Hộp thư: tìm cuộc trò chuyện ----------

    private val nhat = User(id = "u_nhat", username = "ndjdjn", displayName = "Thanh Nhật", avatarUrl = null)
    private val duc = User(id = "u_duc", username = "ducanh", displayName = "Đức Anh", avatarUrl = null)

    private fun item(friend: User, preview: String = "Bắt đầu cuộc trò chuyện") = InboxConversationItem(
        Conversation(id = "c_${friend.id}", friend = friend, lastMessagePreview = preview,
            lastMessageAt = Instant.EPOCH, unreadCount = 0),
        displayPreview = preview
    )

    private val inbox = listOf(item(nhat), item(duc, preview = "Hẹn gặp ở Hội An"))

    private fun found(query: String) = InboxSearch.filterConversations(inbox, query).map { it.conversation.friend.id }

    @Test fun `LK-20 - dau cach cuoi ten khong lam mat cuoc tro chuyen`() {
        assertEquals(listOf("u_nhat"), found("Thanh Nhật"))
        assertEquals(listOf("u_nhat"), found("Thanh Nhật "))
        assertEquals(listOf("u_nhat"), found("  Thanh Nhật  "))
    }

    @Test fun `LK-21 - tim theo username giong sheet Soan tin moi`() {
        assertEquals(listOf("u_nhat"), found("ndjdjn"))
        assertEquals(listOf("u_nhat"), found("@ndjdjn"))
        // Cùng chuỗi ở hai nơi cho cùng kết quả
        assertEquals(listOf("u_nhat"), InboxSearch.filterFriends(listOf(nhat, duc), "ndjdjn").map { it.id })
    }

    @Test fun `LK-18 - tim khong dau va d thay cho đ`() {
        assertEquals(listOf("u_nhat"), found("nhat"))
        assertEquals(listOf("u_nhat"), found("NHAT"))
        assertEquals(listOf("u_duc"), found("duc"))
        assertEquals(listOf("u_duc"), found("hoi an"))
        assertEquals(listOf("u_duc"), InboxSearch.filterFriends(listOf(nhat, duc), "duc anh").map { it.id })
    }

    @Test fun `o tim rong hoac chi co khoang trang thi hien tat ca, khong khop thi rong`() {
        assertEquals(2, found("").size)
        assertEquals(2, found("   ").size)
        assertEquals(2, found("@").size)
        assertTrue(found("xyz").isEmpty())
        assertTrue(InboxSearch.filterFriends(listOf(nhat, duc), "xyz").isEmpty())
    }

    // ---------- Chat: dán quá 1.000 ký tự ----------

    @Test fun `LK-33 - dan qua dai giu 1000 ky tu dau thay vi bo ca lan dan`() {
        val pasted = "a".repeat(1500)
        assertEquals("a".repeat(MESSAGE_MAX_LENGTH), clampMessageInput("", pasted))
        assertEquals("ngắn", clampMessageInput("", "ngắn"))
    }

    @Test fun `LK-33 - dan giua cau giu nguyen chu da go truoc va sau con tro`() {
        val pasted = "x".repeat(2000)
        val result = clampMessageInput("abc", "ab" + pasted + "c")
        assertEquals(MESSAGE_MAX_LENGTH, result.length)
        assertTrue(result.startsWith("abx"))
        assertTrue(result.endsWith("xc"))
    }

    @Test fun `LK-33 - khong cat doi emoji o cuoi phan duoc giu`() {
        val result = clampMessageInput("", "a".repeat(999) + "😀" + "b")
        assertEquals("a".repeat(999), result)
    }

    @Test fun `LK-33 - ViewModel nhan phan dau va bao da cat`() {
        val content = ContentTestRepository()
        val conv = SampleData.conversations.first()
        content.chat.value = Result.success(ChatData(conv, emptyList()))
        val vm = ChatViewModel(SavedStateHandle(mapOf("conversationId" to conv.id)), content, FakeAuthRepository(), FakeSocialRepository())

        vm.onAction(ChatAction.InputChanged("b".repeat(1200)))
        assertEquals(MESSAGE_MAX_LENGTH, vm.uiState.value.inputText.length)
        assertTrue(vm.uiState.value.isInputTruncated)
        assertTrue(vm.uiState.value.canSend)

        vm.onAction(ChatAction.InputChanged("xin chào"))
        assertEquals("xin chào", vm.uiState.value.inputText)
        assertFalse(vm.uiState.value.isInputTruncated)
    }

    // ---------- Thông báo: Đọc tất cả theo bộ lọc ----------

    private class CountingNotificationRepository(initial: List<AppNotification>) : NotificationRepository {
        val notices = MutableStateFlow(Result.success(initial))
        var markAllCalls = 0
        val markedIds = mutableListOf<String>()
        override fun observeNotifications(): Flow<Result<List<AppNotification>>> = notices
        override suspend fun markNotificationRead(id: String, read: Boolean): Result<Unit> {
            markedIds += id
            notices.value = Result.success(notices.value.getOrThrow().map { if (it.id == id) it.copy(isRead = read) else it })
            return Result.success(Unit)
        }
        override suspend fun markAllRead(): Result<Unit> {
            markAllCalls++
            notices.value = Result.success(notices.value.getOrThrow().map { it.copy(isRead = true) })
            return Result.success(Unit)
        }
        override suspend fun deleteNotification(id: String): Result<Unit> = Result.success(Unit)
    }

    private fun notice(id: String, type: NotificationType, read: Boolean) =
        AppNotification(id, type, nhat, null, "thông báo", Instant.now(), read, if (type == NotificationType.NEW_MESSAGE) "c_u_nhat" else null)

    private fun isRead(repo: CountingNotificationRepository, id: String) =
        repo.notices.value.getOrThrow().single { it.id == id }.isRead

    @Test fun `LK-22 - bo loc Ban be khong con muc chua doc thi an nut va khong danh dau tin nhan`() {
        val repo = CountingNotificationRepository(listOf(
            notice("msg", NotificationType.NEW_MESSAGE, read = false),
            notice("req", NotificationType.FRIEND_REQUEST, read = true)
        ))
        val vm = NotificationsViewModel(repo, FakeSocialRepository(), FakeAuthRepository())

        assertTrue(vm.uiState.value.unreadIn(NotificationFilter.FRIENDS).isEmpty()) // nút Đọc tất cả không hiện
        vm.onAction(NotificationsAction.MarkAllAsRead(NotificationFilter.FRIENDS))

        assertEquals(0, repo.markAllCalls)
        assertTrue(repo.markedIds.isEmpty())
        assertFalse(isRead(repo, "msg"))
    }

    @Test fun `LK-22 - Doc tat ca o bo loc Ban be chi danh dau thong bao ban be`() {
        val repo = CountingNotificationRepository(listOf(
            notice("msg", NotificationType.NEW_MESSAGE, read = false),
            notice("acc", NotificationType.FRIEND_ACCEPTED, read = false),
            notice("cmt", NotificationType.COMMENT, read = false)
        ))
        val vm = NotificationsViewModel(repo, FakeSocialRepository(), FakeAuthRepository())

        vm.onAction(NotificationsAction.MarkAllAsRead(NotificationFilter.FRIENDS))

        assertEquals(0, repo.markAllCalls)
        assertEquals(listOf("acc"), repo.markedIds)
        assertTrue(isRead(repo, "acc"))
        assertFalse(isRead(repo, "msg"))
        assertFalse(isRead(repo, "cmt"))
    }

    @Test fun `LK-22 - bo loc Tat ca va Chua doc van danh dau toan bo`() {
        val repo = CountingNotificationRepository(listOf(
            notice("msg", NotificationType.NEW_MESSAGE, read = false),
            notice("acc", NotificationType.FRIEND_ACCEPTED, read = false)
        ))
        val vm = NotificationsViewModel(repo, FakeSocialRepository(), FakeAuthRepository())

        vm.onAction(NotificationsAction.MarkAllAsRead(NotificationFilter.UNREAD))
        assertEquals(1, repo.markAllCalls)
        assertTrue(vm.uiState.value.unreadIn(NotificationFilter.ALL).isEmpty())

        // Không còn mục chưa đọc thì không gọi thêm lần nào
        vm.onAction(NotificationsAction.MarkAllAsRead(NotificationFilter.ALL))
        assertEquals(1, repo.markAllCalls)
    }

    @Test fun `NotificationFilter tach dung muc cho tung bo loc`() {
        val read = notice("r", NotificationType.FRIEND_REQUEST, read = true)
        val unreadMsg = notice("m", NotificationType.NEW_MESSAGE, read = false)
        assertTrue(NotificationFilter.ALL.includes(read) && NotificationFilter.ALL.includes(unreadMsg))
        assertFalse(NotificationFilter.UNREAD.includes(read))
        assertTrue(NotificationFilter.UNREAD.includes(unreadMsg))
        assertTrue(NotificationFilter.FRIENDS.includes(read))
        assertFalse(NotificationFilter.FRIENDS.includes(unreadMsg))
    }
}
