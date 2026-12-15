package vn.nhom2.lokap.feature.trip

import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*

class TripPresentationTest {
    private val album = sampleAlbum()
    private val photo = album.photos.first()
    private val late = TripMember("u", "j", "viewer", photo.submittedAt.plusSeconds(1))

    @Test fun useCurrentStageEvenIfItsLastPageDisappears() {
        assertEquals("s2", album.initialStage("leg:s2:0"))
        assertEquals("s", album.initialStage("leg:s:2"))
    }

    @Test fun onlyAutoSelectUnambiguousStageFromCover() {
        assertNull(album.initialStage("cover"))
        assertNull(album.initialStage("leg:other:0"))
        assertEquals("s2", album.copy(stages = album.stages.takeLast(1)).initialStage("cover"))
        assertNull(album.copy(stages = emptyList()).initialStage("cover"))
    }

    @Test fun reorderingPreservesDraftKeysAndRelativeOrder() {
        val files = List(4) { SelectedImage("local", "key$it") }
        assertEquals(listOf("key3","key0","key1","key2"), files.moveFirst(3).map { it.id })
        assertEquals("key0", files.first().id)
    }

    @Test fun draftLabelsUseOnlyMatchingAlbumNames() {
        val other = album.info.copy(id = "different", title = "Đà Lạt")
        val ui = TripUi(album = album, home = TripHome(albums = listOf(other)))
        assertEquals(album.info.title, ui.albumName(album.info.id))
        assertEquals(other.title, ui.albumName(other.id))
        assertEquals("Album khác", ui.albumName("bd147a"))
        assertEquals("Chưa chọn album", ui.albumName(""))
    }

    @Test fun onlyNewMembersCanReceiveOldPhotos() {
        val group = album.copy(members = album.members + late)
        assertEquals(listOf(late), group.shareRecipients(photo))
        assertTrue(group.copy(me = late).shareRecipients(photo).isEmpty())
        assertTrue(group.copy(me = album.me.copy(joinId = "rejoined")).shareRecipients(photo).isEmpty())
    }

    @Test fun openHistoryAlbumHasNobodyToGrant() {
        val group = album.copy(info = album.info.copy(openHistory = true), members = album.members + late)
        assertTrue(group.shareRecipients(photo).isEmpty())
    }

    @Test fun oldViewerIsShownAsContributor() {
        assertEquals("Người góp", roleLabel("viewer"))
        assertFalse("viewer" in roles)
    }

    @Test fun closedAlbumOnlyAllowsRevokingExistingAccess() {
        val closed = album.copy(info = album.info.copy(closed = true, locked = true), members = album.members + late)
        assertTrue(closed.shareRecipients(photo).isEmpty())
        val grant = TripGrant(late.joinId, photo.authorJoin, photo.id)
        assertEquals(listOf(late), closed.copy(shared = setOf(grant)).shareRecipients(photo))
    }

    @Test fun coverRequiresEditorAndOpenAlbum() {
        assertTrue(album.mayChooseCover())
        assertTrue(album.copy(me = album.me.copy(role = "editor")).mayChooseCover())
        assertFalse(album.copy(me = album.me.copy(role = "contributor")).mayChooseCover())
        assertFalse(album.copy(info = album.info.copy(closed = true)).mayChooseCover())
    }
}
