package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestDispatcher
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
import vn.nhom2.lokap.data.fake.*
import vn.nhom2.lokap.domain.repository.PostRepository
import kotlinx.coroutines.flow.flowOf
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.MapBubbleType
import vn.nhom2.lokap.domain.model.PROVINCE_WIDE_MAX_ZOOM
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.feature.map.MapAudienceFilter
import vn.nhom2.lokap.feature.landmark.LandmarkViewModel
import vn.nhom2.lokap.feature.map.MapAction
import vn.nhom2.lokap.feature.map.MapCameraState
import vn.nhom2.lokap.feature.map.MapViewModel
import vn.nhom2.lokap.feature.map.MapPlacementCandidate
import vn.nhom2.lokap.feature.map.MapPlacementKind
import vn.nhom2.lokap.feature.map.projectLatLngToPixel
import vn.nhom2.lokap.feature.map.resolveMapPlacement
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import vn.nhom2.lokap.feature.map.MapPickerRing
import vn.nhom2.lokap.feature.region.RegionAlbumAction
import vn.nhom2.lokap.feature.region.RegionAlbumViewModel
import vn.nhom2.lokap.feature.region.RegionAudienceFilter

@OptIn(ExperimentalCoroutinesApi::class)
class MapLogicTest {

    private lateinit var dispatcher: TestDispatcher

    @Before
    fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun mapPosts(): PostRepository = object : PostRepository by FakePostRepository() {
        override val friendFeed = flowOf(SampleData.posts)
        override val publicPosts = flowOf(emptyList<vn.nhom2.lokap.domain.model.Post>())
    }

    private fun map() = MapViewModel(FakeLocationRepository(), mapPosts(), FakeSocialRepository(), FakeLandmarkRepository(), FakeAuthRepository())

    private fun landmarkVm(id: String, landmarks: FakeLandmarkRepository = FakeLandmarkRepository()) = LandmarkViewModel(
        SavedStateHandle(mapOf("id" to id)), mapPosts(), landmarks, FakeSocialRepository(), FakeAuthRepository(), FakeImageImporter()
    )

    private fun MapViewModel.bubblesAt(zoom: Float) =
        apply { onAction(MapAction.OnCameraChanged(MapCameraState(16.05, 108.2, zoom))) }
            .uiState.value.visibleBubbles

    // ---------- Bản đồ: bong bóng theo mức zoom ----------

    @Test
    fun `zoom duoi 8 chi co bong bong tinh, khong trung`() {
        val bubbles = map().bubblesAt(6f)
        assertTrue(bubbles.isNotEmpty())
        assertTrue(bubbles.all { it.type == MapBubbleType.PROVINCE })
        assertEquals("Trùng tỉnh: ${bubbles.map { it.code }}", bubbles.size, bubbles.distinctBy { it.code }.size)
    }

    @Test
    fun `zoom 8 den 13 la phuong va toi da mot bong bong Khap tinh moi tinh`() {
        for (zoom in listOf(8f, 10f, 12.9f)) {
            val bubbles = map().bubblesAt(zoom)
            assertTrue(bubbles.all { it.type == MapBubbleType.WARD || it.type == MapBubbleType.PROVINCE_WIDE })
            assertTrue(bubbles.any { it.type == MapBubbleType.WARD })
            val wide = bubbles.filter { it.type == MapBubbleType.PROVINCE_WIDE }
            assertEquals("Trùng \"Khắp tỉnh\": ${wide.map { it.label }}", wide.size, wide.distinctBy { it.code }.size)
            assertTrue("Nhãn phải là \"Khắp <tỉnh>\": ${wide.map { it.label }}", wide.all { it.label.startsWith("Khắp ") })
        }
    }

    @Test
    fun `Khap tinh chi hien o zoom 8 den 11, zoom gan hon chi con bai co vi tri that`() {
        val vm = map()
        val far = vm.bubblesAt(10.9f)
        assertTrue("Zoom 10.9 phải còn \"Khắp tỉnh\"", far.any { it.type == MapBubbleType.PROVINCE_WIDE })
        for (zoom in listOf(PROVINCE_WIDE_MAX_ZOOM, 12f, 12.9f, 14f)) {
            val near = vm.bubblesAt(zoom)
            assertTrue("Zoom $zoom không được có \"Khắp tỉnh\": ${near.map { it.label }}", near.none { it.type == MapBubbleType.PROVINCE_WIDE })
        }
        // Bài mức phường / địa điểm vẫn gom theo phường như cũ
        assertTrue(vm.bubblesAt(12f).any { it.type == MapBubbleType.WARD })
    }

    @Test
    fun `bam ve vi tri cua toi thi co cham do dung vi tri may va phong to`() {
        val vm = map()
        assertNull(vm.uiState.value.myLocation)
        vm.onAction(MapAction.OnMyLocationClick)
        val state = vm.uiState.value
        val here = state.myLocation!!
        // FakeLocationRepository: Hải Châu, Đà Nẵng
        assertEquals(16.0678, here.lat, 1e-9)
        assertEquals(108.2208, here.lng, 1e-9)
        assertEquals(here.lat, state.camera.centerLat, 1e-9)
        assertEquals(13f, state.camera.zoom, 0f)
    }

    @Test
    fun `chua cap quyen vi tri thi khong ve cham do va giu nguyen ban do`() {
        val vm = MapViewModel(FakeLocationRepository(available = false), mapPosts(), FakeSocialRepository(), FakeLandmarkRepository(), FakeAuthRepository())
        val before = vm.uiState.value.camera
        vm.onAction(MapAction.OnMyLocationClick)
        assertNull(vm.uiState.value.myLocation)
        assertEquals(before, vm.uiState.value.camera)
    }

    @Test
    fun `cham Khap tinh mo album tinh ngay, khong phong to lam bong bong bien mat`() {
        val vm = map()
        val wide = vm.bubblesAt(9f).first { it.type == MapBubbleType.PROVINCE_WIDE }
        vm.onAction(MapAction.OnBubbleClick(wide))
        val preview = vm.uiState.value.selectedRegionPreview
        assertEquals("PROVINCE", preview?.level)
        assertEquals(wide.code, preview?.code)
        assertFalse(preview!!.regionName.startsWith("Khắp"))
        assertEquals(9f, vm.uiState.value.camera.zoom, 0f)
    }

    @Test
    fun `so tren bong bong dem tu bai that, khong go cung`() {
        val posts = SampleData.posts.filter {
            it.location.level != LocationLevel.COUNTRY && it.sendState == PostSendState.SENT && it.audience != Audience.DIRECT
        }
        // Mức tỉnh: mọi bài trong tỉnh
        map().bubblesAt(6f).forEach { b ->
            assertEquals(b.label, posts.count { it.location.provinceCode == b.code }, b.postCount)
        }
        // Mức phường: bài mức phường + địa điểm; "Khắp tỉnh": chỉ bài người đăng chọn mức tỉnh
        map().bubblesAt(10f).forEach { b ->
            val expected = if (b.type == MapBubbleType.WARD) {
                posts.count {
                    it.location.wardCode == b.code &&
                        it.location.level in setOf(LocationLevel.WARD, LocationLevel.PLACE)
                }
            } else {
                posts.count { it.location.provinceCode == b.code && it.location.level == LocationLevel.PROVINCE }
            }
            assertEquals(b.label, expected, b.postCount)
            assertTrue("Bong bóng 0 bài không được vẽ: ${b.label}", b.postCount > 0)
        }
    }

    @Test
    fun `loc Public khong dem bai public dang hen gio`() {
        val vm = map()
        vm.onAction(MapAction.OnAudienceFilterChange(MapAudienceFilter.PUBLIC))
        val total = vm.bubblesAt(6f).sumOf { it.postCount }
        val expected = SampleData.posts.count {
            it.location.level != LocationLevel.COUNTRY && it.sendState == PostSendState.SENT && it.audience != Audience.DIRECT &&
                it.audience == Audience.PUBLIC && it.location.provinceCode != null &&
                (it.publicVisibleAt == null || !it.publicVisibleAt!!.isAfter(SampleData.NOW))
        }
        assertEquals(expected, total)
    }

    @Test
    fun `chon mot nguoi ban thi chi dem bai cua nguoi do, doi nhom thi bo chon`() {
        val vm = map()
        val friends = vm.uiState.value.friends
        assertTrue("Dữ liệu mẫu phải có bạn bè", friends.isNotEmpty())
        val friend = friends.first()
        vm.onAction(MapAction.OnFriendFilterChange(friend.id))
        assertEquals(MapAudienceFilter.FRIENDS, vm.uiState.value.audienceFilter)
        assertEquals(friend.id, vm.uiState.value.selectedFriendId)

        val total = vm.bubblesAt(6f).sumOf { it.postCount }
        val expected = SampleData.posts.count {
            it.location.level != LocationLevel.COUNTRY && it.sendState == PostSendState.SENT &&
                it.audience != Audience.DIRECT && it.location.provinceCode != null && it.author.id == friend.id
        }
        assertTrue("Người bạn đứng đầu danh sách phải có ảnh trên bản đồ", expected > 0)
        assertEquals(expected, total)

        // Chọn "Tất cả bạn bè" thì đếm lại bài của mọi bạn
        vm.onAction(MapAction.OnFriendFilterChange(null))
        assertNull(vm.uiState.value.selectedFriendId)
        assertTrue(vm.bubblesAt(6f).sumOf { it.postCount } >= total)

        vm.onAction(MapAction.OnFriendFilterChange(friend.id))
        vm.onAction(MapAction.OnAudienceFilterChange(MapAudienceFilter.PUBLIC))
        assertNull(vm.uiState.value.selectedFriendId)
    }

    @Test
    fun `zoom tu 13 chi co ghim dia diem`() {
        val bubbles = map().bubblesAt(13f)
        assertTrue(bubbles.isNotEmpty())
        assertTrue(bubbles.all { it.type == MapBubbleType.PLACE })
    }

    @Test
    fun `cham bong bong tinh thi zoom sang muc phuong`() {
        val vm = map()
        val province = vm.bubblesAt(6f).first { it.code == "da-nang" }
        vm.onAction(MapAction.OnBubbleClick(province))
        assertTrue(vm.uiState.value.camera.zoom >= 8f)
        assertTrue(vm.uiState.value.visibleBubbles.all { it.type != MapBubbleType.PROVINCE })
    }

    // ---------- Xếp chỗ: địa danh 0 bài nhường bong bóng phường (quyết định 06/11) ----------

    private fun cand(i: Int, kind: MapPlacementKind, posts: Int, x: Int) =
        MapPlacementCandidate(i, IntRect(x, 100, x + 100, 200), kind, posts)

    @Test
    fun `dia danh 0 bai luon nhuong cho bong bong`() {
        val emptyLm = cand(0, MapPlacementKind.LANDMARK_EMPTY, 0, 0)
        val ward = cand(1, MapPlacementKind.BUBBLE, 3, 50)          // đè lên emptyLm
        for (zoom in listOf(9f, 12f)) {
            assertEquals(listOf(1), resolveMapPlacement(listOf(emptyLm, ward), 1000, 1000, zoom).map { it.index })
        }
        val farEmptyLm = cand(3, MapPlacementKind.LANDMARK_EMPTY, 0, 500) // không đè ai thì vẫn hiện
        assertTrue(3 in resolveMapPlacement(listOf(ward, farEmptyLm), 1000, 1000, 9f).map { it.index })
    }

    @Test
    fun `zoom duoi 11 phuong uu tien, tu 11 dia danh co bai uu tien`() {
        val ward = cand(1, MapPlacementKind.BUBBLE, 3, 50)
        val lmWithPosts = cand(2, MapPlacementKind.LANDMARK_WITH_POSTS, 1, 0)
        assertEquals(listOf(1), resolveMapPlacement(listOf(ward, lmWithPosts), 1000, 1000, 10.9f).map { it.index })
        assertEquals(listOf(2), resolveMapPlacement(listOf(ward, lmWithPosts), 1000, 1000, 11f).map { it.index })
    }

    @Test
    fun `Da Nang zoom 9 den duoi 11 phai thay bong bong phuong`() {
        // Kích thước gần đúng của MapBubbleItem (56dp + nhãn) và LandmarkBubble (73dp + nhãn) ở mật độ 3.0 (480dpi)
        val density = 3f
        val (bw, bh) = (80 * density).roundToInt() to (90 * density).roundToInt()
        val (lw, lh) = (100 * density).roundToInt() to (110 * density).roundToInt()
        val (w, h) = 1080 to 2000
        for (zoom in listOf(9f, 10f, 10.9f)) {
            val vm = map()
            val cam = MapCameraState(16.05, 108.2, zoom)
            vm.onAction(MapAction.OnCameraChanged(cam))
            val state = vm.uiState.value
            fun rect(lat: Double, lng: Double, rw: Int, rh: Int): IntRect {
                val p = projectLatLngToPixel(lat, lng, cam, w.toFloat(), h.toFloat(), density)
                val x = (p.x - rw / 2f).roundToInt(); val y = (p.y - rh / 2f).roundToInt()
                return IntRect(x, y, x + rw, y + rh)
            }
            val landmarks = state.landmarks
            val candidates = landmarks.mapIndexed { i, lm ->
                MapPlacementCandidate(i, rect(lm.lat, lm.lng, lw, lh),
                    if (lm.postCount > 0) MapPlacementKind.LANDMARK_WITH_POSTS else MapPlacementKind.LANDMARK_EMPTY, lm.postCount)
            } + state.visibleBubbles.mapIndexed { j, b ->
                MapPlacementCandidate(landmarks.size + j, rect(b.lat, b.lng, bw, bh), MapPlacementKind.BUBBLE, b.postCount)
            }
            val placed = resolveMapPlacement(candidates, w, h, zoom).map { it.index }
            val wardsShown = state.visibleBubbles.filterIndexed { j, b ->
                b.type == MapBubbleType.WARD && (landmarks.size + j) in placed
            }
            assertTrue("Zoom $zoom: không thấy bong bóng phường nào", wardsShown.isNotEmpty())
        }
    }

    // ---------- Vòng chọn theo bề rộng ----------

    // Mật độ 1: px = dp. Nút sát cạnh phải, tâm cách mép phải 42dp; lựa chọn rộng 54dp
    private val ringItemPx = 54f
    private val ringFirstPx = MapPickerRing.FirstRadius.value
    private val ringGapPx = MapPickerRing.RingGap.value
    private val ringSpacingPx = MapPickerRing.ItemSpacing.value
    private val ringTightPx = 56f

    /** Tâm nút (x) và vị trí 21 lựa chọn (20 bạn + "Tất cả bạn bè") trên màn rộng [widthPx]. */
    private fun friendRing(widthPx: Float, maxUpPx: Float, maxDownPx: Float, count: Int = 21): Pair<Float, List<Offset>> {
        val anchorX = widthPx - 42f
        val positions = MapPickerRing.layout(
            count = count,
            firstRadiusPx = ringFirstPx,
            ringGapPx = ringGapPx,
            spacingPx = ringSpacingPx,
            maxUpPx = maxUpPx,
            maxDownPx = maxDownPx,
            maxLeftPx = anchorX - 12f - ringItemPx / 2,
            tightSpacingPx = ringTightPx,
            tightGapPx = ringTightPx
        )
        return anchorX to positions
    }

    @Test
    fun `vong chon ban be khong ra mep trai o 320, 360, 448dp`() {
        for (width in listOf(320f, 360f, 448f)) {
            for (maxDown in listOf(0f, 1000f)) {
                val (anchorX, positions) = friendRing(width, maxUpPx = 300f, maxDownPx = maxDown)
                assertTrue("W=$width maxDown=$maxDown: phải có lựa chọn \"Tất cả bạn bè\"", positions.isNotEmpty())
                assertTrue("W=$width maxDown=$maxDown: thừa vị trí", positions.size <= 21)
                positions.forEachIndexed { i, p ->
                    assertTrue(
                        "W=$width maxDown=$maxDown: lựa chọn $i ra mép trái (x=${anchorX + p.x})",
                        anchorX + p.x >= ringItemPx / 2
                    )
                }
            }
        }
    }

    @Test
    fun `may 448dp mo hai phia thi du 21 vi tri`() {
        val (_, positions) = friendRing(448f, maxUpPx = 300f, maxDownPx = 300f)
        assertEquals(21, positions.size)
    }

    @Test
    fun `khong du cho thi chi tra vi tri cho cac lua chon dau, lua chon 0 luon co`() {
        // 320dp, không còn chỗ phía dưới: không đủ cho 21 lựa chọn
        val (_, cramped) = friendRing(320f, maxUpPx = 300f, maxDownPx = 0f)
        assertTrue("Phải có ít nhất \"Tất cả bạn bè\"", cramped.isNotEmpty())
        assertTrue("320dp không thể đủ 21 vị trí: ${cramped.size}", cramped.size < 21)
        // Cung đầu cũng rộng hơn chỗ trống bên trái: vẫn giữ lựa chọn 0
        val tiny = MapPickerRing.layout(
            count = 21, firstRadiusPx = ringFirstPx, ringGapPx = ringGapPx, spacingPx = ringSpacingPx,
            maxUpPx = 0f, maxDownPx = 0f, maxLeftPx = 10f
        )
        assertEquals(1, tiny.size)
    }

    @Test
    fun `khong truyen maxLeftPx thi vong chon y nhu cu`() {
        val spaces = listOf(0f to 0f, 300f to 0f, 0f to 300f, 120f to 80f, 1000f to 1000f)
        for (count in listOf(1, 2, 3, 8, 21)) {
            for ((up, down) in spaces) {
                assertEquals(
                    "count=$count up=$up down=$down",
                    legacyRing(count, ringFirstPx, ringGapPx, ringSpacingPx, up, down),
                    MapPickerRing.layout(count, ringFirstPx, ringGapPx, ringSpacingPx, up, down)
                )
            }
        }
    }

    /** Bản sao thuật toán vòng chọn trước khi có maxLeftPx, để so kết quả. */
    private fun legacyRing(
        count: Int,
        firstRadiusPx: Float,
        ringGapPx: Float,
        spacingPx: Float,
        maxUpPx: Float,
        maxDownPx: Float
    ): List<Offset> {
        fun tilt(spacePx: Float, radius: Double): Double {
            val ratio = spacePx.coerceAtLeast(0f) / radius
            return if (ratio >= 1.0) 80.0 else min(80.0, Math.toDegrees(asin(ratio)))
        }
        if (count <= 0) return emptyList()
        val out = ArrayList<Offset>(count)
        var radius = firstRadiusPx.toDouble()
        while (out.size < count) {
            val up = tilt(maxUpPx, radius)
            val down = tilt(maxDownPx, radius)
            val range = up + down
            val minStep = Math.toDegrees(2 * asin(min(1.0, spacingPx / (2 * radius))))
            val capacity = (range / minStep).toInt() + 1
            val n = min(count - out.size, capacity)
            val step = if (n > 1) min(max(minStep, 42.0), range / (n - 1)) else 0.0
            val span = step * (n - 1)
            val low = -up + span / 2
            val center = 0.0.coerceIn(low, max(low, down - span / 2))
            for (i in 0 until n) {
                val phi = Math.toRadians(center - span / 2 + i * step)
                out += Offset((-radius * cos(phi)).toFloat(), (radius * sin(phi)).toFloat())
            }
            radius += ringGapPx
        }
        return out
    }

    // ---------- Album khu vực ----------

    @Test
    fun albumFromProfileShowsOnlyThatUser() = runTest(dispatcher) {
        val binh = provincePost("binh-1", stranger30.copy(id = "binh"), Audience.PUBLIC)
        val other = provincePost("other", stranger30, Audience.PUBLIC)
        var regionReads = 0
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(listOf(other))
            override val publicPosts = flowOf(listOf(binh))
            override fun observeUserPosts(userId: String) = flowOf(
                listOf(binh, other, binh.copy(id = "hue", location = binh.location.copy(provinceCode = "hue")),
                    binh.copy(id = "pending", sendState = PostSendState.PENDING))
            )
            override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
                regionReads++
                return Result.success(false)
            }
        }
        val vm = RegionAlbumViewModel(
            SavedStateHandle(mapOf("level" to "PROVINCE", "code" to "da-nang", "userId" to "binh")),
            repo, FakeSocialRepository(), FakeAuthRepository()
        )
        advanceUntilIdle()
        assertEquals(listOf("binh-1"), vm.uiState.value.displayedPosts.map { it.id })
        assertEquals("binh", vm.uiState.value.displayedPosts.single().author.id)
        vm.onAction(RegionAlbumAction.OnRetry)
        advanceUntilIdle()
        assertEquals(0, regionReads)
        assertFalse(vm.uiState.value.canLoadMore)
    }

    @Test
    fun albumFromMapUnchanged() = runTest(dispatcher) {
        val a = provincePost("one", stranger30, Audience.PUBLIC)
        val b = provincePost("two", stranger30.copy(id = "binh"), Audience.PUBLIC)
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(listOf(a))
            override val publicPosts = flowOf(listOf(b, a))
        }
        val vm = album("PROVINCE", "da-nang", repo)
        advanceUntilIdle()
        assertEquals(listOf("one", "two"), vm.uiState.value.displayedPosts.map { it.id }.sorted())
    }

    private fun album(level: String, code: String, posts: PostRepository = mapPosts(), auth: FakeAuthRepository = FakeAuthRepository()) =
        RegionAlbumViewModel(SavedStateHandle(mapOf("level" to level, "code" to code)), posts, FakeSocialRepository(), auth)

    @Test
    fun `album hien bai cua chinh minh giong ban do, ke ca bai che do ban be`() = runTest(dispatcher) {
        val auth = FakeAuthRepository()
        val base = SampleData.posts.first()
        val mine = base.copy(
            id = "mine_da_nang",
            author = auth.currentUser.value!!,
            audience = Audience.FRIENDS,
            sendState = PostSendState.SENT,
            location = base.location.copy(
                level = LocationLevel.PROVINCE, provinceCode = "da-nang", provinceName = "Đà Nẵng",
                wardCode = null, wardName = null, placeName = null, landmarkId = null
            )
        )
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(listOf(mine))
            override val publicPosts = flowOf(emptyList<vn.nhom2.lokap.domain.model.Post>())
        }
        val vm = album("PROVINCE", "da-nang", repo, auth)
        advanceUntilIdle()
        // Mặc định "Tất cả" như bản đồ
        assertEquals(RegionAudienceFilter.ALL, vm.uiState.value.filter)
        assertEquals(listOf("mine_da_nang"), vm.uiState.value.displayedPosts.map { it.id })
        assertEquals(1, vm.uiState.value.totalPostCount)
        vm.onAction(RegionAlbumAction.OnFilterSelected(RegionAudienceFilter.FRIENDS))
        assertEquals(listOf("mine_da_nang"), vm.uiState.value.displayedPosts.map { it.id })
        vm.onAction(RegionAlbumAction.OnFilterSelected(RegionAudienceFilter.PUBLIC))
        assertTrue(vm.uiState.value.displayedPosts.isEmpty())
    }

    @Test
    fun `album tinh chi co bai dung tinh, khong co bai muc Viet Nam, khong trung id`() = runTest(dispatcher) {
        val vm = album("PROVINCE", "da-nang")
        advanceUntilIdle()
        // Tab mặc định + tab Public
        for (filter in RegionAudienceFilter.entries) {
            vm.onAction(RegionAlbumAction.OnFilterSelected(filter))
            val posts = vm.uiState.value.displayedPosts
            assertTrue(posts.all { it.location.provinceCode == "da-nang" })
            assertTrue(posts.none { it.location.level == LocationLevel.COUNTRY })
            assertEquals(posts.size, posts.distinctBy { it.id }.size)
            if (filter == RegionAudienceFilter.PUBLIC) assertTrue(posts.all { it.audience == Audience.PUBLIC })
        }
    }

    @Test
    fun `album khu vuc khong co bai thi trong, khong lay bai noi khac`() = runTest(dispatcher) {
        val vm = album("WARD", "hn-hang-bac")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.displayedPosts.isEmpty())
    }

    // ---------- Địa danh ----------

    @Test
    fun `dia danh chi hien bai gan dung dia danh`() = runTest(dispatcher) {
        val vm = landmarkVm("lm_cau_rong", FakeLandmarkRepository(SampleData.landmarks))
        advanceUntilIdle()
        val posts = vm.uiState.value.posts
        assertTrue(posts.isNotEmpty())
        assertTrue(posts.all { it.location.landmarkId == "lm_cau_rong" })
    }

    @Test
    fun `dia danh khong ton tai thi bao loi, khong mo dia danh khac`() = runTest(dispatcher) {
        val vm = landmarkVm("lm_khong_co")
        advanceUntilIdle()
        assertNull(vm.uiState.value.landmark)
        assertTrue(vm.uiState.value.errorMessage != null)
    }

    @Test
    fun `SampleData co bai muc Viet Nam de test co y nghia`() {
        assertTrue(SampleData.posts.any { it.location.level == LocationLevel.COUNTRY })
    }

    // ---------- Sửa bản đồ 14/12 ----------

    private fun provincePost(id: String, author: vn.nhom2.lokap.domain.model.User, audience: Audience, takenAtSec: Long = 1_000) =
        SampleData.posts.first().copy(
            id = id, author = author, audience = audience, sendState = PostSendState.SENT,
            takenAt = java.time.Instant.ofEpochSecond(takenAtSec), publicVisibleAt = null,
            location = SampleData.posts.first().location.copy(
                level = LocationLevel.PROVINCE, provinceCode = "da-nang", provinceName = "Đà Nẵng",
                wardCode = null, wardName = null, placeName = null, landmarkId = null, lat = 16.05, lng = 108.2
            )
        )

    @Test
    fun `loc Ban be tren ban do gom ca anh cua chinh minh`() = runTest(dispatcher) {
        val auth = FakeAuthRepository()
        val mine = provincePost("mine", auth.currentUser.value!!, Audience.FRIENDS)
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(listOf(mine))
            override val publicPosts = flowOf(emptyList<vn.nhom2.lokap.domain.model.Post>())
        }
        val vm = MapViewModel(FakeLocationRepository(), repo, FakeSocialRepository(), FakeLandmarkRepository(), auth)
        advanceUntilIdle()
        vm.onAction(MapAction.OnAudienceFilterChange(MapAudienceFilter.FRIENDS))
        assertEquals(1, vm.uiState.value.visibleBubbles.sumOf { it.postCount })
    }

    @Test
    fun `nhieu anh cung dia diem gom mot bong bong, bam mo anh moi nhat`() {
        val stranger = vn.nhom2.lokap.domain.model.User(id = "stranger", username = "s", displayName = "S", avatarUrl = null)
        fun atCafe(id: String, sec: Long) = provincePost(id, stranger, Audience.PUBLIC, sec).let {
            it.copy(location = it.location.copy(level = LocationLevel.PLACE, placeName = "Cà phê Muối", lat = 16.07, lng = 108.22))
        }
        val bubbles = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(
            listOf(atCafe("old", 1_000), atCafe("new", 2_000), atCafe("mid", 1_500)), zoom = 14f, friendIds = emptySet()
        )
        assertEquals(1, bubbles.size)
        assertEquals(MapBubbleType.PLACE, bubbles.single().type)
        assertEquals(3, bubbles.single().postCount)
        assertEquals("new", bubbles.single().code)
    }

    @Test
    fun `album vung lay anh theo vung tu server, Xem them xin trang tiep khi het bai tren may`() = runTest(dispatcher) {
        val stranger = vn.nhom2.lokap.domain.model.User(id = "stranger", username = "s", displayName = "S", avatarUrl = null)
        val regionPosts = (1..12).map { provincePost("r$it", stranger, Audience.PUBLIC, it.toLong()) }
        val limits = mutableListOf<Long>()
        val repo = object : PostRepository by FakePostRepository() {
            override val friendFeed = flowOf(emptyList<vn.nhom2.lokap.domain.model.Post>())
            override val publicPosts = flowOf(emptyList<vn.nhom2.lokap.domain.model.Post>())
            override fun observeRegionPosts(level: String, code: String) =
                flowOf(if (code == "da-nang") regionPosts else emptyList())
            override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
                limits += limit
                return Result.success(true)
            }
        }
        val vm = album("PROVINCE", "da-nang", repo)
        advanceUntilIdle()
        // Không có bài nào trong feed, album vẫn có đủ 12 ảnh của vùng
        assertEquals(12, vm.uiState.value.totalPostCount)
        assertEquals(9, vm.uiState.value.displayedPosts.size)
        assertEquals(listOf(60L), limits)
        vm.onAction(RegionAlbumAction.OnLoadMoreClick)
        advanceUntilIdle()
        assertEquals(12, vm.uiState.value.displayedPosts.size)
        assertTrue(vm.uiState.value.canLoadMore) // server còn bài
        vm.onAction(RegionAlbumAction.OnLoadMoreClick)
        advanceUntilIdle()
        assertEquals(listOf(60L, 120L), limits)
    }
    // ---------- Mục 30: bong bóng đặt ở tâm vùng ----------

    private val stranger30 = vn.nhom2.lokap.domain.model.User(id = "stranger", username = "s", displayName = "S", avatarUrl = null)

    private fun wardPost(id: String, lat: Double, lng: Double) = provincePost(id, stranger30, Audience.PUBLIC).let {
        it.copy(location = it.location.copy(level = LocationLevel.WARD, wardCode = "dn-hai-chau", wardName = "Phường Hải Châu", lat = lat, lng = lng))
    }

    @Test
    fun bubbleCoverIsMostReacted() {
        val old = wardPost("old", 16.06, 108.22).copy(
            imageUrl = "popular", reactions = listOf(vn.nhom2.lokap.domain.model.Reaction("❤", 9))
        )
        val recent = old.copy(id = "new", imageUrl = "new", takenAt = old.takenAt.plusSeconds(2), reactions = emptyList())
        for (zoom in listOf(6f, 10f)) {
            val bubble = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(listOf(recent, old), zoom, emptySet()).single()
            assertEquals("popular", bubble.coverImageUrl)
        }
    }

    @Test
    fun coverTieGoesToNewer() {
        val old = wardPost("old", 16.06, 108.22).copy(imageUrl = "old")
        val recent = old.copy(id = "new", imageUrl = "new", takenAt = old.takenAt.plusSeconds(2))
        for (zoom in listOf(6f, 10f)) {
            val bubble = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(listOf(old, recent), zoom, emptySet()).single()
            assertEquals("new", bubble.coverImageUrl)
        }
    }

    @Test
    fun provinceBubbleAtProvinceCenter() {
        // Bài đầu nhóm ở xa tâm tỉnh: bong bóng tỉnh vẫn đặt ở tâm tỉnh trong danh mục
        val far = wardPost("far", 16.20, 108.40)
        val bubbles = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(
            listOf(far, wardPost("near", 16.06, 108.21)), zoom = 6f, friendIds = emptySet(),
            provinceCenter = { code -> if (code == "da-nang") 16.0544 to 108.2022 else null }
        )
        val bubble = bubbles.single()
        assertEquals(MapBubbleType.PROVINCE, bubble.type)
        assertEquals(16.0544, bubble.lat, 1e-9)
        assertEquals(108.2022, bubble.lng, 1e-9)
    }

    @Test
    fun wardBubbleAtCentroid() {
        // Chưa có danh mục phường: lấy trung bình toạ độ hiển thị của cả nhóm
        val bubbles = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(
            listOf(wardPost("a", 16.06, 108.22), wardPost("b", 16.08, 108.24)), zoom = 10f, friendIds = emptySet(),
            provinceCenter = { null }
        )
        val ward = bubbles.single { it.type == MapBubbleType.WARD }
        assertEquals(16.07, ward.lat, 1e-9)
        assertEquals(108.23, ward.lng, 1e-9)
    }

    @Test
    fun placeBubbleUnchanged() {
        val cafe = provincePost("cafe", stranger30, Audience.PUBLIC).let {
            it.copy(location = it.location.copy(level = LocationLevel.PLACE, placeName = "Cà phê Muối", lat = 16.07, lng = 108.22))
        }
        val bubble = vn.nhom2.lokap.domain.model.mapBubblesFromPosts(
            listOf(cafe), zoom = 14f, friendIds = emptySet(), provinceCenter = { 0.0 to 0.0 }
        ).single()
        assertEquals(MapBubbleType.PLACE, bubble.type)
        assertEquals(16.07, bubble.lat, 1e-9)
        assertEquals(108.22, bubble.lng, 1e-9)
    }
}
