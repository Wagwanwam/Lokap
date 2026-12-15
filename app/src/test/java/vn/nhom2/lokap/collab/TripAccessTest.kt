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
        assertFalse("lời mời cũ không ghi hạn tính 24 giờ", TripInvite("x", "t", "", now, false).validAt(now.plusSeconds(86400)))
        assertTrue(TripInvite("x", "t", "", now, false).validAt(now.plusSeconds(86399)))
        val week = TripInvite("x", "t", "", now, false, expires = now.plusSeconds(7 * 86400))
        assertTrue(week.validAt(now.plusSeconds(6 * 86400)))
        assertFalse(week.validAt(now.plusSeconds(7 * 86400)))
        assertFalse("thu hồi thắng hạn", week.copy(revoked = true).validAt(now))
        assertFalse(me.canEdit)
        assertTrue(me.copy(role="editor").canEdit)
        assertFalse(me.copy(role="editor").canApprove)
    }

    @Test fun D01_inviteTermEndsWithTripAndNeverPassesThirtyDays() {
        val trip = TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh")
        assertEquals(now.plusSeconds(86400), trip.inviteUntil(InviteTerm.DAY, now))
        assertEquals(now.plusSeconds(7 * 86400), trip.inviteUntil(InviteTerm.WEEK, now))
        assertEquals("hết ngày cuối theo giờ của chuyến", Instant.parse("2026-12-18T17:00:00Z"), trip.inviteUntil(InviteTerm.TRIP, now))
        val far = trip.copy(end = "2027-06-01").inviteUntil(InviteTerm.TRIP, now)!!
        assertTrue(far > now.plusSeconds(29L * 86400) && far < now.plusSeconds(30L * 86400))
        assertNull("chuyến đã xong", trip.copy(start = "2026-12-01", end = "2026-12-02").inviteUntil(InviteTerm.TRIP, now))
    }

    @Test fun D01_everyActiveMemberSendsOldViewerIncluded() {
        for (role in listOf("owner", "editor", "contributor", "viewer")) assertTrue(role, me.copy(role=role).canSend)
        assertFalse(me.copy(active=false).canSend)
        assertEquals(TripStage("t", "Chung", "2026-12-15", 0),
            TripInfo("t", "Huế", "2026-12-15", "2026-12-18", "Asia/Ho_Chi_Minh").defaultStage)
    }

    @Test fun D02_openHistoryShowsOldPhotosToLateJoiner() {
        assertEquals(listOf(old), visibleTripPhotos(me, listOf(old), emptySet(), openHistory = true))
        assertEquals(emptyList<TripPhoto>(), visibleTripPhotos(me, listOf(old), emptySet()))
        assertEquals(emptyList<TripPhoto>(), visibleTripPhotos(me.copy(active=false), listOf(old), emptySet(), openHistory = true))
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
