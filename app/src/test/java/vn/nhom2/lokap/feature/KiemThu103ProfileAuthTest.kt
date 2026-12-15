package vn.nhom2.lokap.feature

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestDispatcher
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
import vn.nhom2.lokap.core.common.codePointLength
import vn.nhom2.lokap.core.common.formatTimeAgo
import vn.nhom2.lokap.core.common.takeCodePoints
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeAuthStore
import vn.nhom2.lokap.data.fake.FakeLandmarkRepository
import vn.nhom2.lokap.data.fake.FakePostRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleData
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.feature.auth.AuthValidators
import vn.nhom2.lokap.feature.auth.PasswordStrength
import vn.nhom2.lokap.feature.auth.RegisterAction
import vn.nhom2.lokap.feature.auth.RegisterViewModel
import vn.nhom2.lokap.feature.auth.setup.SetupProfileAction
import vn.nhom2.lokap.feature.auth.setup.SetupProfileViewModel
import vn.nhom2.lokap.feature.profile.ProfileAction
import vn.nhom2.lokap.feature.profile.ProfileViewModel

/** Kiểm thử 1.0.3 (16/12): Hồ sơ, Đăng ký, kiểm tra dữ liệu nhập và nhãn thời gian (LK-03, 35, 36, 37). */
@OptIn(ExperimentalCoroutinesApi::class)
class KiemThu103ProfileAuthTest {
    private lateinit var dispatcher: TestDispatcher
    private val models = mutableListOf<ViewModel>()

    private val smile = "😀"

    @Before fun setUp() {
        dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.simulateOffline = false
        FakeAuthStore.currentUser.value = SampleData.currentUser
    }

    @After fun tearDown() {
        models.forEach { it.viewModelScope.cancel() }
        SampleSocialData.resetAccountForDemo()
        FakeAuthStore.currentUser.value = null
        Dispatchers.resetMain()
    }

    private fun <T : ViewModel> T.tracked(): T = also { models += it }

    private fun profile() = ProfileViewModel(
        SavedStateHandle(emptyMap<String, Any>()),
        FakeAuthRepository(),
        ContentTestRepository(),
        FakeSocialRepository(),
        FakePostRepository(),
        FakeLandmarkRepository()
    ).tracked()

    /** Không còn nửa cặp UTF-16 nào lẻ loi trong chuỗi. */
    private fun assertNoBrokenPair(text: String) {
        text.forEachIndexed { i, c ->
            if (Character.isHighSurrogate(c)) {
                assertTrue("Nửa đầu cặp lẻ ở vị trí $i", i + 1 < text.length && Character.isLowSurrogate(text[i + 1]))
            }
            if (Character.isLowSurrogate(c)) {
                assertTrue("Nửa sau cặp lẻ ở vị trí $i", i > 0 && Character.isHighSurrogate(text[i - 1]))
            }
        }
    }

    // ---------- LK-37: "1 năm trước" từ ngày thứ 360 ----------

    private val now = Instant.parse("2026-12-16T00:00:00Z")
    private fun daysAgo(days: Long, at: Instant = now) = formatTimeAgo(at.minus(Duration.ofDays(days)), at)

    @Test fun `LK37 tu 359 den 364 ngay van la 11 thang, du 365 ngay moi la 1 nam`() {
        assertEquals("11 tháng trước", daysAgo(359))
        assertEquals("11 tháng trước", daysAgo(360))
        assertEquals("11 tháng trước", daysAgo(364))
        assertEquals("1 năm trước", daysAgo(365))
    }

    @Test fun `LK37 bien thang va nam`() {
        assertEquals("29 ngày trước", daysAgo(29))
        assertEquals("1 tháng trước", daysAgo(30))
        assertEquals("1 tháng trước", daysAgo(45))
        assertEquals("1 năm trước", daysAgo(729))
        assertEquals("2 năm trước", daysAgo(730))
        // Không còn số tháng 12 nào xuất hiện trước khi sang năm
        (300L..364L).forEach { assertFalse(daysAgo(it).contains("năm")) }
    }

    @Test fun `LK37 nam nhuan chua du 12 thang lich thi chua la 1 nam`() {
        val afterLeapDay = Instant.parse("2028-03-01T05:00:00Z")
        assertEquals("11 tháng trước", daysAgo(365, afterLeapDay))
        assertEquals("1 năm trước", daysAgo(366, afterLeapDay))
    }

    // ---------- LK-35: thang độ mạnh với mật khẩu chưa đạt tối thiểu ----------

    @Test fun `LK35 mat khau bi tu choi thi do manh luon la Yeu`() {
        assertEquals(PasswordStrength.WEAK, AuthValidators.calculatePasswordStrength("a1!"))
        listOf("a1!", "Ab1!", "Abc12!x", "abcdefghij!", "1234567890@", "ABCDEFGHIJ").forEach { sample ->
            assertNotNull(AuthValidators.validatePassword(sample))
            assertEquals(sample, PasswordStrength.WEAK, AuthValidators.calculatePasswordStrength(sample))
        }
    }

    @Test fun `LK35 mat khau hop le giu nguyen thang cu`() {
        assertNull(AuthValidators.validatePassword("lokap123"))
        assertEquals(PasswordStrength.MEDIUM, AuthValidators.calculatePasswordStrength("lokap123"))
        assertEquals(PasswordStrength.MEDIUM, AuthValidators.calculatePasswordStrength("lokap20261"))
        assertEquals(PasswordStrength.STRONG, AuthValidators.calculatePasswordStrength("Lokap@2026x"))
    }

    @Test fun `LK35 man dang ky bao Yeu cho mat khau 3 ky tu`() = runTest(dispatcher) {
        val vm = RegisterViewModel(FakeAuthRepository()).tracked()
        vm.onAction(RegisterAction.PasswordChanged("a1!"))
        assertEquals(PasswordStrength.WEAK, vm.uiState.value.passwordStrength)
    }

    // ---------- LK-36: giới hạn 60 ký tự của tiểu sử ----------

    @Test fun `LK36 31 emoji la 31 ky tu, khong bi tu choi`() {
        val bio = smile.repeat(31)
        assertEquals(62, bio.length)
        assertEquals(31, AuthValidators.bioLength(bio))
        assertNull(AuthValidators.validateBio(bio))
        assertNull(AuthValidators.validateBio(smile.repeat(60)))
        assertEquals("Giới thiệu tối đa 60 ký tự", AuthValidators.validateBio(smile.repeat(61)))
        assertNull(AuthValidators.validateBio("a".repeat(60)))
        assertNotNull(AuthValidators.validateBio("a".repeat(61)))
    }

    @Test fun `LK36 cat ve 60 ky tu khong tach doi emoji`() {
        // take(60) ở đây sẽ để lại nửa đầu của emoji thứ 30
        val pasted = "a" + smile.repeat(60)
        val limited = AuthValidators.limitBio(pasted)
        assertEquals("a" + smile.repeat(59), limited)
        assertEquals(60, limited.codePointLength())
        assertNoBrokenPair(limited)
        // Dấu kết hợp không bị tách khỏi chữ gốc
        assertEquals("a".repeat(59), "a".repeat(59).plus("é").takeCodePoints(60))
        // Ngắn hơn giới hạn thì giữ nguyên
        assertEquals("Xin chào 👋", AuthValidators.limitBio("Xin chào 👋"))
    }

    @Test fun `LK36 sua ho so giu du 31 emoji va cat dung ranh gioi`() = runTest(dispatcher) {
        val vm = profile()
        advanceUntilIdle()
        vm.onAction(ProfileAction.OpenEditProfileSheet)

        vm.onAction(ProfileAction.ChangeEditBio(smile.repeat(31)))
        assertEquals(smile.repeat(31), vm.uiState.value.editBioInput)
        assertNull(AuthValidators.validateBio(vm.uiState.value.editBioInput))

        vm.onAction(ProfileAction.ChangeEditBio("x" + smile.repeat(70)))
        val bio = vm.uiState.value.editBioInput
        assertEquals(60, bio.codePointLength())
        assertNoBrokenPair(bio)
        assertNull(AuthValidators.validateBio(bio))
    }

    @Test fun `LK36 thiet lap ho so dem emoji theo ky tu`() = runTest(dispatcher) {
        val vm = SetupProfileViewModel(FakeAuthRepository()).tracked()
        vm.onAction(SetupProfileAction.BioChanged(smile.repeat(31)))
        assertEquals(smile.repeat(31), vm.uiState.value.bio)
        assertNull(vm.uiState.value.bioError)

        vm.onAction(SetupProfileAction.BioChanged("x" + smile.repeat(70)))
        assertEquals(60, vm.uiState.value.bio.codePointLength())
        assertNoBrokenPair(vm.uiState.value.bio)
        assertNull(vm.uiState.value.bioError)
    }

    // ---------- LK-03: đọc Điều khoản & Chính sách trước khi đồng ý ----------

    @Test fun `LK03 mo va dong dieu khoan khong doi trang thai dong y`() = runTest(dispatcher) {
        val vm = RegisterViewModel(FakeAuthRepository()).tracked()
        assertFalse(vm.uiState.value.isTermsDialogOpen)

        vm.onAction(RegisterAction.OpenTermsClicked)
        assertTrue(vm.uiState.value.isTermsDialogOpen)
        assertFalse(vm.uiState.value.acceptedTerms)

        vm.onAction(RegisterAction.DismissTerms)
        assertFalse(vm.uiState.value.isTermsDialogOpen)
        assertFalse(vm.uiState.value.acceptedTerms)

        // Ô đồng ý vẫn tự đổi trạng thái như trước
        vm.onAction(RegisterAction.AcceptedTermsChanged(true))
        assertTrue(vm.uiState.value.acceptedTerms)
        vm.onAction(RegisterAction.OpenTermsClicked)
        vm.onAction(RegisterAction.DismissTerms)
        assertTrue(vm.uiState.value.acceptedTerms)
    }
}
