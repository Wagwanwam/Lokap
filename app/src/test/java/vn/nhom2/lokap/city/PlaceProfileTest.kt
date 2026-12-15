package vn.nhom2.lokap.city

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
import vn.nhom2.lokap.data.city.CityPrefs
import vn.nhom2.lokap.data.city.SuggestionSession
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.domain.city.GhostSearch
import vn.nhom2.lokap.domain.city.PlaceName
import vn.nhom2.lokap.domain.city.PlaceProfile
import vn.nhom2.lokap.domain.city.PlaceStatus
import vn.nhom2.lokap.domain.city.PlaceSuggest
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.feature.city.CityEntryViewModel
import vn.nhom2.lokap.feature.city.GhostPlacesViewModel
import vn.nhom2.lokap.feature.city.PlaceProfileViewModel
import vn.nhom2.lokap.feature.city.PlaceSuggestionViewModel

/** Đợt 4b · thẻ gợi ý (điều kiện 4, ca A02) và hồ sơ nơi, nơi kế tiếp, tìm tên cũ (ca A05). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaceProfileTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    // Cầu Rồng ở gốc; mỗi 0.0009 độ vĩ ≈ 100 m
    private val origin = 16.0612 to 108.2272
    private fun lm(id: String, name: String, northM: Int) =
        Landmark(id = id, name = name, provinceCode = "48", wardCode = null,
            lat = origin.first + northM * 0.000009, lng = origin.second, provinceName = "Đà Nẵng")

    private val near = lm("vm_near", "Cầu Rồng", 40)
    private val mid = lm("vm_mid", "Chợ Hàn", 120)
    private val far = lm("vm_far", "Bảo tàng Chăm", 400)
    private val cafe = lm("vm_cafe", "Quán Gió", 20)
    private val extra = lm("vm_extra", "Nhà thờ", 80)

    private val NOW = 10_000_000L
    private fun fix(accuracy: Float? = 20f, ageMs: Long? = 30_000L) =
        DeviceLocation(origin.first, origin.second, accuracy, ageMs?.let { NOW - it })

    // ---------- PlaceSuggest: điều kiện 4 ----------

    @Test
    fun `vi tri qua 2 phut, khong ro tuoi hoac sai so tren 100 m thi khong goi y`() {
        val all = listOf(near)
        assertEquals(1, PlaceSuggest.candidates(fix(ageMs = 120_000L), NOW, all, emptyMap()).size)
        assertTrue(PlaceSuggest.candidates(fix(ageMs = 120_001L), NOW, all, emptyMap()).isEmpty())
        assertTrue(PlaceSuggest.candidates(fix(ageMs = null), NOW, all, emptyMap()).isEmpty())
        assertTrue(PlaceSuggest.candidates(fix(ageMs = -5L), NOW, all, emptyMap()).isEmpty())
        assertEquals(1, PlaceSuggest.candidates(fix(accuracy = 100f), NOW, all, emptyMap()).size)
        assertTrue(PlaceSuggest.candidates(fix(accuracy = 101f), NOW, all, emptyMap()).isEmpty())
        assertTrue(PlaceSuggest.candidates(fix(accuracy = null), NOW, all, emptyMap()).isEmpty())
        assertTrue(PlaceSuggest.candidates(null, NOW, all, emptyMap()).isEmpty())
    }

    @Test
    fun `khoang cach tru sai so khong vuot ban kinh, ban kinh lay tu ho so`() {
        // Chợ Hàn cách 120 m: sai số 20 m → 100 ≤ 150 được; bán kính 80 m thì 100 > 80 loại
        assertEquals(listOf("vm_mid"), PlaceSuggest.candidates(fix(), NOW, listOf(mid), emptyMap()).map { it.landmark.id })
        val tight = mapOf("vm_mid" to PlaceProfile("vm_mid", radiusM = 80))
        assertTrue(PlaceSuggest.candidates(fix(), NOW, listOf(mid), tight).isEmpty())
        // Bảo tàng 400 m: chỉ được khi bán kính hồ sơ đủ lớn
        assertTrue(PlaceSuggest.candidates(fix(), NOW, listOf(far), emptyMap()).isEmpty())
        val wide = mapOf("vm_far" to PlaceProfile("vm_far", radiusM = 400))
        assertEquals(1, PlaceSuggest.candidates(fix(), NOW, listOf(far), wide).size)
    }

    @Test
    fun `noi da dong cua, pha do, chuyen di khong bao gio duoc goi y, toi da 3 theo khoang cach`() {
        val all = listOf(far, mid, near, cafe, extra)
        val closed = mapOf(
            "vm_cafe" to PlaceProfile("vm_cafe", status = PlaceStatus.CLOSED),
            "vm_far" to PlaceProfile("vm_far", status = PlaceStatus.DEMOLISHED, radiusM = 2000)
        )
        val result = PlaceSuggest.candidates(fix(), NOW, all, closed)
        assertEquals(listOf("vm_near", "vm_extra", "vm_mid"), result.map { it.landmark.id })
        // Chưa xác minh vẫn gợi ý được; chuyển đi thì không
        assertEquals(1, PlaceSuggest.candidates(fix(), NOW, listOf(cafe),
            mapOf("vm_cafe" to PlaceProfile("vm_cafe", status = PlaceStatus.UNVERIFIED))).size)
        assertTrue(PlaceSuggest.candidates(fix(), NOW, listOf(cafe),
            mapOf("vm_cafe" to PlaceProfile("vm_cafe", status = PlaceStatus.RELOCATED))).isEmpty())
    }

    // ---------- Thẻ gợi ý: ca A02 ----------

    private class Prefs(on: Boolean = true) : CityPrefs {
        override val suggestPlaces: StateFlow<Boolean> = MutableStateFlow(on)
        override fun setSuggestPlaces(enabled: Boolean) { (suggestPlaces as MutableStateFlow).value = enabled }
    }

    private class FixedLocation(var last: DeviceLocation?) : LocationRepository by FakeLocationRepository() {
        override fun lastFix(): DeviceLocation? = last
    }

    private fun suggestion(
        session: SuggestionSession = SuggestionSession(),
        prefs: CityPrefs = Prefs(),
        location: DeviceLocation? = fix(),
        city: FakeCityRepository = FakeCityRepository(me = "u_me")
    ) = PlaceSuggestionViewModel(FixedLocation(location), FakeLandmarkRepository(listOf(near, mid, far)), city,
        prefs, session) { NOW }

    @Test
    fun `A02 bo qua the thi chup lai trong phien khong hien lai, khong tu gan`() = runTest(dispatcher) {
        val session = SuggestionSession()
        val first = suggestion(session)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { first.candidates.collect {} }
        first.evaluate(allowed = true)
        advanceUntilIdle()
        assertEquals(listOf("vm_near", "vm_mid"), first.candidates.value.map { it.landmark.id })

        first.dismiss()
        advanceUntilIdle()
        assertTrue(first.candidates.value.isEmpty())

        // Lần chụp sau: màn soạn mới, cùng phiên app
        val second = suggestion(session)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { second.candidates.collect {} }
        second.evaluate(allowed = true)
        advanceUntilIdle()
        assertTrue(second.candidates.value.isEmpty())
    }

    @Test
    fun `tat cong tac, muc Viet Nam hoac anh gan san dia danh thi khong goi y`() = runTest(dispatcher) {
        val off = suggestion(prefs = Prefs(on = false))
        val notAllowed = suggestion()
        val stale = suggestion(location = fix(ageMs = 5 * 60_000L))
        listOf(off, notAllowed, stale).forEach { vm ->
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.candidates.collect {} }
        }
        off.evaluate(allowed = true)
        notAllowed.evaluate(allowed = false)
        stale.evaluate(allowed = true)
        advanceUntilIdle()
        assertTrue(off.candidates.value.isEmpty())
        assertTrue(notAllowed.candidates.value.isEmpty())
        assertTrue(stale.candidates.value.isEmpty())
    }

    @Test
    fun `chon mot dia danh thi the an, chua chon thi khong gan gi`() = runTest(dispatcher) {
        val vm = suggestion()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.candidates.collect {} }
        vm.evaluate(allowed = true)
        advanceUntilIdle()
        assertFalse(vm.candidates.value.isEmpty())
        vm.picked()
        advanceUntilIdle()
        assertTrue(vm.candidates.value.isEmpty())
    }

    // ---------- Hồ sơ nơi: ca A05 ----------

    private val cafeProfile = PlaceProfile(
        "vm_cafe",
        names = listOf(PlaceName("Cà phê Gió Chiều", 1998, 2010), PlaceName("Quán Gió", 2011, 2019)),
        status = PlaceStatus.CLOSED, closedFrom = 2019, source = "Người dân xác nhận"
    )

    @Test
    fun `A05 ten dung theo tung thoi ky, nhan dong cua co nam`() {
        assertEquals("Cà phê Gió Chiều", cafeProfile.nameIn(2005, "Tiệm sách Gió"))
        assertEquals("Quán Gió", cafeProfile.nameIn(2015, "Tiệm sách Gió"))
        assertEquals("Tiệm sách Gió", cafeProfile.nameIn(2023, "Tiệm sách Gió"))
        assertEquals("Đã đóng cửa từ 2019", cafeProfile.statusLabel)
        assertEquals("Đã phá dỡ 2015–2016",
            PlaceProfile("x", status = PlaceStatus.DEMOLISHED, closedFrom = 2015, closedTo = 2016).statusLabel)
    }

    @Test
    fun `A05 tim bang ten cu khong dau, noi dang mo khong co ten cu thi khong vao danh sach`() {
        val profiles = mapOf("vm_cafe" to cafeProfile, "vm_near" to PlaceProfile("vm_near"))
        val all = listOf(cafe, near)
        val hits = GhostSearch.search("gio chieu", all, profiles)
        assertEquals(listOf("vm_cafe"), hits.map { it.landmark.id })
        assertEquals("Cà phê Gió Chiều", hits.single().matchedName)
        assertEquals(listOf("vm_cafe"), GhostSearch.search("", all, profiles).map { it.landmark.id })
        assertTrue(GhostSearch.search("cau rong", all, profiles).isEmpty())
        assertEquals("duong", GhostSearch.normalize(" Đường "))
    }

    @Test
    fun `A05 nguoi duyet tao noi ke tiep, hai ho so tro nhau, nguoi thuong bi tu choi`() = runTest(dispatcher) {
        val city = FakeCityRepository(me = "u_me")
        val landmarks = FakeLandmarkRepository(listOf(cafe))
        city.profiles.value = mapOf("vm_cafe" to cafeProfile)

        val denied = PlaceProfileViewModel(SavedStateHandle(mapOf("landmarkId" to "vm_cafe")), city, landmarks)
        advanceUntilIdle()
        assertTrue(denied.uiState.value.isDenied)

        city.reviewer = true
        val vm = PlaceProfileViewModel(SavedStateHandle(mapOf("landmarkId" to "vm_cafe")), city, landmarks)
        advanceUntilIdle()
        assertEquals(PlaceStatus.CLOSED, vm.uiState.value.profile.status)
        assertEquals("2019", vm.uiState.value.closedFromText)

        vm.update { copy(successorName = "Tiệm sách Gió") }
        vm.createSuccessor()
        advanceUntilIdle()
        assertEquals("Đã tạo hồ sơ nơi kế tiếp", vm.uiState.value.message)
        val next = city.profiles.value.getValue("vm_cafe").successorId!!
        assertEquals("vm_cafe", city.profiles.value.getValue(next).predecessorId)
        assertEquals(PlaceStatus.OPEN, city.profiles.value.getValue(next).status)
    }

    @Test
    fun `chua danh dau dong cua thi khong tao noi ke tiep, ban kinh ngoai 30 den 2000 m khong luu`() = runTest(dispatcher) {
        val city = FakeCityRepository(me = "u_me").apply { reviewer = true }
        val vm = PlaceProfileViewModel(SavedStateHandle(mapOf("landmarkId" to "vm_near")), city, FakeLandmarkRepository(listOf(near)))
        advanceUntilIdle()
        vm.update { copy(successorName = "Nơi mới") }
        vm.createSuccessor()
        advanceUntilIdle()
        assertEquals("Đánh dấu nơi cũ đã đóng cửa trước", vm.uiState.value.message)
        assertTrue(city.createdSuccessors.isEmpty())

        vm.update { copy(radiusText = "10") }
        vm.save()
        advanceUntilIdle()
        assertEquals("Bán kính từ 30 tới 2000 m", vm.uiState.value.message)
        assertNull(city.profiles.value["vm_near"])

        vm.update { copy(radiusText = "300", newName = "Bến Hàn", newFrom = "1990", newTo = "2008") }
        vm.addName()
        vm.save()
        advanceUntilIdle()
        assertEquals(300, city.profiles.value.getValue("vm_near").radiusM)
        assertEquals(listOf(PlaceName("Bến Hàn", 1990, 2008)), city.profiles.value.getValue("vm_near").names)
    }

    @Test
    fun `man dia danh hien nhan dong cua va lien ket noi ke tiep, Noi cu tim duoc`() = runTest(dispatcher) {
        val city = FakeCityRepository(me = "u_me")
        val shop = lm("vm_shop", "Tiệm sách Gió", 20)
        city.profiles.value = mapOf(
            "vm_cafe" to cafeProfile.copy(successorId = "vm_shop"),
            "vm_shop" to PlaceProfile("vm_shop", predecessorId = "vm_cafe")
        )
        val landmarks = FakeLandmarkRepository(listOf(cafe, shop))
        val entry = CityEntryViewModel(city, landmarks)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { entry.place.collect {} }
        entry.bind("vm_cafe")
        advanceUntilIdle()
        val view = entry.place.value!!
        assertEquals("Đã đóng cửa từ 2019", view.profile.statusLabel)
        assertEquals("vm_shop", view.successor?.id)

        val ghost = GhostPlacesViewModel(landmarks, city)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { ghost.uiState.collect {} }
        ghost.onQuery("Quán Gió")
        advanceUntilIdle()
        assertEquals(listOf("vm_cafe"), ghost.uiState.value.hits.map { it.landmark.id })
    }
}
