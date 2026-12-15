package vn.nhom2.lokap.testcase

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleData2
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.data.repository.FeedVisibility
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.PhotoWatermarkStamp
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.VisaStamp
import vn.nhom2.lokap.domain.repository.DeviceLocation
import vn.nhom2.lokap.domain.repository.LocationRepository
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.composer.ComposerAction
import vn.nhom2.lokap.feature.composer.ComposerViewModel
import vn.nhom2.lokap.feature.region.RegionAlbumViewModel
import java.time.Duration
import java.time.Instant

/**
 * Hồi quy trước Đợt 4 (docx mục 24): A01, A07, A08 chạm code đã có, tính năng Thành phố không được làm hỏng.
 * Phần rules của A01 và A08 ở firebase/tests/rules.test.js ("Hồi quy A01", "Hồi quy A08").
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HoiQuyA01A07A08Test {

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
    }

    @After fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    // ------------------------------------------------------------------ A01 (P0)
    // Chọn Toàn quốc khi máy đã cấp GPS. Chụp rồi gửi bài thường.
    // Không gọi định vị cho lần đăng, không lưu tỉnh, GPS hoặc tài liệu vị trí riêng.

    private val drafts = mutableListOf<PostDraft>()
    private val sentPosts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("a01")
        }
    }

    /** GPS đã cấp (luôn trả vị trí ở Đà Nẵng), đếm số lần app hỏi vị trí. */
    private class GrantedGps : LocationRepository by FakeLocationRepository(available = true) {
        var calls = 0
        override suspend fun currentLocation(): Result<DeviceLocation> {
            calls++
            return Result.success(DeviceLocation(16.0678, 108.2208, 20f))
        }
    }

    private fun composer(gps: LocationRepository) = ComposerViewModel(
        sentPosts, gps, FakeLandmarkRepository(), FakeSettingsRepository(), FakeSocialRepository()
    ).apply { initImagePath("a01.jpg") }

    private fun assertNoLocation(draft: PostDraft) {
        assertEquals(LocationLevel.COUNTRY, draft.location.level)
        with(draft.location) {
            listOf(provinceCode, provinceName, wardCode, wardName, placeName, landmarkId).forEach { assertNull(it) }
            assertNull(lat)
            assertNull(lng)
        }
        assertNull(draft.placeId)
        assertNull("Không có toạ độ gốc thì repository không ghi posts/{id}/private/location", draft.exactLocation)
        // Tên tỉnh, phường GPS vừa đoán không lọt vào bất kỳ trường nào của bài (kể cả dấu trên ảnh)
        val text = draft.toString()
        assertFalse(text, text.contains(SampleData2.DEFAULT_PROVINCE_NAME))
        assertFalse(text, text.contains(SampleData2.DEFAULT_WARD_NAME))
    }

    @Test
    fun `A01 mac dinh Viet Nam, GPS da cap, gui bai thuong khong goi dinh vi`() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.COUNTRY) }
        val gps = GrantedGps()
        val vm = composer(gps)
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        vm.onAction(ComposerAction.OnSendClick)

        assertEquals(0, gps.calls)
        val draft = drafts.single()
        assertEquals(Audience.FRIENDS, draft.audience)
        assertNoLocation(draft)
        assertEquals(VisaStamp("Việt Nam"), draft.decoration.visaStamp)
    }

    @Test
    fun `A01 da dinh vi o muc tinh roi chon Viet Nam thi bai khong mang vi tri cu`() {
        SampleSocialData.updateSettings { it.copy(defaultLocationLevel = LocationLevel.WARD) }
        val gps = GrantedGps()
        val vm = composer(gps)
        assertEquals(1, gps.calls)
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        vm.onAction(ComposerAction.OnSendClick)

        assertEquals("Gửi bài không hỏi vị trí lần nữa", 1, gps.calls)
        assertNoLocation(drafts.single())
        assertEquals(VisaStamp("Việt Nam"), drafts.single().decoration.visaStamp)
    }

    // ------------------------------------------------------------------ A07 (P1)
    // Thêm 51 bài nơi khác. Chọn một tỉnh còn ảnh lịch sử và một tỉnh trống.
    // Tìm thấy ảnh cũ đúng vùng. Tỉnh trống không lẫn bài có trường địa điểm rỗng.

    private val author = SampleData.users.first()

    private fun post(id: String, location: PostLocation, takenAt: Instant) = Post(
        id = id, author = author, imageUrl = "https://example.test/$id.jpg", caption = null,
        audience = Audience.PUBLIC, location = location, takenAt = takenAt, publicVisibleAt = takenAt,
        reactions = emptyList(), myReaction = null, sendState = PostSendState.SENT
    )

    private fun province(code: String, name: String) =
        PostLocation(LocationLevel.PROVINCE, code, name, null, null, null, null, 10.0, 106.0)

    /** 51 bài mới ở Hà Nội (feed giữ tối đa FEED_LIMIT = 50) + bài có trường địa điểm rỗng. */
    private val elsewhere = (1..51).map {
        post("hn_$it", province("ha-noi", "Hà Nội"), SampleData.NOW.minus(Duration.ofMinutes(it.toLong())))
    }
    private val blankFields = listOf(
        post("blank_empty", PostLocation(LocationLevel.PROVINCE, "", "", "", "", null, null, null, null), SampleData.NOW),
        post("blank_null", PostLocation(LocationLevel.PROVINCE, null, null, null, null, null, null, null, null), SampleData.NOW),
        post("country", PostLocation(LocationLevel.COUNTRY, null, null, null, null, null, null, null, null), SampleData.NOW)
    )
    private val hueOld = post("hue_2010", province("hue", "Huế"), Instant.parse("2010-06-01T03:00:00Z"))

    /** Bản đồ chỉ còn 50 bài mới nhất; bài cũ của Huế chỉ có khi album hỏi server theo đúng vùng. */
    private inner class RegionRepo : PostRepository by FakePostRepository() {
        val regionQueries = mutableListOf<String>()
        private val stored = MutableStateFlow<List<Post>>(emptyList())
        // observeMapPosts() gộp friendFeed + publicPosts
        override val friendFeed: Flow<List<Post>> = flowOf(emptyList())
        override val publicPosts: Flow<List<Post>> = flowOf(elsewhere.take(50) + blankFields)
        override fun observeRegionPosts(level: String, code: String): Flow<List<Post>> = stored
        override suspend fun refreshFeeds(force: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun refreshRegionPosts(level: String, code: String, limit: Long): Result<Boolean> {
            regionQueries += "$level:$code"
            if (level == "PROVINCE" && code == "hue") stored.value = listOf(hueOld)
            return Result.success(false)
        }
    }

    private fun album(repo: PostRepository, level: String, code: String) = RegionAlbumViewModel(
        SavedStateHandle(mapOf("level" to level, "code" to code)), repo, FakeSocialRepository(), FakeAuthRepository()
    )

    @Test
    fun `A07 tinh con anh lich su van tim thay du co 51 bai noi khac`() {
        val repo = RegionRepo()
        val state = album(repo, "PROVINCE", "hue").uiState.value

        assertEquals(listOf("PROVINCE:hue"), repo.regionQueries)
        assertEquals(listOf("hue_2010"), state.displayedPosts.map { it.id })
        assertEquals(1, state.totalPostCount)
        assertEquals("Huế", state.regionName)
        assertTrue(state.visited)
    }

    @Test
    fun `A07 tinh trong khong lan bai co truong dia diem rong`() {
        val repo = RegionRepo()
        val state = album(repo, "PROVINCE", "can-tho").uiState.value

        assertEquals(listOf("PROVINCE:can-tho"), repo.regionQueries)
        assertTrue(state.displayedPosts.map { it.id }.toString(), state.displayedPosts.isEmpty())
        assertEquals(0, state.totalPostCount)
        assertFalse(state.visited)
        assertFalse(state.isLoading)
    }

    @Test
    fun `A07 album phuong trong khong lan bai thieu ma phuong`() {
        val state = album(RegionRepo(), "WARD", "hue-phu-hoi").uiState.value
        assertTrue(state.displayedPosts.isEmpty())
        assertEquals(0, state.totalPostCount)
    }

    // ------------------------------------------------------------------ A08 (P0), phía app
    // Hủy bạn, chặn rồi kết bạn lại, làm mới feed. Quyền ảnh riêng cũ không tự khôi phục.
    // Bài trong Room đọc theo FeedVisibility (rules không lọc được truy vấn danh sách theo bạn bè và chặn).

    @Test
    fun `A08 huy ban, chan, go chan roi ket ban lai khong mo lai anh rieng cu`() {
        val me = "a"
        val now = 1_000L
        // Bài cũ của b: riêng (tạo lúc 20), public đã hiện (tạo 20, hiện lúc 30)
        fun privateOld(v: FeedVisibility, friendFeed: Boolean) = v.canSee("b", 20, false, null, friendFeed, now)
        fun publicOld(v: FeedVisibility, friendFeed: Boolean) = v.canSee("b", 20, true, 30, friendFeed, now)

        val friends = FeedVisibility(me, mapOf("b" to 10L), emptySet())
        assertTrue(privateOld(friends, true))

        val unfriended = friends.copy(friendsSince = emptyMap())
        assertFalse(privateOld(unfriended, true))
        assertFalse(privateOld(unfriended, false))
        assertTrue("Ảnh public đã hiện vẫn ở Khám phá", publicOld(unfriended, false))
        assertFalse(publicOld(unfriended, true))

        val blocked = unfriended.copy(excluded = setOf("b"))
        assertFalse(privateOld(blocked, false))
        assertFalse("Bị chặn: không thấy cả ảnh public", publicOld(blocked, false))
        assertFalse(blocked.canSeeReposter("b"))

        val unblocked = blocked.copy(excluded = emptySet())
        assertFalse(privateOld(unblocked, false))
        assertTrue(publicOld(unblocked, false))

        val refriended = unblocked.copy(friendsSince = mapOf("b" to 100L))
        assertFalse("Ảnh riêng cũ không tự khôi phục", privateOld(refriended, true))
        assertFalse(privateOld(refriended, false))
        assertFalse("Bảng tin bạn bè không đưa lại ảnh public cũ", publicOld(refriended, true))
        assertTrue(publicOld(refriended, false))
        assertTrue("Bài mới sau khi kết bạn lại thì thấy", refriended.canSee("b", 120, false, null, true, now))
        assertTrue(refriended.canSeeReposter("b"))
    }
}
