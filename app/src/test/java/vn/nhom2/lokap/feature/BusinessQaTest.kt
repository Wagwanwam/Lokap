package vn.nhom2.lokap.feature

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import vn.nhom2.lokap.data.fake.*
import vn.nhom2.lokap.data.local.PersistentAccountContactRepository
import vn.nhom2.lokap.domain.model.*
import vn.nhom2.lokap.domain.repository.PostDraft
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.auth.setup.SetupProfileAction
import vn.nhom2.lokap.feature.auth.setup.SetupProfileViewModel
import vn.nhom2.lokap.feature.composer.ComposerAction
import vn.nhom2.lokap.feature.composer.ComposerViewModel
import vn.nhom2.lokap.feature.feed.FeedAction
import vn.nhom2.lokap.feature.feed.FeedViewModel
import vn.nhom2.lokap.feature.settings.SettingsAction
import vn.nhom2.lokap.feature.settings.SettingsViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class BusinessQaTest {
    @Before fun prepare() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
    }

    @After fun cleanup() {
        SampleSocialData.resetAccountForDemo()
        Dispatchers.resetMain()
    }

    @Test fun exploreProvinceFilter() {
        fun sample(id: String, province: String) = SampleData.posts.first().copy(
            id = id, audience = Audience.PUBLIC, sendState = PostSendState.SENT,
            publicVisibleAt = SampleData.NOW.minusSeconds(3600), caption = null,
            location = PostLocation(LocationLevel.PROVINCE, id, province, null, null, null, null, null, null)
        )
        val repo = object : PostRepository by FakePostRepository() {
            override val publicPosts = flowOf(listOf(sample("hn", "Hà Nội"), sample("dn", "Đà Nẵng")))
        }
        val vm = FeedViewModel(repo, FakeSocialRepository(), FakeAuthRepository(),
            ContentTestRepository(), ContentTestRepository(), ContentTestRepository(), FakeSettingsRepository())
        assertEquals(2, vm.uiState.value.allPublicPosts.size)
        vm.onAction(FeedAction.OnSelectProvince("Đà Nẵng"))
        assertEquals(listOf("Đà Nẵng"), vm.uiState.value.explorePosts.map { it.location.provinceName })
    }

    private fun settings() = SettingsViewModel(
        FakeAuthRepository(), FakeSettingsRepository(), FakeSocialRepository(),
        TestDeviceSettingsRepository(), TestAppCacheRepository(),
        PersistentAccountContactRepository(TestContactPreferences()), FakePostRepository()
    )

    private fun countryDraft(audience: Audience) {
        settings().onAction(SettingsAction.SelectLocationLevel(LocationLevel.COUNTRY))
        assertEquals(LocationLevel.COUNTRY, settings().uiState.value.defaultLocationLevel)
        val repo = object : PostRepository by FakePostRepository() {
            lateinit var submitted: PostDraft
            override suspend fun createPost(draft: PostDraft): Result<String> {
                submitted = draft
                return Result.success("qa")
            }
        }
        val vm = ComposerViewModel(repo, FakeLocationRepository(), FakeLandmarkRepository(), FakeSettingsRepository(), vn.nhom2.lokap.data.fake.FakeSocialRepository())
        vm.initImagePath("local-qa.jpg")
        vm.onAction(ComposerAction.OnSelectAudience(audience))
        vm.onAction(ComposerAction.OnSendClick)
        val draft = repo.submitted
        assertEquals(audience, draft.audience)
        assertEquals("Mức, tỉnh, có GPS gốc", listOf(LocationLevel.COUNTRY, null, false),
            listOf(draft.location.level, draft.location.provinceName, draft.exactLocation != null))
    }

    @Test fun countryFriends() = countryDraft(Audience.FRIENDS)
    @Test fun countryPublic() = countryDraft(Audience.PUBLIC)

    @Test fun keepOnlinePreference() {
        val first = settings()
        first.onAction(SettingsAction.ToggleOnlineStatus(false))
        assertFalse(first.uiState.value.isOnlineStatusVisible)
        assertEquals("Hiện Online sau khi mở lại", false, settings().uiState.value.isOnlineStatusVisible)
    }

    @Test fun thirteenthBirthdayNeedsConfirmationAndEditingYearClearsIt() {
        val vm = SetupProfileViewModel(FakeAuthRepository())
        vm.onAction(SetupProfileAction.DisplayNameChanged("QA Tester"))
        vm.onAction(SetupProfileAction.UsernameChanged("qa_tester"))
        val year = vn.nhom2.lokap.feature.auth.AuthValidators.yearTurningThirteen
        vm.onAction(SetupProfileAction.BirthYearChanged(year))
        assertTrue(vm.uiState.value.needsBirthdayConfirmation)
        assertFalse(vm.uiState.value.isFormValid)
        vm.onAction(SetupProfileAction.ConfirmBirthday(true))
        assertTrue(vm.uiState.value.isFormValid)
        vm.onAction(SetupProfileAction.BirthYearChanged(year + 1))
        assertFalse(vm.uiState.value.isFormValid)
        vm.onAction(SetupProfileAction.BirthYearChanged(year))
        assertFalse(vm.uiState.value.turnedThirteen)
        assertFalse(vm.uiState.value.isFormValid)
    }

    @Test fun clearedBirthYearMatchesBlank() {
        val vm = SetupProfileViewModel(FakeAuthRepository())
        vm.onAction(SetupProfileAction.DisplayNameChanged("QA Tester"))
        vm.onAction(SetupProfileAction.UsernameChanged("qa_tester"))
        val before = vm.uiState.value
        vm.onAction(SetupProfileAction.BirthYearChanged(2000))
        vm.onAction(SetupProfileAction.BirthYearChanged(0))
        assertNotNull(vm.uiState.value.birthYearError)
        vm.onAction(SetupProfileAction.BirthYearChanged(null))
        val after = vm.uiState.value
        assertEquals("Năm sinh, lỗi, nút hoàn tất", listOf(before.birthYear, before.birthYearError, before.isFormValid),
            listOf(after.birthYear, after.birthYearError, after.isFormValid))
    }
}
