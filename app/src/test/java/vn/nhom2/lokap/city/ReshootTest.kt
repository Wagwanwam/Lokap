package vn.nhom2.lokap.city

import androidx.lifecycle.SavedStateHandle
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.city.FakeCityRepository.Companion.LANDMARK
import vn.nhom2.lokap.city.FakeCityRepository.Companion.item
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.domain.city.Reshoot
import vn.nhom2.lokap.domain.city.ReshootAngle
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.city.ReshootStatus
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.feature.city.ReshootCameraEffect
import vn.nhom2.lokap.feature.city.ReshootCameraViewModel
import vn.nhom2.lokap.feature.city.ReshootInboxViewModel
import vn.nhom2.lokap.feature.city.ReshootRequestViewModel
import vn.nhom2.lokap.feature.city.ReshootStartViewModel

/** Đợt 4c · ca A09: nhờ chụp tiếp, chọn Góc khác, chỉ gửi cho người nhờ; hết hạn; huỷ bạn. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReshootTest {

    private val dispatcher = StandardTestDispatcher()
    private val t0: Instant = Instant.parse("2026-12-15T03:00:00Z")

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private val an = User("an", "an", "An", null)
    private val binh = User("binh", "binh", "Bình", null)
    private val landmarks = FakeLandmarkRepository(listOf(Landmark(LANDMARK, "Cầu Rồng", "48", null, 16.06, 108.22)))
    private val original = item("h1", authorId = "u_alice")

    private class AsUser(user: User) : AuthRepository by FakeAuthRepository() {
        override val currentUser = MutableStateFlow<User?>(user)
    }

    private class Graph(vararg friends: User) : SocialRepository by FakeSocialRepository() {
        override val graph = MutableStateFlow(SocialGraph(
            statuses = friends.associate { it.id to FriendStatus.FRIENDS },
            users = friends.associateBy { it.id },
            isLoaded = true
        ))
    }

    /** Một "server" chung cho An và Bình: mỗi người xem qua repo giả của mình, chung dữ liệu. */
    private val server = FakeCityRepository(me = "an").apply {
        items.value = listOf(original)
        friends.value = setOf("binh")
        now = t0
    }

    private fun repoOf(me: String, friend: String) = FakeCityRepository(me = me).also { repo ->
        repo.items.value = server.items.value
        repo.friends.value = setOf(friend)
        repo.now = t0
    }

    private fun request(createdAt: Instant = t0, status: ReshootStatus = ReshootStatus.PENDING) = ReshootRequest(
        "r1", "an", "binh", "An", LANDMARK, "Cầu Rồng", "h1", "Cây bên bờ sông còn không?", status, createdAt
    )

    @Test
    fun `luat loi nho, het han sau dung 7 ngay, ai duoc nhan, ai duoc chup`() {
        val r = request()
        assertFalse(r.isExpired(t0.plus(Duration.ofDays(7)).minusSeconds(1)))
        assertTrue(r.isExpired(t0.plus(Duration.ofDays(7))))
        assertTrue(r.canRespond("binh", t0))
        assertFalse(r.canRespond("an", t0))
        assertTrue(r.canReply("binh", t0, emptySet()))
        assertFalse(r.canReply("an", t0, emptySet()))
        assertTrue(r.canReply("an", t0, setOf("binh")))
        assertFalse(r.canReply("binh", t0, setOf("binh")))
        assertFalse(r.copy(status = ReshootStatus.DECLINED).canReply("binh", t0, emptySet()))
        assertFalse(r.canReply("binh", t0.plus(Reshoot.TTL), emptySet()))
        assertEquals("an_binh", Reshoot.pairId("binh", "an"))
    }

    @Test
    fun `An nho Binh tu man Chup tiep, chi chon duoc ban be, anh khong cho chup tiep thi chi hien nguon`() = runTest(dispatcher) {
        val vm = ReshootStartViewModel(SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to "h1")),
            server, landmarks, Graph(binh))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.canReshoot)
        assertEquals(listOf("binh"), vm.uiState.value.friends.map { it.id })
        vm.ask()
        vm.send()
        assertEquals(null, server.reshoots.value.firstOrNull())
        vm.pick("binh")
        vm.text("Cây bên bờ sông còn không?")
        vm.send()
        advanceUntilIdle()
        val sent = server.reshoots.value.single()
        assertEquals("binh", sent.toId)
        assertEquals("Cầu Rồng", sent.landmarkName)
        assertEquals("Đã nhờ Bình", vm.uiState.value.message)

        server.items.value = listOf(original.copy(content = original.content.copy(allowReshoot = false)))
        val locked = ReshootStartViewModel(SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to "h1")),
            server, landmarks, Graph(binh))
        advanceUntilIdle()
        assertFalse(locked.uiState.value.canReshoot)
    }

    @Test
    fun `A09 Binh de sau, chon Goc khac, chi gui cho An, khong tao tu lieu cong khai, An thay hai anh dung tac gia`() =
        runTest(dispatcher) {
            val binhRepo = repoOf("binh", "an").apply { reshoots.value = listOf(request()) }
            val req = ReshootRequestViewModel(SavedStateHandle(mapOf("requestId" to "r1")), binhRepo, Graph(an), AsUser(binh)) { t0 }
            advanceUntilIdle()
            assertTrue(req.uiState.value.canRespond)
            assertTrue(req.uiState.value.canReply)
            req.respond(ReshootStatus.LATER)
            advanceUntilIdle()
            assertEquals(ReshootStatus.LATER, binhRepo.reshoots.value.single().status)

            val cam = ReshootCameraViewModel(
                SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to "h1", "requestId" to "r1")),
                binhRepo, landmarks, Graph(an), AsUser(binh)
            )
            val effects = mutableListOf<ReshootCameraEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { cam.effects.collect { effects += it } }
            advanceUntilIdle()
            assertEquals("An", cam.uiState.value.recipientName)
            assertTrue(cam.uiState.value.showOverlay)
            cam.angle(ReshootAngle.OTHER)
            assertFalse(cam.uiState.value.showOverlay)
            cam.captured("/cache/lokap_draft_1.jpg")
            cam.note("Góc cũ bị rào")
            cam.send()
            advanceUntilIdle()
            assertEquals(listOf<ReshootCameraEffect>(ReshootCameraEffect.Sent), effects)
            assertEquals(ReshootStatus.ACCEPTED, binhRepo.reshoots.value.single().status)
            val reply = binhRepo.replies.value.getValue("r1").single()
            assertEquals("binh" to ReshootAngle.OTHER, reply.authorId to reply.angle)
            // Không có tư liệu nào mới, không có gì chờ duyệt
            assertEquals(listOf("h1"), binhRepo.items.value.map { it.id })
            assertTrue(binhRepo.calls.none { it.startsWith("createDraft") })

            // Phía An: thấy ảnh gốc và ảnh của Bình, đúng tên; nối được ảnh thứ ba
            val anRepo = repoOf("an", "binh").apply {
                reshoots.value = binhRepo.reshoots.value
                replies.value = binhRepo.replies.value
            }
            val anView = ReshootRequestViewModel(SavedStateHandle(mapOf("requestId" to "r1")), anRepo, Graph(binh), AsUser(an)) { t0 }
            advanceUntilIdle()
            val s = anView.uiState.value
            assertEquals("h1", s.original?.id)
            assertEquals("Bình", s.nameOf("binh"))
            assertEquals("Bạn", s.nameOf("an"))
            assertFalse(s.canRespond)
            assertTrue(s.canReply)
            assertTrue(s.canCancel)
        }

    @Test
    fun `het han thi khong nhan, khong gui anh duoc, huy ban thi loi nho va anh bien mat`() = runTest(dispatcher) {
        val later = t0.plus(Reshoot.TTL)
        val binhRepo = repoOf("binh", "an").apply {
            reshoots.value = listOf(request())
            now = later
        }
        val req = ReshootRequestViewModel(SavedStateHandle(mapOf("requestId" to "r1")), binhRepo, Graph(an), AsUser(binh)) { later }
        advanceUntilIdle()
        assertTrue(req.uiState.value.expired)
        assertFalse(req.uiState.value.canRespond)
        assertFalse(req.uiState.value.canReply)
        req.respond(ReshootStatus.ACCEPTED)
        advanceUntilIdle()
        assertEquals(ReshootStatus.PENDING, binhRepo.reshoots.value.single().status)

        val cam = ReshootCameraViewModel(
            SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to "h1", "requestId" to "r1")),
            binhRepo, landmarks, Graph(an), AsUser(binh)
        )
        advanceUntilIdle()
        cam.captured("/cache/lokap_draft_2.jpg")
        cam.send()
        advanceUntilIdle()
        assertNotNull(cam.uiState.value.message)
        assertTrue(binhRepo.sentImages.isEmpty())

        // Huỷ bạn: lời nhờ, hộp thư và ảnh trả lời đều không còn
        val inbox = ReshootInboxViewModel(binhRepo, Graph(an), AsUser(binh)) { later }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { inbox.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(1, inbox.uiState.value.rows.size)
        assertEquals("Đã hết hạn", inbox.uiState.value.rows.single().statusLabel)
        binhRepo.friends.value = emptySet()
        advanceUntilIdle()
        assertTrue(inbox.uiState.value.rows.isEmpty())
        assertTrue(req.uiState.value.isGone)
        assertNull(req.uiState.value.request)
    }

    @Test
    fun `hop thu dem loi nho can minh tra loi`() = runTest(dispatcher) {
        val binhRepo = repoOf("binh", "an").apply {
            reshoots.value = listOf(request(), request().copy(id = "r2", status = ReshootStatus.DECLINED))
        }
        val inbox = ReshootInboxViewModel(binhRepo, Graph(an), AsUser(binh)) { t0 }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { inbox.uiState.collect {} }
        advanceUntilIdle()
        assertEquals(1, inbox.uiState.value.needsMe)
        assertEquals("An nhờ bạn chụp Cầu Rồng", inbox.uiState.value.rows.first { it.request.id == "r1" }.title)
    }

    @Test
    fun `tu chup thi anh moi thanh nhap tu lieu, van qua hang duyet`() = runTest(dispatcher) {
        val cam = ReshootCameraViewModel(SavedStateHandle(mapOf("landmarkId" to LANDMARK, "historyId" to "h1")),
            server, landmarks, Graph(binh), AsUser(an))
        val effects = mutableListOf<ReshootCameraEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { cam.effects.collect { effects += it } }
        advanceUntilIdle()
        assertNull(cam.uiState.value.request)
        cam.captured("/cache/lokap_draft_3.jpg")
        cam.contribute()
        advanceUntilIdle()
        assertTrue(server.calls.contains("createDraft:file:///cache/lokap_draft_3.jpg"))
        val open = effects.single() as ReshootCameraEffect.OpenDraft
        assertEquals("Cầu Rồng", open.landmarkName)
        assertTrue(server.reshoots.value.isEmpty())
    }
}
