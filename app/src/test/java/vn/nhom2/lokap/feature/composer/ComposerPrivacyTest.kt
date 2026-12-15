package vn.nhom2.lokap.feature.composer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.*
import vn.nhom2.lokap.data.location.PublicPlaceSearch
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.repository.*
import vn.nhom2.lokap.feature.ContentTestRepository
import vn.nhom2.lokap.feature.chat.ChatAction
import vn.nhom2.lokap.feature.chat.ChatEffect
import vn.nhom2.lokap.feature.chat.ChatViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class ComposerPrivacyTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("test")
        }
    }
    private val noGps = object : LocationRepository by FakeLocationRepository() {
        override suspend fun currentLocation(): Result<DeviceLocation> = error("Không được lấy GPS ở mức Toàn quốc")
    }

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        SampleSocialData.resetAccountForDemo()
    }

    @After fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    private fun composer(
        location: LocationRepository = FakeLocationRepository(),
        settings: SettingsRepository = FakeSettingsRepository()
    ) = ComposerViewModel(posts, location, FakeLandmarkRepository(), settings, vn.nhom2.lokap.data.fake.FakeSocialRepository()).apply {
        initImagePath("test.jpg")
    }

    @Test fun privateShotStaysWithChatPartner() = runBlocking {
        val conversation = SampleData.conversations.first()
        val content = ContentTestRepository()
        content.chat.value = Result.success(ChatData(conversation, emptyList()))
        val chat = ChatViewModel(
            SavedStateHandle(mapOf("conversationId" to conversation.id)),
            content, FakeAuthRepository(), FakeSocialRepository()
        )
        try {
            withTimeout(1_000) { chat.uiState.first { it.friend != null && it.isFriendStatusValid } }
            chat.onAction(ChatAction.OpenCameraForDirectShot)
            val effect = withTimeout(1_000) { chat.effects.first() } as ChatEffect.NavigateToCamera
            assertEquals(conversation.friend.id, effect.recipientId)
            assertEquals(conversation.friend.displayName, effect.recipientName)
            val vm = composer()
            vm.initDirectRecipient(DirectRecipient(effect.recipientId, effect.recipientName))
            vm.onAction(ComposerAction.OnSelectAudience(Audience.PUBLIC))
            vm.onAction(ComposerAction.OnSelectAudience(Audience.FRIENDS))
            vm.initLandmark("landmark")
            vm.onAction(ComposerAction.OnSendClick)
            assertEquals(Audience.DIRECT, drafts.single().audience)
            assertEquals(conversation.friend.id, drafts.single().recipientId)
        } finally {
            chat.viewModelScope.cancel()
        }
    }

    @Test fun invalidPrivateRecipientCannotFallBackToFriends() {
        val vm = composer()
        vm.initDirectRecipient(DirectRecipient("", ""))
        vm.onAction(ComposerAction.OnSendClick)
        assertFalse(vm.uiState.value.canSend)
        assertTrue(drafts.isEmpty())
    }

    @Test fun visaUsesPreviewAndRespectsCountryPrivacy() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.COUNTRY) }
        val vm = composer(noGps)
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        val preview = vm.uiState.value.copy(currentProvinceName = "Đà Nẵng").decoration().visaStamp
        assertEquals("Việt Nam", preview?.province)
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(preview, drafts.single().decoration.visaStamp)
    }

    @Test fun removingVisaSendsPlainPhoto() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.NONE))
        vm.onAction(ComposerAction.OnSendClick)
        assertNull(drafts.single().decoration.visaStamp)
        assertFalse(drafts.single().decoration.enabled)
    }

    @Test fun countryPreferenceSkipsGpsOnBothFeeds() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.COUNTRY) }
        for (audience in listOf(Audience.FRIENDS, Audience.PUBLIC)) {
            val vm = composer(noGps)
            vm.onAction(ComposerAction.OnSelectAudience(audience))
            vm.onAction(ComposerAction.OnSendClick)
            val draft = drafts.last()
            assertEquals(audience, draft.audience)
            assertEquals(LocationLevel.COUNTRY, draft.location.level)
            assertNull(draft.location.provinceName)
            assertNull(draft.location.provinceCode)
            assertNull(draft.location.lat)
            assertNull(draft.location.lng)
            assertNull(draft.exactLocation)
            assertNull(draft.recipientId)
        }
    }

    @Test fun unknownPreferenceDefaultsToCountry() {
        val unavailable = object : SettingsRepository by FakeSettingsRepository() {
            override suspend fun refresh() = Result.failure<Unit>(Exception("offline"))
        }
        val vm = composer(noGps, unavailable)
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(LocationLevel.COUNTRY, drafts.single().location.level)
        assertNull(drafts.single().exactLocation)
    }

    @Test fun placePreferenceRequiresSelectionOrExplicitFallback() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PLACE) }
        val vm = composer()
        assertTrue(vm.uiState.value.isPlaceSheetOpen)
        assertFalse(vm.uiState.value.canSend)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(LocationLevel.COUNTRY, drafts.single().location.level)
        assertNull(drafts.single().exactLocation)
    }

    @Test fun delayedPlaceLookupCannotOverrideCountrySelection() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PLACE) }
        val lookup = CompletableDeferred<Result<Place>>()
        val delayed = object : LocationRepository by FakeLocationRepository() {
            override suspend fun placeDetail(place: Place) = lookup.await()
        }
        val vm = composer(delayed)
        val place = SampleData2.daNangPlaces.first()
        vm.onAction(ComposerAction.OnSelectPlace(place))
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        lookup.complete(Result.success(place))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(LocationLevel.COUNTRY, drafts.single().location.level)
        assertNull(drafts.single().placeId)
        assertNull(drafts.single().exactLocation)
    }

    // ---------- Mức Địa điểm: tỉnh/phường theo địa điểm, không theo GPS ----------

    private val gpsRegion = ResolvedRegion("da-nang", "Đà Nẵng", "da-nang.phuong-hai-chau", "Phường Hải Châu")
    private val placeRegion = ResolvedRegion("hue", "Huế", "hue.phuong-thuan-hoa", "Phường Thuận Hóa")

    @Test fun placeLevelUsesRegionOfPlaceNotOfGps() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PLACE) }
        val place = SampleData2.daNangPlaces[1]
        val location = object : LocationRepository by FakeLocationRepository() {
            override suspend fun resolveRegion(lat: Double, lng: Double): Result<ResolvedRegion> =
                Result.success(if (lat == place.lat && lng == place.lng) placeRegion else gpsRegion)
        }
        val vm = composer(location)
        assertEquals(gpsRegion.wardCode, vm.uiState.value.currentWardCode)
        vm.onAction(ComposerAction.OnSelectPlace(place))
        vm.onAction(ComposerAction.OnSendClick)
        val posted = drafts.single().location
        assertEquals(LocationLevel.PLACE, posted.level)
        assertEquals(placeRegion.provinceCode, posted.provinceCode)
        assertEquals(placeRegion.provinceName, posted.provinceName)
        assertEquals(placeRegion.wardCode, posted.wardCode)
        assertEquals(placeRegion.wardName, posted.wardName)
        assertEquals(place.lat, posted.lat!!, 0.0)
        assertEquals(place.lng, posted.lng!!, 0.0)
    }

    @Test fun placeWithoutRegionCannotBeSentAndNeverFallsBackToGpsWard() = runBlocking {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PLACE) }
        val place = SampleData2.daNangPlaces[1]
        val location = object : LocationRepository by FakeLocationRepository() {
            override suspend fun resolveRegion(lat: Double, lng: Double): Result<ResolvedRegion> =
                if (lat == place.lat && lng == place.lng) Result.failure(Exception("offline"))
                else Result.success(gpsRegion)
        }
        val vm = composer(location)
        vm.onAction(ComposerAction.OnSelectPlace(place))
        assertTrue(withTimeout(1_000) { vm.effects.first() } is ComposerEffect.ShowMessage)
        assertNull(vm.uiState.value.selectedPlace)
        assertNull(vm.uiState.value.selectedPlaceRegion)
        assertFalse(vm.uiState.value.canSend)
        vm.onAction(ComposerAction.OnSendClick)
        assertTrue(drafts.isEmpty())
    }

    @Test fun placeSearchOnlyAsksForPublicPlaces() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PLACE) }
        val allLayers = mutableListOf<String>()
        val publicOnly = mutableListOf<String>()
        val location = object : LocationRepository by FakeLocationRepository(), PublicPlaceSearch {
            override suspend fun searchPlaces(query: String, near: DeviceLocation?): Result<List<Place>> {
                allLayers += query
                return Result.success(emptyList())
            }

            override suspend fun searchPublicPlaces(query: String, near: DeviceLocation?): Result<List<Place>> {
                publicOnly += query
                return Result.success(SampleData2.daNangPlaces.take(1))
            }
        }
        val vm = composer(location)
        assertEquals(listOf(""), publicOnly)
        assertTrue("Mức Địa điểm không được tìm cả địa chỉ số nhà", allLayers.isEmpty())
        assertEquals(1, vm.uiState.value.filteredPlaces.size)
    }

    // ---------- Xin lại quyền vị trí ----------

    @Test fun deniedLocationCanBeRetriedAfterPermissionGranted() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PROVINCE) }
        var granted = false
        val location = object : LocationRepository by FakeLocationRepository() {
            override suspend fun currentLocation(): Result<DeviceLocation> =
                if (granted) Result.success(DeviceLocation(16.0678, 108.2208, 20f))
                else Result.failure(Exception("Chưa cấp quyền vị trí"))
        }
        val vm = composer(location)
        assertEquals(LocationAcquisitionState.UNAVAILABLE, vm.uiState.value.locationStatus)
        assertEquals(LocationLevel.COUNTRY, vm.uiState.value.locationLevel)
        assertTrue(vm.uiState.value.canRetryLocation)

        granted = true
        vm.onAction(ComposerAction.OnRetryLocation)
        assertEquals(LocationAcquisitionState.READY, vm.uiState.value.locationStatus)
        assertEquals(LocationLevel.PROVINCE, vm.uiState.value.locationLevel)
        assertEquals(SampleData2.DEFAULT_PROVINCE_CODE, vm.uiState.value.currentProvinceCode)
        assertFalse(vm.uiState.value.canRetryLocation)
    }

    @Test fun countryPreferenceOffersNoLocationRetry() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.COUNTRY) }
        val vm = composer(noGps)
        assertFalse(vm.uiState.value.canRetryLocation)
        vm.onAction(ComposerAction.OnRetryLocation) // noGps ném lỗi nếu bị gọi
        assertEquals(LocationAcquisitionState.UNAVAILABLE, vm.uiState.value.locationStatus)
        assertEquals(LocationLevel.COUNTRY, vm.uiState.value.locationLevel)
    }

    @Test fun explicitLocationOnlyAppliesToThisPhoto() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.COUNTRY) }
        var lookups = 0
        val location = object : LocationRepository by FakeLocationRepository() {
            override suspend fun currentLocation(): Result<DeviceLocation> {
                lookups++
                return Result.success(DeviceLocation(16.0678, 108.2208, 20f))
            }
        }
        val vm = composer(location)
        assertEquals(0, lookups)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.PROVINCE))
        assertEquals(1, lookups)
        assertEquals(LocationLevel.PROVINCE, vm.uiState.value.locationLevel)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.WARD))
        assertEquals(LocationLevel.WARD, vm.uiState.value.locationLevel)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.PLACE))
        assertTrue(vm.uiState.value.isPlaceSheetOpen)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        assertFalse(vm.uiState.value.isPlaceSheetOpen)
        assertTrue(vm.uiState.value.currentProvinceName.isEmpty())
        vm.onAction(ComposerAction.OnSendClick)
        assertNull(drafts.single().exactLocation)
        assertNull(drafts.single().location.provinceCode)
        assertEquals(LocationLevel.COUNTRY, composer(location).uiState.value.locationLevel)
        assertEquals(1, lookups)
    }

    @Test fun changingToCountryCancelsPendingGpsLookup() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.PROVINCE) }
        val gps = CompletableDeferred<Result<DeviceLocation>>()
        val vm = composer(object : LocationRepository by FakeLocationRepository() {
            override suspend fun currentLocation() = gps.await()
        })
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        gps.complete(Result.success(DeviceLocation(16.0678, 108.2208, 20f)))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(LocationLevel.COUNTRY, drafts.single().location.level)
        assertNull(drafts.single().exactLocation)
    }

    @Test fun captionNeverSplitsSurrogatePair() {
        val vm = composer()
        val fits = "a".repeat(43) + "😀"
        vm.onAction(ComposerAction.OnCaptionChange(fits + "x"))
        assertEquals(fits, vm.uiState.value.caption)
        val prefix = "a".repeat(44)
        vm.onAction(ComposerAction.OnCaptionChange(prefix + "😀"))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals(prefix, drafts.single().caption)
    }
}
