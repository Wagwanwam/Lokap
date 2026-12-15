package vn.nhom2.lokap.collab

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsageConsent
import vn.nhom2.lokap.domain.model.UsagePurpose

class TripCoverTest {
    private val an = TripMember("an", "j-an", "owner", Instant.EPOCH)
    private val binh = TripMember("binh", "j-binh", "contributor", Instant.EPOCH)
    private fun photo(id: String, stage: String = "s1", by: TripMember = binh, at: Long = 0) =
        TripPhoto(id, by.uid, by.joinId, stage, Instant.ofEpochSecond(at), "url-$id")
    private fun stage(id: String, position: Int, place: String = "") =
        TripStage(id, "Chặng $id", "2026-12-1${5 + position}", position, place)
    private fun album(photos: List<TripPhoto>, stages: List<TripStage> = listOf(stage("s1", 0))) = TripAlbum(
        TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh"), an, listOf(an, binh),
        stages, photos, emptyList(), emptyList()
    )
    private fun TripAlbum.covered(id: String, version: Int = 5, state: ConsentState? = null) = copy(
        info = info.copy(cover = version), cover = TripCover(version, photo(id), "an"),
        consent = state?.let { UsageConsent(id, "binh", UsagePurpose.PRINT, it, version, Instant.EPOCH) }
    )

    @Test fun D02_noReadableCoverFallsBackTheSameWayAsNoCover() {
        val photos = listOf(photo("moi", at = 9), photo("cu"))
        val none = album(photos)
        val hidden = none.copy(info = none.info.copy(cover = 5))
        assertEquals("moi", none.coverPhoto()?.id)
        assertEquals(none.coverPhoto(), hidden.coverPhoto())
        assertEquals("cu", none.covered("cu").coverPhoto()?.id)
        assertNull(album(emptyList()).coverPhoto())
    }

    @Test fun D02_coverIsShownEvenBeforeItsPageIsLoaded() =
        assertEquals("xa", album(listOf(photo("gan"))).covered("xa").coverPhoto()?.id)

    @Test fun D06_countsOnlyVotesOfPresentMembersOnVisiblePhotos() {
        val group = album(listOf(photo("a"), photo("b")))
        assertEquals(mapOf("a" to 2), group.tally(mapOf("j-an" to "a", "j-binh" to "a", "j-da-roi" to "b")))
        assertEquals(mapOf("a" to 1), group.tally(mapOf("j-an" to "a", "j-binh" to "khong-thay")))
    }

    @Test fun D06_winningPhotoStaysOutOfPrintUntilItsAuthorAgreesToThisVersion() {
        val group = album(listOf(photo("a"), photo("b")))
        for (state in listOf(null, ConsentState.PENDING, ConsentState.DECLINED, ConsentState.REVOKED))
            assertNull(group.covered("a", state = state).printableCover())
        assertEquals("a", group.covered("a", state = ConsentState.GRANTED).printableCover()?.id)

        val agreed = group.covered("a", 5, ConsentState.GRANTED)
        assertNull("đồng ý cho bản 5 không dùng cho bản 6",
            agreed.copy(cover = agreed.cover!!.copy(version = 6)).printableCover())
        assertNull("đồng ý cho ảnh a không dùng cho ảnh b",
            agreed.copy(cover = agreed.cover!!.copy(photo = photo("b"))).printableCover())
        assertNull("đồng ý công khai không phải đồng ý in",
            agreed.copy(consent = agreed.consent!!.copy(purpose = UsagePurpose.PUBLISH)).printableCover())
        assertNull("chưa chọn bìa thì ảnh thay thế không được tự vào bản in", group.printableCover())
    }

    @Test fun D06_declinedCoverLeavesThePrintDraftButStaysInTheGroup() {
        val group = album(listOf(photo("a"))).covered("a", state = ConsentState.DECLINED)
        assertEquals("a", (group.passport(print = false).first() as BookPage.Cover).photo?.id)
        assertNull((group.passport(print = true).first() as BookPage.Cover).photo)
        assertEquals("a", group.coverPhoto()?.id)
    }

    @Test fun passportHasCoverThreeStagesNotesAndEnding() {
        val stages = listOf(stage("s1", 0, "Đại Nội"), stage("s2", 1), stage("s3", 2))
        val photos = stages.flatMap { leg -> (1..4).map { photo("${leg.id}-$it", leg.id) } }
        val pages = album(photos, stages).passport(print = false)
        assertEquals(6, pages.size)
        val legs = pages.filterIsInstance<BookPage.Stage>()
        assertEquals(stages, legs.map { it.stage })
        assertEquals("s1-1", legs[0].large?.id)
        assertEquals(listOf("s1-2", "s1-3", "s1-4"), legs[0].small.map { it.id })
        assertEquals(listOf(BookPage.Notes, BookPage.End), pages.takeLast(2))
    }

    @Test fun passportKeepsEmptyStagesAndOnlyFourPhotosEach() {
        val stages = listOf(stage("s1", 0), stage("trong", 1))
        val pages = album((1..7).map { photo("p$it") }, stages).passport(print = false)
        val (full, empty) = pages.filterIsInstance<BookPage.Stage>()
        assertEquals(3, full.small.size)
        assertNull(empty.large)
        assertTrue(empty.small.isEmpty())
    }

    @Test fun D05_savingAfterSomeoneElseIsAConflict() {
        val mine = CoverDraft("t", 4, "a", "j-binh", "binh")
        assertEquals(CoverState.READY, mine.against(4, null))
        assertEquals(CoverState.CONFLICT, mine.against(5, TripCover(5, photo("b"), "an")))
        assertEquals("bìa mới là ảnh mình không được xem", CoverState.CONFLICT, mine.against(5, null))
    }

    @Test fun D05_lostResponseIsNotAConflict() {
        val mine = CoverDraft("t", 4, "a", "j-binh", "binh")
        assertEquals(CoverState.SAVED, mine.against(5, TripCover(5, photo("a"), "an")))
        assertEquals("người khác chọn trùng ảnh thì cũng đã đúng ý mình",
            CoverState.SAVED, mine.against(5, TripCover(5, photo("a"), "chi")))
        assertEquals(CoverState.CONFLICT, mine.against(6, TripCover(6, photo("b"), "chi")))
    }
}
