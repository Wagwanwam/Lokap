package vn.nhom2.lokap.feature.composer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository

/** Mục 8: chọn mức vị trí trên màn soạn; mức "Việt Nam" không đụng GPS (docx A01). */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerLocationTest {

    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("test")
        }
    }

    /** Đếm lần gọi GPS; [gate] giữ lần gọi lại cho tới khi test mở. */
    private class CountingLocation(private val gate: CompletableDeferred<Unit>? = null) :
        LocationRepository by FakeLocationRepository() {
        var calls = 0
        override suspend fun currentLocation(): Result<DeviceLocation> {
            calls++
            gate?.await()
            return Result.success(DeviceLocation(16.0678, 108.2208, 20f))
        }
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
    }

    @After fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    private fun defaultLevel(level: LocationLevel) =
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = level) }

    private fun composer(location: LocationRepository) =
        ComposerViewModel(posts, location, FakeLandmarkRepository(), FakeSettingsRepository(), vn.nhom2.lokap.data.fake.FakeSocialRepository()).apply {
            initImagePath("test.jpg")
        }

    @Test
    fun countryDefaultNeverRequestsLocation() {
        defaultLevel(LocationLevel.COUNTRY)
        val gps = CountingLocation()
        val vm = composer(gps)
        assertEquals(0, gps.calls)
        assertEquals("Việt Nam", vm.uiState.value.locationLabel)
    }

    @Test
    fun defaultLevelAppliedBeforeGps() {
        defaultLevel(LocationLevel.WARD)
        val gate = CompletableDeferred<Unit>()
        val gps = CountingLocation(gate)
        val vm = composer(gps)
        assertEquals(1, gps.calls)
        // GPS đang chạy: mức đã là Phường, không nhảy từ Tỉnh sang Phường khi có kết quả
        assertEquals(LocationLevel.WARD, vm.uiState.value.locationLevel)
        gate.complete(Unit)
        assertEquals(LocationLevel.WARD, vm.uiState.value.locationLevel)
        assertEquals(LocationAcquisitionState.READY, vm.uiState.value.locationStatus)
    }

    @Test
    fun placeChipOpensSheet() {
        val vm = composer(CountingLocation())
        vm.onAction(ComposerAction.OnOpenPlaceSheet)
        assertTrue(vm.uiState.value.isPlaceSheetOpen)
    }

    @Test
    fun switchingToCountryStopsUsingGps() {
        defaultLevel(LocationLevel.PROVINCE)
        val gps = CountingLocation()
        val vm = composer(gps)
        assertEquals(1, gps.calls)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(1, gps.calls)
        val draft = drafts.single()
        assertEquals(LocationLevel.COUNTRY, draft.location.level)
        assertNull(draft.location.provinceCode)
        assertNull(draft.exactLocation)
    }

    @Test
    fun levelMenuOpensAndClosesOnPick() {
        val vm = composer(CountingLocation())
        vm.onAction(ComposerAction.OnOpenLevelMenu)
        assertTrue(vm.uiState.value.isLevelMenuOpen)
        vm.onAction(ComposerAction.OnDismissLevelMenu)
        assertFalse(vm.uiState.value.isLevelMenuOpen)
        vm.onAction(ComposerAction.OnOpenLevelMenu)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        assertFalse(vm.uiState.value.isLevelMenuOpen)
    }

    @Test
    fun pickingProvinceFromCountryLocatesOnce() {
        defaultLevel(LocationLevel.COUNTRY)
        val gps = CountingLocation()
        val vm = composer(gps)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.PROVINCE))
        assertEquals(1, gps.calls)
        assertEquals(LocationLevel.PROVINCE, vm.uiState.value.locationLevel)
        assertEquals(LocationAcquisitionState.READY, vm.uiState.value.locationStatus)
        assertEquals(vm.uiState.value.currentProvinceName, vm.uiState.value.locationLabel)
    }

    @Test
    fun choosingCountryWhileLocatingWins() {
        defaultLevel(LocationLevel.PROVINCE)
        val gate = CompletableDeferred<Unit>()
        val vm = composer(CountingLocation(gate))
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        gate.complete(Unit)
        assertEquals(LocationLevel.COUNTRY, vm.uiState.value.locationLevel)
        assertEquals("Việt Nam", vm.uiState.value.locationLabel)
    }
}
