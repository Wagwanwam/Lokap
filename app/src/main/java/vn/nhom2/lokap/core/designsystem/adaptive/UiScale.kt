package vn.nhom2.lokap.core.designsystem.adaptive

import kotlin.math.roundToInt

/*
 * Co giãn theo tỉ lệ (15/12): điện thoại rộng hơn máy chuẩn thì phóng cả giao diện để giữ tỉ lệ như trên máy chuẩn.
 * MainActivity đổi densityDpi trong attachBaseContext, nên Compose, Dialog, Popup, bản đồ và CameraX
 * cùng dùng một mật độ; WindowClass đo lại theo dp đã phóng.
 */

/** Bề rộng máy chuẩn (dp): Honor AMM-AN00 của nhóm, 1200 px ở 520 dpi ≈ 369dp. */
const val UiDesignWidthDp = 370

/** Phóng tối đa: máy 444dp trở lên vẫn rộng hơn máy chuẩn một chút thay vì chữ quá to. */
const val UiMaxScale = 1.2f

/** Cạnh ngắn từ 600dp là máy tính bảng / màn gập mở: giữ bố cục thích ứng, không phóng. */
private const val TabletSmallestWidthDp = 600

/** Hệ số phóng theo cạnh ngắn [smallestWidthDp]: 1 khi hẹp hơn máy chuẩn, máy tính bảng hoặc chưa rõ; tối đa [UiMaxScale]. */
fun uiScaleFactor(smallestWidthDp: Int): Float =
    if (smallestWidthDp <= 0 || smallestWidthDp >= TabletSmallestWidthDp) {
        1f
    } else {
        (smallestWidthDp / UiDesignWidthDp.toFloat()).coerceIn(1f, UiMaxScale)
    }

/** Mật độ mới và cỡ màn (dp) tính lại theo mật độ đó. */
data class ScaledScreen(
    val densityDpi: Int,
    val widthDp: Int,
    val heightDp: Int,
    val smallestWidthDp: Int
)

/** Cấu hình màn sau khi phóng; null khi không cần phóng hoặc cấu hình chưa xác định (giá trị 0). */
fun scaledScreen(densityDpi: Int, widthDp: Int, heightDp: Int, smallestWidthDp: Int): ScaledScreen? {
    if (densityDpi <= 0 || widthDp <= 0 || heightDp <= 0 || smallestWidthDp <= 0) return null
    val scaledDpi = (densityDpi * uiScaleFactor(smallestWidthDp)).roundToInt()
    if (scaledDpi <= densityDpi) return null
    // Giữ nguyên số điểm ảnh thật: dp mới = dp cũ × mật độ cũ / mật độ mới
    val ratio = densityDpi.toFloat() / scaledDpi
    return ScaledScreen(
        densityDpi = scaledDpi,
        widthDp = (widthDp * ratio).toInt(),
        heightDp = (heightDp * ratio).toInt(),
        smallestWidthDp = (smallestWidthDp * ratio).toInt()
    )
}
