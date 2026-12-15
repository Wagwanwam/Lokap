package vn.nhom2.lokap.collab

import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*
import java.time.Instant

class TripAccessTest {
    private val now = Instant.parse("2026-12-15T00:00:00Z")
    private val me = TripMember("dung", "new", "viewer", now)
    private val old = TripPhoto("photo", "binh", "first", "hue", now.minusSeconds(1), "url")
    @Test fun D01_qrNeverExpiresOnlyOldRevokedStays() {
        val raw = TripQr.create()
        val hash = TripQr.digest(raw)!!
        assertEquals(64, hash.length)
        assertNotEquals(hash, raw)
        assertNull(TripQr.digest("lokap://friend/123"))
        assertNull(TripQr.digest(hash))
        assertFalse(TripInvite("x", "t", "", now, true).usable)
        assertTrue("không còn hạn 24 giờ", TripInvite("x", "t", "", now.minusSeconds(30L * 86400), false).usable)
    }

    @Test fun D01_everyActiveMemberSendsOldViewerIncluded() {
        for (role in listOf("owner", "editor", "contributor", "viewer")) assertTrue(role, me.copy(role=role).canSend)
        assertFalse(me.copy(active=false).canSend)
        assertFalse(me.canEdit)
        assertTrue(me.copy(role="editor").canEdit)
        assertFalse(me.copy(role="editor").canApprove)
    }

    @Test fun D02_lateJoinSeesOldPhotosLeaversOnlyKept() {
        val author = me.copy(uid="binh", joinId="first", role="contributor", approved=now.minusSeconds(60))
        val newer = old.copy(id="new", submittedAt=now)
        val gone = old.copy(id="gone", authorJoin="left")
        val kept = old.copy(id="kept", authorJoin="left", keep=true)
        val list = listOf(old, newer, old, gone, kept)
        assertEquals(listOf("new", "photo", "kept"), visibleTripPhotos(me, listOf(me, author), list).map { it.id })
        assertEquals(emptyList<TripPhoto>(), visibleTripPhotos(me.copy(active=false), listOf(author), list))
    }

    @Test fun D02_assembleNamesMembersAndHidesRequestsFromNonOwner() {
        val info = TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh")
        val owner = me.copy(uid="an", joinId="t", role="owner")
        val ask = Application("chi", "j", "Thành viên")
        val members = listOf(owner, me, me.copy(uid="cu", joinId="old", active=false))
        val names = mapOf("an" to "An", "chi" to "Chi")
        val forDung = assembleTripAlbum("dung", info, members, emptyList(), listOf(old), listOf(ask), names, false)!!
        assertEquals(listOf("An", "Thành viên"), forDung.members.map { it.name })
        assertEquals(emptyList<Application>(), forDung.requests)
        val forAn = assembleTripAlbum("an", info, members, emptyList(), emptyList(), listOf(ask), names, true)!!
        assertEquals(listOf("Chi"), forAn.requests.map { it.name })
        assertTrue(forAn.more)
        assertNull("không còn trong nhóm", assembleTripAlbum("cu", info, members, emptyList(), emptyList(), emptyList(), names, false))
        assertNull("chưa có thông tin album", assembleTripAlbum("an", null, members, emptyList(), emptyList(), emptyList(), names, false))
        assertEquals(TripStage("t", "Chung", "2026-12-15", 0), info.defaultStage)
    }

    @Test fun D04_removedUserCannotSendAsNextAccount() {
        val fake = mutableListOf<String>()
        val upload = OnlineTripUpload("binh","old","round")
        fun send(uid: String, member: TripMember) {
            if (upload.permitted(uid, member, "round")) fake += uid
        }
        val author = me.copy(uid="binh",joinId="old",role="contributor")
        send("chi",author)
        send("binh",author.copy(active=false))
        send("binh",author.copy(joinId="rejoined"))
        send("binh",author)
        assertEquals(listOf("binh"),fake)
    }
}
