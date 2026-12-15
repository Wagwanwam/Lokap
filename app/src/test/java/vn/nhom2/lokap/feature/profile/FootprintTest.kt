package vn.nhom2.lokap.feature.profile

import androidx.lifecycle.SavedStateHandle
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.*
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.ContentTestRepository

@OptIn(ExperimentalCoroutinesApi::class)
class FootprintTest {
    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = SampleData.currentUser
    }

    @After fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = null
        Dispatchers.resetMain()
    }

    private fun person(status: FriendStatus) = SampleSocialData.directoryUsers.first {
        it.id != SampleData.currentUser.id && SampleSocialData.getFriendStatus(it.id) == status
    }

    private fun profile(user: User, vararg photos: Post) = ProfileViewModel(
        SavedStateHandle(mapOf("userId" to user.id)), FakeAuthRepository(), ContentTestRepository(),
        FakeSocialRepository(), object : PostRepository by FakePostRepository() {
            override fun observeUserPosts(userId: String) = flowOf(photos.map { it.copy(author = user) })
        },
        FakeLandmarkRepository()
    )

    private val hue = SampleData.posts.first().copy(
        audience = Audience.PUBLIC, sendState = PostSendState.SENT, publicVisibleAt = Instant.EPOCH,
        location = PostLocation(LocationLevel.PLACE, "hue", "Huế", "p", "Phường", "Cầu", "cau", 16.46, 107.59),
        imageUrl = "popular", reactions = listOf(Reaction("❤", 4))
    )

    @Test fun provinceCardAndBubbleCarryProfileId() = runTest {
        val friend = person(FriendStatus.FRIENDS)
        val vm = profile(friend, hue)
        vm.onAction(ProfileAction.ClickProvinceCard("hue"))
        val card = vm.effects.first() as ProfileEffect.NavigateToRegionAlbum
        assertEquals(friend.id, card.userId)
        assertEquals("hue", card.provinceCode)
        vm.onAction(ProfileAction.ClickMapBubble(vm.uiState.value.mapBubbles.single()))
        assertEquals(card, vm.effects.first())
    }

    @Test fun pendingPostsNotCounted() {
        val state = profile(SampleData.currentUser, hue.copy(sendState = PostSendState.PENDING),
            hue.copy(id = "failed", sendState = PostSendState.FAILED)).uiState.value
        assertTrue(state.showFootprints)
        assertEquals(2, state.visiblePosts.size)
        assertEquals(0, state.visitedProvincesCount)
        assertTrue(state.mapBubbles.isEmpty())
        assertTrue(state.landmarks.isEmpty())
    }

    @Test fun strangerSeesNoFootprints() {
        val vm = profile(person(FriendStatus.NONE), hue)
        vm.onAction(ProfileAction.SelectTab(ProfileTab.FOOTPRINTS))
        val state = vm.uiState.value
        assertEquals(1, state.visiblePosts.size)
        assertFalse(state.showFootprints)
        assertTrue(state.visitedProvinces.isEmpty() && state.mapBubbles.isEmpty() && state.landmarks.isEmpty())
        assertEquals(ProfileTab.PHOTOS, state.selectedTab)
    }

    @Test fun friendSeesProvinceFootprints() {
        val friend = person(FriendStatus.FRIENDS)
        val vm = profile(friend, hue.copy(id = "new", imageUrl = "new", reactions = emptyList(),
            takenAt = hue.takenAt.plusSeconds(1)), hue)
        val state = vm.uiState.value
        assertTrue(state.showFootprints)
        assertEquals(MapBubbleType.PROVINCE, state.mapBubbles.single().type)
        assertEquals("popular", state.mapBubbles.single().coverImageUrl)
        assertEquals("popular", state.visitedProvinces.single().photoUrls.first())
        assertTrue(state.landmarks.isEmpty())
        vm.onAction(ProfileAction.SelectTab(ProfileTab.FOOTPRINTS))
        assertEquals(ProfileTab.FOOTPRINTS, vm.uiState.value.selectedTab)
        vm.onAction(ProfileAction.Unfriend)
        assertFalse(vm.uiState.value.showFootprints)
        assertTrue(vm.uiState.value.mapBubbles.isEmpty())
        assertEquals(ProfileTab.PHOTOS, vm.uiState.value.selectedTab)
    }

    @Test fun coverFallbackStaysOutOfPublicLandmarks() {
        val future = hue.copy(publicVisibleAt = Instant.MAX)
        val now = Instant.EPOCH
        assertEquals(future, pickCover(listOf(future), now))
        assertNull(pickLandmarkCover(listOf(future), now))
        assertEquals(hue, pickCover(listOf(future.copy(reactions = listOf(Reaction("❤", 9))), hue), now))
    }
}
