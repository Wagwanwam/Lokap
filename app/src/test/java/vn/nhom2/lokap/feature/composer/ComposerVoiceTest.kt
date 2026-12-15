package vn.nhom2.lokap.feature.composer

import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository

/** Voice kèm ảnh: chỉ đính kèm bản ghi từ một giây, kẹp tối đa 30 giây. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerVoiceTest {
    @get:Rule val cache = TemporaryFolder()
    private var failSend = false
    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            if (failSend) return Result.failure(IllegalStateException("Chưa lưu được bài"))
            return Result.success("voice")
        }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun composer() = ComposerViewModel(posts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), vn.nhom2.lokap.data.fake.FakeSocialRepository())
        .apply {
            initVoiceCache(cache.root)
            initImagePath("test.jpg")
        }

    private fun clip() = File(cache.root, "voice/${UUID.randomUUID()}.m4a").apply {
        parentFile!!.mkdirs()
        writeText("audio")
    }

    private suspend fun ComposerViewModel.sendAndAwait() {
        withTimeout(2_000) { uiState.first { it.canSend } }
        onAction(ComposerAction.OnSendClick)
        withTimeout(2_000) { effects.first { it is ComposerEffect.PostSent } }
    }

    @Test fun `ghi 12 giây thì bài gửi kèm voice`() = runBlocking {
        val vm = composer()
        vm.onAction(ComposerAction.OnVoiceRecorded("/cache/voice/a.m4a", 12_000))
        assertEquals("/cache/voice/a.m4a", vm.uiState.value.voicePath)
        assertEquals(12_000L, vm.uiState.value.voiceDurationMs)
        vm.sendAndAwait()
        assertEquals("/cache/voice/a.m4a", drafts.single().audioPath)
        assertEquals(12_000L, drafts.single().audioDurationMs)
    }

    @Test fun `bỏ và xoá bản 999 ms nhưng giữ bản đúng một giây`() {
        val vm = composer()
        val short = clip()
        vm.onAction(ComposerAction.OnVoiceRecorded(short.path, 999))
        assertFalse(short.exists())
        assertNull(vm.uiState.value.voicePath)
        assertNull(vm.uiState.value.voiceDurationMs)
        val valid = clip()
        vm.onAction(ComposerAction.OnVoiceRecorded(valid.path, 1_000))
        assertEquals(valid.path, vm.uiState.value.voicePath)
        assertTrue(valid.exists())
    }

    @Test fun `quá 30 giây thì kẹp về 30 giây`() {
        val vm = composer()
        vm.onAction(ComposerAction.OnVoiceRecorded("/cache/voice/c.m4a", 31_250))
        assertEquals(30_000L, vm.uiState.value.voiceDurationMs)
    }

    @Test fun `xoá voice thì bài gửi không có voice`() = runBlocking {
        val vm = composer()
        val file = clip()
        vm.onAction(ComposerAction.OnVoiceRecorded(file.path, 5_000))
        vm.onAction(ComposerAction.OnRemoveVoice)
        assertFalse(file.exists())
        assertNull(vm.uiState.value.voicePath)
        vm.sendAndAwait()
        assertNull(drafts.single().audioPath)
        assertNull(drafts.single().audioDurationMs)
    }

    @Test fun `không gửi khi đang giữ mic và mở lại khi huỷ ghi`() = runBlocking {
        val vm = composer()
        withTimeout(2_000) { vm.uiState.first { it.canSend } }
        vm.onAction(ComposerAction.OnRecordingChanged(true))
        assertFalse(vm.uiState.value.canSend)
        vm.onAction(ComposerAction.OnSendClick)
        assertTrue(drafts.isEmpty())
        vm.onAction(ComposerAction.OnRecordingChanged(false))
        vm.sendAndAwait()
        assertNull(drafts.single().audioPath)
    }

    @Test fun `lưu lỗi còn bản gốc để gửi lại và thành công mới dọn`() = runBlocking {
        val vm = composer()
        val file = clip()
        vm.onAction(ComposerAction.OnVoiceRecorded(file.path, 1_500))
        withTimeout(2_000) { vm.uiState.first { it.canSend } }
        failSend = true
        vm.onAction(ComposerAction.OnSendClick)
        withTimeout(2_000) { vm.effects.first { it is ComposerEffect.ShowMessage } }
        assertTrue(file.exists())
        assertEquals(file.path, vm.uiState.value.voicePath)
        failSend = false
        vm.sendAndAwait()
        assertEquals(file.path, drafts.last().audioPath)
        assertFalse(file.exists())
    }

    @Test fun `huỷ bài chỉ xoá bản ghi sau khi xác nhận`() {
        val vm = composer()
        val file = clip()
        vm.onAction(ComposerAction.OnVoiceRecorded(file.path, 1_500))
        vm.onAction(ComposerAction.OnCancelClick)
        assertTrue(vm.uiState.value.showDiscardDialog)
        assertTrue(file.exists())
        vm.onAction(ComposerAction.OnConfirmDiscard)
        assertFalse(file.exists())
    }

    @Test fun `không xoá tệp ngoài thư mục ghi và tệp có tên khác`() {
        val vm = composer()
        val other = cache.newFile("${UUID.randomUUID()}.m4a")
        val unrelated = File(cache.newFolder("voice"), "music.m4a").apply { writeText("audio") }
        for (file in listOf(other, unrelated)) {
            vm.onAction(ComposerAction.OnVoiceRecorded(file.path, 1_500))
            vm.onAction(ComposerAction.OnRemoveVoice)
            assertTrue(file.exists())
        }
    }
}
