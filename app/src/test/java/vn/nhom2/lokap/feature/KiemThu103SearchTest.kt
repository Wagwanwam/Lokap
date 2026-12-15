package vn.nhom2.lokap.feature

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import vn.nhom2.lokap.data.fake.FakeAuthStore
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleData2
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.feature.friends.FriendsAction
import vn.nhom2.lokap.feature.friends.FriendsViewModel
import vn.nhom2.lokap.feature.search.SearchAction
import vn.nhom2.lokap.feature.search.SearchEffect
import vn.nhom2.lokap.feature.search.SearchPhase
import vn.nhom2.lokap.feature.search.SearchTab
import vn.nhom2.lokap.feature.search.SearchViewModel
import vn.nhom2.lokap.feature.search.placeSubtitle

/** Kiểm thử 1.0.3 (16/12): Tìm kiếm chung và Tìm bạn (LK-01, 08, 09, 10, 11, 12, 19). */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103SearchTest {

    private lateinit var dispatcher: TestDispatcher
    private val models = mutableListOf<ViewModel>()

    private val goodUser: User get() = SampleData.users[1]

    /** "good" tìm ra 1 người; chuỗi trong [failing] trả lỗi; chuỗi trong [gates] chờ tới khi test mở cổng. */
    private inner class ScriptedSocial : SocialRepository by FakeSocialRepository() {
        val failing = mutableSetOf("missing")
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
        var calls = 0

        override suspend fun search(query: String): Result<List<User>> {
            calls++
            gates[query]?.await()
            return when {
                query in failing -> Result.failure(IllegalStateException("Mất kết nối, thử lại sau"))
                query == "good" -> Result.success(listOf(goodUser))
                else -> Result.success(emptyList())
            }
        }
    }

    /** Địa danh giả có thể chặn (cổng) và làm lỗi theo ý test. */
    private class ScriptedPlaces : LocationRepository by FakeLocationRepository() {
        var gate: CompletableDeferred<Unit>? = null
        var fail = false
        var calls = 0

        override suspend fun searchPlaces(query: String, near: DeviceLocation?): Result<List<Place>> {
            calls++
            gate?.await()
            return if (fail) Result.failure(IllegalStateException("Không tìm được địa danh"))
            else FakeLocationRepository().searchPlaces(query, near)
        }
    }

    @Before
    fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = SampleData.currentUser
    }

    @After
    fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        FakeAuthStore.currentUser.value = null
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    private fun search(
        social: SocialRepository = ScriptedSocial(),
        places: LocationRepository = FakeLocationRepository()
    ) = SearchViewModel(social, places).also { models += it }

    private fun friends(social: SocialRepository) = FriendsViewModel(social).also { models += it }

    // ---------- LK-01: thêm rồi xoá dấu cách cuối không làm mất địa danh ----------

    @Test
    fun `LK-01 them roi xoa dau cach cuoi van giu dia danh`() = runTest(dispatcher) {
        val places = ScriptedPlaces()
        val vm = search(places = places)
        vm.onAction(SearchAction.SelectTab(SearchTab.PLACES))
        vm.onAction(SearchAction.QueryChanged("Hải Châu"))
        advanceUntilIdle()
        val found = vm.uiState.value.placeResults
        assertTrue(found.isNotEmpty())

        vm.onAction(SearchAction.QueryChanged("Hải Châu "))
        assertEquals(found, vm.uiState.value.placeResults)
        advanceUntilIdle()
        vm.onAction(SearchAction.QueryChanged("Hải Châu"))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(found, state.placeResults)
        assertEquals(SearchPhase.DONE, state.placePhase)
        assertFalse(state.showPlacesNotFound)
        assertEquals("Cùng truy vấn sau khi bỏ dấu cách: không hỏi lại", 1, places.calls)
    }

    // ---------- LK-08: ô trống không phải là "Không tìm thấy" ----------

    @Test
    fun `LK-08 bam X o tab Dia danh thi khong bao Khong tim thay`() = runTest(dispatcher) {
        val vm = search()
        vm.onAction(SearchAction.SelectTab(SearchTab.PLACES))
        assertFalse("Mở màn, chưa gõ", vm.uiState.value.showPlacesNotFound)

        vm.onAction(SearchAction.QueryChanged("Hải Châu"))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.placeResults.isNotEmpty())

        vm.onAction(SearchAction.QueryChanged(""))
        advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state.placeResults.isEmpty())
        assertEquals(SearchPhase.IDLE, state.placePhase)
        assertFalse(state.showPlacesNotFound)
    }

    @Test
    fun `LK-08 tim xong chuoi khong co ket qua moi bao Khong tim thay`() = runTest(dispatcher) {
        val vm = search()
        vm.onAction(SearchAction.QueryChanged("zzzz khong co"))
        assertFalse("Còn đang chờ ngừng gõ", vm.uiState.value.showPlacesNotFound)
        assertFalse(vm.uiState.value.showUsersNotFound)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showPlacesNotFound)
        assertTrue(vm.uiState.value.showUsersNotFound)
    }

    // ---------- LK-09: địa danh còn chờ thì không báo không có kết quả ----------

    @Test
    fun `LK-09 dia danh dang cho thi van la dang tim, nguoi khong phai doi dia danh`() = runTest(dispatcher) {
        val places = ScriptedPlaces().apply { gate = CompletableDeferred() }
        val vm = search(places = places)
        vm.onAction(SearchAction.QueryChanged("good"))
        advanceUntilIdle()

        var state = vm.uiState.value
        assertEquals("Người tìm xong dù địa danh còn chờ", listOf(goodUser), state.userResults)
        assertEquals(SearchPhase.DONE, state.userPhase)
        assertEquals(SearchPhase.LOADING, state.placePhase)
        assertTrue(state.isLoading)
        assertFalse(state.showPlacesNotFound)

        places.gate!!.complete(Unit)
        advanceUntilIdle()
        state = vm.uiState.value
        assertEquals(SearchPhase.DONE, state.placePhase)
        assertFalse(state.isLoading)
        assertTrue("Tìm xong, không có địa danh khớp \"good\"", state.showPlacesNotFound)
    }

    // ---------- LK-10: lỗi tìm người xoá người của truy vấn cũ ----------

    @Test
    fun `LK-10 tim nguoi loi thi khong giu nguoi cua truy van truoc`() = runTest(dispatcher) {
        val vm = search()
        vm.onAction(SearchAction.QueryChanged("good"))
        advanceUntilIdle()
        assertEquals(listOf(goodUser), vm.uiState.value.userResults)

        vm.onAction(SearchAction.QueryChanged("missing"))
        assertTrue("Đổi truy vấn là xoá ngay kết quả cũ", vm.uiState.value.userResults.isEmpty())
        assertEquals(SearchPhase.LOADING, vm.uiState.value.userPhase)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("missing", state.query)
        assertTrue(state.userResults.isEmpty())
        assertEquals(SearchPhase.ERROR, state.userPhase)
        assertNotNull(state.userError)
        assertFalse("Lỗi không phải là Không tìm thấy", state.showUsersNotFound)
        assertFalse(state.isLoading)
    }

    @Test
    fun `LK-10 thu lai sau loi thi tim lai dung truy van hien tai`() = runTest(dispatcher) {
        val social = ScriptedSocial()
        val vm = search(social = social)
        vm.onAction(SearchAction.QueryChanged("missing"))
        advanceUntilIdle()
        assertEquals(SearchPhase.ERROR, vm.uiState.value.userPhase)

        social.failing.clear()
        vm.onAction(SearchAction.Retry(SearchTab.PEOPLE))
        advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals(SearchPhase.DONE, state.userPhase)
        assertNull(state.userError)
        assertTrue(state.showUsersNotFound)
    }

    @Test
    fun `LK-10 ket qua ve muon cua truy van cu khong de len truy van moi`() = runTest(dispatcher) {
        val social = ScriptedSocial().apply { gates["slow"] = CompletableDeferred() }
        val vm = search(social = social)
        vm.onAction(SearchAction.QueryChanged("slow"))
        advanceTimeBy(400)
        vm.onAction(SearchAction.QueryChanged("good"))
        advanceUntilIdle()
        social.gates.getValue("slow").complete(Unit)
        advanceUntilIdle()

        assertEquals("good", vm.uiState.value.query)
        assertEquals(listOf(goodUser), vm.uiState.value.userResults)
        assertEquals(SearchPhase.DONE, vm.uiState.value.userPhase)
    }

    // ---------- LK-11: lỗi địa danh không bị nuốt khi đang ở tab Mọi người ----------

    @Test
    fun `LK-11 loi dia danh luc o tab Moi nguoi van hien khi sang tab va thu lai duoc`() = runTest(dispatcher) {
        val places = ScriptedPlaces().apply { fail = true }
        val vm = search(places = places)
        val effects = mutableListOf<SearchEffect>()
        val reader = backgroundScope.launch(dispatcher) { vm.effect.collect { effects += it } }

        vm.onAction(SearchAction.QueryChanged("Hải Châu"))
        advanceUntilIdle()
        assertEquals(SearchTab.PEOPLE, vm.uiState.value.selectedTab)
        assertEquals(SearchPhase.ERROR, vm.uiState.value.placePhase)
        assertNotNull(vm.uiState.value.placeError)

        vm.onAction(SearchAction.SelectTab(SearchTab.PLACES))
        var state = vm.uiState.value
        assertEquals("Sang tab vẫn thấy lỗi", SearchPhase.ERROR, state.placePhase)
        assertFalse("Lỗi không hiện thành Không tìm thấy", state.showPlacesNotFound)

        places.fail = false
        vm.onAction(SearchAction.Retry(SearchTab.PLACES))
        advanceUntilIdle()
        state = vm.uiState.value
        assertEquals(2, places.calls)
        assertEquals(SearchPhase.DONE, state.placePhase)
        assertNull(state.placeError)
        assertTrue(state.placeResults.isNotEmpty())
        assertTrue("Lỗi địa danh lúc ở tab Mọi người nằm trong tab, không bật snackbar", effects.none { it is SearchEffect.ShowMessage })
        reader.cancel()
    }

    // ---------- LK-12: dòng phụ không lặp lại tên ----------

    @Test
    fun `LK-12 dia chi trung ten thi bo dong phu`() {
        assertNull(placeSubtitle("Thành phố Đà Nẵng", "Thành phố Đà Nẵng"))
        assertNull(placeSubtitle("Thành phố Đà Nẵng", "  thành phố  đà nẵng, "))
        assertNull(placeSubtitle("Cầu Rồng", ""))
        assertNull(placeSubtitle("Cầu Rồng", "   "))
        assertEquals(
            "341 Trần Hưng Đạo, Phường An Hải, Thành phố Đà Nẵng",
            placeSubtitle("Melia Vinpearl Danang Riverfront", "341 Trần Hưng Đạo, Phường An Hải, Thành phố Đà Nẵng")
        )
        assertEquals(
            "Phường Ngũ Hành Sơn, Thành phố Đà Nẵng",
            placeSubtitle(Place(id = "p", name = "Em Productions", address = "Phường Ngũ Hành Sơn, Thành phố Đà Nẵng ", lat = 0.0, lng = 0.0))
        )
    }

    // ---------- LK-19: Tìm bạn lỗi không giữ người của lần tìm trước ----------

    @Test
    fun `LK-19 tim ban loi thi xoa nguoi cu, bao loi va thu lai duoc`() = runTest(dispatcher) {
        val social = ScriptedSocial()
        val vm = friends(social)
        vm.onAction(FriendsAction.ChangeSearchQuery("good"))
        advanceUntilIdle()
        assertEquals(listOf(goodUser.id), vm.uiState.value.searchResults.map { it.user.id })

        vm.onAction(FriendsAction.ChangeSearchQuery("missing"))
        advanceUntilIdle()
        var state = vm.uiState.value
        assertEquals("missing", state.debouncedQuery)
        assertTrue(state.isSearching)
        assertTrue("Không giữ người của \"good\"", state.searchResults.isEmpty())
        assertNotNull(state.searchError)
        assertFalse(state.isSearchLoading)

        social.failing.clear()
        vm.onAction(FriendsAction.RetrySearch)
        advanceUntilIdle()
        state = vm.uiState.value
        assertNull(state.searchError)
        assertEquals("missing", state.debouncedQuery)
        assertFalse(state.isSearchLoading)
    }

    @Test
    fun `LK-19 tim ban them dau cach cuoi van giu ket qua`() = runTest(dispatcher) {
        val vm = friends(ScriptedSocial())
        vm.onAction(FriendsAction.ChangeSearchQuery("good"))
        advanceUntilIdle()
        vm.onAction(FriendsAction.ChangeSearchQuery("good "))
        advanceUntilIdle()
        assertEquals(listOf(goodUser.id), vm.uiState.value.searchResults.map { it.user.id })
        assertNull(vm.uiState.value.searchError)
    }

    @Test
    fun `LK-19 xoa o tim luc dang tim thi ket qua ve muon khong hien lai`() = runTest(dispatcher) {
        val social = ScriptedSocial().apply { gates["good"] = CompletableDeferred() }
        val vm = friends(social)
        vm.onAction(FriendsAction.ChangeSearchQuery("good"))
        advanceTimeBy(400)
        vm.onAction(FriendsAction.ClearSearch)
        social.gates.getValue("good").complete(Unit)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("", state.searchQuery)
        assertFalse(state.isSearching)
        assertTrue(state.searchResults.isEmpty())
        assertFalse(state.isSearchLoading)
    }
}
