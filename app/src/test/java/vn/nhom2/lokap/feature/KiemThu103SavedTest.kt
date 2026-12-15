package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakePostStore
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.postdetail.PostDetailAction
import vn.nhom2.lokap.feature.postdetail.PostDetailViewModel

/** LK-02 (kiểm thử 1.0.3): lưu / bỏ lưu bài ở trang ảnh, tab "Đã lưu" không còn luôn rỗng. */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103SavedTest {

    private val content = ContentTestRepository()

    /** Lưu bài trong bộ nhớ như users/{uid}/saved; [fail] = rules / mạng từ chối. */
    private class SavingPosts(var fail: Boolean = false) : PostRepository by FakePostRepository() {
        val saved = MutableStateFlow<List<String>>(emptyList())
        val calls = mutableListOf<Pair<String, Boolean>>()
        override fun observeSaved(postId: String): Flow<Boolean> = saved.map { postId in it }
        override suspend fun setSaved(postId: String, saved: Boolean): Result<Unit> {
            calls += postId to saved
            if (fail) return Result.failure(IllegalStateException("Bạn không có quyền"))
            this.saved.value = if (saved) listOf(postId) + (this.saved.value - postId) else this.saved.value - postId
            return Result.success(Unit)
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        FakePostStore.resetForTest()
        SampleSocialData.resetAccountForDemo()
    }

    @After
    fun tearDown() {
        FakePostStore.resetForTest()
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    private fun detail(repo: PostRepository, id: String = "p_01") = PostDetailViewModel(
        SavedStateHandle(mapOf("id" to id)), repo, FakeSocialRepository(), FakeAuthRepository(), content, content
    )

    @Test
    fun `luu roi bo luu bai o trang anh`() {
        val repo = SavingPosts()
        val vm = detail(repo)
        assertFalse(vm.uiState.value.isSaved)

        vm.onAction(PostDetailAction.OnToggleSaved)
        assertTrue(vm.uiState.value.isSaved)
        assertEquals(listOf("p_01"), repo.saved.value)

        vm.onAction(PostDetailAction.OnToggleSaved)
        assertFalse(vm.uiState.value.isSaved)
        assertEquals(emptyList<String>(), repo.saved.value)
        assertEquals(listOf("p_01" to true, "p_01" to false), repo.calls)
    }

    @Test
    fun `luu that bai thi tra lai trang thai cu`() {
        val repo = SavingPosts(fail = true)
        val vm = detail(repo)
        vm.onAction(PostDetailAction.OnToggleSaved)
        assertFalse(vm.uiState.value.isSaved)
        assertFalse(vm.uiState.value.isSavingBookmark)
    }

    @Test
    fun `luu duoc ca bai cua chinh minh`() {
        val repo = SavingPosts()
        val vm = detail(repo, id = "p_04")
        assertTrue(vm.uiState.value.isOwnPost)
        vm.onAction(PostDetailAction.OnToggleSaved)
        assertTrue(vm.uiState.value.isSaved)
    }
}
