package vn.nhom2.lokap.feature

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.SavedStateHandle
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.feature.profile.ProfileAction
import vn.nhom2.lokap.feature.profile.ProfileEffect
import vn.nhom2.lokap.feature.profile.ProfileViewModel
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeAuthStore
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.data.location.ProvinceCatalog
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostLocation
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.feature.passport.PassportViewModel
import vn.nhom2.lokap.feature.passport.buildDiscoveryStamps
import vn.nhom2.lokap.feature.passport.buildProvinceFootprints

/** Hồ sơ → Dấu chân (đủ 34 tỉnh) và Dấu mộc (mỗi địa danh đã chụp một dấu). */
@OptIn(ExperimentalCoroutinesApi::class)
class PassportLogicTest {

    private val provinces = ProvinceCatalog.allProvinces

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = SampleData.currentUser
    }

    @After
    fun tearDown() {
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = null
        Dispatchers.resetMain()
    }

    private fun post(
        id: String,
        provinceCode: String?,
        day: Int,
        landmarkId: String? = null,
        placeName: String? = null,
        audience: Audience = Audience.FRIENDS,
        sendState: PostSendState = PostSendState.SENT
    ) = Post(
        id = id,
        author = SampleData.currentUser,
        imageUrl = "https://img/$id.jpg",
        caption = null,
        audience = audience,
        location = PostLocation(
            level = if (landmarkId != null) LocationLevel.PLACE else LocationLevel.PROVINCE,
            provinceCode = provinceCode,
            provinceName = provinces.firstOrNull { it.code == provinceCode }?.name,
            wardCode = null,
            wardName = null,
            placeName = placeName,
            landmarkId = landmarkId,
            lat = null,
            lng = null
        ),
        takenAt = Instant.parse("2026-12-01T08:00:00Z").plusSeconds(day * 86_400L),
        publicVisibleAt = null,
        reactions = emptyList(),
        myReaction = null,
        sendState = sendState
    )

    @Test
    fun footprints_listAllProvinces_visitedFirst() {
        val posts = listOf(
            post("a", "da-nang", day = 1),
            post("b", "da-nang", day = 2),
            post("c", "hue", day = 5)
        )

        val list = buildProvinceFootprints(posts, provinces)

        assertEquals(34, list.size)
        assertEquals("hue", list[0].code)
        assertEquals("da-nang", list[1].code)
        assertEquals(2, list[1].postCount)
        assertEquals("https://img/b.jpg", list[1].coverUrl)
        assertEquals(posts[0].takenAt, list[1].firstVisit)
        assertFalse(list[2].visited)
        // Phần chưa đến giữ thứ tự danh mục
        val notVisited = provinces.map { it.code } - setOf("hue", "da-nang")
        assertEquals(notVisited, list.drop(2).map { it.code })
    }

    @Test
    fun footprints_skipUnknownProvinceAndUnsentAndDirect() {
        val posts = listOf(
            post("old", "quang-nam", day = 1),
            post("none", null, day = 1),
            post("pending", "da-nang", day = 1, sendState = PostSendState.PENDING),
            post("failed", "hue", day = 1, sendState = PostSendState.FAILED),
            post("direct", "can-tho", day = 1, audience = Audience.DIRECT)
        )

        val list = buildProvinceFootprints(posts, provinces)

        assertEquals(34, list.size)
        assertTrue(list.none { it.visited })
    }

    @Test
    fun stamps_groupByLandmark_newestFirst_andFallbackName() {
        val cauRong = Landmark(
            id = "cau-rong",
            name = "Cầu Rồng",
            provinceCode = "da-nang",
            wardCode = null,
            lat = 16.06,
            lng = 108.22,
            provinceName = "Đà Nẵng"
        )
        val posts = listOf(
            post("r1", "da-nang", day = 3, landmarkId = "cau-rong", placeName = "Cầu Rồng"),
            post("r2", "da-nang", day = 1, landmarkId = "cau-rong", placeName = "Cầu Rồng"),
            post("x1", "hue", day = 6, landmarkId = "da-xoa", placeName = "Chợ cũ"),
            post("plain", "hue", day = 7),
            post("direct", "hue", day = 8, landmarkId = "cau-rong", audience = Audience.DIRECT)
        )

        val stamps = buildDiscoveryStamps(posts, listOf(cauRong))

        assertEquals(listOf("da-xoa", "cau-rong"), stamps.map { it.landmarkId })
        val removed = stamps[0]
        assertEquals("Chợ cũ", removed.name)
        assertEquals("Huế", removed.provinceName)
        val rong = stamps[1]
        assertEquals("Cầu Rồng", rong.name)
        assertEquals("Đà Nẵng", rong.provinceName)
        assertEquals(2, rong.postCount)
        assertEquals(posts[1].takenAt, rong.firstVisit)
        assertEquals("https://img/r1.jpg", rong.coverUrl)
    }

    @Test
    fun viewModel_loadsFootprintsAndStampsForMe() = runTest {
        val vm = PassportViewModel(FakeAuthRepository(), FakePostRepository(), FakeLandmarkRepository())
        advanceUntilIdle()

        val myPosts = FakePostRepository().observeUserPosts(SampleData.currentUser.id).first()
        val expectedVisited = buildProvinceFootprints(myPosts, provinces).count { it.visited }
        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(34, state.footprints.size)
        assertEquals(34, state.totalCount)
        assertTrue(expectedVisited > 0)
        assertEquals(expectedVisited, state.visitedCount)
    }

    @Test
    fun profile_openFootprintsAndStamps_emitEffects() = runTest {
        val vm = ProfileViewModel(
            SavedStateHandle(),
            FakeAuthRepository(),
            ContentTestRepository(),
            FakeSocialRepository(),
            FakePostRepository(),
            FakeLandmarkRepository()
        )

        vm.onAction(ProfileAction.OpenFootprints)
        assertEquals(ProfileEffect.NavigateToFootprints, withTimeoutOrNull(1000) { vm.effects.first() })
        vm.onAction(ProfileAction.OpenStamps)
        assertEquals(ProfileEffect.NavigateToStamps, withTimeoutOrNull(1000) { vm.effects.first() })
    }
}
