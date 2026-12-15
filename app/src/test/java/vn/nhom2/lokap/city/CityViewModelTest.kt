package vn.nhom2.lokap.city

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.city.FakeCityRepository.Companion.LANDMARK
import vn.nhom2.lokap.city.FakeCityRepository.Companion.exact
import vn.nhom2.lokap.city.FakeCityRepository.Companion.item
import vn.nhom2.lokap.city.FakeCityRepository.Companion.range
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.domain.city.HistoryContent
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.YearKind
import vn.nhom2.lokap.feature.city.ContributeAction
import vn.nhom2.lokap.feature.city.ContributeEffect
import vn.nhom2.lokap.feature.city.ContributeStep
import vn.nhom2.lokap.feature.city.ContributeViewModel
import vn.nhom2.lokap.feature.city.DetailDialog
import vn.nhom2.lokap.feature.city.HistoryDetailAction
import vn.nhom2.lokap.feature.city.HistoryDetailViewModel
import vn.nhom2.lokap.feature.city.MyHistoryViewModel
import vn.nhom2.lokap.feature.city.ReviewAction
import vn.nhom2.lokap.feature.city.ReviewViewModel
import vn.nhom2.lokap.feature.city.TimeMapAction
import vn.nhom2.lokap.feature.city.TimeMapViewModel

/** Đợt 4a · ca A03, A04, A06 và luồng góp, duyệt, rút ở tầng ViewModel. */
@OptIn(ExperimentalCoroutinesApi::class)
class CityViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val repo = FakeCityRepository(me = "u_me")

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun timeMap() = TimeMapViewModel(SavedStateHandle(mapOf("landmarkId" to LANDMARK, "landmarkName" to "Cầu Rồng")), repo)
    private fun detail(id: String) = HistoryDetailViewModel(
        SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to id)), repo, FakeAuthRepository()
    )
    private fun contribute(vararg args: Pair<String, String>) =
        ContributeViewModel(SavedStateHandle(mapOf("landmarkId" to LANDMARK, "landmarkName" to "Cầu Rồng") + args), repo)

    @Test
    fun `A03 tu lieu cho duyet khong vao thanh nam, bia hay so dem`() = runTest(dispatcher) {
        repo.items.value = listOf(
            item("ok", years = exact(2000)),
            item("cho", years = exact(2000), status = HistoryStatus.PENDING),
            item("bosung", years = exact(2001), status = HistoryStatus.NEEDS_INFO),
            item("rut", years = exact(2002), status = HistoryStatus.WITHDRAWN)
        )
        val vm = timeMap()
        backgroundScope.launch { vm.uiState.collect {} }
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("1 tư liệu", state.countLabel)
        assertEquals(listOf(2000), state.yearsWithPhotos)
        assertEquals(listOf("ok"), state.chain.map { it.id })
        assertEquals("ok", state.cover?.id)
        // Người ngoài mở thẳng bản chờ duyệt cũng không thấy
        val other = detail("cho")
        advanceUntilIdle()
        assertTrue(other.uiState.value.isGone)
    }

    @Test
    fun `A04 mo nam 2010 bao trong va goi y nam gan nhat, anh 1995-1998 hien o 1997 voi nhan uoc luong`() = runTest(dispatcher) {
        repo.items.value = listOf(item("giay", years = range(1995, 1998)), item("moi", years = exact(2020)))
        val vm = timeMap()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.onAction(TimeMapAction.SelectYear(2010))
        advanceUntilIdle()
        val empty = vm.uiState.value
        assertNull(empty.cover)
        assertEquals("Chưa có ảnh năm 2010", empty.view.emptyMessage)
        assertEquals(2020, empty.view.nearestYear)
        vm.onAction(TimeMapAction.SelectYear(1997))
        advanceUntilIdle()
        assertEquals("giay", vm.uiState.value.cover?.id)
        assertEquals("Ước lượng 1995–1998", vm.uiState.value.cover?.years?.label)
    }

    @Test
    fun `A06 rut tu lieu dang lam bia thi bia, so sanh va lien ket cu deu thoi hien`() = runTest(dispatcher) {
        repo.items.value = listOf(item("bia", years = exact(2000), angle = "Bờ Đông"), item("sau", years = exact(2020), angle = "Bờ Đông"))
        val vm = timeMap()
        backgroundScope.launch { vm.uiState.collect {} }
        vm.onAction(TimeMapAction.SelectCompare(2000, 2020))
        advanceUntilIdle()
        assertEquals("bia", vm.uiState.value.comparison.older?.id)
        // Người ngoài đang mở liên kết cũ (ví dụ từ thông báo)
        val outsider = detail("bia")
        advanceUntilIdle()
        assertEquals("bia", outsider.uiState.value.item?.id)

        repo.withdraw(repo.items.value.first { it.id == "bia" }, null)
        advanceUntilIdle()
        val after = vm.uiState.value
        assertNull(after.comparison.older)
        assertEquals("sau", after.comparison.newer?.id)
        assertEquals(listOf("sau"), after.chain.map { it.id })
        assertEquals("1 tư liệu", after.countLabel)
        assertTrue(outsider.uiState.value.isGone)
        assertNull(outsider.uiState.value.item)
    }

    @Test
    fun `tac gia van mo duoc tu lieu da rut cua minh nhung khong rut hay bao lai`() = runTest(dispatcher) {
        repo.items.value = listOf(item("cua-toi", authorId = "u_me", status = HistoryStatus.WITHDRAWN))
        val vm = detail("cua-toi")
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state.isMine)
        assertFalse(state.canWithdraw)
        assertFalse(state.canReport)
    }

    @Test
    fun `bao sai chi tren tu lieu da duyet cua nguoi khac, mot lan`() = runTest(dispatcher) {
        repo.items.value = listOf(item("x", authorId = "u_an"))
        val vm = detail("x")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canReport)
        vm.onAction(HistoryDetailAction.Open(DetailDialog.REPORT))
        vm.onAction(HistoryDetailAction.Report("Sai năm"))
        advanceUntilIdle()
        assertEquals("Đã gửi, người duyệt sẽ xem lại", vm.uiState.value.message)
        assertNull(vm.uiState.value.dialog)
        vm.onAction(HistoryDetailAction.Report("Lần hai"))
        advanceUntilIdle()
        assertEquals("Bạn đã báo tư liệu này rồi", vm.uiState.value.message)
        // Phiếu không tự ẩn tư liệu
        assertEquals(HistoryStatus.APPROVED, repo.items.value.single().status)
    }

    @Test
    fun `nguoi duyet quyet dinh dung phien ban dang xem, ban cu bi tu choi`() = runTest(dispatcher) {
        repo.reviewer = true
        repo.items.value = listOf(item("q", authorId = "u_an", status = HistoryStatus.PENDING, version = 1))
        val vm = ReviewViewModel(repo)
        advanceUntilIdle()
        val seen = vm.uiState.value.queue.single()
        // Tác giả gửi bản 2 trong lúc người duyệt đang xem bản 1
        repo.items.value = listOf(seen.copy(status = HistoryStatus.PENDING, version = 2))
        vm.onAction(ReviewAction.Approve(seen))
        advanceUntilIdle()
        assertTrue(repo.calls.contains("review:q:v1:approve"))
        assertEquals(HistoryStatus.PENDING, repo.items.value.single().status)
        assertEquals("Tư liệu vừa được tác giả cập nhật hoặc đã có người duyệt, mở lại để xem bản mới", vm.uiState.value.message)
        vm.onAction(ReviewAction.Approve(vm.uiState.value.queue.single()))
        advanceUntilIdle()
        assertTrue(repo.calls.contains("review:q:v2:approve"))
        assertEquals(HistoryStatus.APPROVED, repo.items.value.single().status)
    }

    @Test
    fun `can bo sung phai co ly do, nguoi thuong khong mo duoc hang cho`() = runTest(dispatcher) {
        repo.reviewer = true
        repo.items.value = listOf(item("q", authorId = "u_an", status = HistoryStatus.PENDING))
        val vm = ReviewViewModel(repo)
        advanceUntilIdle()
        vm.onAction(ReviewAction.AskInfo(vm.uiState.value.queue.single()))
        vm.onAction(ReviewAction.SendInfo("  "))
        advanceUntilIdle()
        assertEquals(HistoryStatus.PENDING, repo.items.value.single().status)
        vm.onAction(ReviewAction.SendInfo("Ghi rõ nguồn"))
        advanceUntilIdle()
        assertEquals(HistoryStatus.NEEDS_INFO, repo.items.value.single().status)

        val normal = ReviewViewModel(FakeCityRepository(reviewer = false).also { it.items.value = repo.items.value })
        advanceUntilIdle()
        assertTrue(normal.uiState.value.isDenied)
        assertTrue(normal.uiState.value.queue.isEmpty())
    }

    @Test
    fun `gop 3 buoc - chon anh, nhap nam va nguon, xac nhan quyen roi moi gui`() = runTest(dispatcher) {
        val vm = contribute()
        val effects = mutableListOf<ContributeEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }
        vm.onAction(ContributeAction.PickImage("content://anh/1"))
        advanceUntilIdle()
        assertEquals(ContributeStep.INFO, vm.uiState.value.step)
        assertTrue(repo.calls.contains("createDraft:content://anh/1"))

        vm.onAction(ContributeAction.Update(vm.uiState.value.content.copy(years = vm.uiState.value.content.years.copy(kind = YearKind.RANGE))))
        vm.onAction(ContributeAction.YearFrom("19a95"))
        vm.onAction(ContributeAction.YearTo("1998"))
        vm.onAction(ContributeAction.Next)
        // Thiếu nguồn: chưa sang bước 3
        assertEquals(ContributeStep.INFO, vm.uiState.value.step)
        assertEquals("Ghi nguồn ảnh (ví dụ: ảnh tự chụp, album gia đình)", vm.uiState.value.problem)
        vm.onAction(ContributeAction.Update(vm.uiState.value.content.copy(source = "Album của ba")))
        vm.onAction(ContributeAction.Next)
        assertEquals(ContributeStep.CONFIRM, vm.uiState.value.step)
        assertEquals(range(1995, 1998), vm.uiState.value.content.years)

        vm.onAction(ContributeAction.Submit)
        advanceUntilIdle()
        assertFalse(repo.calls.any { it.startsWith("submit") })
        vm.onAction(ContributeAction.Consent(true))
        vm.onAction(ContributeAction.Submit)
        advanceUntilIdle()
        assertEquals(listOf<ContributeEffect>(ContributeEffect.Submitted), effects)
        val sent = repo.items.value.single()
        assertEquals(HistoryStatus.PENDING, sent.status)
        assertEquals("Album của ba", sent.content.source)
        assertTrue(repo.drafts.value.isEmpty())
    }

    @Test
    fun `nhap nhap tu luu, mo lai van con, xoa thi mat`() = runTest(dispatcher) {
        val vm = contribute()
        vm.onAction(ContributeAction.PickImage("content://anh/2"))
        advanceUntilIdle()
        vm.onAction(ContributeAction.Update(vm.uiState.value.content.copy(source = "Ảnh tự chụp", angle = "Cổng")))
        advanceUntilIdle()
        val id = repo.drafts.value.single().id
        assertEquals("Cổng", repo.drafts.value.single().content.angle)

        val reopened = contribute("draftId" to id)
        advanceUntilIdle()
        assertEquals(ContributeStep.INFO, reopened.uiState.value.step)
        assertEquals("Ảnh tự chụp", reopened.uiState.value.content.source)
        reopened.onAction(ContributeAction.DeleteDraft)
        advanceUntilIdle()
        assertTrue(repo.drafts.value.isEmpty())

        // Nháp của tài khoản khác trên cùng máy không mở được
        val mine = MyHistoryViewModel(repo)
        backgroundScope.launch { mine.uiState.collect {} }
        repo.createDraft(LANDMARK, "Cầu Rồng", "content://anh/3")
        repo.me = "u_khac"
        val other = MyHistoryViewModel(repo)
        advanceUntilIdle()
        assertTrue(other.uiState.first { !it.isLoading }.drafts.isEmpty())
    }

    @Test
    fun `bo sung giu anh, gui phien ban moi, chi khi dang can bo sung`() = runTest(dispatcher) {
        repo.items.value = listOf(
            item("b", authorId = "u_me", status = HistoryStatus.NEEDS_INFO, version = 1).copy(reviewNote = "Thiếu nguồn")
        )
        val vm = contribute("historyId" to "b")
        val effects = mutableListOf<ContributeEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isResubmit)
        assertEquals("Thiếu nguồn", vm.uiState.value.reviewNote)
        assertEquals(repo.items.value.single().imageUrl, vm.uiState.value.image)
        vm.onAction(ContributeAction.Update(vm.uiState.value.content.copy(source = "Album, có ghi năm sau ảnh")))
        vm.onAction(ContributeAction.Next)
        vm.onAction(ContributeAction.Consent(true))
        vm.onAction(ContributeAction.Submit)
        advanceUntilIdle()
        assertTrue(repo.calls.contains("resubmit:b:v2"))
        assertEquals(HistoryStatus.PENDING, repo.items.value.single().status)
        assertEquals(2, repo.items.value.single().version)

        // Đã duyệt thì không mở được màn bổ sung
        repo.items.value = listOf(item("d", authorId = "u_me", status = HistoryStatus.APPROVED))
        val closed = contribute("historyId" to "d")
        val closedEffects = mutableListOf<ContributeEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { closed.effects.collect { closedEffects += it } }
        advanceUntilIdle()
        assertEquals(listOf<ContributeEffect>(ContributeEffect.Close), closedEffects)
        assertEquals(HistoryContent().source, closed.uiState.value.content.source)
    }
}
