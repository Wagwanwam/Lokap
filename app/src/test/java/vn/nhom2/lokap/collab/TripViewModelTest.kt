package vn.nhom2.lokap.collab

import java.time.Instant
import vn.nhom2.lokap.domain.collab.*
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
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.TripStage
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.feature.trip.SelectedImage
import vn.nhom2.lokap.feature.trip.TripAction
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
        photos = emptyList(), invites = emptyList(), requests = emptyList(), more = true
    )
    private val repo = FakeTripRepository(album)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun opened(vararg paths: String) = TripViewModel(repo, auth, repo).apply {
        load("trip")
        onAction(TripAction.Choose(paths.map { SelectedImage(it) }))
    }

    private fun TripViewModel.retry(key: String, stage: String) {
        onAction(TripAction.Stop(key,false))
        onAction(TripAction.Retry(repo.row(key),album.target(),stage))
    }

    @Test fun changingStageAfterFailureStillSends() = runTest {
        val vm = opened("a.jpg")
        repo.failures += Failure.BEFORE_SAVE
        vm.onAction(TripAction.Send("hue",""))
        val id = repo.outbox.value.single().key
        repo.deliver(id)
        assertEquals(DraftStatus.QUEUED,repo.row(id).status)
        vm.retry(id,"hoian")
        repo.deliver(id)
        assertEquals(listOf("hoian"),repo.stored.values.toList())
        assertTrue(vm.ui.value.selection.isEmpty())
    }

    @Test fun A1_stoppingAfterLostResponseSaysPhotoIsInAlbum() = runTest {
        val vm = opened("a.jpg","b.jpg")
        repo.failures += Failure.AFTER_SAVE
        vm.onAction(TripAction.Send("hue",""))
        val (first,second) = repo.outbox.value.map { it.key }
        repo.deliver(first)
        vm.onAction(TripAction.Stop(first,true))
        assertEquals("Đã gửi ảnh",vm.ui.value.notice)
        vm.retry(second,"hoian")
        repo.deliver(second)
        assertEquals(listOf("hue","hoian"),repo.stored.values.toList())
        assertEquals(listOf("a.jpg","b.jpg"),repo.paths)
        assertTrue(vm.ui.value.drafts.isEmpty())
    }

    @Test fun sameStageRetryKeepsIdAndSendsOnce() = runTest {
        val vm = opened("a.jpg")
        val id = vm.ui.value.selection.single().id
        repo.failures += Failure.AFTER_SAVE
        vm.onAction(TripAction.Send("hue",""))
        repeat(2) { repo.deliver(id) }
        assertEquals(mapOf(id to "hue"), repo.stored)
        assertTrue(vm.ui.value.drafts.isEmpty())
    }

    @Test fun partialFailureKeepsOnlyUnsentPhotos() = runTest {
        val vm = opened("a.jpg","b.jpg","c.jpg")
        repo.failures += listOf(null,Failure.BEFORE_SAVE)
        vm.onAction(TripAction.Send("hue",""))
        val rows = repo.outbox.value
        assertEquals(listOf(0,1,2),rows.map { it.position })
        rows.take(2).forEach { repo.deliver(it.key) }
        assertEquals(listOf("a.jpg"),repo.paths)
        assertEquals(setOf("b.jpg","c.jpg"),vm.ui.value.drafts.map { it.path }.toSet())
        assertFalse(vm.ui.value.busy)
    }

    @Test fun switchingAccountStopsSending() = runTest {
        val vm = opened("a.jpg")
        repo.gate = CompletableDeferred()
        vm.onAction(TripAction.Send("hue",""))
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            repo.deliver(repo.outbox.value.single().key) { user.value?.id == "binh" }
        }
        user.value = User("chi","chi","Chi",null)
        repo.gate!!.complete(Unit)
        job.join()
        assertTrue(repo.stored.isEmpty())
        assertEquals(TripUi(),vm.ui.value)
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
    fun losingAccessClearsAlbum() {
        val vm = opened()
        repo.albums.value = null
        assertNull(vm.ui.value.album)
    }

    @Test fun B3_rotationDoesNotImportComposerTwice() {
        val vm = opened()
        vm.receiveComposer("a.jpg")
        assertEquals(1, vm.ui.value.selection.size)
        vm.onAction(TripAction.Send("hue", ""))
        vm.pause()
        vm.load("trip")
        vm.receiveComposer("a.jpg")
        assertTrue(vm.ui.value.selection.isEmpty())
    }

    @Test fun B6_offlineHidesContentAndExplainsWhy() {
        val vm = opened()
        repo.albums.value = null
        vm.network(false)
        assertNull(vm.ui.value.album)
        assertTrue(vm.ui.value.offline)
        vm.network(true)
        repo.albums.value = album
        assertFalse(vm.ui.value.offline)
        assertNotNull(vm.ui.value.album)
    }

    @Test fun D03_offlineSelectionAndManualQueueSurviveNewScreen() {
        val vm = opened()
        vm.network(false)
        vm.onAction(TripAction.Choose(listOf(SelectedImage("test.jpg"))))
        val item = vm.ui.value.drafts.single()
        assertEquals(DraftStatus.LOCAL,item.status)
        vm.onAction(TripAction.Retry(item,album.target(),"hue"))
        val reopened = TripViewModel(repo,auth,repo)
        assertEquals(DraftStatus.QUEUED,reopened.ui.value.drafts.single().status)
        assertTrue(repo.stored.isEmpty())
    }

    @Test fun D03_otherScreenRemovingADraftClearsItsSelection() {
        val first = opened("photo.jpg")
        val key = first.ui.value.selection.single().id
        val second = TripViewModel(repo,auth,repo)
        second.onAction(TripAction.Stop(key,true))
        assertTrue(first.ui.value.drafts.isEmpty())
        assertTrue(first.ui.value.selection.isEmpty())
    }

    @Test fun D03_otherScreenQueuingADraftDoesNotLeaveASendButton() {
        val first = opened("photo.jpg")
        val draft = first.ui.value.drafts.single()
        val second = TripViewModel(repo,auth,repo)
        second.onAction(TripAction.Retry(draft,album.target(),"hue"))
        assertEquals(DraftStatus.QUEUED,first.ui.value.drafts.single().status)
        assertTrue(first.ui.value.selection.isEmpty())
    }

    @Test fun D08_offerKeepsOwnerAndCanBeWithdrawn() {
        val vm = opened()
        val chi = TripMember("chi","j-chi","editor",Instant.EPOCH)
        vm.onAction(TripAction.Offer(chi))
        assertTrue("vẫn là chủ" in vm.ui.value.notice!!)
        vm.onAction(TripAction.Offer(null))
        assertEquals(listOf(chi,null),repo.offers)
        vm.onAction(TripAction.Answer(false))
        assertEquals("Đã từ chối",vm.ui.value.notice)
        vm.onAction(TripAction.Answer(true))
        assertEquals(listOf(false,true),repo.answers)
    }

    @Test fun D08_closedAlbumTakesNoMorePhotos() = runTest {
        val vm = opened("a.jpg")
        vm.onAction(TripAction.Close)
        assertTrue(vm.ui.value.album!!.info.closed)
        assertTrue("không còn nơi nhận ảnh trong danh sách chọn",vm.ui.value.targets.isEmpty())
        vm.onAction(TripAction.Send("hue",""))
        assertEquals(DraftStatus.LOCAL,repo.outbox.value.single().status)
    }

    // ---------- 2c-2: bìa, bình chọn, quyền in ----------

    private val editor = me.copy(role = "editor")
    private fun picture(id: String, at: Long) = TripPhoto(id, "binh", "join", "hue", Instant.ofEpochSecond(at), "url-$id")
    private val a = picture("a", 1)
    private val b = picture("b", 2)
    private fun choosing(version: Int = 4): TripViewModel {
        repo.albums.value = album.copy(me = editor, members = listOf(editor), photos = listOf(a, b),
            info = album.info.copy(cover = version))
        return TripViewModel(repo, auth, repo).apply { load("trip") }
    }

    @Test fun D05_lateCoverKeepsBothAndIDecide() {
        val vm = choosing()
        // Chi mở màn chọn lúc bản 4, An lưu trước thành bản 5.
        repo.coverBy("an", b)
        vm.onAction(TripAction.Cover(a, base = 4))
        assertEquals("bìa của An còn nguyên", "b", vm.ui.value.album?.cover?.photo?.id)
        assertEquals("a", vm.ui.value.cover?.photo)

        vm.onAction(TripAction.Cover(a, base = 5))
        assertEquals(6, vm.ui.value.album?.info?.cover)
        assertEquals("a", vm.ui.value.album?.cover?.photo?.id)
        assertNull(vm.ui.value.cover)
    }

    @Test fun D05_keepingTheOtherCoverDropsMine() {
        val vm = choosing()
        repo.coverBy("an", b)
        vm.onAction(TripAction.Cover(a, base = 4))
        vm.onAction(TripAction.DropCover)
        assertNull(vm.ui.value.cover)
        assertEquals(5, vm.ui.value.album?.info?.cover)
    }

    @Test fun D05_unsavedCoverSurvivesRestart() {
        val first = choosing()
        repo.coverFailure = Failure.BEFORE_SAVE
        first.onAction(TripAction.Cover(a, base = 4))
        assertEquals(4, repo.albums.value?.info?.cover)
        val reopened = TripViewModel(repo, auth, repo).apply { load("trip") }
        assertEquals(CoverDraft("trip", 4, "a", "join", "binh"), reopened.ui.value.cover)
    }

    @Test fun D05_lostResponseClearsTheDraftByItself() {
        val vm = choosing()
        repo.coverFailure = Failure.AFTER_SAVE
        vm.onAction(TripAction.Cover(a, base = 4))
        vm.load("trip")
        assertNull(vm.ui.value.cover)
        assertEquals("chỉ một bản mới", 5, vm.ui.value.album?.info?.cover)
    }

    @Test fun D06_contributorCannotSetCover() {
        val vm = choosing()
        repo.albums.value = repo.albums.value?.copy(me = me)
        vm.onAction(TripAction.Cover(a, base = 4))
        assertEquals(4, repo.albums.value?.info?.cover)
        assertNull(vm.ui.value.cover)
    }

    @Test fun D06_votingAgainOnTheSamePhotoTakesTheVoteBack() {
        val vm = choosing()
        vm.onAction(TripAction.Votes)
        assertEquals(emptyMap<String, String>(), vm.ui.value.votes)
        vm.onAction(TripAction.Vote(a))
        vm.onAction(TripAction.Vote(b))
        assertEquals(mapOf("join" to "b"), vm.ui.value.votes)
        vm.onAction(TripAction.Vote(b))
        assertEquals(emptyMap<String, String>(), vm.ui.value.votes)
        assertEquals("bầu không đổi bìa", 4, vm.ui.value.album?.info?.cover)
    }

    @Test fun D06_askAndAnswerAreForTheCurrentCoverVersion() {
        val vm = choosing()
        repo.coverBy("an", a)
        vm.onAction(TripAction.AskPrint)
        assertEquals(listOf(5), repo.printAsks)
        vm.onAction(TripAction.AnswerPrint(ConsentState.DECLINED))
        assertEquals(listOf(5 to ConsentState.DECLINED), repo.printAnswers)
    }
}
