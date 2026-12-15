package vn.nhom2.lokap.feature

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.feed.FeedAction
import vn.nhom2.lokap.feature.feed.FeedViewModel

/** Mục 13: cuộn tới cuối Khám phá thì tải thêm bài cũ hơn, mỗi lần một trang. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExplorePagingTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private class PagingPosts : PostRepository by FakePostRepository() {
        var calls = 0
        var pending = CompletableDeferred<Result<Boolean>>()
        override suspend fun loadOlderPublicPosts(limit: Long): Result<Boolean> {
            calls++
            return pending.await()
        }
    }

    private fun feed(posts: PostRepository): FeedViewModel {
        val content = ContentTestRepository()
        return FeedViewModel(posts, FakeSocialRepository(), FakeAuthRepository(), content, content, content, FakeSettingsRepository())
    }

    @Test
    fun reachingEndLoadsOlderOnce() {
        val posts = PagingPosts()
        val vm = feed(posts)
        vm.onAction(FeedAction.OnExploreEndReached)
        assertTrue(vm.uiState.value.isLoadingMoreExplore)
        // Đang tải: cuộn chạm cuối thêm lần nữa không gọi lại
        vm.onAction(FeedAction.OnExploreEndReached)
        assertEquals(1, posts.calls)
        posts.pending.complete(Result.success(true))
        assertFalse(vm.uiState.value.isLoadingMoreExplore)
        assertTrue(vm.uiState.value.canLoadMoreExplore)
        posts.pending = CompletableDeferred()
        vm.onAction(FeedAction.OnExploreEndReached)
        assertEquals(2, posts.calls)
    }

    @Test
    fun noMoreStopsLoading() {
        val posts = PagingPosts()
        val vm = feed(posts)
        vm.onAction(FeedAction.OnExploreEndReached)
        posts.pending.complete(Result.success(false))
        assertFalse(vm.uiState.value.canLoadMoreExplore)
        vm.onAction(FeedAction.OnExploreEndReached)
        assertEquals(1, posts.calls)
    }

    @Test
    fun failedLoadCanRetry() {
        val posts = PagingPosts()
        val vm = feed(posts)
        vm.onAction(FeedAction.OnExploreEndReached)
        posts.pending.complete(Result.failure(IllegalStateException("mất mạng")))
        assertFalse(vm.uiState.value.isLoadingMoreExplore)
        assertTrue(vm.uiState.value.canLoadMoreExplore)
    }
}
