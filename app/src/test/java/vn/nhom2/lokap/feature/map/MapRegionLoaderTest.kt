package vn.nhom2.lokap.feature.map

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.MapBubbleType
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.PostRepository

/** Mục 2: bản đồ tải thêm bài public của tỉnh đang xem, mỗi tỉnh một lần mỗi phiên. */
@OptIn(ExperimentalCoroutinesApi::class)
class MapRegionLoaderTest {

    private lateinit var dispatcher: TestDispatcher

    @Before
    fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val stranger = User(id = "stranger", username = "nguoi.la", displayName = "Người lạ", avatarUrl = null)

    /** Bài public ở Đà Nẵng chỉ có trong nguồn theo vùng, không có trong feed. */
    private val regionOnlyPost = Post(
        id = "region-dn-1",
        author = stranger,
        imageUrl = "https://res.cloudinary.com/demo/image/upload/lokap/posts/stranger/a.jpg",
        caption = null,
        audience = Audience.PUBLIC,
        location = PostLocation(
            level = LocationLevel.PROVINCE,
            provinceCode = "da-nang",
            provinceName = "Đà Nẵng",
            wardCode = null,
            wardName = null,
            placeName = null,
            landmarkId = null,
            lat = 16.0544,
            lng = 108.2022
        ),
        takenAt = Instant.parse("2026-12-01T00:00:00Z"),
        publicVisibleAt = Instant.parse("2026-12-01T00:00:00Z"),
        reactions = emptyList(),
        myReaction = null,
        sendState = PostSendState.SENT
    )

    private class RecordingPosts(private val region: Map<String, List<Post>>) : PostRepository by FakePostRepository() {
        val refreshCalls = mutableListOf<Triple<String, String, Long>>()
        override val friendFeed: Flow<List<Post>> = flowOf(emptyList())
        override val publicPosts: Flow<List<Post>> = flowOf(emptyList())
        override fun observeRegionPosts(level: String, code: String): Flow<List<Post>> =
            flowOf(region[code].orEmpty())
        override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
            refreshCalls += Triple(level, code, limit)
            return Result.success(false)
        }
    }

    private fun map(posts: PostRepository) =
        MapViewModel(FakeLocationRepository(), posts, FakeSocialRepository(), FakeLandmarkRepository(), FakeAuthRepository())

    private fun MapViewModel.moveTo(lat: Double, lng: Double, zoom: Float) {
        onAction(MapAction.OnCameraChanged(MapCameraState(lat, lng, zoom)))
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
    }

    @Test
    fun countryZoomLoadsNothing() {
        assertNull(provinceInView(MapCameraState(16.06, 108.21, 6f), ProvinceCatalog.allProvinces))
    }

    @Test
    fun zoomedInPicksNearestProvince() {
        assertEquals("da-nang", provinceInView(MapCameraState(16.06, 108.21, 10f), ProvinceCatalog.allProvinces))
    }

    @Test
    fun panningInsideSameProvinceDoesNotReload() {
        val posts = RecordingPosts(emptyMap())
        val vm = map(posts)
        vm.moveTo(16.06, 108.21, 10f)
        vm.moveTo(16.08, 108.23, 11f)
        vm.moveTo(16.03, 108.19, 12f)
        assertEquals(listOf(Triple("PROVINCE", "da-nang", MAP_REGION_LIMIT)), posts.refreshCalls)
        assertEquals(200L, MAP_REGION_LIMIT)
    }

    @Test
    fun quickPanAcrossProvincesLoadsOnlyWhereCameraRests() {
        val posts = RecordingPosts(emptyMap())
        val vm = map(posts)
        // Lướt qua Huế rồi dừng ở Đà Nẵng trong chưa tới 600 ms: chỉ tải tỉnh dừng lại
        vm.onAction(MapAction.OnCameraChanged(MapCameraState(16.46, 107.59, 10f)))
        dispatcher.scheduler.advanceTimeBy(200)
        vm.moveTo(16.06, 108.21, 10f)
        assertEquals(listOf("da-nang"), posts.refreshCalls.map { it.second })
    }

    @Test
    fun regionPostsCountInBubbles() {
        val vm = map(RecordingPosts(mapOf("da-nang" to listOf(regionOnlyPost))))
        vm.moveTo(16.06, 108.21, 10f)
        vm.moveTo(16.06, 108.21, 6f)
        val daNang = vm.uiState.value.visibleBubbles.single { it.type == MapBubbleType.PROVINCE && it.code == "da-nang" }
        assertEquals(1, daNang.postCount)
    }
}
