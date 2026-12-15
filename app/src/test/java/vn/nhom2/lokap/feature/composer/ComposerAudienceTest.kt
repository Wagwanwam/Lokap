package vn.nhom2.lokap.feature.composer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.PublishDelay
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.feature.LateGraphSocialRepository

/** Mục 14: hẹn giờ công khai và gửi riêng ngay trên màn soạn. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerAudienceTest {

    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("test")
        }
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
    }

    @After fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    private fun composer() = ComposerViewModel(
        posts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), FakeSocialRepository()
    ).apply { initImagePath("test.jpg") }

    private val friend = SampleData.users[1]

    @Test
    fun delayOnlyForPublic() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.THREE_DAYS))
        vm.onAction(ComposerAction.OnSelectAudience(Audience.FRIENDS))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(Audience.FRIENDS, drafts.single().audience)
        assertEquals(0, drafts.single().publishDelay.days)
    }

    @Test
    fun publicKeepsChosenDelay() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.THREE_DAYS))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(PublishDelay.THREE_DAYS, drafts.single().publishDelay)
    }

    @Test
    fun friendOptionsAreOnlyCurrentFriends() {
        val vm = composer()
        val friends = SampleSocialData.friendStatuses.value.filterValues { it == FriendStatus.FRIENDS }.keys
        assertEquals(friends, vm.uiState.value.friendOptions.map { it.id }.toSet())
        assertTrue(vm.uiState.value.friendOptions.any { it.id == friend.id && it.name == friend.displayName })
    }

    @Test
    fun directRecipientSwitchesAudience() {
        val vm = composer()
        val option = vm.uiState.value.friendOptions.first { it.id == friend.id }
        vm.onAction(ComposerAction.OnSelectDirectRecipient(option))
        assertEquals(Audience.DIRECT, vm.uiState.value.audience)
        assertEquals(option, vm.uiState.value.directRecipient)
        assertTrue(vm.uiState.value.canSend)
        vm.onAction(ComposerAction.OnSelectDirectRecipient(null))
        assertEquals(Audience.FRIENDS, vm.uiState.value.audience)
        assertNull(vm.uiState.value.directRecipient)
    }

    @Test
    fun directRecipientIsSentWithoutDelay() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.SEVEN_DAYS))
        vm.onAction(ComposerAction.OnSelectDirectRecipient(vm.uiState.value.friendOptions.first { it.id == friend.id }))
        vm.onAction(ComposerAction.OnSendClick)
        val draft = drafts.single()
        assertEquals(Audience.DIRECT, draft.audience)
        assertEquals(friend.id, draft.recipientId)
        assertEquals(PublishDelay.NOW, draft.publishDelay)
    }

    @Test
    fun recipientFromChatIsLocked() {
        val vm = composer()
        vm.initDirectRecipient(DirectRecipient(friend.id, friend.displayName))
        vm.onAction(ComposerAction.OnSelectDirectRecipient(null))
        assertEquals(friend.id, vm.uiState.value.directRecipient?.id)
        assertTrue(vm.uiState.value.isDirectLocked)
    }

    @Test
    fun strangerCannotBeChosen() {
        val vm = composer()
        val stranger = SampleSocialData.friendStatuses.value.entries.first { it.value != FriendStatus.FRIENDS }.key
        vm.onAction(ComposerAction.OnSelectDirectRecipient(DirectRecipient(stranger, "Người lạ")))
        assertNull(vm.uiState.value.directRecipient)
        assertEquals(Audience.FRIENDS, vm.uiState.value.audience)
    }

    @Test
    fun audienceSummaryText() {
        val state = ComposerUiState(friendOptions = List(12) { DirectRecipient("$it", "Bạn $it") })
        assertEquals("Bạn bè (12)", state.audienceSummary)
        assertEquals("Riêng: Bình", state.copy(
            audience = Audience.DIRECT, directRecipient = DirectRecipient("binh", "Bình")
        ).audienceSummary)
        val public = state.copy(audience = Audience.PUBLIC)
        assertEquals("Công khai", public.audienceSummary)
        assertEquals("Công khai sau 3 ngày", public.copy(publishDelay = PublishDelay.THREE_DAYS).audienceSummary)
    }

    @Test
    fun audienceSummaryHidesCountUntilFriendsLoaded() {
        val social = LateGraphSocialRepository()
        val vm = ComposerViewModel(
            posts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), social
        )
        assertEquals("Bạn bè", vm.uiState.value.audienceSummary)
        // Đã biết có 1 bạn nhưng chưa tra được tên: chưa phải là 0
        social.graphState.value = SocialGraph(mapOf(friend.id to FriendStatus.FRIENDS), isLoaded = true)
        assertEquals("Bạn bè", vm.uiState.value.audienceSummary)
        social.graphState.value = SocialGraph(
            mapOf(friend.id to FriendStatus.FRIENDS), mapOf(friend.id to friend), isLoaded = true
        )
        assertEquals("Bạn bè (1)", vm.uiState.value.audienceSummary)
        social.graphState.value = SocialGraph(isLoaded = true)
        assertEquals("Bạn bè (0)", vm.uiState.value.audienceSummary)
    }

    @Test
    fun audienceSummaryDescribesChoice() {
        val vm = composer()
        assertEquals("Bạn bè (${vm.uiState.value.friendOptions.size})", vm.uiState.value.audienceSummary)
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        assertEquals("Công khai", vm.uiState.value.audienceSummary)
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.THREE_DAYS))
        assertEquals("Công khai sau 3 ngày", vm.uiState.value.audienceSummary)
        vm.onAction(ComposerAction.OnSelectDirectRecipient(vm.uiState.value.friendOptions.first { it.id == friend.id }))
        assertEquals("Riêng: ${friend.displayName}", vm.uiState.value.audienceSummary)
    }
}
