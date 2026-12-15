package vn.nhom2.lokap.feature

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.core.designsystem.component.directRecipientTitle
import vn.nhom2.lokap.core.designsystem.component.usernameHandle
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.navigation.indexOfOpenConversation
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.feature.camera.CameraRecipient
import vn.nhom2.lokap.feature.camera.CameraViewModel
import vn.nhom2.lokap.feature.camera.TestPhotoGalleryRepository
import vn.nhom2.lokap.feature.composer.ComposerViewModel
import vn.nhom2.lokap.feature.composer.DirectRecipient

/**
 * Kiểm thử 1.0.3 (16/12), phần Camera · Soạn ảnh · Điều hướng:
 * LK-25 người nhận hiện trên màn chụp riêng, LK-26 username dưới tên người nhận ở màn soạn,
 * LK-31 mở lại cùng hội thoại thì quay về màn Chat đã có thay vì chồng thêm.
 * (LK-23, LK-24, LK-27 là ngữ nghĩa trợ năng và bố cục, không có logic JVM.)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103CameraComposerNavTest {

    private val khoi = User(id = "u_khoi", username = "khoinguyen2026", displayName = "Nguyễn Hoàng Khôi Nguyên", avatarUrl = null)
    private val khoa = User(id = "u_khoa", username = "khoa.nguyen", displayName = "Nguyễn Hoàng Khoa", avatarUrl = null)

    /** Danh sách bạn điều khiển được; getUser chỉ trả hồ sơ trong [profiles] và đếm số lần đọc. */
    private class RecipientSocial(
        friends: List<User>,
        private val profiles: Map<String, User> = emptyMap()
    ) : SocialRepository by FakeSocialRepository() {
        val graphState = MutableStateFlow(graphOf(friends))
        override val graph: StateFlow<SocialGraph> get() = graphState
        var getUserCalls = 0

        override suspend fun getUser(userId: String): Result<User?> {
            getUserCalls++
            return Result.success(profiles[userId])
        }

        companion object {
            fun graphOf(friends: List<User>) = SocialGraph(
                statuses = friends.associate { it.id to FriendStatus.FRIENDS },
                users = friends.associateBy { it.id },
                isLoaded = true
            )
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

    private fun camera(social: SocialRepository) = CameraViewModel(
        FakeAuthRepository(), social, ContentTestRepository(), ImageProcessor(),
        TestDeviceSettingsRepository(), TestPhotoGalleryRepository()
    )

    private fun composer(social: SocialRepository) = ComposerViewModel(
        FakePostRepository(), FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), social
    ).apply { initImagePath("test.jpg") }

    // ---- Nhãn người nhận dùng chung cho camera và màn soạn ----

    @Test
    fun `LK-26 username hiện dạng @, bỏ @ thừa, rỗng thì không hiện`() {
        assertEquals("@khoinguyen2026", usernameHandle("khoinguyen2026"))
        assertEquals("@khoinguyen2026", usernameHandle(" @khoinguyen2026 "))
        assertNull(usernameHandle(""))
        assertNull(usernameHandle(" @ "))
        assertNull(usernameHandle(null))
    }

    @Test
    fun `LK-26 dòng người nhận giữ nguyên tên đầy đủ, thiếu tên thì dùng username`() {
        assertEquals("Riêng: Nguyễn Hoàng Khôi Nguyên", directRecipientTitle("Nguyễn Hoàng Khôi Nguyên", "khoinguyen2026"))
        assertEquals("Riêng: @khoinguyen2026", directRecipientTitle(" ", "khoinguyen2026"))
    }

    // ---- LK-25: camera gửi riêng biết người nhận ----

    @Test
    fun `LK-25 hồ sơ chỉ bổ sung cho đúng người nhận`() {
        val recipient = CameraRecipient(khoi.id, "Khôi")
        assertEquals(CameraRecipient(khoi.id, "Khôi", "khoinguyen2026"), recipient.withProfile(khoi))
        assertEquals(recipient, recipient.withProfile(khoa))
        assertEquals(recipient, recipient.withProfile(null))
        assertEquals("Nguyễn Hoàng Khôi Nguyên", CameraRecipient(khoi.id, "").withProfile(khoi).name)
    }

    @Test
    fun `LK-25 camera mở từ chat có tên và username người nhận từ danh sách bạn`() {
        val social = RecipientSocial(listOf(khoi, khoa))
        val vm = camera(social)
        assertNull(vm.uiState.value.directRecipient)

        vm.initDirectRecipient(khoi.id, khoi.displayName)

        assertEquals(CameraRecipient(khoi.id, khoi.displayName, khoi.username), vm.uiState.value.directRecipient)
        assertEquals(0, social.getUserCalls)
    }

    @Test
    fun `LK-25 chưa có trong danh sách bạn thì đọc hồ sơ một lần`() {
        val social = RecipientSocial(friends = emptyList(), profiles = mapOf(khoi.id to khoi))
        val vm = camera(social)

        vm.initDirectRecipient(khoi.id, khoi.displayName)
        vm.initDirectRecipient(khoi.id, khoi.displayName)

        assertEquals("khoinguyen2026", vm.uiState.value.directRecipient?.username)
        assertEquals(khoi.displayName, vm.uiState.value.directRecipient?.name)
        assertEquals(1, social.getUserCalls)
    }

    @Test
    fun `LK-25 danh sách bạn tải sau vẫn điền username`() {
        val social = RecipientSocial(friends = emptyList())
        val vm = camera(social)
        vm.initDirectRecipient(khoi.id, khoi.displayName)
        assertEquals("", vm.uiState.value.directRecipient?.username)

        social.graphState.value = RecipientSocial.graphOf(listOf(khoi))

        assertEquals("khoinguyen2026", vm.uiState.value.directRecipient?.username)
    }

    @Test
    fun `LK-25 tab Camera và id rỗng không có người nhận`() {
        val vm = camera(RecipientSocial(listOf(khoi)))
        vm.initDirectRecipient("", "Ai đó")
        assertNull(vm.uiState.value.directRecipient)
    }

    // ---- LK-26: màn soạn gửi riêng có username ----

    @Test
    fun `LK-26 màn soạn gửi riêng biết username, nhãn Gửi vẫn đọc tên đầy đủ`() {
        val social = RecipientSocial(listOf(khoi, khoa))
        val vm = composer(social)

        vm.initDirectRecipient(DirectRecipient(khoi.id, khoi.displayName))

        val state = vm.uiState.value
        assertEquals(Audience.DIRECT, state.audience)
        assertEquals("khoinguyen2026", state.directRecipientUsername)
        assertEquals("Riêng: Nguyễn Hoàng Khôi Nguyên", state.audienceSummary)
        assertEquals(0, social.getUserCalls)
    }

    @Test
    fun `LK-26 màn soạn đọc hồ sơ khi danh sách bạn chưa có người nhận`() {
        val social = RecipientSocial(friends = emptyList(), profiles = mapOf(khoa.id to khoa))
        val vm = composer(social)

        vm.initDirectRecipient(DirectRecipient(khoa.id, khoa.displayName))

        assertEquals("khoa.nguyen", vm.uiState.value.directRecipientUsername)
        assertEquals(1, social.getUserCalls)
    }

    @Test
    fun `LK-26 người nhận thứ hai bị bỏ qua thì không lấy username của người đó`() {
        val social = RecipientSocial(listOf(khoi, khoa))
        val vm = composer(social)

        vm.initDirectRecipient(DirectRecipient(khoi.id, khoi.displayName))
        vm.initDirectRecipient(DirectRecipient(khoa.id, khoa.displayName))

        assertEquals(khoi.id, vm.uiState.value.directRecipient?.id)
        assertEquals("khoinguyen2026", vm.uiState.value.directRecipientUsername)
    }

    @Test
    fun `LK-26 bài thường không có username người nhận`() {
        val vm = composer(RecipientSocial(listOf(khoi)))
        assertNull(vm.uiState.value.directRecipient)
        assertNull(vm.uiState.value.directRecipientUsername)
    }

    // ---- LK-31: cùng hội thoại không bị xếp hai lần ----

    @Test
    fun `LK-31 Chat - Hồ sơ - Nhắn tin quay về đúng màn Chat bên dưới`() {
        // [Hộp thư, Chat(c1), Hồ sơ]
        assertEquals(1, indexOfOpenConversation(listOf(null, "c1", null), "c1"))
    }

    @Test
    fun `LK-31 lấy màn Chat gần đỉnh nhất khi hội thoại đã bị chồng từ trước`() {
        assertEquals(3, indexOfOpenConversation(listOf(null, "c1", null, "c1", null), "c1"))
    }

    @Test
    fun `LK-31 hội thoại khác hoặc chưa mở thì mở mới`() {
        assertNull(indexOfOpenConversation(listOf(null, "c2", null), "c1"))
        assertNull(indexOfOpenConversation(emptyList(), "c1"))
        assertNull(indexOfOpenConversation(listOf(null, null), ""))
    }
}
