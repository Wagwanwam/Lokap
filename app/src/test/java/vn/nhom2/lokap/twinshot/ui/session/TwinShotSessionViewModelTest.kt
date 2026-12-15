package vn.nhom2.lokap.twinshot.ui.session

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
import vn.nhom2.lokap.core.navigation.TwinShotRoute
import vn.nhom2.lokap.core.navigation.TwinShotSessionRoute
import vn.nhom2.lokap.core.navigation.collabPushTarget
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.PhotoGalleryRepository
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.feature.twinshot.session.CompositeLayout
import vn.nhom2.lokap.feature.twinshot.session.RoomStage
import vn.nhom2.lokap.feature.twinshot.session.SessionDialog
import vn.nhom2.lokap.feature.twinshot.session.TwinComposer
import vn.nhom2.lokap.feature.twinshot.session.TwinCompositeSpec
import vn.nhom2.lokap.feature.twinshot.session.TwinCountdown
import vn.nhom2.lokap.feature.twinshot.session.TwinSessionAction
import vn.nhom2.lokap.feature.twinshot.session.TwinShotSessionViewModel
import vn.nhom2.lokap.twinshot.ui.FakeTwinShotRepository
import vn.nhom2.lokap.twinshot.ui.TestSocialRepository

/** Đợt 5b · phòng chụp: C04, C05, C06, C07, C09 ở tầng ViewModel (repository giả). */
@OptIn(ExperimentalCoroutinesApi::class)
class TwinShotSessionViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val auth = FakeAuthRepository()
    private val me = auth.currentUser.value!!.id
    private val other = "binh"
    private val social = TestSocialRepository(
        SocialGraph(users = mapOf(other to User(other, other, "Bình", null)), isLoaded = true)
    )
    private val repo = FakeTwinShotRepository(me)
    private val scheduleId = "0123456789abcdef0123456789abcdef"
    private val day = LocalDate.parse("2026-12-19")
    private val sid = TwinTime.sessionId(scheduleId, day)
    /** 19:00 Đà Nẵng = mốc bắt đầu. */
    private val t = Instant.parse("2026-12-19T12:00:00Z")
    /** Giờ máy (WallClock); giờ server = giờ máy + độ lệch. */
    private var wall: Instant = t.minusSeconds(300)
    private val composer = FakeComposer()
    private val gallery = FakeGallery()
    private val pair = repo.pair(other, TwinPairStatus.ACTIVE)

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        repo.putPair(pair)
        repo.serverNow = { wall.plusMillis(repo.clockEstimate?.offsetMs ?: 0) }
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private fun session(
        mode: TwinMode = TwinMode.SIMULTANEOUS,
        status: TwinSessionStatus = TwinSessionStatus.WAITING,
        armedAt: Instant? = null,
        submitted: Set<String> = emptySet(),
        ready: Map<String, Instant> = emptyMap(),
        votes: Map<String, TwinMode> = emptyMap()
    ) = TwinSession(
        id = sid, pairId = pair.id, scheduleId = scheduleId, day = day, generation = 1, scheduleVersion = 1,
        activity = TwinActivity.DINNER, title = "Cùng ăn tối", mode = mode, windowSec = 30, startAt = t, durationMin = 45,
        relayHours = 24, deadline = TwinTime.deadline(t, mode, 45, 24), ready = ready, armedAt = armedAt, submitted = submitted,
        withdrawn = emptySet(), switchVotes = votes, status = status
    )

    private fun shot(uid: String, capturedAt: Instant, submittedAt: Instant, offset: Long? = 0) = TwinShot(
        uid, sid, "https://res.cloudinary.com/demo/image/upload/lokap/twinshot/$uid/x.jpg", "lokap/twinshot/$uid/x",
        capturedAt, offset, 420, submittedAt, "", null
    )

    private fun pendingRow(id: String, capturedAt: Instant, state: TwinPendingState = TwinPendingState.QUEUED, offset: Long? = 0) =
        TwinPendingShot(
            id, me, pair.id, 1, sid, "/files/twinshot/$me/$id.jpg", capturedAt.toEpochMilli(), offset, 420, "", null, state,
            null, 0, capturedAt, capturedAt
        )

    private fun TestScope.vm(): TwinShotSessionViewModel {
        val vm = TwinShotSessionViewModel(
            SavedStateHandle(mapOf("sessionId" to sid)), repo, social, auth, WallClock { wall }, gallery, composer
        ).also { it.deviceZone = { ZoneId.of("Asia/Ho_Chi_Minh") } }
        runCurrent()
        return vm
    }

    private fun TestScope.tick(vm: TwinShotSessionViewModel) {
        vm.onAction(TwinSessionAction.Tick)
        runCurrent()
    }

    private fun count(call: String) = repo.calls.count { it == call }

    // ------------------------------------------------------------------ C04

    @Test
    fun c04_withoutCameraNoReadyNoBeatNoArm_thenOneArmOnly() = runTest(dispatcher) {
        repo.putSession(session(ready = mapOf(other to wall.minusSeconds(5))))
        val vm = vm()
        vm.onResume()
        vm.onAction(TwinSessionAction.CameraPermission(false))
        vm.onAction(TwinSessionAction.Ready)
        vm.onAction(TwinSessionAction.Ready)
        runCurrent()
        assertEquals(RoomStage.WAITING, vm.uiState.value.stage)
        assertFalse(vm.uiState.value.canReady)
        assertFalse(vm.uiState.value.readyPressed)
        assertEquals("Cần quyền máy ảnh", vm.uiState.value.message)
        assertEquals(0, count("beat"))
        assertEquals(0, count("arm"))
        assertNull(repo.sessions.value.getValue(sid).armedAt)

        vm.onAction(TwinSessionAction.CameraPermission(true))
        runCurrent()
        assertTrue(vm.uiState.value.canReady)
        vm.onAction(TwinSessionAction.Ready)
        vm.onAction(TwinSessionAction.Ready) // bấm hai lần
        runCurrent()
        assertEquals(1, count("beat"))
        assertEquals(1, count("arm"))
        val armedAt = repo.sessions.value.getValue(sid).armedAt
        assertEquals(wall, armedAt)
        assertEquals(RoomStage.COUNTDOWN, vm.uiState.value.stage)
        vm.onAction(TwinSessionAction.Ready)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, count("arm"))
        assertEquals(armedAt, repo.sessions.value.getValue(sid).armedAt)
        vm.onPause()
    }

    @Test
    fun noClockEstimateKeepsReadyDisabled() = runTest(dispatcher) {
        repo.clockEstimate = null
        repo.putSession(session())
        val vm = vm()
        vm.onResume()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        vm.onAction(TwinSessionAction.Ready)
        runCurrent()
        assertFalse(vm.uiState.value.canReady)
        assertEquals("Đang chờ kết nối", vm.uiState.value.message)
        assertEquals(0, count("beat"))
    }

    // ------------------------------------------------------------------ nhịp sẵn sàng

    @Test
    fun heartbeatRunsOnlyWhileResumed_andLeavesOnClear() = runTest(dispatcher) {
        repo.putSession(session())
        val vm = vm()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        vm.onAction(TwinSessionAction.Ready)
        runCurrent()
        assertEquals("chưa resumed thì không gửi nhịp", 0, count("beat"))

        vm.onResume()
        runCurrent()
        assertEquals(1, count("beat"))
        advanceTimeBy(20_001)
        assertEquals(2, count("beat"))

        vm.onPause()
        advanceTimeBy(120_000)
        assertEquals("tạm dừng thì ngừng nhịp", 2, count("beat"))

        vm.onResume()
        runCurrent()
        assertEquals(3, count("beat"))
        assertEquals("một mình thì không arm", 0, count("arm"))

        vm.onPause()
        val store = ViewModelStore()
        store.put("room", vm)
        store.clear()
        assertEquals(1, count("leave"))
        assertFalse(me in repo.sessions.value.getValue(sid).ready)
    }

    // ------------------------------------------------------------------ đếm ngược

    @Test
    fun countdownUsesArmedAtPlusFiveSecondsOnCorrectedClock() = runTest(dispatcher) {
        repo.clockEstimate = ClockEstimate(offsetMs = 3_000, rttMs = 80)
        repo.putSession(session(status = TwinSessionStatus.ARMED, armedAt = t))
        wall = t // giờ server = t + 3 s
        val vm = vm()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        runCurrent()
        assertEquals(RoomStage.COUNTDOWN, vm.uiState.value.stage)
        assertEquals(TwinCountdown.Starting(2), vm.uiState.value.countdown)
        assertTrue(vm.uiState.value.keepScreenOn)
        assertFalse(vm.uiState.value.canCapture)

        wall = t.plusMillis(4_500) // server t + 7.5 s → còn 27.5 s → 28
        tick(vm)
        assertEquals(RoomStage.CAPTURE, vm.uiState.value.stage)
        assertEquals(TwinCountdown.Window(28), vm.uiState.value.countdown)
        assertTrue(vm.uiState.value.canCapture)
        assertTrue(vm.uiState.value.keepScreenOn)

        wall = t.plusSeconds(33) // server t + 36 s > t + 35 s
        tick(vm)
        assertEquals(TwinCountdown.Over, vm.uiState.value.countdown)
        assertFalse(vm.uiState.value.keepScreenOn)
        assertEquals("vẫn chụp được tới hạn (ảnh trễ → C06)", RoomStage.CAPTURE, vm.uiState.value.stage)
    }

    @Test
    fun sendQueuesDraftWithDeviceTimeOffsetAndUtcOffset() = runTest(dispatcher) {
        repo.clockEstimate = ClockEstimate(offsetMs = -1_200, rttMs = 80)
        repo.putSession(session(status = TwinSessionStatus.ARMED, armedAt = t))
        wall = t.plusSeconds(10)
        val vm = vm()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        vm.onAction(TwinSessionAction.Shoot)
        val shotAt = wall
        wall = wall.plusSeconds(1)
        vm.onAction(TwinSessionAction.Captured("/cache/lokap_draft_1.jpg"))
        runCurrent()
        assertEquals(1, vm.uiState.value.shutter)
        assertEquals(RoomStage.REVIEW, vm.uiState.value.stage)
        vm.onAction(TwinSessionAction.SetNote("Phở"))
        vm.onAction(TwinSessionAction.SetCity("  "))
        vm.onAction(TwinSessionAction.Send)
        runCurrent()
        val draft = repo.lastDraft!!
        assertEquals(shotAt.toEpochMilli(), draft.capturedAtDeviceMs)
        assertEquals(-1_200L, draft.clockOffsetMs)
        assertEquals(420, draft.utcOffsetMin)
        assertEquals("Phở", draft.message)
        assertNull(draft.cityLabel)
        assertEquals(RoomStage.PENDING, vm.uiState.value.stage)
        assertFalse("đang có ảnh chờ gửi thì tắt camera", vm.uiState.value.canCapture)
    }

    // ------------------------------------------------------------------ C05

    @Test
    fun c05_secretShowsOnlySubmittedFlagUntilBothSent() = runTest(dispatcher) {
        repo.putSession(session(mode = TwinMode.SECRET, submitted = setOf(other)))
        repo.shots[sid to other] = shot(other, t, t.plusSeconds(2))
        wall = t
        val vm = vm()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        runCurrent()
        assertTrue(vm.uiState.value.partnerSubmitted)
        assertNull(vm.uiState.value.partnerImage)
        assertFalse(repo.calls.contains("shot:$other"))
        assertEquals(RoomStage.CAPTURE, vm.uiState.value.stage)

        repo.shots[sid to me] = shot(me, t.plusSeconds(60), t.plusSeconds(62))
        repo.updateSession(sid) { it.copy(submitted = setOf(me, other), status = TwinSessionStatus.DONE) }
        runCurrent()
        assertTrue(repo.calls.contains("shot:$other"))
        assertNotNull(vm.uiState.value.partnerImage)
        assertEquals(RoomStage.DONE, vm.uiState.value.stage)
    }

    @Test
    fun secretSwitchAsksConfirmBecauseSentPhotoWillShow() = runTest(dispatcher) {
        repo.putSession(session(mode = TwinMode.SECRET, submitted = setOf(me)))
        repo.shots[sid to me] = shot(me, t, t.plusSeconds(2))
        wall = t.plusSeconds(10)
        val vm = vm()
        vm.onAction(TwinSessionAction.AskVote(TwinMode.RELAY))
        runCurrent()
        assertEquals(SessionDialog.Vote(TwinMode.RELAY, reveal = true), vm.uiState.value.dialog)
        assertFalse(repo.calls.any { it.startsWith("vote") })
        vm.onAction(TwinSessionAction.ConfirmDialog)
        runCurrent()
        assertEquals(1, count("vote:relay"))
        assertNull(vm.uiState.value.dialog)
        assertFalse("đã gửi ảnh thì không đổi về Đồng thời", TwinMode.SIMULTANEOUS in vm.uiState.value.voteChoices)
    }

    // ------------------------------------------------------------------ C06

    @Test
    fun c06_lateUploadAsksBothToSwitchToRelay() = runTest(dispatcher) {
        repo.putSession(session(status = TwinSessionStatus.ARMED, armedAt = t, votes = mapOf(other to TwinMode.RELAY)))
        repo.pending.value = listOf(pendingRow("req1", t.plusSeconds(10)))
        wall = t.plusSeconds(20)
        val vm = vm()
        assertEquals(RoomStage.PENDING, vm.uiState.value.stage)
        assertFalse("còn kịp nộp trong 120 s", vm.uiState.value.askRelay)

        wall = t.plusSeconds(10 + 121)
        tick(vm)
        assertTrue(vm.uiState.value.askRelay)
        assertEquals(TwinMode.RELAY, vm.uiState.value.partnerVote)
        vm.onAction(TwinSessionAction.AskVote(TwinMode.RELAY))
        runCurrent()
        assertEquals(1, count("vote:relay"))
        assertEquals(TwinMode.RELAY, repo.sessions.value.getValue(sid).mode)
        assertEquals(TwinMode.RELAY, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.askRelay)
    }

    @Test
    fun c06_doneWithLateSubmitHasNoSimultaneousLabel() = runTest(dispatcher) {
        repo.putSession(session(status = TwinSessionStatus.DONE, armedAt = t, submitted = setOf(me, other)))
        repo.shots[sid to me] = shot(me, t.plusSeconds(10), t.plusSeconds(12))
        repo.shots[sid to other] = shot(other, t.plusSeconds(20), t.plusSeconds(20 + 121))
        wall = t.plusSeconds(200)
        val vm = vm()
        assertEquals(RoomStage.DONE, vm.uiState.value.stage)
        assertFalse(vm.uiState.value.simultaneous)
        assertTrue(vm.uiState.value.askRelay)
        assertFalse(composer.specs.single().simultaneous)
    }

    @Test
    fun doneInWindowShowsSimultaneousLabel() = runTest(dispatcher) {
        repo.putSession(session(status = TwinSessionStatus.DONE, armedAt = t, submitted = setOf(me, other)))
        repo.shots[sid to me] = shot(me, t.plusSeconds(10), t.plusSeconds(12))
        repo.shots[sid to other] = shot(other, t.plusSeconds(20), t.plusSeconds(25))
        wall = t.plusSeconds(60)
        val vm = vm()
        assertTrue(vm.uiState.value.simultaneous)
        assertFalse(vm.uiState.value.askRelay)
        assertTrue(composer.specs.single().simultaneous)
        assertEquals("19:00 19/12 (UTC+7)", composer.specs.single().mine.time)
    }

    // ------------------------------------------------------------------ C07, C09

    @Test
    fun c07_resendStillShowsOnePair() = runTest(dispatcher) {
        repo.putSession(session(status = TwinSessionStatus.DONE, armedAt = t, submitted = setOf(me, other)))
        repo.shots[sid to me] = shot(me, t.plusSeconds(10), t.plusSeconds(12))
        repo.shots[sid to other] = shot(other, t.plusSeconds(20), t.plusSeconds(25))
        // Hai hàng chờ cũ của cùng buổi (gửi lại sau khi mất mạng) chưa kịp dọn.
        repo.pending.value = listOf(pendingRow("req1", t.plusSeconds(10)), pendingRow("req2", t.plusSeconds(10)))
        wall = t.plusSeconds(60)
        val vm = vm()
        assertEquals(RoomStage.DONE, vm.uiState.value.stage)
        assertNull(vm.uiState.value.pendingState)
        assertEquals(1, composer.specs.size)
        assertEquals(setOf(repo.shots[sid to me]!!.imageUrl, repo.shots[sid to other]!!.imageUrl),
            composer.specs.single().let { setOf(it.mine.image, it.theirs.image) })
        assertEquals("/cache/composite1.jpg", vm.uiState.value.compositePath)

        vm.onAction(TwinSessionAction.SetLayout(CompositeLayout.HORIZONTAL))
        runCurrent()
        assertEquals(2, composer.specs.size)
        assertEquals(listOf("/cache/composite1.jpg"), composer.discarded)
        vm.onAction(TwinSessionAction.Save)
        runCurrent()
        assertEquals(listOf("/cache/composite2.jpg"), gallery.saved)
        assertEquals("Đã lưu vào máy", vm.uiState.value.message)
    }

    @Test
    fun sentShotHidesStalePendingRow() = runTest(dispatcher) {
        repo.putSession(session(mode = TwinMode.RELAY, submitted = setOf(me)))
        repo.shots[sid to me] = shot(me, t, t.plusSeconds(2))
        repo.pending.value = listOf(pendingRow("req1", t))
        wall = t.plusSeconds(60)
        val vm = vm()
        assertEquals(RoomStage.SENT, vm.uiState.value.stage)
        assertNull(vm.uiState.value.pendingState)
        assertTrue(vm.uiState.value.canWithdraw)
    }

    @Test
    fun c09_relayExpiredKeepsDraftAndOffersRetry() = runTest(dispatcher) {
        repo.putSession(session(mode = TwinMode.RELAY))
        repo.pending.value = listOf(pendingRow("req1", t.plusSeconds(60), TwinPendingState.EXPIRED))
        wall = t.plusSeconds(24 * 3600 + 5)
        val vm = vm()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        runCurrent()
        val s = vm.uiState.value
        assertEquals(RoomStage.EXPIRED, s.stage)
        assertTrue(s.keptOnDevice)
        assertEquals(TwinPendingState.EXPIRED, s.pendingState)
        assertFalse(s.canCapture)
        assertEquals("Đã hết hạn", s.phaseLabel)
        assertFalse(repo.calls.any { it.startsWith("discard") })
        assertEquals(1, repo.pending.value.size)
    }

    @Test
    fun expiredWithoutAnyShotIsMissed() = runTest(dispatcher) {
        repo.putSession(session(mode = TwinMode.RELAY))
        wall = t.plusSeconds(24 * 3600 + 5)
        val vm = vm()
        assertEquals(RoomStage.EXPIRED, vm.uiState.value.stage)
        assertFalse(vm.uiState.value.keptOnDevice)
        assertEquals("Bỏ lỡ", vm.uiState.value.phaseLabel)
    }

    // ------------------------------------------------------------------ liên kết, rút ảnh

    @Test
    fun noLockShowsLinkEnded() = runTest(dispatcher) {
        repo.lock.value = TwinLoad.Loaded(null)
        repo.putSession(session())
        val vm = vm()
        assertEquals(RoomStage.ENDED, vm.uiState.value.stage)
    }

    @Test
    fun pairEndedWhileInRoomStopsBeating() = runTest(dispatcher) {
        repo.putSession(session())
        val vm = vm()
        vm.onResume()
        vm.onAction(TwinSessionAction.CameraPermission(true))
        vm.onAction(TwinSessionAction.Ready)
        runCurrent()
        assertEquals(1, count("beat"))
        repo.pairs.update { it + (pair.id to pair.copy(status = TwinPairStatus.ENDED)) }
        runCurrent()
        assertEquals(RoomStage.ENDED, vm.uiState.value.stage)
        advanceTimeBy(60_000)
        assertEquals(1, count("beat"))
        vm.onPause()
    }

    @Test
    fun openFailureShowsReason() = runTest(dispatcher) {
        repo.openError = "Chưa tới giờ mở phòng"
        val vm = vm()
        assertEquals(RoomStage.UNAVAILABLE, vm.uiState.value.stage)
        assertEquals("Chưa tới giờ mở phòng", vm.uiState.value.unavailable)
    }

    @Test
    fun withdrawNeedsConfirm() = runTest(dispatcher) {
        repo.putSession(session(status = TwinSessionStatus.DONE, armedAt = t, submitted = setOf(me, other)))
        repo.shots[sid to me] = shot(me, t.plusSeconds(10), t.plusSeconds(12))
        repo.shots[sid to other] = shot(other, t.plusSeconds(20), t.plusSeconds(25))
        wall = t.plusSeconds(60)
        val vm = vm()
        vm.onAction(TwinSessionAction.AskWithdraw)
        runCurrent()
        assertEquals(SessionDialog.Withdraw, vm.uiState.value.dialog)
        assertEquals(0, count("withdraw"))
        vm.onAction(TwinSessionAction.ConfirmDialog)
        runCurrent()
        assertEquals(1, count("withdraw"))
        assertEquals(RoomStage.WITHDRAWN, vm.uiState.value.stage)
        assertNull(vm.uiState.value.compositePath)
    }

    // ------------------------------------------------------------------ chạm thông báo

    @Test
    fun pushTargetOpensRoomForReadyAndReminderIds() {
        assertEquals(TwinShotSessionRoute(sid), collabPushTarget("TWINSHOT_READY", mapOf("notificationId" to "twin_ready_$sid")))
        assertEquals(TwinShotSessionRoute(sid), collabPushTarget("TWINSHOT_READY", mapOf("notificationId" to "twin_remind_$sid")))
        assertEquals(TwinShotRoute, collabPushTarget("TWINSHOT_INVITE", mapOf("notificationId" to "twin_invite_a_b_1")))
        assertEquals(TwinShotRoute, collabPushTarget("TWINSHOT_SCHEDULE", mapOf("notificationId" to "twin_sched_${scheduleId}_2")))
        assertEquals(TwinShotRoute, collabPushTarget("TWINSHOT_READY", mapOf("notificationId" to "twin_ready_bad")))
        assertEquals(TwinShotRoute, collabPushTarget("TWINSHOT_READY", emptyMap()))
        assertNull(collabPushTarget("NEW_POST", mapOf("notificationId" to "twin_ready_$sid")))
    }
}

private class FakeComposer : TwinComposer {
    val specs = mutableListOf<TwinCompositeSpec>()
    val discarded = mutableListOf<String>()
    override suspend fun compose(spec: TwinCompositeSpec): Result<String> {
        specs += spec
        return Result.success("/cache/composite${specs.size}.jpg")
    }
    override fun discard(path: String) {
        discarded += path
    }
}

private class FakeGallery : PhotoGalleryRepository {
    val saved = mutableListOf<String>()
    override fun requiresWritePermission(): Boolean = false
    override suspend fun savePhoto(imagePath: String): Result<String> {
        saved += imagePath
        return Result.success("content://media/1")
    }
}
