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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.collab.FakeTripRepository
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.model.allows
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.TwinPhoto
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinUse
import vn.nhom2.lokap.feature.studio.BookViewModel
import vn.nhom2.lokap.feature.studio.StudioViewModel
import vn.nhom2.lokap.domain.twinshot.TwinStudio

/** Nhật ký giả: mỗi buổi đủ hai ảnh; quyền tính đúng như máy chủ (cả hai GRANTED đúng mục đích, scope 1). */
class FakeTwinReader : TwinJournalReader {
    var entries = listOf<TwinEntry>()
    var open = true
    /** Bỏ URL của buổi này trong lần trả lời quyền, để thử "OK mà thiếu ảnh". */
    var noUrl: String? = null
    var standingCalls = 0

    override suspend fun entries(uid: String) = Result.success(if (open) entries.sortedByDescending { it.day } else emptyList())
    override suspend fun standing(uid: String, sessionIds: Set<String>, purpose: UsagePurpose): Result<Map<String, TwinStanding>> {
        standingCalls++
        return Result.success(sessionIds.associateWith { sid ->
            val e = entries.find { it.sessionId == sid }
            when {
                !open || e == null -> TwinStanding(TwinUse.GONE)
                listOf(e.mine.owner, e.theirs.owner).any { e.consent[it]?.get(purpose)?.allows(purpose, 1) != true } ->
                    TwinStanding(TwinUse.NEEDS_CONSENT)
                else -> TwinStanding(TwinUse.OK, if (sid == noUrl) emptyMap() else mapOf(
                    PhotoRef("$sid:${e.mine.owner}", "twin:$sid") to "https://cdn/moi/${e.mine.owner}/$sid",
                    PhotoRef("$sid:${e.theirs.owner}", "twin:$sid") to "https://cdn/moi/${e.theirs.owner}/$sid"))
            }
        })
    }

    fun set(sid: String, who: String, purpose: UsagePurpose, state: ConsentState) {
        entries = entries.map { e ->
            if (e.sessionId != sid) e
            else e.copy(consent = e.consent + (who to (e.consent[who].orEmpty() +
                (purpose to UsageConsent(sid, who, purpose, state, 1, Instant.EPOCH)))))
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TwinStudioTest {
    private val earlier = "0123456789abcdef0123456789abcdef_2026-12-14"
    private val later = "0123456789abcdef0123456789abcdef_2026-12-15"
    @get:Rule val folder = TemporaryFolder()
    private val user = MutableStateFlow<User?>(User("an", "an", "An", null))
    private val auth = object : AuthRepository by FakeAuthRepository() { override val currentUser = user }
    private val album = TripAlbum(TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"),
        TripMember("an", "j-an", "owner", Instant.EPOCH), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    private val mine by lazy { FakeMyStudio(folder.root) }
    private val group = FakeGroupStudio()
    private val press = FakePress()
    private val reader = FakeTwinReader()
    private val made = mutableListOf<androidx.lifecycle.ViewModel>()

    private fun entry(sid: String, day: String, note: String, grant: Boolean = true): TwinEntry {
        val at = Instant.parse("${day}T12:00:00Z")
        val consent = if (!grant) emptyMap() else listOf("an", "binh").associateWith { who ->
            UsagePurpose.entries.filter { it == UsagePurpose.PRINT || it == UsagePurpose.EXPORT_FILE }
                .associateWith { UsageConsent(sid, who, it, ConsentState.GRANTED, 1, Instant.EPOCH) }
        }
        return TwinEntry(sid, "an_binh", LocalDate.parse(day), TwinActivity.DINNER, "Cùng ăn tối",
            TwinPhoto("an", "https://cdn/an/$sid", at, 420, note, null),
            TwinPhoto("binh", "https://cdn/binh/$sid", at, 540, "Bên này mưa", "Tokyo"), consent)
    }

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        reader.entries = listOf(entry(earlier, "2026-12-14", "Phở nè"), entry(later, "2026-12-15", "Cơm tấm"))
    }
    @After fun stop() {
        made.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun studio(twin: TwinJournalReader = reader) =
        StudioViewModel(auth, mine, group, FakeTripRepository(album), twin).also { made += it; it.load(null) }
    private fun book(id: String, twin: TwinJournalReader = reader) =
        BookViewModel(auth, mine, group, FakeTripRepository(album), press, twin).also { made += it; it.open(id, null) }
    private fun created(vm: StudioViewModel) = mine.shelf.versions.getValue(vm.ui.value.created!! to 1)
    private fun twinPages(book: Book) = book.pages.filter { it.layout == Layout.TWIN }

    @Test fun bothGranted_pairWithTimesAndBothNotesAppears() = runTest {
        val vm = studio()
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, emptyList())
        val pages = twinPages(created(vm))
        assertEquals("cũ trước, như ảnh riêng", listOf("Phở nè", "Cơm tấm"), pages.map { it.lines[3]?.text })
        val first = pages.first()
        assertEquals(PhotoRef("$earlier:an", "twin:$earlier"), first.photos[0]?.photo)
        assertEquals(PhotoRef("$earlier:binh", "twin:$earlier"), first.photos[1]?.photo)
        assertEquals("19:00 14/12 (UTC+7)", first.lines[0]?.text)
        assertEquals("21:00 14/12 (UTC+9)", first.lines[1]?.text)
        assertEquals("Cùng ăn tối", first.lines[2]?.text)
        assertEquals("Bên này mưa", first.lines[4]?.text)
    }

    @Test fun C08_oneDeclines_noPairForThatSession() = runTest {
        reader.set(earlier, "binh", UsagePurpose.PRINT, ConsentState.DECLINED)
        reader.set(earlier, "binh", UsagePurpose.EXPORT_FILE, ConsentState.DECLINED)
        reader.entries += entry("0123456789abcdef0123456789abcdef_2026-12-13", "2026-12-13", "chưa ai cho", grant = false)
        val vm = studio()
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, emptyList())
        assertEquals(listOf("Cơm tấm"), twinPages(created(vm)).map { it.lines[3]?.text })
    }

    @Test fun C08_differentPurposesCannotCreateAnEmptyBook() = runTest {
        reader.entries = reader.entries.take(1)
        reader.set(earlier, "an", UsagePurpose.PRINT, ConsentState.DECLINED)
        reader.set(earlier, "binh", UsagePurpose.EXPORT_FILE, ConsentState.DECLINED)
        val vm = studio()
        vm.create(Template.DISTANCE, "Xa", Paper.SQUARE, emptyList())
        assertTrue(vm.ui.value.created == null && vm.ui.value.notice != null)
        assertTrue(mine.shelf.versions.isEmpty())
    }

    @Test fun readerNone_studioAsBefore() = runTest {
        val vm = studio(TwinJournalReader.None)
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, emptyList())
        val pages = twinPages(created(vm))
        assertEquals(1, pages.size)
        assertTrue(pages.single().photos.isEmpty() && pages.single().lines.isEmpty())
        // Mẫu khác không hỏi nhật ký.
        val other = studio()
        other.create(Template.LOVE, "Đôi mình", Paper.SQUARE, emptyList())
        assertTrue(twinPages(created(other)).isEmpty())
    }

    private suspend fun twinBook(): String {
        val vm = studio()
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, emptyList())
        return vm.ui.value.created!!
    }

    @Test fun twinPhotosShowAndPrintWithFreshUrls() = runTest {
        val vm = book(twinBook())
        assertEquals("https://cdn/an/$earlier", vm.ui.value.material.photos[PhotoRef("$earlier:an", "twin:$earlier")])
        assertEquals(4, vm.ui.value.material.photos.size)
        assertEquals("dùng lại cho Thử mẫu khác", 2, vm.ui.value.source.pairs.size)
        vm.review(UsagePurpose.PRINT)
        assertTrue(vm.ui.value.verdicts.all { it.state == Permit.OK })
        vm.export()
        val (_, material) = press.printed.single()
        assertEquals("https://cdn/moi/binh/$later", material.photos[PhotoRef("$later:binh", "twin:$later")])
        assertEquals("Phở nè", material.words["twin:$earlier:3"])
        assertEquals("Bên này mưa", material.words["twin:$earlier:4"])
        assertTrue(vm.ui.value.file)
    }

    @Test fun C08_notesStillRequirePermissionAfterBothPhotosMovedToTray() = runTest {
        val vm = book(twinBook())
        val page = twinPages(vm.ui.value.book!!).first()
        vm.change { it.clear(page.id, 0).clear(page.id, 1) }
        vm.save()
        reader.set(earlier, "binh", UsagePurpose.PRINT, ConsentState.DECLINED)
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertTrue(vm.ui.value.issues.any { it is Issue.Denied && it.item == earlier })
        // Xoá hẳn trang thì ảnh trong khay không chặn các trang khác.
        vm.change { it.remove(page.id) }
        vm.save()
        vm.export()
        assertEquals(1, press.printed.size)
    }

    @Test fun C08_partnerDeclinesThatPurpose_exportBlocked() = runTest {
        val id = twinBook()
        reader.set(later, "binh", UsagePurpose.EXPORT_FILE, ConsentState.DECLINED)
        val vm = book(id)
        vm.review(UsagePurpose.EXPORT_FILE)
        val denied = vm.ui.value.verdicts.filter { it.state != Permit.OK }
        assertEquals(listOf(later to Permit.REFUSED), denied.map { it.item.id to it.state })
        assertEquals("buổi 15/12/2026", vm.ui.value.names["twin:$later"])
        assertTrue(vm.ui.value.issues.any { it is Issue.Denied && it.blocks })
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertFalse(vm.ui.value.file)
        // Mục đích còn lại vẫn in được.
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertEquals(1, press.printed.size)
    }

    @Test fun withdrawnAfterExport_deliverBlocked_andEndedPairIsGone() = runTest {
        val vm = book(twinBook())
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertTrue(vm.ui.value.file)
        reader.set(earlier, "binh", UsagePurpose.PRINT, ConsentState.DECLINED)
        vm.deliver("content://noi-luu")
        assertTrue(press.given.isEmpty())
        assertEquals(listOf("content://noi-luu"), press.discarded)
        reader.open = false
        vm.export()
        assertEquals(1, press.printed.size)
        assertTrue(vm.ui.value.verdicts.all { it.state == Permit.GONE })
        assertTrue(vm.ui.value.material.photos.isEmpty())
        assertTrue(vm.ui.value.material.words.isEmpty())
        assertTrue(vm.ui.value.source.pairs.isEmpty())
    }

    @Test fun C08_revokedDuringPrintDeletesTheTemporaryPdf() = runTest {
        val id = twinBook()
        val vm = book(id)
        vm.review(UsagePurpose.PRINT)
        press.during = { reader.set(later, "binh", UsagePurpose.PRINT, ConsentState.DECLINED) }
        vm.export()
        assertEquals(1, press.printed.size)
        assertFalse(vm.ui.value.file)
        assertTrue(mine.exports("an", id).listFiles().isNullOrEmpty())
    }

    @Test fun cannotDeliverAnOldPdfAfterRemovingTheRestrictedPage() = runTest {
        val vm = book(twinBook())
        vm.review(UsagePurpose.PRINT)
        vm.export()
        val page = twinPages(vm.ui.value.book!!).first()
        vm.change { it.remove(page.id) }
        vm.save()
        reader.set(earlier, "binh", UsagePurpose.PRINT, ConsentState.DECLINED)
        vm.deliver("content://old")
        assertTrue(press.given.isEmpty())
        assertEquals(listOf("content://old"), press.discarded)
    }

    @Test fun okButMissingUrl_blocksInsteadOfBlankPage() = runTest {
        val vm = book(twinBook())
        reader.noUrl = earlier
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertTrue(press.printed.isEmpty())
        assertEquals(Permit.GONE, vm.ui.value.verdicts.single { it.item.id == earlier }.state)
    }

    @Test fun bookWithoutTwinPhotosNeverAsksTheReader() = runTest {
        mine.shelf.put("r", 1, Book("Riêng", Template.LOVE, pages = listOf(Page("bia", Layout.COVER))))
        val vm = book("r")
        vm.review(UsagePurpose.PRINT)
        vm.export()
        assertEquals(1, press.printed.size)
        assertEquals(0, reader.standingCalls)
    }

    @Test fun localTimeLabels() {
        val at = Instant.parse("2026-12-15T00:00:00Z")
        assertEquals("05:30 15/12 (UTC+5:30)", TwinStudio.localTime(TwinPhoto("a", "", at, 330, "", null)))
        assertEquals("21:00 14/12 (UTC-3)", TwinStudio.localTime(TwinPhoto("a", "", at, -180, "", null)))
        assertEquals("", TwinStudio.localTime(TwinPhoto("a", "", null, 0, "", null)))
    }
}
