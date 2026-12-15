package vn.nhom2.lokap.studio

import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.collab.FakeTripRepository
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.feature.studio.BookViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class BookViewModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val user = MutableStateFlow<User?>(User("chi", "chi", "Chi", null))
    private val auth = object : AuthRepository by FakeAuthRepository() { override val currentUser = user }
    private val chi = TripMember("chi", "j-chi", "editor", Instant.EPOCH)
    private val binh = TripMember("binh", "j-binh", "contributor", Instant.EPOCH)
    private val an = TripMember("an", "j-an", "owner", Instant.EPOCH)
    private fun photo(id: String, by: TripMember) =
        TripPhoto(id, by.uid, by.joinId, "s1", Instant.EPOCH, "https://anh/$id", takenAt = Instant.parse("2026-12-15T03:00:00Z"))
    private val pictures = listOf(photo("cua-binh", binh), photo("cua-chi", chi))
    private val album = TripAlbum(TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"), chi,
        listOf(an, binh, chi), listOf(TripStage("s1", "Huế", "2026-12-15", 0)), pictures, emptyList(), emptyList())
    private val trips = FakeTripRepository(album)
    private val group = FakeGroupStudio()
    private val mine by lazy { FakeMyStudio(folder.root) }
    private val press = FakePress()
    private val made = mutableListOf<BookViewModel>()
    private val shared = Book("Huế", Template.PASSPORT, pages = listOf(
        Page("bia", Layout.COVER, mapOf(0 to Placed(PhotoRef("cua-binh", "j-binh")))),
        Page("a", Layout.SOLO, mapOf(0 to Placed(PhotoRef("cua-chi", "j-chi")))),
        Page("loi", Layout.WORDS, lines = mapOf(1 to Line(word = "j-binh")))))

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        group.photos += pictures.associateBy { it.id }
        group.words["j-binh"] = Words("binh", "Mưa mà vui")
        group.shelf.put("b", 1, shared)
        mine.shelf.put("r", 1, shared.copy(template = Template.PARALLEL,
            pages = listOf(Page("bia", Layout.COVER), Page("het", Layout.END))))
    }
    @After fun stop() {
        made.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }
    private fun open(id: String = "b", trip: String? = "t") =
        BookViewModel(auth, mine, group, trips, press).also { made += it; it.open(id, trip) }
    private val BookViewModel.now get() = ui.value
    private fun Book.text(page: String) = page(page)?.lines?.get(0)?.text
    private fun reply(state: ConsentState) {
        group.asks.value = group.asks.value.map { if (it.owner == "binh") it.copy(state = state, updatedAt = Instant.now()) else it }
    }

    @Test fun opensWithLivePhotosAndWords() = runTest {
        val vm = open()
        assertEquals(shared, vm.now.book)
        assertTrue(vm.now.canEdit)
        assertEquals("https://anh/cua-binh", vm.now.material.photos[PhotoRef("cua-binh", "j-binh")])
        assertEquals("Mưa mà vui", vm.now.material.words["j-binh"])
    }

    @Test fun editsSurviveClosingTheAppAndUndo() = runTest {
        val vm = open()
        vm.change { it.write("a", 0, Line("Một")) }
        assertTrue(vm.now.dirty)
        assertEquals(1, mine.drafts.getValue("b").base)
        val again = open()
        assertEquals("Một", again.now.book?.text("a"))
        assertTrue(again.now.dirty)
        vm.undo()
        assertFalse(vm.now.dirty)
        assertNull("hết sửa thì bỏ nháp", mine.drafts["b"])
    }

    @Test fun savingMakesAVersionAndClearsTheDraft() = runTest {
        val vm = open()
        vm.change { it.write("a", 0, Line("Một")) }
        vm.save()
        assertFalse(vm.now.dirty)
        assertEquals(2, group.shelf.infos.value.single().version)
        assertNull(mine.drafts["b"])
        assertEquals(shared, group.shelf.versions["b" to 1])
    }

    @Test fun D05_someoneElseSavedAnotherPage_mergesOnItsOwn() = runTest {
        val vm = open()
        vm.change { it.write("a", 0, Line("của tôi")) }
        group.shelf.put("b", 2, shared.write("bia", 0, Line("của bạn")))
        vm.save()
        val saved = group.shelf.versions.getValue("b" to 3)
        assertEquals("của tôi", saved.text("a"))
        assertEquals("của bạn", saved.text("bia"))
        assertEquals(saved, vm.now.book)
    }

    @Test fun D05_samePageAsks_nothingIsOverwritten() = runTest {
        val vm = open()
        vm.change { it.write("a", 0, Line("của tôi")) }
        val theirs = shared.write("a", 0, Line("của bạn"))
        group.shelf.put("b", 2, theirs)
        vm.save()
        assertEquals(setOf("a"), vm.now.clash)
        assertEquals(theirs, group.shelf.versions["b" to 2])
        assertNull(group.shelf.versions["b" to 3])
        assertNotNull("bản của mình còn trong nháp", mine.drafts["b"])
        vm.settle(Side.THEIRS)
        assertNull(vm.now.clash)
        assertEquals("của bạn", vm.now.book?.text("a"))
        assertFalse(vm.now.dirty)
        assertNull("giống bản trên máy chủ thì không tạo bản thừa", group.shelf.versions["b" to 3])
    }

    @Test fun D05_choosingMineMakesANewVersionKeepingTheirsInHistory() = runTest {
        val vm = open()
        vm.change { it.write("a", 0, Line("của tôi")) }
        val theirs = shared.write("a", 0, Line("của bạn"))
        group.shelf.put("b", 2, theirs)
        vm.save()
        vm.settle(Side.MINE)
        assertEquals("của tôi", group.shelf.versions.getValue("b" to 3).text("a"))
        assertEquals(theirs, group.shelf.versions["b" to 2])
    }

    @Test fun someoneSavesWhileIOnlyLook_iSeeTheirs() = runTest {
        val vm = open()
        val theirs = shared.write("a", 0, Line("của bạn"))
        group.shelf.put("b", 2, theirs)
        assertEquals(theirs, vm.now.book)
        assertFalse(vm.now.dirty)
    }

    /** Danh sách sách tới chậm hơn lệnh lưu: còn ghi số bản cũ sau khi mình đã lưu bản mới. */
    @Test fun D05_lateListDoesNotBringBackTheOlderVersion() = runTest {
        val vm = open()
        val theirs = shared.write("a", 0, Line("của bạn"))
        vm.change { it.write("a", 0, Line("của tôi")) }
        group.shelf.put("b", 2, theirs)
        val late = group.shelf.infos.value
        vm.save()
        vm.settle(Side.MINE)
        group.shelf.infos.value = late
        assertEquals("của tôi", vm.now.book?.text("a"))
        vm.edit("bia")
        vm.keepPage(close = true)
        assertEquals("của tôi", vm.now.book?.text("a"))
        assertEquals(3, vm.now.base)
        assertFalse(vm.now.dirty)
    }

    @Test fun D05_someoneSavesThePageIAmTypingOn_itAsks() = runTest {
        val vm = open()
        vm.edit("a")
        vm.sketch(vm.now.page!!.copy(lines = mapOf(0 to Line("của tôi"))))
        val theirs = shared.write("a", 0, Line("của bạn"))
        group.shelf.put("b", 2, theirs)
        assertEquals(shared, vm.now.book)
        vm.keepPage(close = false)
        assertEquals("xuống nền thì đã có nháp", "của tôi", mine.drafts.getValue("b").content.text("a"))
        vm.keepPage(close = true)
        vm.save()
        assertEquals(setOf("a"), vm.now.clash)
        assertEquals(theirs, group.shelf.versions["b" to 2])
    }

    @Test fun losingTheConnectionWhileTypingKeepsThePage() = runTest {
        val vm = open()
        vm.edit("a")
        vm.sketch(vm.now.page!!.copy(lines = mapOf(0 to Line("đang gõ"))))
        trips.albums.value = null
        assertNull(vm.now.book)
        trips.albums.value = album
        assertEquals("đang gõ", vm.now.book?.text("a"))
        assertTrue(vm.now.dirty)
    }

    @Test fun closedAlbumStillExportsTheFinishedBook() = runTest {
        ready()
        trips.albums.value = album.copy(info = album.info.copy(closed = true, locked = true))
        val vm = open()
        assertTrue(vm.now.editor && !vm.now.canEdit)
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertTrue(vm.now.file)
    }

    @Test fun openingAPageWithoutChangesThenClosingSeesTheirVersion() = runTest {
        val vm = open()
        vm.edit("a")
        val theirs = shared.write("a", 0, Line("của bạn"))
        group.shelf.put("b", 2, theirs)
        vm.keepPage(close = true)
        assertFalse(vm.now.dirty)
        assertEquals(theirs, vm.now.book)
    }

    @Test fun B02_trialIsNotTheBookUntilApplied() = runTest {
        val vm = open()
        vm.tryTemplate(Template.YOUTH)
        assertEquals(Template.YOUTH, vm.now.trial?.template)
        assertEquals(shared, vm.now.book)
        assertFalse(vm.now.dirty)
        vm.cancelTrial()
        assertNull(vm.now.trial)
        assertEquals(shared, vm.now.book)
        vm.tryTemplate(Template.YOUTH)
        vm.applyTrial()
        assertEquals(Template.YOUTH, vm.now.book?.template)
        assertEquals(shared.photos().toSet(), vm.now.book?.photos()?.toSet())
    }

    @Test fun oldVersionCanBeRestoredWithoutLosingNewPhotos() = runTest {
        val vm = open()
        vm.change { it.collect(listOf(PhotoRef("moi", "j-chi"))).write("a", 0, Line("bản 2")) }
        vm.save()
        vm.look(1)
        assertEquals(shared, vm.now.old)
        vm.restore()
        assertNull(vm.now.old)
        assertEquals(shared.pages, vm.now.book?.pages)
        assertEquals(listOf("moi"), vm.now.book?.tray?.map { it.id })
        assertTrue(vm.now.dirty)
    }

    @Test fun contributorSeesOnlyTheFinalVersionAndCannotEdit() = runTest {
        trips.albums.value = album.copy(me = binh)
        user.value = User("binh", "binh", "Bình", null)
        val vm = open()
        assertNull("chưa chốt thì không thấy", vm.now.book)
        assertTrue(vm.now.missing)
        group.shelf.put("b", 2, shared.write("a", 0, Line("nháp mới")))
        group.shelf.change("b") { it.copy(final = 1, recipients = setOf("j-binh")) }
        assertEquals("chỉ thấy bản đã chốt", shared, vm.now.book)
        assertFalse(vm.now.canEdit)
        vm.change { it.write("a", 0, Line("x")) }
        assertEquals(shared, vm.now.book)
    }

    @Test fun closedAlbumIsReadOnly() = runTest {
        trips.albums.value = album.copy(info = album.info.copy(closed = true, locked = true))
        assertFalse(open().now.canEdit)
    }

    @Test fun losingTheEditorRoleStopsEditing() = runTest {
        val vm = open()
        trips.albums.value = album.copy(me = chi.copy(role = "viewer"))
        vm.change { it.write("a", 0, Line("x")) }
        assertFalse(vm.now.canEdit)
        assertNull("người xem không giữ bản chưa chốt trên màn", vm.now.book)
    }

    @Test fun leavingTheTripClearsTheScreen() = runTest {
        val vm = open()
        trips.albums.value = null
        assertNull(vm.now.book)
        assertTrue(vm.now.material.photos.isEmpty())
    }

    @Test fun withdrawnPhotoDisappearsFromTheOpenBook() = runTest {
        val vm = open()
        group.photos -= "cua-binh"
        trips.albums.value = album.copy(photos = pictures.drop(1))
        assertEquals(setOf("cua-chi"), vm.now.material.photos.keys.map { it.id }.toSet())
    }

    @Test fun signingOutClearsTheScreen() = runTest {
        val vm = open()
        user.value = null
        assertNull(vm.now.book)
        vm.change { it.write("a", 0, Line("x")) }
        assertTrue(mine.drafts.isEmpty())
    }

    @Test fun reviewAsksEachAuthorOnceAndOnlyForWhatChanged() = runTest {
        val vm = open()
        vm.review(UsagePurpose.PRINT)
        vm.ask()
        assertEquals(mapOf("binh" to 2, "chi" to 1), group.asks.value.groupingBy { it.owner }.eachCount())
        assertEquals("của mình thì tính là đồng ý", ConsentState.GRANTED, group.asks.value.single { it.owner == "chi" }.state)
        vm.ask()
        assertEquals(3, group.asks.value.size)
        reply(ConsentState.GRANTED)
        assertTrue(vm.now.verdicts.all { it.state == Permit.OK })
        vm.change { it.write("bia", 0, Line("Mới")) }
        vm.save()
        assertEquals(listOf(0), vm.now.verdicts.filter { it.state != Permit.OK }.map { it.page })
        vm.ask()
        assertEquals(4, group.asks.value.size)
    }

    @Test fun cannotAskOrFinishWithUnsavedEdits() = runTest {
        val vm = open()
        vm.review(UsagePurpose.PRINT)
        vm.change { it.write("a", 0, Line("x")) }
        vm.ask()
        vm.finish()
        assertTrue(group.asks.value.isEmpty())
        assertEquals(0, group.shelf.infos.value.single().final)
    }

    private fun ready(): BookViewModel = open().also {
        it.review(UsagePurpose.PRINT)
        it.ask()
        reply(ConsentState.GRANTED)
        it.finish()
    }

    @Test fun finishedBookExportsOnceAndIsDelivered() = runTest {
        val vm = ready()
        assertEquals(setOf("j-an", "j-binh", "j-chi"), group.shelf.infos.value.single().recipients)
        vm.export()
        vm.export()
        assertEquals(1, press.printed.size)
        assertTrue(vm.now.file)
        vm.deliver("content://noi-luu")
        assertEquals(listOf("content://noi-luu"), press.given)
    }

    @Test fun unfinishedBookDoesNotExport() = runTest {
        val vm = open()
        vm.review(UsagePurpose.PRINT)
        vm.ask()
        reply(ConsentState.GRANTED)
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertNotNull(vm.now.notice)
    }

    @Test fun B05_declinedStopsExportOnItsPagesOnly() = runTest {
        val vm = open()
        vm.review(UsagePurpose.PRINT)
        vm.ask()
        reply(ConsentState.DECLINED)
        vm.finish()
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertEquals(setOf(0, 2), vm.now.issues.filter { it.blocks }.map { it.page }.toSet())
    }

    @Test fun B06_revokedWhileDrawing_orBeforeDelivery_givesNothing() = runTest {
        val vm = ready()
        press.during = { reply(ConsentState.REVOKED) }
        vm.export()
        assertFalse(vm.now.file)
        reply(ConsentState.GRANTED)
        press.during = {}
        vm.export()
        assertTrue(vm.now.file)
        reply(ConsentState.REVOKED)
        vm.deliver("content://noi-luu")
        assertTrue(press.given.isEmpty())
        assertEquals("không để lại tệp trống", listOf("content://noi-luu"), press.discarded)
        assertFalse(vm.now.file)
    }

    @Test fun B06_lostConnectionAtDeliveryLeavesNoEmptyFile() = runTest {
        val vm = ready()
        vm.export()
        group.offline = true
        vm.deliver("content://noi-luu")
        assertTrue(press.given.isEmpty())
        assertEquals(listOf("content://noi-luu"), press.discarded)
    }

    /** Máy tắt app khi hộp Lưu đang mở: màn sách dựng lại, không còn lần xuất nào. */
    @Test fun B06_appRestartedWhileChoosingWhereToSave_leavesNoEmptyFile() = runTest {
        ready().export()
        trips.albums.value = null
        val again = open()
        again.deliver("content://noi-luu")
        trips.albums.value = album
        assertTrue(press.given.isEmpty())
        assertEquals(listOf("content://noi-luu"), press.discarded)
        assertEquals("Xuất lại tệp rồi lưu", again.now.notice)
        assertNotNull(again.now.book)
    }

    /** Máy cắt mạng của app ở nền: quay lại từ hộp Lưu thì màn sách còn đang nạp. */
    @Test fun B06_bookReloadsWhileChoosingWhereToSave_stillDelivers() = runTest {
        val vm = ready()
        vm.export()
        trips.albums.value = null
        assertNull(vm.now.book)
        vm.deliver("content://noi-luu")
        assertTrue("chưa kiểm được quyền thì chưa giao", press.given.isEmpty())
        trips.albums.value = album
        assertEquals(listOf("content://noi-luu"), press.given)
        assertTrue(press.discarded.isEmpty())
        assertEquals("Đã lưu PDF", vm.now.notice)
    }

    @Test fun B06_revokedWhileTheBookReloads_givesNothing() = runTest {
        val vm = ready()
        vm.export()
        trips.albums.value = null
        vm.deliver("content://noi-luu")
        reply(ConsentState.REVOKED)
        trips.albums.value = album
        assertTrue(press.given.isEmpty())
        assertEquals(listOf("content://noi-luu"), press.discarded)
    }

    @Test fun B06_photoWithdrawnOrServerUnreachable_givesNothing() = runTest {
        val vm = ready()
        group.offline = true
        vm.export()
        assertTrue(press.printed.isEmpty())
        group.offline = false
        group.photos -= "cua-binh"
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertFalse(vm.now.file)
    }

    @Test fun D09_memberWhoLeftIsNoLongerARecipient() = runTest {
        val vm = open()
        trips.albums.value = album.copy(members = listOf(binh, chi))
        vm.review(UsagePurpose.PRINT)
        vm.finish()
        assertEquals(setOf("j-binh", "j-chi"), group.shelf.infos.value.single().recipients)
    }

    @Test fun B07_overflowBlocksAndBlurryOnlyWarns() = runTest {
        press.tooLong = { page, line -> page.id == "a" && line == 1 }
        press.pixels = Pixels(1080, 1080)
        mine.import("chi", "r", "x")
        mine.shelf.put("r", 2, Book("Tôi", Template.LOVE, pages = listOf(
            Page("a", Layout.SOLO, mapOf(0 to Placed(PhotoRef("own-x"))), mapOf(1 to Line("dài"))))))
        val vm = open("r", null)
        vm.review(UsagePurpose.PRINT)
        assertEquals(1, vm.now.issues.filterIsInstance<Issue.Overflow>().size)
        assertEquals(1, vm.now.issues.filterIsInstance<Issue.Blurry>().size)
        vm.export()
        assertTrue(press.printed.isEmpty())
        press.tooLong = { _, _ -> false }
        vm.export()
        assertEquals(1, press.printed.size)
    }

    @Test fun personalBookNeverTouchesTheGroupStore() = runTest {
        val vm = open("r", null)
        assertTrue(vm.now.canEdit)
        vm.change { it.write("bia", 0, Line("Tôi")) }
        vm.save()
        vm.review(UsagePurpose.EXPORT_FILE)
        vm.export()
        assertEquals(1, press.printed.size)
        assertTrue(group.opened == 0 && group.asks.value.isEmpty())
    }

    @Test fun B04_retakeKeepsRealDateAndAnchorChangeOnlyAffectsTheNextOne() = runTest {
        val vm = open("r", null)
        vm.add(listOf("moc"))
        val anchor = PhotoRef("own-moc")
        assertEquals("ảnh mới vào khay", listOf(anchor), vm.now.book?.tray)
        vm.anchor(anchor, Every.YEAR)
        assertEquals(Every.YEAR, mine.shelf.infos.value.single { it.id == "r" }.plan?.every)
        vm.retake("lan-1")
        val first = vm.now.book!!.pages.single { it.layout == Layout.COMPARE }
        assertEquals(readable(LocalDate.now().toString()), first.lines[1]?.text)
        vm.anchor(PhotoRef("own-lan-1"), Every.YEAR)
        vm.retake("lan-2")
        val pages = vm.now.book!!.pages.filter { it.layout == Layout.COMPARE }
        assertEquals(first, pages[0])
        assertEquals("own-lan-1", pages[1].photos[0]?.photo?.id)
    }

    @Test fun oneBrokenImageDoesNotDropTheOthers() = runTest {
        mine.broken = "hong"
        val vm = open("r", null)
        vm.add(listOf("x", "hong", "y"))
        assertEquals(listOf("own-x", "own-y"), vm.now.book?.tray?.map { it.id })
        assertNotNull(vm.now.notice)
    }
}
