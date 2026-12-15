package vn.nhom2.lokap.collab

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.data.collab.forgottenFiles
import vn.nhom2.lokap.feature.settings.logoutWarning
import vn.nhom2.lokap.feature.trip.note

class TripDeliveryTest {
    private var row = TripDraft("binh","file","trip","join","round","A", status = DraftStatus.QUEUED)
    private var uid = "binh"
    private var gate = TripGate.OPEN
    private val server = linkedMapOf<String,String>()
    private val sent = mutableListOf<String>()
    private var afterUpload: () -> Unit = {}
    private var afterSave: () -> Unit = {}
    private var checks = 0
    private var lookup: () -> Unit = {}
    private val remote = object : TripTransfer {
        override suspend fun gate(d: TripDraft) = gate
        override suspend fun contributed(d: TripDraft): Boolean { checks++; lookup(); return d.media in server }
        override suspend fun upload(d: TripDraft, valid: () -> Boolean): String {
            check(valid())
            sent += d.media
            afterUpload()
            return "url"
        }
        override suspend fun publish(d: TripDraft) {
            check(d.url != null && d.uid == uid)
            server[d.media] = d.stage
            afterSave()
        }
    }
    private suspend fun runOnce() = TripDelivery(remote).run(row, { uid == row.uid }) { row = it }

    @Test fun D03_offlineResubmitStoredOnce() = runTest {
        afterSave = { throw IOException() }
        runOnce()
        val id = row.media
        assertEquals(DraftStatus.QUEUED, row.status)
        row = row.copy(stage="B")
        runOnce()
        assertEquals(DraftStatus.SENT,row.status)
        assertEquals(mapOf(id to "A"),server)
        assertEquals(listOf(id),sent)
    }
    @Test fun D03_restartAfterSigningAndMovingStage() = runTest {
        afterUpload = { throw IOException() }
        runOnce()
        val prev = row.media
        assertEquals("A",row.boundStage)
        row = row.copy(stage="B")
        afterUpload = {}
        runOnce()
        assertTrue(checks >= 1)
        assertNotEquals(prev,row.media)
        assertEquals(mapOf(row.media to "B"),server)
    }
    @Test fun D03_lostUploadResponseRetainsId() = runTest {
        afterUpload = { throw IOException() }
        runOnce()
        afterUpload = {}
        runOnce()
        assertEquals(listOf(row.media,row.media),sent)
        assertEquals(1,server.size)
    }
    @Test fun D03_restartsAfterUploadDoNotReupload() = runTest {
        row = row.copy(status=DraftStatus.SENDING, url="saved", boundStage="A",boundIntake="round")
        runOnce()
        assertTrue(sent.isEmpty())
        assertEquals(DraftStatus.SENT,row.status)
    }
    @Test fun D03_stopsAfterFiveFailures() = runTest {
        afterUpload = { throw IOException() }
        repeat(6) { runOnce() }
        assertEquals(5,sent.size)
        assertEquals(DraftStatus.FAILED,row.status)
    }
    @Test fun D04_removedUserCannotSendAsNextAccount() = runTest {
        afterUpload = { uid="chi" }
        runOnce()
        runOnce()
        assertTrue(server.isEmpty())
        assertEquals(1,sent.size)
        uid="binh"
        gate=TripGate.REMOVED
        runOnce()
        assertEquals(DraftStatus.REMOVED,row.status)
    }
    @Test fun D07_lockReturnsQueuedPhotoToDraft() = runTest {
        afterUpload = { gate=TripGate.LOCKED }
        runOnce()
        assertEquals(DraftStatus.LOCKED,row.status)
        assertTrue(server.isEmpty())
        gate=TripGate.OPEN
        runOnce()
        assertTrue(server.isEmpty())
        assertNotNull(row.url)
    }
    @Test fun D07_reopenedBeforeReconnectNeedsConfirmation() = runTest {
        gate=TripGate.LOCKED
        runOnce()
        assertTrue(sent.isEmpty())
        gate=TripGate.OPEN
        runOnce()
        assertTrue(sent.isEmpty())
        row=row.copy(intake="next",status=DraftStatus.QUEUED)
        runOnce()
        assertEquals(1,server.size)
    }
    @Test fun D04_logoutSeparatesPrivateDraftsFromPosts() {
        val message=logoutWarning(2,3)
        assertTrue("2" in message && "3" in message && "giữ" in message && "xoá" in message)
        assertTrue("có thể" in logoutWarning(null,null).lowercase())
    }
    @Test fun B4_onlyGridUsesSmallCloudinaryImage() {
        val url="https://res.cloudinary.com/demo/image/upload/v2/lokap/trips/t/p.jpg"
        assertTrue(tripThumbnail(url).contains("w_360"))
        assertEquals("/file",tripThumbnail("/file"))
    }

    @Test fun D04_recheckJoinRoleAndRoundBeforeCommit() {
        fun verify(join: String="join", role: String="editor", round: String="round", active: Boolean=true) =
            row.permission(active,join,role,"OPEN",round)
        assertEquals(TripGate.REMOVED, verify(join="other"))
        assertEquals(TripGate.REMOVED, verify(role="viewer"))
        assertEquals(TripGate.REMOVED, verify(active=false))
        assertEquals(TripGate.LOCKED, verify(round="new"))
        assertEquals(TripGate.OPEN, verify())
    }
    @Test fun D03_confirmingReceiptOnRestartNeverUploadsTwice() = runTest {
        row = row.copy(status=DraftStatus.CONFIRMING,url="url",boundStage="A",boundIntake="round")
        server[row.media]="A"
        runOnce()
        assertEquals(DraftStatus.SENT,row.status)
        assertTrue(sent.isEmpty())
    }
    @Test fun D07_changedIntakeReconcilesFirstThenUsesFreshId() = runTest {
        val old = row.media
        row = row.copy(boundStage="A",boundIntake="previous",url="orphan")
        runOnce()
        assertEquals(1,checks)
        assertNotEquals(old,row.media)
        assertEquals(listOf(row.media),sent)
    }

    @Test fun D03_interruptedFifthAttemptChecksReceiptButNeverSendsASixth() = runTest {
        row = row.copy(status=DraftStatus.SENDING,attempts=5,boundStage="A",boundIntake="round")
        runOnce()
        assertEquals(1,checks)
        assertTrue(sent.isEmpty())
        assertTrue(server.isEmpty())
        assertEquals(DraftStatus.FAILED,row.status)
        assertEquals(5,row.attempts)
    }

    @Test fun D03_interruptedFifthAttemptRecognizesCommittedPhoto() = runTest {
        row = row.copy(status=DraftStatus.CONFIRMING,attempts=5,boundStage="A",boundIntake="round",url="saved")
        server[row.media]="A"
        runOnce()
        assertEquals(DraftStatus.SENT,row.status)
        assertEquals(1,checks)
        assertTrue(sent.isEmpty())
    }

    private suspend fun settle() = TripDelivery(remote).settle(row) { row = it }
    private fun retry(joinId: String = row.joinId, stage: String = row.stage, intake: String = row.intake) {
        row = row.resend(TripTarget("trip",joinId,intake,listOf("A","B"),"UTC"),stage,null,"batch",0)
    }

    @Test fun A1_lostResponseIsNotCalledALocalDraft() = runTest {
        afterSave = { throw IOException() }
        runOnce()
        assertTrue(row.asked)
        val done = settle()
        assertEquals(DraftStatus.SENT,done.status)
        assertEquals(DraftStatus.SENT,row.status)
    }
    @Test fun A1_offlineCannotStopUntilReceiptIsKnown() = runTest {
        afterSave = { throw IOException() }
        runOnce()
        val before = row
        lookup = { throw IOException() }
        val error = runCatching { settle() }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue("chưa biết" in error!!.message!!.lowercase())
        assertEquals(before,row)
    }
    @Test fun A1_lastFailureStillRemembersThePendingAnswer() = runTest {
        row = row.copy(attempts=4)
        afterSave = { throw IOException() }
        runOnce()
        assertEquals(DraftStatus.FAILED,row.status)
        assertTrue(row.asked)
        assertTrue("Chưa rõ" in row.note())
    }
    @Test fun A1_serverSaysNoThenDraftCanBeStopped() = runTest {
        row = row.copy(status=DraftStatus.FAILED,asked=true,boundStage="A",boundIntake="round",boundJoin="join",url="url")
        assertFalse(settle().asked)
        assertEquals(DraftStatus.FAILED,row.status)
    }
    @Test fun A1_failureBeforePublishNeedsNoLookup() = runTest {
        afterUpload = { throw IOException() }
        runOnce()
        assertFalse(row.asked)
        lookup = { throw IOException() }
        assertEquals(row,settle())
    }
    @Test fun A2_rejoinedAuthorSendsUnderNewSeatWithFreshId() = runTest {
        afterUpload = { throw IOException() }
        runOnce()
        val old = row.media
        row = row.copy(status=DraftStatus.REMOVED)
        afterUpload = {}
        retry(joinId="again")
        runOnce()
        assertEquals(DraftStatus.SENT,row.status)
        assertNotEquals("relay giữ mã cũ cho lần vào trước",old,row.media)
        assertEquals("again",row.boundJoin)
    }
    @Test fun A2_photoFromOldSeatDoesNotHideTheResend() = runTest {
        afterSave = { throw IOException() }
        runOnce()
        val old = row.media
        row = row.copy(status=DraftStatus.REMOVED)
        afterSave = {}
        retry(joinId="again")
        runOnce()
        assertEquals("ảnh ở lần vào cũ nhóm không còn thấy",setOf(old,row.media),server.keys)
        assertNotEquals(old,row.media)
    }
    @Test fun A2_neverResendsToAnotherAlbum() {
        row = row.copy(status=DraftStatus.REMOVED)
        assertThrows(IllegalArgumentException::class.java) {
            row.resend(TripTarget("other","join","round",listOf("A"),"UTC"),"A",null,"batch",0)
        }
    }
    @Test fun A3_findsOnlyFilesWithoutADraft() {
        val dir = java.nio.file.Files.createTempDirectory("trip").toFile()
        try {
            val kept = tripId(); val lost = tripId()
            listOf("$kept.jpg","$lost.jpg","ghi-chu.txt").forEach { java.io.File(dir,it).writeText("x") }
            assertEquals(listOf("$lost.jpg"),forgottenFiles(dir,setOf(kept)).map { it.name })
            assertTrue(forgottenFiles(java.io.File(dir,"khong-co"),emptySet()).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
