package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.data.fake.*
import vn.nhom2.lokap.data.local.PersistentAccountContactRepository
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.PublishDelay
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.UnsyncedPosts
import vn.nhom2.lokap.domain.repository.observeMapPosts
import vn.nhom2.lokap.feature.composer.ComposerAction
import vn.nhom2.lokap.feature.composer.ComposerEffect
import vn.nhom2.lokap.feature.composer.ComposerViewModel
import vn.nhom2.lokap.feature.map.MapAction
import vn.nhom2.lokap.feature.map.MapAudienceFilter
import vn.nhom2.lokap.feature.map.MapEffect
import vn.nhom2.lokap.feature.map.MapViewModel
import vn.nhom2.lokap.feature.region.RegionAlbumViewModel
import vn.nhom2.lokap.feature.region.RegionAudienceFilter
import vn.nhom2.lokap.feature.settings.SettingsAction
import vn.nhom2.lokap.feature.settings.SettingsViewModel
import vn.nhom2.lokap.feature.settings.logoutPendingNotes

/** Kiểm thử 14/12: 10 tình huống lỗi trên điện thoại (mục 1, 2, 3, 7, 9 ở tầng giao diện). */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu1412Test {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dispatcher: TestDispatcher

    @Before fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun daNangPost(id: String, author: User, audience: Audience = Audience.FRIENDS) =
        SampleData.posts.first().copy(
            id = id, author = author, audience = audience, sendState = PostSendState.SENT, publicVisibleAt = null,
            location = SampleData.posts.first().location.copy(
                level = LocationLevel.PROVINCE, provinceCode = "da-nang", provinceName = "Đà Nẵng",
                wardCode = null, wardName = null, placeName = null, landmarkId = null, lat = 16.05, lng = 108.2
            )
        )

    // ---------- Mục 1: đăng hơn 50 ảnh, ảnh cũ vẫn trên bản đồ ----------

    @Test fun `muc 1 - anh cu cua minh da roi feed 50 bai van nam tren ban do`() = runTest(dispatcher) {
        val me = FakeAuthRepository().currentUser.value!!
        val newest = (1..50).map { daNangPost("new$it", me) }
        val old = daNangPost("old", me)
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(newest) // feed chỉ giữ 50 bài mới nhất
            override val publicPosts = flowOf(emptyList<Post>())
            override val ownPosts = flowOf(newest + old) // Room vẫn còn bài cũ của mình
        }
        val ids = repo.observeMapPosts().first().map { it.id }
        assertTrue("ảnh cũ phải còn trên bản đồ", "old" in ids)
        assertEquals(51, ids.size)
    }

    // ---------- Mục 2: lọc ảnh của riêng B rồi mở album ----------

    @Test fun `muc 2 - mo album tu ban do dang loc mot nguoi ban thi album chi co anh cua nguoi do`() = runTest(dispatcher) {
        val auth = FakeAuthRepository()
        val social = FakeSocialRepository()
        val friendIds = social.graph.value.statuses.filterValues { it == vn.nhom2.lokap.domain.model.FriendStatus.FRIENDS }.keys.toList()
        assertTrue("dữ liệu mẫu cần ít nhất 2 bạn", friendIds.size >= 2)
        val b = social.graph.value.users.getValue(friendIds[0])
        val c = social.graph.value.users.getValue(friendIds[1])
        val posts = listOf(daNangPost("b1", b), daNangPost("c1", c), daNangPost("mine", auth.currentUser.value!!))
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(posts)
            override val publicPosts = flowOf(emptyList<Post>())
        }

        val map = MapViewModel(FakeLocationRepository(), repo, social, FakeLandmarkRepository(), auth)
        advanceUntilIdle()
        map.onAction(MapAction.OnFriendFilterChange(b.id))
        val effects = mutableListOf<MapEffect>()
        val job = launch { map.effect.collect { effects += it } }
        map.onAction(MapAction.OnOpenRegionAlbumClick("PROVINCE", "da-nang"))
        advanceUntilIdle()
        job.cancel()
        val open = effects.filterIsInstance<MapEffect.NavigateToRegionAlbum>().single()
        assertEquals("FRIENDS", open.filter)
        assertEquals(b.id, open.friendId)

        val album = RegionAlbumViewModel(
            SavedStateHandle(mapOf("level" to open.level, "code" to open.code, "filter" to open.filter, "friendId" to open.friendId)),
            repo, social, auth
        )
        advanceUntilIdle()
        assertEquals(RegionAudienceFilter.FRIENDS, album.uiState.value.filter)
        assertEquals(listOf("b1"), album.uiState.value.displayedPosts.map { it.id })
        assertEquals(b.displayName, album.uiState.value.friendName)

        // Chạm "Bạn bè" thì bỏ lọc một người: thấy mọi bạn + mình
        album.onAction(vn.nhom2.lokap.feature.region.RegionAlbumAction.OnFilterSelected(RegionAudienceFilter.FRIENDS))
        assertNull(album.uiState.value.friendId)
        assertEquals(setOf("b1", "c1", "mine"), album.uiState.value.displayedPosts.map { it.id }.toSet())
    }

    @Test fun `muc 2 - ban do de Tat ca thi album van mo Tat ca nhu cu`() = runTest(dispatcher) {
        val map = MapViewModel(FakeLocationRepository(), FakePostRepository(), FakeSocialRepository(), FakeLandmarkRepository(), FakeAuthRepository())
        val effects = mutableListOf<MapEffect>()
        val job = launch { map.effect.collect { effects += it } }
        map.onAction(MapAction.OnAudienceFilterChange(MapAudienceFilter.ALL))
        map.onAction(MapAction.OnOpenRegionAlbumClick("PROVINCE", "da-nang"))
        advanceUntilIdle()
        job.cancel()
        assertEquals(MapEffect.NavigateToRegionAlbum("PROVINCE", "da-nang"), effects.filterIsInstance<MapEffect.NavigateToRegionAlbum>().single())
    }

    // ---------- Mục 3: xoá khi mất mạng rồi đăng xuất ----------

    @Test fun `muc 3 - dang xuat thu xoa not truoc roi moi dang xuat, hop thoai bao viec con do`() = runTest(dispatcher) {
        val calls = mutableListOf<String>()
        val auth = object : vn.nhom2.lokap.domain.repository.AuthRepository by FakeAuthRepository() {
            override suspend fun logout() { calls += "logout" }
        }
        val posts = object : PostRepository by FakePostRepository() {
            override suspend fun unsyncedPosts() = UnsyncedPosts(pendingSends = 1, pendingDeletes = 2)
            override suspend fun flushPendingDeletes() { calls += "flush" }
        }
        val vm = SettingsViewModel(
            auth, FakeSettingsRepository(), FakeSocialRepository(), TestDeviceSettingsRepository(),
            TestAppCacheRepository(), PersistentAccountContactRepository(TestContactPreferences()), posts
        )
        vm.onAction(SettingsAction.OpenLogoutDialog)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.logoutPendingDeletes)
        assertEquals(1, vm.uiState.value.logoutPendingSends)
        vm.onAction(SettingsAction.ConfirmLogout)
        advanceUntilIdle()
        assertEquals(listOf("flush", "logout"), calls)
        // ViewModel nghe ThemeManager trên Main: huỷ để không rò sang test khác
        vm.viewModelScope.cancel()
    }

    @Test fun `muc 3 - bam dang xuat hai lan hay roi man giua chung van dang xuat dung mot lan`() = runTest(dispatcher) {
        val calls = mutableListOf<String>()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val auth = object : vn.nhom2.lokap.domain.repository.AuthRepository by FakeAuthRepository() {
            override suspend fun logout() { calls += "logout" }
        }
        val posts = object : PostRepository by FakePostRepository() {
            // Mạng chậm: xoá nốt chưa xong
            override suspend fun flushPendingDeletes() { calls += "flush"; gate.await() }
        }
        val vm = SettingsViewModel(
            auth, FakeSettingsRepository(), FakeSocialRepository(), TestDeviceSettingsRepository(),
            TestAppCacheRepository(), PersistentAccountContactRepository(TestContactPreferences()), posts
        )
        vm.onAction(SettingsAction.ConfirmLogout)
        vm.onAction(SettingsAction.ConfirmLogout)
        assertTrue(vm.uiState.value.isLoggingOut)
        // Người dùng bấm Back: màn Cài đặt bị huỷ trong lúc chờ
        vm.viewModelScope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("flush", "logout"), calls)
    }

    @Test fun `muc 3 - noi dung canh bao dang xuat`() {
        assertTrue(logoutPendingNotes(0, 0).isEmpty())
        val notes = logoutPendingNotes(pendingSends = 1, pendingDeletes = 2)
        assertEquals(2, notes.size)
        assertTrue(notes[0].startsWith("2 ảnh chưa xoá xong"))
        assertTrue(notes[1].startsWith("1 ảnh chưa gửi"))
    }

    // ---------- Mục 7 và 9: màn soạn bài ----------

    private val drafts = mutableListOf<PostDraft>()
    private val composerPosts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("p")
        }
    }

    private fun composer() = ComposerViewModel(composerPosts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository())
        .apply { initImagePath("/cache/goc.jpg") }

    @Test fun `muc 7 - chon khung thi anh gui di la anh da ve khung, gio chup doc tu anh goc`() = runTest(dispatcher) {
        val vm = composer()
        vm.uiState.first { it.canSend }
        val rendered = tmp.newFile("lokap_stamp_1.jpg")
        vm.onAction(ComposerAction.OnSendStamped(rendered.path))
        advanceUntilIdle()
        val draft = drafts.single()
        assertEquals(rendered.path, draft.imagePath)
        assertEquals("/cache/goc.jpg", draft.captureSourcePath)
        assertFalse("bản vẽ tạm được dọn sau khi vào hàng đợi", rendered.exists())
    }

    @Test fun `muc 7 - ve khung loi thi bao loi, khong lang le gui anh goc`() = runTest(dispatcher) {
        val vm = composer()
        vm.uiState.first { it.canSend }
        val effects = mutableListOf<ComposerEffect>()
        val job = launch { vm.effects.collect { effects += it } }
        vm.onAction(ComposerAction.OnSendStamped(null))
        advanceUntilIdle()
        job.cancel()
        assertTrue(drafts.isEmpty())
        assertTrue(effects.any { it is ComposerEffect.ShowMessage })
        assertFalse(vm.uiState.value.isSubmitting)
    }

    @Test fun `muc 7 - khong chon khung thi gui anh goc nhu cu`() = runTest(dispatcher) {
        val vm = composer()
        vm.uiState.first { it.canSend }
        vm.onAction(ComposerAction.OnSendClick)
        advanceUntilIdle()
        assertEquals("/cache/goc.jpg", drafts.single().imagePath)
        assertNull(drafts.single().captureSourcePath)
    }

    @Test fun `muc 9 - hen gio cong khai 3 ngay di vao bai gui`() = runTest(dispatcher) {
        val vm = composer()
        vm.uiState.first { it.canSend }
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.THREE_DAYS))
        vm.onAction(ComposerAction.OnSendClick)
        advanceUntilIdle()
        assertEquals(PublishDelay.THREE_DAYS, drafts.single().publishDelay)
    }

    @Test fun `muc 9 - doi ve Ban be thi khong hen gio`() = runTest(dispatcher) {
        val vm = composer()
        vm.uiState.first { it.canSend }
        vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
        vm.onAction(ComposerAction.OnSelectPublishDelay(PublishDelay.SEVEN_DAYS))
        vm.onAction(ComposerAction.OnSelectAudience(Audience.FRIENDS))
        vm.onAction(ComposerAction.OnSendClick)
        advanceUntilIdle()
        assertEquals(PublishDelay.NOW, drafts.single().publishDelay)
    }
}
