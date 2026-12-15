package vn.nhom2.lokap.feature

import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.Layout
import vn.nhom2.lokap.domain.studio.Paper
import vn.nhom2.lokap.domain.studio.PhotoRef
import vn.nhom2.lokap.domain.studio.Template
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.TwinPhoto
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinUse
import vn.nhom2.lokap.feature.studio.StudioUi
import vn.nhom2.lokap.feature.studio.StudioViewModel
import vn.nhom2.lokap.feature.studio.TwinReadiness
import vn.nhom2.lokap.feature.trip.bookActionLabel
import vn.nhom2.lokap.studio.FakeGroupStudio
import vn.nhom2.lokap.studio.FakeMyStudio

/** Báo cáo kiểm thử 1.0.3 (16/12): Album chung và Studio, LK-45 · 46 · 47 · 54 · 55. */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103TripStudioTest {

    // LK-45: múi giờ sai phải có lý do, và gợi ý đúng mã kể cả khi bộ gõ đã thêm dấu.

    @Test fun LK45_validZoneHasNoProblemAndMatchesValidate() {
        for (zone in listOf("Asia/Ho_Chi_Minh", "UTC", "Europe/Paris", "+07:00", ZoneId.systemDefault().id)) {
            assertNull(zone, TripZones.problem(zone))
            TripInfo("t", "Huế", "2026-12-15", "2026-12-16", zone).validate()
        }
    }

    @Test fun LK45_everyRejectedZoneSaysWhy() {
        for (zone in listOf("", "  ", "Asia/Ho_Chi_Mĩnh", "Asia/Ho_Chi_Minhx", "Asia/Ho Chi Minh", "asia/ho_chi_minh", "GMT+7")) {
            assertNotNull(zone, TripZones.problem(zone))
            val form = TripInfo("t", "Huế", "2026-12-15", "2026-12-16", zone)
            assertTrue("validate cũng từ chối $zone", runCatching { form.validate() }.isFailure)
        }
        assertTrue(TripZones.problem("Asia/Ho_Chi_Mĩnh")!!.contains("dấu"))
        assertEquals("Viết đúng dạng GMT+07:00", TripZones.problem("GMT+7"))
    }

    @Test fun LK45_suggestionsRecoverTheIntendedZone() {
        assertEquals("bộ gõ biến Minhx thành Mĩnh", "Asia/Ho_Chi_Minh", TripZones.suggest("Asia/Ho_Chi_Mĩnh").first())
        assertEquals("gõ thừa một ký tự", "Asia/Ho_Chi_Minh", TripZones.suggest("Asia/Ho_Chi_Minhx").first())
        assertEquals("Asia/Ho_Chi_Minh", TripZones.suggest("asia/ho chi minh").first())
        assertTrue(TripZones.suggest("ho_chi").contains("Asia/Ho_Chi_Minh"))
        assertEquals("GMT+07:00", TripZones.suggest("GMT+7").first())
        assertTrue("đã hợp lệ thì không gợi ý", TripZones.suggest("Asia/Ho_Chi_Minh").isEmpty())
        assertTrue(TripZones.suggest("Asia/Tokyo").isEmpty())
        assertEquals(listOf("Asia/Bangkok", "Asia/Ho_Chi_Minh"),
            TripZones.suggest("@@@@", listOf("Asia/Bangkok", "sai", "Asia/Ho_Chi_Minh")))
        assertTrue(TripZones.suggest("a").size <= 5)
        for (zone in TripZones.suggest("Asia/Ho_Chi_Mĩnh") + TripZones.suggest("e")) assertNull(TripZones.problem(zone))
    }

    // LK-54: lời mời đích danh của người đã ở trong nhóm không còn là lời mời đang mở.

    private val now = Instant.parse("2026-12-16T03:00:00Z")
    private val owner = TripMember("chu", "j-chu", "owner", Instant.EPOCH, name = "Chủ")
    private val thuan = TripMember("thuan", "j-thuan", "contributor", now.minusSeconds(600), name = "Thuận @thuan")
    private fun invite(key: String, target: String, created: Instant = now.minusSeconds(3600), revoked: Boolean = false) =
        TripInvite(key, "t", target, created, revoked, targetName = target)
    private fun album(me: TripMember = owner, members: List<TripMember> = listOf(owner, thuan), closed: Boolean = false,
        invites: List<TripInvite> = emptyList()) =
        TripAlbum(TripInfo("t", "Album hai máy", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh", locked = closed, closed = closed),
            me, members, emptyList(), emptyList(), invites, emptyList())

    @Test fun LK54_inviteOfCurrentMemberIsNotOpen() {
        val group = album(invites = listOf(
            invite("da-vao", "thuan"),
            invite("cho", "binh", created = now.minusSeconds(60)),
            invite("qr", ""),
            invite("thu-hoi", "an", revoked = true),
            invite("het-han", "chi", created = now.minusSeconds(2 * 86400))))
        assertEquals(listOf("cho", "qr"), group.openInvites(now).map { it.key })
    }

    @Test fun LK54_inviteComesBackIfThatPersonIsNoLongerActive() {
        val left = thuan.copy(active = false)
        val group = album(members = listOf(owner, left), invites = listOf(invite("da-vao", "thuan")))
        assertEquals(listOf("da-vao"), group.openInvites(now).map { it.key })
    }

    // LK-55: người góp thấy "Xem sách" và lý do không làm sách được.

    @Test fun LK55_onlyOwnerAndEditorMakeBooks() {
        assertTrue(album().canMakeBook)
        assertTrue(album(me = thuan.copy(role = "editor")).canMakeBook)
        assertFalse(album(me = thuan).canMakeBook)
        assertFalse("album đã đóng", album(closed = true).canMakeBook)
        assertEquals("Làm sách", bookActionLabel(true))
        assertEquals("Xem sách", bookActionLabel(false))
    }

    @Test fun LK55_contributorIsToldWhoMakesBooks() {
        val guest = StudioUi(trip = "t", album = album(me = thuan))
        assertFalse(guest.canCreate)
        assertTrue(guest.createBlocked!!.startsWith("Chỉ chủ album và chủ biên làm sách"))
        assertTrue("người góp vẫn viết câu kể", guest.createBlocked!!.contains("câu kể"))
        assertTrue(StudioUi(trip = "t", album = album(closed = true)).createBlocked!!.contains("đã đóng"))
        assertNull(StudioUi(trip = "t", album = album()).createBlocked)
        assertNull("sách riêng trên máy", StudioUi().createBlocked)
        assertNull("album chưa tải", StudioUi(trip = "t").createBlocked)
    }

    // LK-47: mẫu Yêu xa tạo từ cặp ảnh TwinShot, ảnh máy không bắt buộc.

    @Test fun LK47_readinessTellsWhatTheFormCanDo() {
        assertTrue(TwinReadiness().loading)
        assertFalse(TwinReadiness().fromPairs)
        val none = TwinReadiness(loading = false)
        assertTrue(none.photosOnly && !none.fromPairs && !none.blocked)
        assertTrue(none.message.startsWith("Chưa có buổi hẹn nào hoàn tất"))
        val noConsent = TwinReadiness(loading = false, total = 2, usable = 0)
        assertTrue(noConsent.blocked && !noConsent.photosOnly && !noConsent.fromPairs)
        val ready = TwinReadiness(loading = false, total = 3, usable = 2)
        assertTrue(ready.fromPairs)
        assertTrue(ready.message.startsWith("2 cặp ảnh"))
        val offline = TwinReadiness(loading = false, error = "Mất mạng")
        assertEquals("Mất mạng", offline.message)
        assertFalse(offline.fromPairs || offline.photosOnly || offline.blocked)
    }

    @get:Rule val folder = TemporaryFolder()
    private val user = MutableStateFlow<User?>(User("an", "an", "An", null))
    private val auth = object : AuthRepository by FakeAuthRepository() { override val currentUser = user }
    private val mine by lazy { FakeMyStudio(folder.root) }
    private val made = mutableListOf<StudioViewModel>()
    private val first = "0123456789abcdef0123456789abcdef_2026-12-14"
    private val second = "0123456789abcdef0123456789abcdef_2026-12-15"

    /** Nhật ký giả riêng cho file này: [fail] khác null thì đọc lỗi. */
    private class Journal(var entries: List<TwinEntry> = emptyList(), var fail: Exception? = null) : TwinJournalReader {
        override suspend fun entries(uid: String): Result<List<TwinEntry>> =
            fail?.let { Result.failure(it) } ?: Result.success(entries)
        override suspend fun standing(uid: String, sessionIds: Set<String>, purpose: UsagePurpose) =
            Result.success(sessionIds.associateWith { TwinStanding(TwinUse.GONE) })
    }

    private fun entry(sid: String, day: String, granted: Boolean): TwinEntry {
        val at = Instant.parse("${day}T12:00:00Z")
        val consent = if (!granted) emptyMap() else listOf("an", "binh").associateWith { who ->
            listOf(UsagePurpose.PRINT, UsagePurpose.EXPORT_FILE)
                .associateWith { UsageConsent(sid, who, it, ConsentState.GRANTED, 1, Instant.EPOCH) }
        }
        return TwinEntry(sid, "an_binh", LocalDate.parse(day), TwinActivity.DINNER, "Cùng ăn tối",
            TwinPhoto("an", "https://cdn/an/$sid", at, 420, "Phở", null),
            TwinPhoto("binh", "https://cdn/binh/$sid", at, 540, "Mưa", "Tokyo"), consent)
    }

    private fun studio(journal: Journal) =
        StudioViewModel(auth, mine, FakeGroupStudio(), FakeTripRepository(null), journal).also { made += it; it.load(null) }

    @Before fun start() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun stop() {
        made.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    @Test fun LK47_formKnowsHowManyPairsBeforeAnyPhotoIsPicked() = runTest {
        val vm = studio(Journal(listOf(entry(first, "2026-12-14", true), entry(second, "2026-12-15", false))))
        assertNull(vm.ui.value.twin)
        vm.checkTwin()
        assertEquals(TwinReadiness(loading = false, total = 2, usable = 1), vm.ui.value.twin)
    }

    @Test fun LK47_noPairsOrBrokenJournalIsSaidClearly() = runTest {
        val journal = Journal()
        val vm = studio(journal)
        vm.checkTwin()
        assertTrue(vm.ui.value.twin!!.photosOnly)
        journal.fail = AppException("Mất mạng", AppException.Reason.OFFLINE)
        vm.checkTwin()
        assertEquals("Mất mạng", vm.ui.value.twin!!.error)
    }

    @Test fun LK47_bookIsMadeFromPairsWithoutDevicePhotos() = runTest {
        val vm = studio(Journal(listOf(entry(second, "2026-12-15", true), entry(first, "2026-12-14", true))))
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, emptyList())
        val book = mine.shelf.versions.getValue(vm.ui.value.created!! to 1)
        val twins = book.pages.filter { it.layout == Layout.TWIN }
        assertEquals(listOf(PhotoRef("$first:an", "twin:$first"), PhotoRef("$second:an", "twin:$second")),
            twins.map { it.photos[0]?.photo })
        assertTrue("không có ảnh máy nào", book.tray.isEmpty())
    }

    @Test fun LK47_devicePhotoIsOptionalCover() = runTest {
        val vm = studio(Journal(listOf(entry(first, "2026-12-14", true))))
        vm.create(Template.DISTANCE, "Yêu xa", Paper.SQUARE, listOf("bia"))
        val book = mine.shelf.versions.getValue(vm.ui.value.created!! to 1)
        assertEquals(PhotoRef("own-bia"), book.pages.first { it.layout == Layout.COVER }.photos[0]?.photo)
        assertEquals(1, book.pages.count { it.layout == Layout.TWIN && it.photos.size == 2 })
    }
}
