package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import java.time.Duration
import java.time.Instant
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.MapBubbleType
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.map.MapAction
import vn.nhom2.lokap.feature.map.MapAudienceFilter
import vn.nhom2.lokap.feature.map.MapCameraState
import vn.nhom2.lokap.feature.map.MapViewModel
import vn.nhom2.lokap.feature.map.clusterCameraFit
import vn.nhom2.lokap.feature.map.fitBoundsOnScreen
import vn.nhom2.lokap.feature.region.RegionAlbumAction
import vn.nhom2.lokap.feature.region.RegionAlbumEffect
import vn.nhom2.lokap.feature.region.RegionAlbumViewModel
import vn.nhom2.lokap.feature.region.RegionAudienceFilter
import vn.nhom2.lokap.feature.region.hasVisitedRegion
import vn.nhom2.lokap.feature.region.lokapDownloadUrl
import vn.nhom2.lokap.feature.region.regionPhotoDescription
import vn.nhom2.lokap.feature.region.regionShareText

/** Kiểm thử 1.0.3 (16/12): album khu vực (LK-38, 39, 41, 42, 43) và Bản đồ (LK-07, dấu ĐÃ ĐẾN ở bảng vùng). */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103RegionMapTest {
    private lateinit var dispatcher: TestDispatcher

    @Before fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private val me: User get() = FakeAuthRepository().currentUser.value!!
    private val stranger = User(id = "stranger_103", username = "nguoila", displayName = "Người lạ", avatarUrl = null)
    private val now: Instant = SampleData.NOW

    private fun post(
        id: String,
        author: User,
        audience: Audience = Audience.PUBLIC,
        sendState: PostSendState = PostSendState.SENT,
        wardCode: String? = null,
        lat: Double = 16.05,
        lng: Double = 108.2,
        takenAt: Instant = now.minus(Duration.ofHours(1)),
        caption: String? = null
    ) = Post(
        id = id, author = author, imageUrl = "https://example.test/$id.jpg", caption = caption,
        audience = audience,
        location = PostLocation(
            level = if (wardCode == null) LocationLevel.PROVINCE else LocationLevel.WARD,
            provinceCode = "da-nang", provinceName = "Đà Nẵng",
            wardCode = wardCode, wardName = wardCode?.let { "Phường $it" },
            placeName = null, landmarkId = null, lat = lat, lng = lng
        ),
        takenAt = takenAt, publicVisibleAt = null, reactions = emptyList(), myReaction = null, sendState = sendState
    )

    /** Feed bạn bè, Khám phá, bài của chính mình trên máy và bài vùng tải riêng: mỗi nguồn một danh sách cố định. */
    private fun repo(
        friend: List<Post> = emptyList(),
        public: List<Post> = emptyList(),
        own: List<Post> = emptyList(),
        region: Flow<List<Post>> = flowOf(emptyList())
    ): PostRepository = object : PostRepository by FakePostRepository() {
        override val friendFeed = flowOf(friend)
        override val publicPosts = flowOf(public)
        override val ownPosts = flowOf(own)
        override fun observeRegionPosts(level: String, code: String) = region
        override suspend fun refreshFeeds(force: Boolean): Result<Unit> = Result.success(Unit)
        override fun now(): Instant = this@KiemThu103RegionMapTest.now
    }

    private fun album(repo: PostRepository, level: String = "PROVINCE", code: String = "da-nang", filter: String? = null) =
        RegionAlbumViewModel(
            SavedStateHandle(listOfNotNull("level" to level, "code" to code, filter?.let { "filter" to it }).toMap()),
            repo, FakeSocialRepository(), FakeAuthRepository()
        )

    // ---------- LK-38: ĐÃ ĐẾN theo người đang đăng nhập, không theo bộ lọc ----------

    @Test fun `LK-38 anh cong khai cua nguoi la khong dong dau DA DEN o bo loc nao`() = runTest(dispatcher) {
        val vm = album(repo(public = listOf(post("s1", stranger))))
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.totalPostCount)
        for (filter in RegionAudienceFilter.entries) {
            vm.onAction(RegionAlbumAction.OnFilterSelected(filter))
            assertFalse("bộ lọc $filter", vm.uiState.value.visited)
        }
    }

    @Test fun `LK-38 bai cua minh o vung thi DA DEN ca khi bo loc dang trong`() = runTest(dispatcher) {
        // Bài chế độ Bạn bè đã rời feed, chỉ còn trong máy (ownPosts) như Hồ sơ đếm
        val vm = album(repo(own = listOf(post("mine", me, Audience.FRIENDS))))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.visited)
        vm.onAction(RegionAlbumAction.OnFilterSelected(RegionAudienceFilter.PUBLIC))
        assertTrue(vm.uiState.value.displayedPosts.isEmpty())
        assertTrue("không phụ thuộc bộ lọc", vm.uiState.value.visited)
    }

    @Test fun `LK-38 bai gui rieng va bai chua gui xong khong tinh la da den`() = runTest(dispatcher) {
        val own = listOf(
            post("direct", me, Audience.DIRECT),
            post("pending", me, Audience.FRIENDS, sendState = PostSendState.PENDING)
        )
        val vm = album(repo(public = listOf(post("s1", stranger)), own = own))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.visited)
    }

    @Test fun `LK-38 album phuong chi dong dau khi bai cua minh dung phuong`() = runTest(dispatcher) {
        val own = listOf(post("mine_hc", me, Audience.FRIENDS, wardCode = "dn-hai-chau"))
        val wardHere = album(repo(own = own), level = "WARD", code = "dn-hai-chau")
        val wardOther = album(repo(own = own, public = listOf(post("s1", stranger, wardCode = "dn-son-tra"))), "WARD", "dn-son-tra")
        val province = album(repo(own = own), level = "PROVINCE", code = "da-nang")
        advanceUntilIdle()
        assertTrue(wardHere.uiState.value.visited)
        assertFalse(wardOther.uiState.value.visited)
        assertTrue(province.uiState.value.visited)
    }

    @Test fun `LK-38 ham dung chung khong tinh nguoi chua dang nhap`() {
        val mine = post("mine", me)
        assertTrue(hasVisitedRegion(listOf(mine), me.id, "PROVINCE", "da-nang"))
        assertFalse(hasVisitedRegion(listOf(mine), null, "PROVINCE", "da-nang"))
        assertFalse(hasVisitedRegion(listOf(mine), me.id, "PROVINCE", "hue"))
        assertFalse(hasVisitedRegion(listOf(post("s", stranger)), me.id, "PROVINCE", "da-nang"))
    }

    private fun mapVm(repo: PostRepository) =
        MapViewModel(FakeLocationRepository(), repo, FakeSocialRepository(), FakeLandmarkRepository(), FakeAuthRepository())

    private fun MapViewModel.openProvincePreview() {
        onAction(MapAction.OnCameraChanged(MapCameraState(16.05, 108.2, 9f)))
        val wide = uiState.value.visibleBubbles.first { it.type == MapBubbleType.PROVINCE_WIDE && it.code == "da-nang" }
        onAction(MapAction.OnBubbleClick(wide))
    }

    @Test fun `LK-38 bang vung tren Ban do khong dong dau vi anh cua nguoi la`() = runTest(dispatcher) {
        val vm = mapVm(repo(public = listOf(post("s1", stranger))))
        advanceUntilIdle()
        vm.openProvincePreview()
        assertFalse(vm.uiState.value.selectedRegionPreview!!.visited)

        val mine = mapVm(repo(public = listOf(post("s1", stranger)), own = listOf(post("mine", me, Audience.FRIENDS))))
        advanceUntilIdle()
        mine.openProvincePreview()
        assertTrue(mine.uiState.value.selectedRegionPreview!!.visited)
    }

    // ---------- LK-39: Chia sẻ mở bảng chia sẻ thay vì "Sắp có" ----------

    @Test fun `LK-39 nut Chia se gui loi moi co ten vung va so anh`() = runTest(dispatcher) {
        val vm = album(repo(public = listOf(post("s1", stranger), post("s2", stranger))))
        advanceUntilIdle()
        val effects = mutableListOf<RegionAlbumEffect>()
        val job = launch { vm.effect.collect { effects += it } }
        vm.onAction(RegionAlbumAction.OnShareClick)
        advanceUntilIdle()
        job.cancel()
        assertTrue(effects.none { it is RegionAlbumEffect.ShowSnackbar })
        val text = effects.filterIsInstance<RegionAlbumEffect.ShareAlbum>().single().text
        assertTrue(text, text.contains("Đà Nẵng"))
        assertTrue(text, text.contains("2 khoảnh khắc"))
        assertFalse(text, text.contains("Sắp có"))
    }

    @Test fun `LK-39 loi chia se chi kem link tai khi co repo`() {
        assertEquals("https://github.com/nhom/app/releases", lokapDownloadUrl("nhom/app"))
        assertNull(lokapDownloadUrl("  "))
        val withLink = regionShareText("Huế", 3, "https://github.com/nhom/app/releases")
        assertEquals("Album Huế trên Lokap có 3 khoảnh khắc.\nTải Lokap: https://github.com/nhom/app/releases", withLink)
        val empty = regionShareText("Huế", 0, null)
        assertFalse(empty.contains("http"))
        assertTrue(empty.contains("Huế"))
    }

    // ---------- LK-41: nhãn tiếng Việt như Bảng tin / màn soạn / Bản đồ ----------

    @Test fun `LK-41 bo loc album dung chu Cong khai`() {
        assertEquals("Công khai", RegionAudienceFilter.PUBLIC.label)
        assertEquals(MapAudienceFilter.entries.map { it.label }, RegionAudienceFilter.entries.map { it.label })
        assertTrue(RegionAudienceFilter.entries.none { it.label.contains("Public", ignoreCase = true) })
    }

    // ---------- LK-42: ảnh không chú thích vẫn có tên cho trợ năng ----------

    @Test fun `LK-42 anh khong chu thich co ten nguoi chup va thoi gian`() {
        val threeDays = post("a", stranger, takenAt = now.minus(Duration.ofDays(3)))
        assertEquals("Ảnh của Người lạ, 3 ngày trước", regionPhotoDescription(threeDays, now))
        assertEquals("Ảnh của Người lạ, 3 ngày trước", regionPhotoDescription(threeDays.copy(caption = "   "), now))
        assertEquals("Biển Mỹ Khê", regionPhotoDescription(threeDays.copy(caption = " Biển Mỹ Khê "), now))
        val noName = threeDays.copy(author = stranger.copy(displayName = " "))
        assertEquals("Ảnh của @nguoila, 3 ngày trước", regionPhotoDescription(noName, now))
    }

    // ---------- LK-43: lỗi tải thêm không làm mất đường tải tiếp ----------

    @Test fun `LK-43 tai them loi giu trang, bao loi duoi luoi va Thu lai tai dung trang do`() = runTest(dispatcher) {
        val server = (1..70).map { post("r$it", stranger, takenAt = now.minus(Duration.ofMinutes(it.toLong()))) }
        val stored = MutableStateFlow<List<Post>>(emptyList())
        val limits = mutableListOf<Long>()
        var fail = false
        val base = repo(region = stored)
        val flaky = object : PostRepository by base {
            override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
                limits += limit
                if (fail) return Result.failure(RuntimeException("Mất mạng, thử lại sau"))
                stored.value = server.take(limit.toInt())
                return Result.success(limit < server.size)
            }
        }
        val vm = album(flaky)
        advanceUntilIdle()
        assertEquals(listOf(60L), limits)
        assertEquals(60, vm.uiState.value.totalPostCount)
        // Xem hết 60 bài trên máy (9 ảnh mỗi lần)
        repeat(6) { vm.onAction(RegionAlbumAction.OnLoadMoreClick); advanceUntilIdle() }
        assertEquals(60, vm.uiState.value.displayedPosts.size)
        assertTrue(vm.uiState.value.canLoadMore)

        fail = true
        vm.onAction(RegionAlbumAction.OnLoadMoreClick)
        advanceUntilIdle()
        val failed = vm.uiState.value
        assertEquals(listOf(60L, 120L), limits)
        assertEquals("ảnh đang xem giữ nguyên", 60, failed.displayedPosts.size)
        assertEquals("Mất mạng, thử lại sau", failed.loadMoreError)
        assertNull("không che lưới bằng màn lỗi", failed.errorMessage)
        assertTrue("vẫn còn đường tải tiếp", failed.canLoadMore)
        assertFalse(failed.isLoadingMore)

        fail = false
        vm.onAction(RegionAlbumAction.OnLoadMoreClick)
        advanceUntilIdle()
        assertEquals("Thử lại xin lại đúng trang lỗi", listOf(60L, 120L, 120L), limits)
        assertEquals(70, vm.uiState.value.displayedPosts.size)
        assertNull(vm.uiState.value.loadMoreError)
        assertFalse("server đã hết bài", vm.uiState.value.canLoadMore)
    }

    @Test fun `LK-43 lan tai vung dau tien loi khi da co anh tren may thi bao loi va cho thu lai`() = runTest(dispatcher) {
        val cached = (1..3).map { post("c$it", stranger) }
        val limits = mutableListOf<Long>()
        var fail = true
        val base = repo(public = cached)
        val flaky = object : PostRepository by base {
            override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
                limits += limit
                delay(100) // mạng chậm: ảnh trên máy hiện trước
                return if (fail) Result.failure(RuntimeException("Mất mạng")) else Result.success(false)
            }
        }
        val vm = album(flaky)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.displayedPosts.size)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals("Mất mạng", vm.uiState.value.loadMoreError)
        assertTrue(vm.uiState.value.canLoadMore)

        fail = false
        vm.onAction(RegionAlbumAction.OnLoadMoreClick)
        advanceUntilIdle()
        assertEquals(listOf(60L, 60L), limits)
        assertNull(vm.uiState.value.loadMoreError)
        assertFalse(vm.uiState.value.canLoadMore)
    }

    // ---------- LK-07: chạm cụm thì đóng khung chừa các nút nổi ----------

    @Test fun `LK-07 cham cum tinh gui khung cac bong bong sau khi phong, camera dung thi bo khung`() = runTest(dispatcher) {
        val west = post("hc", stranger, wardCode = "dn-hai-chau", lat = 16.06, lng = 107.99)
        val east = post("ha", stranger, wardCode = "dn-hoi-an-dong", lat = 15.88, lng = 108.34)
        val vm = mapVm(repo(public = listOf(west, east)))
        advanceUntilIdle()
        vm.onAction(MapAction.OnCameraChanged(MapCameraState(16.0, 108.2, 6f)))
        val cluster = vm.uiState.value.visibleBubbles.first { it.type == MapBubbleType.PROVINCE }
        vm.onAction(MapAction.OnBubbleClick(cluster))

        assertNotNull("chạm cụm phải kèm khung cần thấy trọn", vm.uiState.value.cameraFit)
        val fit = vm.uiState.value.cameraFit!!
        assertEquals(8f, fit.minZoom, 0f)
        assertEquals(9f, fit.maxZoom, 0f)
        assertEquals(15.88, fit.south, 1e-9)
        assertEquals(16.06, fit.north, 1e-9)
        assertEquals(107.99, fit.west, 1e-9)
        assertEquals(108.34, fit.east, 1e-9)
        assertEquals("mức phóng cũ vẫn là giới hạn trên", 9f, vm.uiState.value.camera.zoom, 0f)

        vm.onAction(MapAction.OnCameraChanged(MapCameraState(16.0, 108.15, 8.6f)))
        assertNull(vm.uiState.value.cameraFit)
    }

    @Test fun `LK-07 khung cum bo diem khong hop le`() {
        assertNull(clusterCameraFit(emptyList(), 8f, 9f))
        assertNull(clusterCameraFit(listOf(Double.NaN to 108.0), 8f, 9f))
        val fit = clusterCameraFit(listOf(16.0 to 108.0, Double.NaN to 1.0, 15.0 to 109.0), 8f, 9f)!!
        assertEquals(15.0, fit.south, 0.0)
        assertEquals(16.0, fit.north, 0.0)
        assertEquals(108.0, fit.west, 0.0)
        assertEquals(109.0, fit.east, 0.0)
    }

    /** Vị trí trên màn (ở zoom mới) của điểm [p] đo ở zoom cũ, khi camera đặt tâm tại [center]. */
    private fun screenAfter(p: Float, center: Float, contentCenter: Float, scale: Float) = contentCenter + (p - center) * scale

    @Test fun `LK-07 cum nho giu muc phong cu va doi tam sang trai cho cum nut ben phai`() {
        // Màn 1000 × 2000; cụm nút nổi + nửa bong bóng chiếm 300 px bên phải, 100 px bên trái
        val target = fitBoundsOnScreen(
            boundsLeft = 480f, boundsTop = 980f, boundsRight = 520f, boundsBottom = 1020f, currentZoom = 6f,
            frameLeft = 100f, frameTop = 200f, frameRight = 700f, frameBottom = 1800f,
            contentCenterX = 500f, contentCenterY = 1000f, minZoom = 8f, maxZoom = 9f
        )
        assertEquals(9f, target.zoom, 1e-4f)
        val scale = 2f.pow(target.zoom - 6f)
        // Giữa cụm rơi đúng giữa khung còn thấy (400, 1000), không nằm dưới cụm nút bên phải
        assertEquals(400f, screenAfter(500f, target.centerX, 500f, scale), 1e-2f)
        assertEquals(1000f, screenAfter(1000f, target.centerY, 1000f, scale), 1e-2f)
    }

    @Test fun `LK-07 cum rong lui zoom vua khung, khong nho hon muc gom cum`() {
        // Cụm rộng 400 px ở zoom 9, khung rộng 200 px → lùi 1 mức
        val fits = fitBoundsOnScreen(
            boundsLeft = 300f, boundsTop = 990f, boundsRight = 700f, boundsBottom = 1010f, currentZoom = 9f,
            frameLeft = 100f, frameTop = 0f, frameRight = 300f, frameBottom = 2000f,
            contentCenterX = 500f, contentCenterY = 1000f, minZoom = 7f, maxZoom = 9f
        )
        assertEquals(8f, fits.zoom, 1e-4f)
        val scale = 2f.pow(fits.zoom - 9f)
        assertEquals(100f, screenAfter(300f, fits.centerX, 500f, scale), 1e-2f)
        assertEquals(300f, screenAfter(700f, fits.centerX, 500f, scale), 1e-2f)

        // Quá rộng: giữ mức nhỏ nhất (dưới mức đó bong bóng tỉnh gom lại)
        val clamped = fitBoundsOnScreen(
            boundsLeft = 0f, boundsTop = 990f, boundsRight = 4000f, boundsBottom = 1010f, currentZoom = 9f,
            frameLeft = 100f, frameTop = 0f, frameRight = 300f, frameBottom = 2000f,
            contentCenterX = 500f, contentCenterY = 1000f, minZoom = 8f, maxZoom = 9f
        )
        assertEquals(8f, clamped.zoom, 1e-4f)
    }
}
