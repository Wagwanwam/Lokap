package vn.nhom2.lokap.data.fake

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Before
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Lần gửi giả chạy 1,5 giây thật trên Dispatchers.Default. resetForTest phải chờ nó dừng hẳn:
 * để sót, nó cập nhật kho đúng lúc test sau đã resetMain, ném lỗi giữa vòng cập nhật StateFlow
 * và làm kho dùng chung không báo thay đổi cho ai nữa (PostDetail, Landmark, Feed hỏng theo thứ tự chạy).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FakePostStoreResetTest {

    // Kho dùng chung có thể còn collector của ViewModel từ lớp test chạy trước.
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        try {
            FakePostStore.resetForTest()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun resetStopsPendingSendBeforeReturning() {
        repeat(20) {
            FakePostStore.addPendingPostAndSimulateSend(SampleData.posts.first().copy(id = "reset_$it"))
        }
        FakePostStore.resetForTest()
        assertEquals(0, FakePostStore.activeSendsForTest())
        assertEquals(SampleData.posts, FakePostStore.posts.value)
    }
}
