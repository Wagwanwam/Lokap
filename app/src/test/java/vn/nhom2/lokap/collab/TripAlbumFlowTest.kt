package vn.nhom2.lokap.collab

import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.nhom2.lokap.data.collab.albumFlow
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.collab.TripCover
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripInfo
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripOffer
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.collab.withMembers

/** Album không được biến mất khi danh sách thành viên đổi, và không được giữ thứ đã mất quyền xem. */
@OptIn(ExperimentalCoroutinesApi::class)
class TripAlbumFlowTest {
    private val an = TripMember("an", "j-an", "owner", Instant.EPOCH)
    private val binh = TripMember("binh", "j-binh", "contributor", Instant.EPOCH)
    private val chi = TripMember("chi", "j-chi", "contributor", Instant.EPOCH)
    private fun photo(id: String, by: TripMember, keep: Boolean = false) =
        TripPhoto(id, by.uid, by.joinId, "s", Instant.EPOCH, "url", keep)
    private val photos = listOf(photo("cua-an", an), photo("cua-binh", binh), photo("binh-giu", binh, keep = true))
    private fun album(me: TripMember, members: List<TripMember>) = TripAlbum(
        TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"), me, members,
        emptyList(), photos, emptyList(), emptyList()
    )

    /** Lần tải đầu trả lời ngay; các lần tải lại sau đó chưa có phản hồi từ máy chủ. */
    private fun TestScope.collectAlbums(members: Flow<List<TripMember>?>): List<TripAlbum?> {
        val seen = mutableListOf<TripAlbum?>()
        var loads = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            albumFlow("an", members) { me, list ->
                if (loads++ == 0) flowOf(album(me, list)) else flow { awaitCancellation() }
            }.collect { seen += it }
        }
        return seen
    }

    @Test
    fun memberChangeUpdatesAlbumWithoutBlanking() = runTest {
        val members = MutableStateFlow<List<TripMember>?>(listOf(an, binh))
        val seen = collectAlbums(members)
        val first = seen.size
        members.value = listOf(an, binh.copy(role = "viewer"), chi)
        assertEquals(listOf("owner", "viewer", "contributor"), seen.last()?.members?.map { it.role })
        assertEquals(photos, seen.last()?.photos)
        assertEquals(emptyList<TripAlbum?>(), seen.drop(first).filter { it == null })
    }

    @Test
    fun photosOfLeavingAuthorDisappearAtOnce() = runTest {
        val members = MutableStateFlow<List<TripMember>?>(listOf(an, binh))
        val seen = collectAlbums(members)
        members.value = listOf(an, binh.copy(active = false))
        assertEquals(listOf("cua-an", "binh-giu"), seen.last()?.photos?.map { it.id })
        assertEquals(listOf("an"), seen.last()?.members?.map { it.uid })
    }

    @Test
    fun unverifiedOrRemovedMemberSeesNothing() = runTest {
        val members = MutableStateFlow<List<TripMember>?>(listOf(an, binh))
        val seen = collectAlbums(members)
        members.value = null
        assertNull("mất kết nối: chưa xác minh lại được quyền", seen.last())
        members.value = listOf(an, binh)
        assertNull("phải chờ máy chủ, không dựng lại bản cũ", seen.last())

        val removed = MutableStateFlow<List<TripMember>?>(listOf(an, binh))
        val other = collectAlbums(removed)
        removed.value = listOf(an.copy(active = false), binh)
        assertNull(other.last())
    }

    @Test
    fun rejoiningStartsFromNothing() = runTest {
        val members = MutableStateFlow<List<TripMember>?>(listOf(an, binh))
        val seen = collectAlbums(members)
        members.value = listOf(an.copy(joinId = "j-an-2"), binh)
        assertNull(seen.last())
    }

    @Test fun B2_leavingRecipientDisappearsFromSharingSummary() {
        val grant = vn.nhom2.lokap.domain.collab.TripGrant(binh.joinId,an.joinId,"cua-an")
        val shown = album(an,listOf(an,binh)).copy(shared=setOf(grant))
        val changed = shown.withMembers(an,listOf(an))!!
        assertEquals(0,changed.shared.size)
    }
    @Test fun D03_batchOrderSurvivesDifferentCommitTimes() {
        val first = photo("a",an).copy(batch="batch",position=0)
        val next = photo("b",an).copy(batch="batch",position=1,submittedAt=Instant.ofEpochSecond(2))
        val visible = vn.nhom2.lokap.domain.collab.visibleTripPhotos(an,listOf(next,first,next),emptySet())
        assertEquals(listOf(first,next),visible)
    }

    @Test
    fun D02_coverLeavesWithItsAuthorUnlessKept() {
        val consent = UsageConsent("cua-binh", "binh", UsagePurpose.PRINT, ConsentState.GRANTED, 1, Instant.EPOCH)
        val shown = album(an, listOf(an, binh)).copy(cover = TripCover(1, photo("cua-binh", binh), "an"), consent = consent)
        assertEquals(shown.cover, shown.withMembers(an, listOf(an, binh, chi))?.cover)
        val left = shown.withMembers(an, listOf(an, binh.copy(active = false)))
        assertNull(left?.cover)
        assertNull(left?.consent)
        val kept = shown.copy(cover = TripCover(1, photo("binh-giu", binh, keep = true), "an"))
        assertEquals(kept.cover, kept.withMembers(an, listOf(an))?.cover)
    }

    @Test
    fun D08_offerDisappearsOnceOwnerChangesOrHeirRejoins() {
        val before = album(chi, listOf(an, chi)).copy(offer = TripOffer("chi", "j-chi"))
        assertEquals(before.offer, before.withMembers(chi, listOf(an, chi))?.offer)
        val now = chi.copy(role = "owner")
        assertNull(before.withMembers(now, listOf(an.copy(role = "editor"), now))?.offer)
        val mine = album(an, listOf(an, chi)).copy(offer = TripOffer("chi", "j-chi"))
        assertNull(mine.withMembers(an, listOf(an, chi.copy(joinId = "j-moi")))?.offer)
    }
}
