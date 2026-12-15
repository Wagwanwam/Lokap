package vn.nhom2.lokap.twinshot.ui.journal

import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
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
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.model.UsagePurpose.EXPORT_FILE
import vn.nhom2.lokap.domain.model.UsagePurpose.PRINT
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.twinshot.*
import vn.nhom2.lokap.feature.twinshot.journal.*
import vn.nhom2.lokap.twinshot.TwinMathFixtures.A
import vn.nhom2.lokap.twinshot.TwinMathFixtures.B
import vn.nhom2.lokap.twinshot.TwinMathFixtures.PAIR
import vn.nhom2.lokap.twinshot.TwinMathFixtures.session
import vn.nhom2.lokap.twinshot.ui.FakeTwinShotRepository

@OptIn(ExperimentalCoroutinesApi::class)
class TwinJournalViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val user = MutableStateFlow<User?>(User(A, A, "An", null))
    private val auth = object : AuthRepository by FakeAuthRepository() { override val currentUser = user }
    private val repo = FakeTwinShotRepository(A)
    private val saved = mutableListOf<Pair<String?, String>>()
    private val saver = object : TwinPhotoSaver {
        override fun requiresWritePermission() = false
        override suspend fun save(localPath: String?, url: String): Result<String> {
            saved += localPath to url
            return Result.success("ok")
        }
    }
    private lateinit var vm: TwinJournalViewModel
    private val state get() = vm.uiState.value
    private val at = Instant.parse("2026-12-19T12:00:00Z")
    private val partner = mapOf(PRINT to TwinConsent(ConsentState.GRANTED, 1, at))
    private lateinit var doc: TwinJournalDoc

    private fun add(day: String, status: TwinSessionStatus = TwinSessionStatus.DONE, generation: Long = 1): TwinJournalDoc {
        val s = session(at, at.plusSeconds(3600), status, setOf(A, B), day = day).copy(generation = generation)
        repo.putSession(s)
        for (uid in listOf(A, B)) repo.shots[s.id to uid] = TwinShot(
            uid, s.id, "https://cdn/$uid", "img", at, 60_000, if (uid == A) 420 else 540, at, "Chào $uid", null
        )
        return TwinJournalDoc(s.id, PAIR, generation, s.day, s.activity, s.title, listOf(A, B), mapOf(B to partner))
            .also(repo::putJournal)
    }

    private fun sent(uid: String = A) =
        TwinSentShot(uid, doc.sessionId, PAIR, 1, "r", "https://cdn/$uid", "/mine", at, at, false)

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        repo.putPair(repo.pair(B, TwinPairStatus.ACTIVE))
        repo.friendLinks.value = mapOf(PAIR to FriendLink(true, null))
        doc = add("2026-12-19")
        vm = TwinJournalViewModel(repo, auth, saver)
        vm.viewModelScope.launch { vm.uiState.collect() }
    }

    @After fun stop() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun onlyCompletedInCurrentGenerationNewestFirst() = runTest {
        add("2026-12-18", TwinSessionStatus.WAITING)
        add("2026-12-17", TwinSessionStatus.WITHDRAWN)
        add("2026-12-16", generation = 2)
        val last = add("2026-12-20")
        assertEquals(JournalStatus.OPEN, state.status)
        assertEquals(listOf(last.sessionId, doc.sessionId), state.entries.map { it.sessionId })
        val entry = state.entries.first()
        assertEquals("19:01 19/12 (UTC+7)", entry.mine?.localTime)
        assertEquals("21:01 19/12 (UTC+9)", entry.theirs?.localTime)
        assertEquals("Chào $A", entry.mine?.message)
        assertEquals("Chào $B", entry.theirs?.message)
        assertEquals(4, repo.calls.count { it.startsWith("shot:") })
        repo.updateSession(last.sessionId) { it.copy(submitted = setOf(A)) }
        assertEquals(doc.sessionId, state.entries.single().sessionId)
    }

    @Test fun consentWritesOnlyMyPurposeAndFollowsRemoteChanges() = runTest {
        assertEquals("Bạn ấy chưa đồng ý", state.entries.single().partnerText(EXPORT_FILE))
        vm.onAction(TwinJournalAction.SetConsent(doc.sessionId, EXPORT_FILE, true))
        assertFalse(state.canMakeBook)
        vm.onAction(TwinJournalAction.SetConsent(doc.sessionId, PRINT, true))
        assertTrue(state.canMakeBook)
        val consent = repo.journal.value.getValue(doc.sessionId).consent
        assertEquals(partner, consent[B])
        assertEquals(setOf(PRINT, EXPORT_FILE), consent.getValue(A).keys)
        repo.putJournal(doc)
        assertFalse(state.entries.single().allows(PRINT))
        assertFalse(state.canMakeBook)
        vm.onAction(TwinJournalAction.SetConsent(doc.sessionId, UsagePurpose.PUBLISH, true))
        vm.onAction(TwinJournalAction.SetConsent("missing", PRINT, true))
        assertEquals(2, repo.calls.count { it.startsWith("consent:") })
        assertEquals(2, repo.calls.count { it.startsWith("shot:") })
    }

    @Test fun failedWriteRevertsSwitch() = runTest {
        repo.failNext = AppException("Không lưu được lựa chọn")
        vm.onAction(TwinJournalAction.SetConsent(doc.sessionId, PRINT, true))
        assertFalse(state.entries.single().allows(PRINT))
        assertTrue(state.entries.single().sending.isEmpty())
        assertEquals("Không lưu được lựa chọn", state.message)
    }

    @Test fun endedOnlyMySentPhotosRemainAndCanBeSaved() = runTest {
        repo.sent.value = listOf(sent(B), sent(), sent().copy(sessionId = "old", withdrawn = true))
        repo.stop(PAIR, 1)
        assertEquals(JournalStatus.CLOSED, state.status)
        assertTrue(state.ended && state.entries.isEmpty())
        assertEquals("https://cdn/$A", state.sent.single().imageUrl)
        vm.onAction(TwinJournalAction.SetConsent(doc.sessionId, PRINT, true))
        assertFalse(repo.calls.any { it.startsWith("consent:") })
        vm.onAction(TwinJournalAction.Save(doc.sessionId))
        assertEquals(listOf("/mine" to "https://cdn/$A"), saved)
        user.value = null
        assertTrue(state.sent.isEmpty())
        vm.onAction(TwinJournalAction.Save(doc.sessionId))
        assertEquals(1, saved.size)
    }

    @Test fun withdrawalClearsJournalAndOwnSentCopy() = runTest {
        repo.sent.value = listOf(sent())
        vm.onAction(TwinJournalAction.AskWithdraw(doc.sessionId))
        assertNotNull(state.dialog)
        vm.onAction(TwinJournalAction.ConfirmDialog)
        assertNull(state.dialog)
        assertTrue(state.entries.isEmpty())
        repo.stop(PAIR, 1)
        assertTrue(state.sent.isEmpty())
    }

    @Test fun staleLockOrUnfriendClosesJournalEvenBeforePairUpdate() = runTest {
        repo.lock.value = TwinLoad.Loaded(TwinLock(PAIR, 2))
        assertTrue(state.ended && state.entries.isEmpty())
        repo.lock.value = TwinLoad.Loaded(TwinLock(PAIR, 1))
        assertEquals(1, state.entries.size)
        repo.friendLinks.value = mapOf(PAIR to null)
        assertTrue(state.ended && state.entries.isEmpty())
    }

    @Test fun missingShotCanBeRetried() = runTest {
        val original = repo.shots.remove(doc.sessionId to B)!!
        repo.putJournal(doc.copy(generation = 2))
        repo.putJournal(doc)
        assertTrue(state.entries.single().photosFailed)
        repo.shots[doc.sessionId to B] = original
        vm.onAction(TwinJournalAction.RetryPhotos)
        assertFalse(state.entries.single().photosFailed)
        assertNotNull(state.entries.single().theirs)
    }
}
