package vn.nhom2.lokap.twinshot.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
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
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.InviteOutcome
import vn.nhom2.lokap.domain.twinshot.TwinActivity
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPhase
import vn.nhom2.lokap.domain.twinshot.TwinRepeat
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinTerms
import vn.nhom2.lokap.feature.twinshot.TwinClockText
import vn.nhom2.lokap.feature.twinshot.TwinDialogKind
import vn.nhom2.lokap.feature.twinshot.TwinEditorMode
import vn.nhom2.lokap.feature.twinshot.TwinLinkView
import vn.nhom2.lokap.feature.twinshot.TwinPanel
import vn.nhom2.lokap.feature.twinshot.TwinScope
import vn.nhom2.lokap.feature.twinshot.TwinShotHomeAction
import vn.nhom2.lokap.feature.twinshot.TwinShotHomeViewModel

/** Đợt 5a · màn TwinShot: ghép đôi, lịch hẹn, đề xuất (C01, C02 ở tầng ViewModel). */
@OptIn(ExperimentalCoroutinesApi::class)
class TwinShotHomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val auth = FakeAuthRepository()
    private val me = auth.currentUser.value!!.id
    private val an = User("an", "an", "An", null)
    private val binh = User("binh", "binh", "Bình", null)
    private val chi = User("chi", "chi", "Chi", null)
    private val lan = User("lan", "lan", "Lan", null)
    private val social = TestSocialRepository(
        SocialGraph(
            statuses = mapOf(
                an.id to FriendStatus.FRIENDS, binh.id to FriendStatus.FRIENDS,
                chi.id to FriendStatus.REQUEST_SENT, lan.id to FriendStatus.FRIENDS
            ),
            users = listOf(an, binh, chi, lan).associateBy { it.id },
            excludedUserIds = setOf(lan.id),
            isLoaded = true
        )
    )
    private val repo = FakeTwinShotRepository(me)

    /** Thứ Sáu 18/12/2026 07:00 giờ Việt Nam. */
    private var now: Instant = Instant.parse("2026-12-18T00:00:00Z")
    private val hcm = ZoneId.of("Asia/Ho_Chi_Minh")
    private val tokyo = ZoneId.of("Asia/Tokyo")

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(zone: ZoneId = hcm) = TwinShotHomeViewModel(repo, social, auth, WallClock { now }).also { it.deviceZone = { zone } }

    /** Mỗi lần chạm là một lượt riêng: chạy hết coroutine rồi mới chạm tiếp. */
    private fun TestScope.act(vm: TwinShotHomeViewModel, vararg actions: TwinShotHomeAction) = actions.forEach {
        vm.onAction(it)
        advanceUntilIdle()
    }

    /** Đà Nẵng, thứ Bảy 19/12/2026 19:00, cùng ăn tối 45 phút (docx §10). */
    private fun dinner(repeat: TwinRepeat = TwinRepeat.NONE) = TwinTerms(
        TwinActivity.DINNER, "Cùng ăn tối", "Hôm nay bạn ăn món gì?", TwinMode.SIMULTANEOUS,
        LocalDateTime.of(2026, 12, 19, 19, 0), hcm, 45, 24, repeat
    )

    private fun activeWith(friend: User = an) = repo.pair(friend.id, TwinPairStatus.ACTIVE, inviter = friend.id).also(repo::putPair)

    @Test
    fun `chua co lien ket thi moi ban, danh sach chi gom ban be khong bi chan`() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(TwinLinkView.None, state.link)
        assertEquals(listOf("An", "Bình"), state.friends.map { it.displayName })
        assertTrue("tự dọn khoá kẹt khi mở màn (D8)", "heal" in repo.calls)

        act(vm, TwinShotHomeAction.OpenPicker)
        assertTrue(vm.uiState.value.isPickerOpen)
        act(vm, TwinShotHomeAction.PickFriend(an.id))
        advanceUntilIdle()
        val scope = vm.uiState.value
        assertFalse(scope.isPickerOpen)
        assertEquals(TwinPanel.SCOPE, scope.panel)
        assertEquals("An", (scope.scope as TwinScope.Invite).friend.name)
    }

    @Test
    fun `gui loi moi sau man thong tin dung chung roi thu hoi thi lien ket ket thuc`() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.OpenPicker, TwinShotHomeAction.PickFriend(an.id), TwinShotHomeAction.SendInvite)
        advanceUntilIdle()
        var state = vm.uiState.value
        assertTrue("invite:an" in repo.calls)
        assertEquals(TwinPanel.HOME, state.panel)
        val pending = state.link as TwinLinkView.Pending
        assertEquals("An", pending.partner.name)
        assertTrue(state.isLinked)
        assertEquals("Đã gửi lời mời", state.message)

        act(vm, TwinShotHomeAction.RevokeInvite)
        advanceUntilIdle()
        state = vm.uiState.value
        assertTrue("revoke:${pending.pair.id}:1" in repo.calls)
        assertTrue("Liên kết đã kết thúc", state.link is TwinLinkView.Ended)
        assertFalse(state.isLinked)

        act(vm, TwinShotHomeAction.DismissEnded)
        advanceUntilIdle()
        assertEquals(TwinLinkView.None, vm.uiState.value.link)
    }

    @Test
    fun `loi moi den phai xem thong tin dung chung truoc khi dong y`() = runTest(dispatcher) {
        val invite = repo.pair(binh.id, TwinPairStatus.INVITED, inviter = binh.id)
        repo.incoming.value = listOf(invite)
        val vm = vm()
        advanceUntilIdle()
        assertEquals(listOf("Bình"), vm.uiState.value.incoming.map { it.from.name })

        act(vm, TwinShotHomeAction.OpenInvite(invite.id))
        advanceUntilIdle()
        assertEquals(TwinPanel.SCOPE, vm.uiState.value.panel)
        assertTrue(vm.uiState.value.scope is TwinScope.Accept)

        act(vm, TwinShotHomeAction.AcceptInvite)
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue("accept:${invite.id}:1" in repo.calls)
        assertEquals(TwinPanel.HOME, state.panel)
        assertTrue(state.link is TwinLinkView.Active)
        assertTrue(state.incoming.isEmpty())
    }

    @Test
    fun `tu choi loi moi den`() = runTest(dispatcher) {
        val invite = repo.pair(binh.id, TwinPairStatus.INVITED, inviter = binh.id)
        repo.incoming.value = listOf(invite)
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.OpenInvite(invite.id), TwinShotHomeAction.DeclineInvite(invite.id))
        advanceUntilIdle()
        assertTrue("decline:${invite.id}:1" in repo.calls)
        assertEquals(TwinPanel.HOME, vm.uiState.value.panel)
        assertTrue(vm.uiState.value.incoming.isEmpty())
        assertEquals(TwinLinkView.None, vm.uiState.value.link)
    }

    @Test
    fun `moi trung nguoi da moi minh thi mo man nhan loi moi, moi lai thi mo loi moi cu`() = runTest(dispatcher) {
        val theirs = repo.pair(binh.id, TwinPairStatus.INVITED, inviter = binh.id)
        repo.inviteOutcome = { InviteOutcome.Incoming(theirs) }
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.OpenPicker, TwinShotHomeAction.PickFriend(binh.id), TwinShotHomeAction.SendInvite)
        advanceUntilIdle()
        val accept = vm.uiState.value.scope as TwinScope.Accept
        assertEquals(theirs.id, accept.invite.pair.id)
        assertEquals(TwinPanel.SCOPE, vm.uiState.value.panel)

        val mine = repo.pair(an.id, TwinPairStatus.INVITED)
        repo.pairs.value = mapOf(mine.id to mine)
        repo.inviteOutcome = { InviteOutcome.AlreadyInvited(mine) }
        act(vm, TwinShotHomeAction.Back, TwinShotHomeAction.OpenPicker, TwinShotHomeAction.PickFriend(an.id), TwinShotHomeAction.SendInvite)
        advanceUntilIdle()
        assertEquals(TwinPanel.HOME, vm.uiState.value.panel)
        assertEquals(mine.id, (vm.uiState.value.link as TwinLinkView.Pending).pair.id)
    }

    @Test
    fun `dang co lien ket thi khong moi them, loi moi den chi duoc tu choi`() = runTest(dispatcher) {
        activeWith(an)
        val invite = repo.pair(binh.id, TwinPairStatus.INVITED, inviter = binh.id)
        repo.incoming.value = listOf(invite)
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isLinked)
        act(vm, TwinShotHomeAction.OpenPicker)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isPickerOpen)
        assertEquals("Bạn đang có một liên kết TwinShot", vm.uiState.value.message)

        act(vm, TwinShotHomeAction.DeclineInvite(invite.id))
        advanceUntilIdle()
        assertTrue("decline:${invite.id}:1" in repo.calls)
    }

    @Test
    fun `lich hien gio tren may va gio theo mui gio goc`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.AGREED))
        val vm = vm(zone = tokyo)
        advanceUntilIdle()
        val item = vm.uiState.value.agenda.single()
        assertEquals(Instant.parse("2026-12-19T12:00:00Z"), item.occurrence.startAt)
        assertEquals(TwinPhase.UPCOMING, item.phase)
        // Bình ở Tokyo thấy 21:00, kèm giờ gốc Đà Nẵng 19:00 (C02)
        assertEquals("21:00 · 19/12", TwinClockText.device(item.occurrence.startAt, tokyo))
        assertEquals("19:00 theo giờ Asia/Ho_Chi_Minh", TwinClockText.original(item.occurrence.startAt, item.schedule.terms.zoneId))

        // Tới giờ mở phòng (trước 60 phút) thì đổi sang "Mở phòng"
        now = Instant.parse("2026-12-19T11:30:00Z")
        act(vm, TwinShotHomeAction.Tick)
        advanceUntilIdle()
        assertEquals(TwinPhase.OPEN, vm.uiState.value.agenda.single().phase)
    }

    @Test
    fun `de xuat cho minh tra loi - dong y, tu choi`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(
            repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.PROPOSED),
            repo.schedule("s2", pair.id, dinner().copy(title = "Hai tách cà phê"), an.id, me, TwinScheduleStatus.PROPOSED)
        )
        val vm = vm()
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.toAnswer.size)
        assertTrue(vm.uiState.value.waiting.isEmpty())

        act(vm, TwinShotHomeAction.Answer("s1", 1, agree = true))
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.Answer("s2", 1, agree = false))
        advanceUntilIdle()
        assertTrue("answer:s1:1:true" in repo.calls)
        assertTrue("answer:s2:1:false" in repo.calls)
        val state = vm.uiState.value
        assertTrue(state.toAnswer.isEmpty())
        assertEquals(listOf("s1"), state.agenda.map { it.schedule.id })
    }

    @Test
    fun `de xuat gio khac giu phien ban da xem va chuyen luot tra loi`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.PROPOSED, version = 2))
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.Repropose("s1"))
        val editor = vm.uiState.value.editor!!
        assertEquals(TwinEditorMode.REPROPOSE, editor.kind)
        assertEquals("Cùng ăn tối", editor.title)
        assertEquals(LocalTime.of(19, 0), editor.time)

        act(vm, TwinShotHomeAction.SetTime(LocalTime.of(20, 30)), TwinShotHomeAction.SubmitEditor)
        advanceUntilIdle()
        assertTrue("repropose:s1:2" in repo.calls)
        assertEquals(LocalDateTime.of(2026, 12, 19, 20, 30), repo.lastTerms!!.startLocal)
        val state = vm.uiState.value
        assertEquals(TwinPanel.HOME, state.panel)
        assertTrue(state.toAnswer.isEmpty())
        // Giờ mới nhất và người cần trả lời: giờ đang chờ An
        assertEquals(3, state.waiting.single().version)
    }

    @Test
    fun `khong cho dong y khi gio luu khong khop mui gio`() = runTest(dispatcher) {
        val pair = activeWith(an)
        val wrong = TwinTimeShift.plusHour(dinner())
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.PROPOSED, startAt = wrong))
        val vm = vm()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.toAnswer.single().canAgree)
        act(vm, TwinShotHomeAction.Answer("s1", 1, agree = true))
        advanceUntilIdle()
        assertTrue(repo.calls.none { it.startsWith("answer") })
        assertEquals("Giờ hẹn không khớp múi giờ, hãy đề xuất lại", vm.uiState.value.message)
    }

    @Test
    fun `len lich moi - kiem tra o nhap roi gui de xuat cho ban kia tra loi`() = runTest(dispatcher) {
        val pair = activeWith(an)
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.NewSchedule)
        val requestId = vm.uiState.value.editor!!.requestId
        act(vm, TwinShotHomeAction.PickActivity(TwinActivity.SKY))
        val editor = vm.uiState.value.editor!!
        assertEquals("Bầu trời lúc tan ca", editor.title)
        assertEquals("15", editor.durationText)

        act(vm, TwinShotHomeAction.SetDuration("2"), TwinShotHomeAction.SubmitEditor)
        assertEquals("Thời lượng 5–180 phút", vm.uiState.value.editor!!.error)
        act(vm,
            TwinShotHomeAction.SetDuration("30"), TwinShotHomeAction.SetMode(TwinMode.RELAY),
            TwinShotHomeAction.SetRelayHours(""), TwinShotHomeAction.SubmitEditor
        )
        assertEquals("Hạn Tiếp nối 1–72 giờ", vm.uiState.value.editor!!.error)
        act(vm, TwinShotHomeAction.SetDate(LocalDate.of(2026, 12, 17)), TwinShotHomeAction.SetRelayHours("12"), TwinShotHomeAction.SubmitEditor)
        assertEquals("Chọn giờ trong tương lai", vm.uiState.value.editor!!.error)
        assertTrue(repo.calls.none { it.startsWith("propose") })

        act(vm,
            TwinShotHomeAction.SetDate(LocalDate.of(2026, 12, 19)), TwinShotHomeAction.SetTime(LocalTime.of(17, 30)),
            TwinShotHomeAction.SetRepeat(TwinRepeat.DAILY), TwinShotHomeAction.SubmitEditor
        )
        advanceUntilIdle()
        assertTrue("propose:${pair.id}" in repo.calls)
        assertEquals(requestId, repo.lastRequestId)
        val terms = repo.lastTerms!!
        assertEquals(hcm, terms.zoneId)
        assertEquals(TwinMode.RELAY, terms.mode)
        assertEquals(12, terms.relayHours)
        assertEquals(30, terms.durationMin)
        assertEquals(TwinRepeat.DAILY, terms.repeat)
        val state = vm.uiState.value
        assertEquals(TwinPanel.HOME, state.panel)
        assertNull(state.editor)
        assertEquals("Bầu trời lúc tan ca", state.waiting.single().schedule.terms.title)
    }

    @Test
    fun `chi lan nay ghi gio moi theo mui gio cua lich goc`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(TwinRepeat.DAILY), an.id, me, TwinScheduleStatus.AGREED))
        val vm = vm(zone = tokyo)
        advanceUntilIdle()
        val day = LocalDate.of(2026, 12, 20)
        act(vm, TwinShotHomeAction.OnceOnly("s1", day))
        val editor = vm.uiState.value.editor!!
        assertTrue(editor.timeOnly)
        assertEquals(LocalTime.of(21, 0), editor.time) // giờ Tokyo
        act(vm, TwinShotHomeAction.SetTime(LocalTime.of(22, 30)), TwinShotHomeAction.SubmitEditor)
        advanceUntilIdle()
        assertTrue("override:s1:$day" in repo.calls)
        assertEquals(LocalDateTime.of(2026, 12, 20, 20, 30), repo.lastOverrideLocal) // 22:30 Tokyo = 20:30 Đà Nẵng
        // Chờ An trả lời đúng lần đó; lần ngày 20 không còn sửa được
        val state = vm.uiState.value
        assertEquals(day, state.waiting.single().override!!.day)
        val occ20 = state.agenda.first { it.occurrence.day == day }
        assertNotNull(occ20.pendingOverride)
        assertFalse(occ20.canEdit)
    }

    @Test
    fun `tu hom nay de xuat lich moi thay lich cu tu ngay da chon`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(TwinRepeat.WEEKLY), an.id, me, TwinScheduleStatus.AGREED))
        val vm = vm()
        advanceUntilIdle()
        val day = LocalDate.of(2026, 12, 26)
        act(vm, TwinShotHomeAction.FromToday("s1", day))
        assertEquals(day, vm.uiState.value.editor!!.date)
        act(vm, TwinShotHomeAction.SetDate(LocalDate.of(2026, 12, 25)), TwinShotHomeAction.SubmitEditor)
        assertEquals("Chọn từ ngày 26/12 trở đi", vm.uiState.value.editor!!.error)
        act(vm, TwinShotHomeAction.SetDate(day), TwinShotHomeAction.SetTime(LocalTime.of(7, 0)), TwinShotHomeAction.SubmitEditor)
        advanceUntilIdle()
        assertEquals("s1", repo.lastReplace!!.scheduleId)
        assertEquals(day, repo.lastReplace!!.fromDay)
        assertEquals(LocalDateTime.of(2026, 12, 26, 7, 0), repo.lastTerms!!.startLocal)
    }

    @Test
    fun `huy lan nay va huy lich deu can xac nhan`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(TwinRepeat.DAILY), an.id, me, TwinScheduleStatus.AGREED))
        val vm = vm()
        advanceUntilIdle()
        val day = LocalDate.of(2026, 12, 19)
        act(vm, TwinShotHomeAction.AskCancelOccurrence("s1", day))
        assertEquals(TwinDialogKind.CANCEL_OCCURRENCE, vm.uiState.value.dialog!!.kind)
        assertTrue(repo.calls.none { it.startsWith("cancelOccurrence") })
        act(vm, TwinShotHomeAction.ConfirmDialog)
        advanceUntilIdle()
        assertTrue("cancelOccurrence:s1:$day" in repo.calls)
        assertNull(vm.uiState.value.dialog)
        val cancelled = vm.uiState.value.agenda.first { it.occurrence.day == day }
        assertEquals(TwinPhase.CANCELLED, cancelled.phase)

        act(vm, TwinShotHomeAction.AskCancelSchedule("s1"), TwinShotHomeAction.DismissDialog)
        assertNull(vm.uiState.value.dialog)
        act(vm, TwinShotHomeAction.AskCancelSchedule("s1"), TwinShotHomeAction.ConfirmDialog)
        advanceUntilIdle()
        assertTrue("cancel:s1" in repo.calls)
        assertTrue(vm.uiState.value.agenda.isEmpty())
    }

    @Test
    fun `ngung lien ket phai xac nhan roi hien lien ket da ket thuc`() = runTest(dispatcher) {
        val pair = activeWith(an)
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.AskStop)
        assertEquals(TwinDialogKind.STOP, vm.uiState.value.dialog!!.kind)
        assertTrue(repo.calls.none { it.startsWith("stop") })
        act(vm, TwinShotHomeAction.ConfirmDialog)
        advanceUntilIdle()
        assertTrue("stop:${pair.id}:1" in repo.calls)
        assertNull(vm.uiState.value.dialog)
        assertTrue(vm.uiState.value.link is TwinLinkView.Ended)
    }

    @Test
    fun `ban kia huy ban thi may nay dong lien ket mot lan`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.friendLinks.value = mapOf(pair.id to FriendLink(accepted = true, acceptedAt = null))
        val vm = vm()
        advanceUntilIdle()
        assertTrue(repo.calls.none { it.startsWith("close") })
        repo.friendLinks.value = mapOf(pair.id to null)
        advanceUntilIdle()
        repo.friendLinks.value = mapOf(pair.id to FriendLink(accepted = false, acceptedAt = null))
        advanceUntilIdle()
        assertEquals(1, repo.calls.count { it == "close:${pair.id}" })
        assertTrue(vm.uiState.value.link is TwinLinkView.Active)
    }

    @Test
    fun `dong lien ket that bai thi lan cap nhat sau thu lai`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.friendLinks.value = mapOf(pair.id to FriendLink(accepted = true, acceptedAt = null))
        val vm = vm()
        advanceUntilIdle()
        repo.failNext = AppException("Mất mạng", AppException.Reason.OFFLINE)
        repo.friendLinks.value = mapOf(pair.id to null)
        advanceUntilIdle()
        assertEquals(1, repo.calls.count { it == "close:${pair.id}" })
        repo.friendLinks.value = mapOf(pair.id to FriendLink(accepted = false, acceptedAt = null))
        advanceUntilIdle()
        assertEquals(2, repo.calls.count { it == "close:${pair.id}" })
        repo.friendLinks.value = mapOf(pair.id to null)
        advanceUntilIdle()
        assertEquals("thành công rồi thì không đóng lại nữa", 2, repo.calls.count { it == "close:${pair.id}" })
        assertNotNull(vm)
    }

    @Test
    fun `de xuat lai toi ngay truoc khi bam thi khong dong y thay phien ban moi`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.PROPOSED))
        val vm = vm()
        advanceUntilIdle()
        val seen = vm.uiState.value.toAnswer.single().schedule.version
        // An đề xuất lại (v2) đúng lúc máy này còn hiện v1.
        repo.schedules.value = listOf(
            repo.schedule("s1", pair.id, dinner().copy(startLocal = LocalDateTime.of(2026, 12, 19, 20, 0)), an.id, me,
                TwinScheduleStatus.PROPOSED, version = 2)
        )
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.Answer("s1", seen, agree = true))
        assertTrue(repo.calls.none { it.startsWith("answer") })
        assertEquals("Lịch đã có phiên bản mới", vm.uiState.value.message)
        act(vm, TwinShotHomeAction.MessageShown, TwinShotHomeAction.Answer("s1", 2, agree = true))
        assertTrue("answer:s1:2:true" in repo.calls)
    }

    @Test
    fun `doi gio mot lan cung giu phien ban da xem`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(TwinRepeat.DAILY), an.id, an.id, TwinScheduleStatus.AGREED))
        val day = LocalDate.of(2026, 12, 20)
        fun over(version: Int, hour: Int) = TwinOverride(
            "s1", day, LocalDateTime.of(day, LocalTime.of(hour, 0)),
            TwinTime.startAt(LocalDateTime.of(day, LocalTime.of(hour, 0)), hcm), false, version, an.id, me, null,
            TwinOverrideStatus.PROPOSED
        )
        repo.putOverride(over(1, 20))
        val vm = vm()
        advanceUntilIdle()
        repo.putOverride(over(2, 21))
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.AnswerOverride("s1", day, 1, agree = true))
        assertTrue(repo.calls.none { it.startsWith("answerOverride") })
        assertEquals("Lịch đã có phiên bản mới", vm.uiState.value.message)
        act(vm, TwinShotHomeAction.MessageShown, TwinShotHomeAction.AnswerOverride("s1", day, 2, agree = false))
        assertTrue("answerOverride:s1:$day:2:false" in repo.calls)
    }

    @Test
    fun `mat mang thi hien bao mat mang, lan sau thanh cong thi tat`() = runTest(dispatcher) {
        val pair = activeWith(an)
        repo.schedules.value = listOf(repo.schedule("s1", pair.id, dinner(), an.id, me, TwinScheduleStatus.PROPOSED))
        val vm = vm()
        advanceUntilIdle()
        repo.failNext = AppException("Mất mạng", AppException.Reason.OFFLINE)
        act(vm, TwinShotHomeAction.Answer("s1", 1, agree = true))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isOffline)
        assertEquals("Mất mạng", vm.uiState.value.message)
        assertFalse(vm.uiState.value.isBusy)

        act(vm, TwinShotHomeAction.MessageShown, TwinShotHomeAction.Answer("s1", 1, agree = true))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isOffline)
        assertEquals("Đã đồng ý", vm.uiState.value.message)
    }

    @Test
    fun `nhac truoc doi theo lua chon va luu tren may`() = runTest(dispatcher) {
        activeWith(an)
        val vm = vm()
        advanceUntilIdle()
        assertEquals(15, vm.uiState.value.leadMin)
        act(vm, TwinShotHomeAction.SetLead(30))
        advanceUntilIdle()
        assertEquals(30, vm.uiState.value.leadMin)
        assertTrue("lead:30" in repo.calls)
    }

    @Test fun openJournalAndBackKeepsThePair() = runTest(dispatcher) {
        activeWith()
        val vm = vm()
        advanceUntilIdle()
        act(vm, TwinShotHomeAction.OpenJournal)
        assertEquals(TwinPanel.JOURNAL, vm.uiState.value.panel)
        act(vm, TwinShotHomeAction.Back)
        assertEquals(TwinPanel.HOME, vm.uiState.value.panel)
        assertTrue(vm.uiState.value.link is TwinLinkView.Active)
    }

    @Test fun C09_retryCreatesOneTimeProposalWithoutChangingTheSeries() = runTest(dispatcher) {
        val pair = activeWith()
        val id = "a".repeat(32)
        val terms = dinner(TwinRepeat.WEEKLY).copy(mode = TwinMode.RELAY, title = "Tối thứ bảy")
        val original = repo.schedule(id, pair.id, terms, me, an.id, TwinScheduleStatus.AGREED)
        repo.schedules.value = listOf(original)
        val vm = vm()
        advanceUntilIdle()
        vm.retrySession("${id}_2026-12-12")
        advanceUntilIdle()
        val editor = vm.uiState.value.editor!!
        assertEquals(TwinEditorMode.NEW, editor.kind)
        assertEquals(TwinRepeat.NONE, editor.repeat)
        assertEquals(TwinMode.RELAY, editor.mode)
        assertEquals(terms.title, editor.title)
        assertTrue(editor.requestId != id)
        assertNull(editor.scheduleId)
        assertTrue(LocalDateTime.of(editor.date, editor.time).atZone(hcm).toInstant() > now)
        assertEquals(listOf(original), repo.schedules.value)
    }
}

private object TwinTimeShift {
    fun plusHour(terms: TwinTerms): Instant = terms.startLocal.atZone(terms.zoneId).toInstant().plusSeconds(3_600)
}
