package vn.nhom2.lokap.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Màu icon thanh trạng thái theo nền thật nằm dưới nó. Mặc định MainActivity đặt theo giao diện (sáng → icon tối).
 * Màn có nền tối cố định dưới thanh trạng thái (Bản đồ dùng style tối ở cả giao diện sáng) gọi
 * [DarkContentUnderStatusBar] khi đang hiện: icon chuyển sang sáng; rời màn hoặc đổi giao diện thì MainActivity
 * tự tính lại, không phải nhớ và trả giá trị cũ bằng tay (LK-06).
 */
@Stable
class StatusBarIconsState {
    private var darkContentRequests by mutableIntStateOf(0)

    /** Có màn đang báo nền tối dưới thanh trạng thái. */
    val hasDarkContentUnder: Boolean get() = darkContentRequests > 0

    internal fun acquire() {
        darkContentRequests++
    }

    internal fun release() {
        darkContentRequests = (darkContentRequests - 1).coerceAtLeast(0)
    }
}

/** Do MainActivity cung cấp; null ở Preview / test giao diện thì [DarkContentUnderStatusBar] không làm gì. */
val LocalStatusBarIcons = staticCompositionLocalOf<StatusBarIconsState?> { null }

/** Gọi trong màn có nền tối dưới thanh trạng thái; [enabled] = false khi nền đó đang không hiện (đang tải, lỗi…). */
@Composable
fun DarkContentUnderStatusBar(enabled: Boolean = true) {
    val state = LocalStatusBarIcons.current ?: return
    DisposableEffect(state, enabled) {
        if (enabled) state.acquire()
        onDispose { if (enabled) state.release() }
    }
}
