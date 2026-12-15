package vn.nhom2.lokap.feature.composer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.model.VisaStamp
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.domain.repository.ResolvedRegion

/** Mục 24: bắt thông số chuẩn bị ảnh tại biên repository, trước khi tạo JPEG. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerStampTest {

    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("test")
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

    private fun composer() = ComposerViewModel(
        posts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), FakeSocialRepository()
    ).apply { initImagePath("test.jpg") }

    @Test
    fun sendPassesStampToProcessor() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectTemplate(PostFilterTemplate.DATE_STAMP))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.KODAK_FILM_35MM))
        vm.onAction(ComposerAction.OnSendClick)
        val options = drafts.single().decoration
        assertEquals(PostFilterTemplate.DATE_STAMP, options.template)
        assertEquals(PhotoWatermarkStamp.KODAK_FILM_35MM, options.stamp)
    }

    @Test
    fun countryStampNeverUsesPreviousProvince() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals("Việt Nam", drafts.single().decoration.placeLabel)
    }

    private val daNang = ComposerUiState(
        selectedStamp = PhotoWatermarkStamp.TRAVEL_PASSPORT,
        currentProvinceName = "Đà Nẵng", currentWardName = "Hải Châu",
        selectedPlace = Place("p1", "Cầu Rồng", "", 16.06, 108.22),
        selectedPlaceRegion = ResolvedRegion("48", "Đà Nẵng", null, null)
    )

    @Test
    fun visaNamesPlaceOnlyWhenPlaceIsShared() {
        assertEquals(
            VisaStamp("Đà Nẵng", "Cầu Rồng", "p1"),
            daNang.copy(locationLevel = LocationLevel.PLACE).decoration().visaStamp
        )
        // Đã đổi sang mức rộng hơn: địa điểm chọn trước đó không được lộ qua hình phong cảnh
        for (level in listOf(LocationLevel.PROVINCE, LocationLevel.WARD)) {
            assertEquals(VisaStamp("Đà Nẵng"), daNang.copy(locationLevel = level).decoration().visaStamp)
        }
        assertEquals(VisaStamp("Việt Nam"), daNang.copy(locationLevel = LocationLevel.COUNTRY).decoration().visaStamp)
    }

    @Test
    fun visaWaitsForLocationInsteadOfOldProvince() {
        val state = daNang.copy(locationStatus = LocationAcquisitionState.UNAVAILABLE)
        assertEquals(VisaStamp("Việt Nam"), state.decoration().visaStamp)
    }

    @Test
    fun visaOfLandmarkUsesLandmark() {
        val landmark = Landmark("lm1", "Hồ Gươm", "01", null, 21.03, 105.85, provinceName = "Hà Nội")
        val state = daNang.copy(isLandmarkMode = true, landmark = landmark)
        assertEquals(VisaStamp("Hà Nội", "Hồ Gươm", "lm1"), state.decoration().visaStamp)
    }

    @Test
    fun otherStampsCarryNoVisa() {
        for (stamp in PhotoWatermarkStamp.entries - PhotoWatermarkStamp.TRAVEL_PASSPORT) {
            assertNull(stamp.name, daNang.decoration(stamp).visaStamp)
        }
    }
}
