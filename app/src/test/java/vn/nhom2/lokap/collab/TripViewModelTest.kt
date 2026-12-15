package vn.nhom2.lokap.collab

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.collab.FakeTripRepository.Failure
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripHome
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripInvite
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.TripStage
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.feature.trip.SelectedImage
import vn.nhom2.lokap.feature.trip.TripAction
import vn.nhom2.lokap.feature.trip.TripEffect
import vn.nhom2.lokap.feature.trip.TripUi
import vn.nhom2.lokap.feature.trip.TripViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class TripViewModelTest {
    private val user = MutableStateFlow<User?>(User("binh", "binh", "Bình", null))
    private val auth = object : AuthRepository by FakeAuthRepository() {
        override val currentUser = user
    }
    private val me = TripMember("binh", "join", "contributor", Instant.EPOCH)
    private val album = TripAlbum(
        info = TripInfo("trip", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"), me = me, members = listOf(me),
        stages = listOf(TripStage("hue", "Huế", "2026-12-15", 0), TripStage("hoian", "Hội An", "2026-12-16", 1)),
        photos = emptyList(), requests = emptyList(), more = true
    )
    private val repo = FakeTripRepository(album)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun opened(vararg paths: String) = TripViewModel(repo, auth).apply {
        load("trip")
        onAction(TripAction.Choose(paths.map { SelectedImage(it) }))
    }

    @Test
    fun changingStageAfterFailureStillSends() {
        val vm = opened("a.jpg")
        repo.failures += Failure.BEFORE_SAVE
        vm.onAction(TripAction.Send("hue", ""))
        assertEquals(1, vm.ui.value.selection.size)

        vm.onAction(TripAction.Send("hoian", ""))

        assertEquals(listOf("hoian"), repo.stored.values.toList())
        assertTrue(vm.ui.value.notice.orEmpty(), vm.ui.value.selection.isEmpty())
    }

    @Test
    fun lostResponseThenNewStageDoesNotDuplicatePhoto() {
        val vm = opened("a.jpg", "b.jpg")
        repo.failures += Failure.AFTER_SAVE
        vm.onAction(TripAction.Send("hue", ""))

        vm.onAction(TripAction.Send("hoian", ""))

        assertEquals("a.jpg đã ở chặng cũ, không gửi lại", listOf("hue", "hoian"), repo.stored.values.toList())
        assertEquals(listOf("a.jpg", "b.jpg"), repo.paths)
        assertTrue(vm.ui.value.selection.isEmpty())
        assertTrue(vm.ui.value.notice.orEmpty(), "1 ảnh đã ở chặng chọn lần trước" in vm.ui.value.notice.orEmpty())
    }

    @Test
    fun sameStageRetryKeepsIdAndSendsOnce() {
        val vm = opened("a.jpg")
        val id = vm.ui.value.selection.single().id
        repo.failures += Failure.AFTER_SAVE
        vm.onAction(TripAction.Send("hue", ""))
        vm.onAction(TripAction.Send("hue", ""))
        assertEquals(mapOf(id to "hue"), repo.stored)
        assertTrue(vm.ui.value.selection.isEmpty())
    }

    @Test
    fun partialFailureKeepsOnlyUnsentPhotos() {
        val vm = opened("a.jpg", "b.jpg", "c.jpg")
        repo.failures += listOf(null, Failure.BEFORE_SAVE)
        vm.onAction(TripAction.Send("hue", ""))
        assertEquals(listOf("a.jpg"), repo.paths)
        assertEquals(listOf("b.jpg", "c.jpg"), vm.ui.value.selection.map { it.path })
        assertFalse(vm.ui.value.busy)
    }

    @Test
    fun switchingAccountStopsSending() {
        val vm = opened("a.jpg")
        repo.gate = CompletableDeferred()
        vm.onAction(TripAction.Send("hue", ""))
        user.value = User("chi", "chi", "Chi", null)
        repo.gate!!.complete(Unit)
        assertTrue(repo.stored.isEmpty())
        assertEquals(TripUi(), vm.ui.value)
    }

    @Test
    fun loadingMoreKeepsAlbumOnScreen() = runTest {
        val vm = opened()
        val seen = mutableListOf<TripAlbum?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ui.collect { seen += it.album } }
        vm.onAction(TripAction.More)
        assertEquals(2, repo.pages?.value)
        assertEquals("không mở lại toàn bộ album", 1, repo.observed)
        assertFalse(null in seen)
        assertNotNull(vm.ui.value.album)
    }

    @Test
    fun tappingMoreTwiceLoadsOnePage() {
        val vm = opened()
        vm.onAction(TripAction.More)
        vm.onAction(TripAction.More)
        assertEquals(2, repo.pages?.value)

        repo.albums.value = album.copy(photos = listOf(TripPhoto("p", "binh", "join", "hue", Instant.EPOCH, "url")))
        vm.onAction(TripAction.More)
        assertEquals("trang trước về rồi thì tải tiếp được", 3, repo.pages?.value)
    }

    @Test
    fun returningFromPickerKeepsAlbumWithoutReopening() = runTest {
        val vm = opened()
        val seen = mutableListOf<TripAlbum?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ui.collect { seen += it.album } }
        vm.pause()
        assertNotNull("che màn không xoá album", vm.ui.value.album)
        vm.load("trip")
        assertFalse("không hiện lại màn chờ", null in seen)
        assertEquals(2, repo.observed)
    }

    @Test
    fun albumWithoutStagesSendsToCommonStage() {
        repo.albums.value = album.copy(stages = emptyList())
        val vm = opened("a.jpg")
        vm.onAction(TripAction.Send("trip", ""))
        assertEquals(listOf("trip"), repo.defaultStages)
        assertEquals(listOf("trip"), repo.stored.values.toList())
        assertTrue(vm.ui.value.selection.isEmpty())
    }

    @Test
    fun oldViewerRoleCanSend() {
        repo.albums.value = album.copy(me = me.copy(role = "viewer"))
        val vm = opened("a.jpg")
        vm.onAction(TripAction.Send("hue", ""))
        assertEquals(listOf("hue"), repo.stored.values.toList())
        assertTrue(repo.defaultStages.isEmpty())
    }

    @Test
    fun joiningOpensAlbumAtOnce() = runTest {
        repo.invite = TripInvite("a".repeat(64), "trip", "", Instant.EPOCH, false)
        val vm = TripViewModel(repo, auth)
        val effects = mutableListOf<TripEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }
        vm.load(key = "a".repeat(64))
        vm.onAction(TripAction.Join)
        assertEquals(listOf("trip"), repo.joined)
        assertEquals(listOf<TripEffect>(TripEffect.Open("trip")), effects)
    }

    @Test
    fun losingAccessClearsAlbum() {
        val vm = opened()
        repo.albums.value = null
        assertNull(vm.ui.value.album)
    }

    private val twoAlbums = TripHome(albums = listOf(
        TripInfo("a", "Đà Lạt", "2026-12-20", "2026-12-22", "Asia/Ho_Chi_Minh"),
        TripInfo("b", "Huế", "2026-12-24", "2026-12-25", "Asia/Ho_Chi_Minh")
    ))

    @Test
    fun listShowsCoversAfterLoading() {
        repo.homeResult = twoAlbums
        repo.coverResult = mapOf("a" to "https://res.cloudinary.com/x/a.jpg")
        val vm = TripViewModel(repo, auth)
        vm.load()
        val home = checkNotNull(vm.ui.value.home)
        assertEquals(2, home.albums.size)
        assertEquals(mapOf("a" to "https://res.cloudinary.com/x/a.jpg"), home.covers)
    }

    @Test
    fun coverFailureKeepsList() {
        repo.homeResult = twoAlbums
        repo.coverError = java.io.IOException("mất mạng")
        val vm = TripViewModel(repo, auth)
        vm.load()
        val home = checkNotNull(vm.ui.value.home)
        assertEquals(2, home.albums.size)
        assertTrue(home.covers.isEmpty())
        assertNull(vm.ui.value.notice)
    }
}
