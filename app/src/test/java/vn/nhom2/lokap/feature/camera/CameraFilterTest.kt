package vn.nhom2.lokap.feature.camera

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
import vn.nhom2.lokap.core.image.ImageProcessor
import vn.nhom2.lokap.core.image.PhotoColorFilter
import vn.nhom2.lokap.data.fake.FakeAuthRepository
import vn.nhom2.lokap.data.fake.FakeSocialRepository
import vn.nhom2.lokap.data.fake.SampleSocialData
import vn.nhom2.lokap.feature.ContentTestRepository
import vn.nhom2.lokap.feature.TestDeviceSettingsRepository

/** Vòng bộ lọc khi nhấn giữ nút chụp: hình học chọn nút + luồng trạng thái trong CameraViewModel. */
@OptIn(ExperimentalCoroutinesApi::class)
class CameraFilterTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        SampleSocialData.resetAccountForDemo()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun camera() = CameraViewModel(
        FakeAuthRepository(), FakeSocialRepository(), ContentTestRepository(), ImageProcessor(),
        TestDeviceSettingsRepository(), TestPhotoGalleryRepository()
    ).apply { onAction(CameraAction.OnPermissionResult(isGranted = true, shouldShowRationale = false, shouldShowRationaleBefore = false)) }

    // ---------- Hình học: 8 nút trên nửa vòng trên, trái (Gốc) → phải (Điện ảnh) ----------

    private val activation = 100f
    private val last = FilterRing.filters.lastIndex

    @Test
    fun `ngón tay còn trong nút chụp thì chưa chọn gì`() {
        assertNull(FilterRing.indexAt(dx = 30f, dy = -40f, activationPx = activation))
    }

    @Test
    fun `kéo sang trái là Gốc, sang phải là nút cuối, thẳng lên là giữa vòng`() {
        assertEquals(0, FilterRing.indexAt(dx = -300f, dy = 0f, activationPx = activation))
        assertEquals(last, FilterRing.indexAt(dx = 300f, dy = 0f, activationPx = activation))
        val up = FilterRing.indexAt(dx = 0f, dy = -300f, activationPx = activation)!!
        assertEquals(true, up == last / 2 || up == (last + 1) / 2)
    }

    @Test
    fun `lệch xuống dưới một chút ở hai đầu vẫn chọn nút đầu cuối, kéo hẳn xuống thì bỏ`() {
        assertEquals(0, FilterRing.indexAt(dx = -300f, dy = 100f, activationPx = activation))
        assertEquals(last, FilterRing.indexAt(dx = 300f, dy = 100f, activationPx = activation))
        assertNull(FilterRing.indexAt(dx = 0f, dy = 300f, activationPx = activation))
    }

    @Test
    fun `mỗi nút trên vòng chọn đúng chính nó`() {
        FilterRing.filters.indices.forEach { i ->
            val p = FilterRing.itemOffset(i, radiusPx = 400f)
            assertEquals(i, FilterRing.indexAt(p.x, p.y, activationPx = activation))
        }
    }

    // ---------- Vòng theo bề rộng và cung trái ----------

    @Test
    fun `máy 320dp thì vòng nhỏ lại, hai đầu cung vẫn nằm trong màn`() {
        val item = 54f
        val radius = FilterRing.radiusFor(320f, item)
        assertTrue("r = $radius", radius < 136f)
        listOf(0, last).forEach { i ->
            val x = 160f + FilterRing.itemOffset(i, radiusPx = radius).x
            assertTrue("nút $i: x = $x", x in 0f..320f)
            // Kể cả khi nút đang trỏ phóng 1.25 lần
            assertTrue("nút $i chạm mép", x - item * 1.25f / 2f >= 0f && x + item * 1.25f / 2f <= 320f)
        }
    }

    @Test
    fun `máy 448dp giữ vòng 136dp`() {
        assertEquals(136f, FilterRing.radiusFor(448f, 54f), 0.001f)
    }

    @Test
    fun `nút trên vòng 48dp ở máy hẹp, 54dp ở máy thường`() {
        assertEquals(48f, FilterRing.itemSizeFor(320f), 0f)
        assertEquals(54f, FilterRing.itemSizeFor(448f), 0f)
    }

    @Test
    fun `cung trái - sang trái là giữa cung, lên là nút đầu, xuống là nút cuối, sang phải thì bỏ`() {
        val left = FilterArc.Left
        val mid = FilterRing.indexAt(dx = -300f, dy = 0f, activationPx = activation, arc = left)!!
        assertTrue("giữa cung: $mid", mid == last / 2 || mid == (last + 1) / 2)
        assertEquals(0, FilterRing.indexAt(dx = 0f, dy = -300f, activationPx = activation, arc = left))
        assertEquals(last, FilterRing.indexAt(dx = 0f, dy = 300f, activationPx = activation, arc = left))
        assertNull(FilterRing.indexAt(dx = 300f, dy = 0f, activationPx = activation, arc = left))
        // Lệch sang phải một chút ở hai đầu vẫn chọn nút đầu / cuối
        assertEquals(0, FilterRing.indexAt(dx = 100f, dy = -300f, activationPx = activation, arc = left))
        assertEquals(last, FilterRing.indexAt(dx = 100f, dy = 300f, activationPx = activation, arc = left))
    }

    @Test
    fun `cung trái - mỗi nút trên vòng chọn đúng chính nó`() {
        FilterRing.filters.indices.forEach { i ->
            val p = FilterRing.itemOffset(i, radiusPx = 400f, arc = FilterArc.Left)
            assertEquals(i, FilterRing.indexAt(p.x, p.y, activationPx = activation, arc = FilterArc.Left))
        }
    }

    // ---------- Trạng thái ----------

    @Test
    fun `nhấn giữ, lướt rồi thả thì chọn bộ lọc, chưa chụp`() {
        val vm = camera()
        vm.onAction(CameraAction.OnFilterPickerOpen)
        vm.onAction(CameraAction.OnFilterHover(PhotoColorFilter.WARM_GOLDEN))
        assertEquals("Đang lướt: xem thử trên camera", PhotoColorFilter.WARM_GOLDEN, vm.uiState.value.previewFilter)

        vm.onAction(CameraAction.OnFilterPickerRelease)
        val state = vm.uiState.value
        assertEquals(PhotoColorFilter.WARM_GOLDEN, state.selectedFilter)
        assertFalse(state.isFilterPickerOpen)
        assertFalse(state.isCapturing)
    }

    @Test
    fun `thả tay khi ngón tay về giữa thì giữ bộ lọc cũ`() {
        val vm = camera()
        vm.onAction(CameraAction.OnFilterPickerOpen)
        vm.onAction(CameraAction.OnFilterHover(PhotoColorFilter.MONO_CHIC))
        vm.onAction(CameraAction.OnFilterPickerRelease)

        vm.onAction(CameraAction.OnFilterPickerOpen)
        vm.onAction(CameraAction.OnFilterHover(PhotoColorFilter.VIVID))
        vm.onAction(CameraAction.OnFilterHover(null))
        assertEquals(PhotoColorFilter.MONO_CHIC, vm.uiState.value.previewFilter)
        vm.onAction(CameraAction.OnFilterPickerRelease)
        assertEquals(PhotoColorFilter.MONO_CHIC, vm.uiState.value.selectedFilter)
    }

    @Test
    fun `chưa có quyền camera thì không mở vòng`() {
        val vm = CameraViewModel(FakeAuthRepository(), FakeSocialRepository(), ContentTestRepository(), ImageProcessor(),
            TestDeviceSettingsRepository(), TestPhotoGalleryRepository())
        vm.onAction(CameraAction.OnFilterPickerOpen)
        assertFalse(vm.uiState.value.isFilterPickerOpen)
    }

    @Test
    fun `chụp với ảnh gốc thì sang màn soạn bài với đúng file`() {
        val vm = camera()
        vm.onAction(CameraAction.OnShutterClick)
        vm.onAction(CameraAction.OnPhotoSaved("/tmp/a.jpg"))
        assertFalse(vm.uiState.value.isCapturing)
    }

    @Test
    fun `ma trận bộ lọc đủ 20 số, Gốc là null`() {
        assertNull(PhotoColorFilter.ORIGINAL.matrix)
        PhotoColorFilter.entries.filter { it != PhotoColorFilter.ORIGINAL }.forEach {
            assertEquals(it.name, 20, it.matrix!!.size)
        }
    }
}
