package vn.nhom2.lokap.feature.composer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakeLocationRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.domain.model.LocationLevel
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository

/** Mục 24: bắt thông số chuẩn bị ảnh tại biên repository, trước khi tạo JPEG. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComposerStampTest {

    private val drafts = mutableListOf<PostDraft>()
    private val posts = object : PostRepository by FakePostRepository() {
        override suspend fun createPost(draft: PostDraft): Result<String> {
            drafts += draft
            return Result.success("test")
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

    private fun composer() = ComposerViewModel(
        posts, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), FakeSocialRepository()
    ).apply { initImagePath("test.jpg") }

    @Test
    fun sendPassesStampToProcessor() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectTemplate(PostFilterTemplate.DATE_STAMP))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.KODAK_FILM_35MM))
        vm.onAction(ComposerAction.OnSendClick)
        val options = drafts.single().decoration
        assertEquals(PostFilterTemplate.DATE_STAMP, options.template)
        assertEquals(PhotoWatermarkStamp.KODAK_FILM_35MM, options.stamp)
    }

    @Test
    fun countryStampNeverUsesPreviousProvince() {
        val vm = composer()
        vm.onAction(ComposerAction.OnSelectLocationLevel(LocationLevel.COUNTRY))
        vm.onAction(ComposerAction.OnSelectStamp(PhotoWatermarkStamp.TRAVEL_PASSPORT))
        vm.onAction(ComposerAction.OnSendClick)
        assertEquals("Việt Nam", drafts.single().decoration.placeLabel)
    }
}
