package vn.nhom2.lokap.feature

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSettingsRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.local.PersistentAccountContactRepository
import vn.nhom2.lokap.data.worker.canUploadAs
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.PostRepository
import vn.nhom2.lokap.feature.settings.SettingsAction
import vn.nhom2.lokap.feature.settings.SettingsViewModel

/** Mục 17: đăng xuất khi còn bài chờ gửi (docx D04). */
@OptIn(ExperimentalCoroutinesApi::class)
class LogoutPendingTest {

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class CountingAuth : AuthRepository by FakeAuthRepository() {
        var logoutCalls = 0
        override suspend fun logout() { logoutCalls++ }
    }

    private class UnsentPosts(private val count: Int) : PostRepository by FakePostRepository() {
        override suspend fun unsentCount(): Int = count
    }

    private fun settings(auth: AuthRepository, unsent: Int) = SettingsViewModel(
        auth, FakeSettingsRepository(), FakeSocialRepository(),
        TestDeviceSettingsRepository(), TestAppCacheRepository(),
        PersistentAccountContactRepository(TestContactPreferences()),
        UnsentPosts(unsent)
    )

    @Test
    fun logoutDialogShowsUnsentCount() {
        val vm = settings(CountingAuth(), unsent = 2)
        vm.onAction(SettingsAction.OpenLogoutDialog)
        assertTrue(vm.uiState.value.showLogoutDialog)
        assertEquals(2, vm.uiState.value.unsentCount)
    }

    @Test
    fun noUnsentKeepsPlainDialog() {
        val vm = settings(CountingAuth(), unsent = 0)
        vm.onAction(SettingsAction.OpenLogoutDialog)
        assertTrue(vm.uiState.value.showLogoutDialog)
        assertEquals(0, vm.uiState.value.unsentCount)
    }

    @Test
    fun unsentCountFailureStillWarns() {
        val broken = object : PostRepository by FakePostRepository() {
            override suspend fun unsentCount(): Int = error("Room hỏng")
        }
        val vm = SettingsViewModel(
            CountingAuth(), FakeSettingsRepository(), FakeSocialRepository(),
            TestDeviceSettingsRepository(), TestAppCacheRepository(),
            PersistentAccountContactRepository(TestContactPreferences()), broken
        )
        vm.onAction(SettingsAction.OpenLogoutDialog)
        assertTrue(vm.uiState.value.showLogoutDialog)
        assertNull("không đếm được thì không được coi là 0", vm.uiState.value.unsentCount)
    }

    @Test
    fun waitKeepsSession() {
        val auth = CountingAuth()
        val vm = settings(auth, unsent = 2)
        vm.onAction(SettingsAction.OpenLogoutDialog)
        vm.onAction(SettingsAction.WaitForUnsent)
        assertFalse(vm.uiState.value.showLogoutDialog)
        assertEquals(0, auth.logoutCalls)
    }

    @Test
    fun confirmDropsAndLogsOut() {
        val auth = CountingAuth()
        val vm = settings(auth, unsent = 2)
        vm.onAction(SettingsAction.OpenLogoutDialog)
        vm.onAction(SettingsAction.ConfirmLogout)
        assertEquals(1, auth.logoutCalls)
    }

    @Test
    fun workerRefusesPostOfAnotherAccount() {
        assertFalse(canUploadAs("uidB", "uidA"))
        assertFalse(canUploadAs(null, "uidA"))
        assertTrue(canUploadAs("uidA", "uidA"))
    }
}
