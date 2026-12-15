package vn.nhom2.lokap.collab

import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*
import java.time.Instant

class TripAccessTest {
    private val now = Instant.parse("2026-12-15T00:00:00Z")
    private val me = TripMember("dung", "new", "viewer", now)
    private val old = TripPhoto("photo", "binh", "first", "hue", now.minusSeconds(1), "url")
    @Test fun D01_qrRejectedOrRevokedGrantsNothing() {
        val raw = TripQr.create()
        val hash = TripQr.digest(raw)!!
        assertEquals(64, hash.length)
        assertNotEquals(hash, raw)
        assertNull(TripQr.digest("lokap://friend/123"))
        assertNull(TripQr.digest(hash))
        assertFalse(TripInvite("x", "t", "", now, true).validAt(now))
        assertFalse(TripInvite("x", "t", "", now, false).validAt(now.plusSeconds(86400)))
        assertTrue(TripInvite("x", "t", "", now, false).validAt(now.plusSeconds(86399)))
        assertFalse(me.canEdit)
        assertFalse(me.canSend)
        assertTrue(me.copy(role="editor").canEdit)
        assertFalse(me.copy(role="editor").canApprove)
    }

    @Test fun D02_lateJoinSeesOnlyGrantedHistory() {
        val newer = old.copy(id="new", submittedAt=now)
        val list = listOf(old, newer, old, old.copy(id="other"))
        assertEquals(listOf(newer), visibleTripPhotos(me, list, emptySet()))
        val grant = TripGrant("new", "first", "photo")
        assertEquals(listOf(newer, old), visibleTripPhotos(me, list, setOf(grant)))
        assertEquals(listOf(newer), visibleTripPhotos(me.copy(joinId="again"), list, setOf(grant)))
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
