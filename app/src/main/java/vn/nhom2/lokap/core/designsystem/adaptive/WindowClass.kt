package vn.nhom2.lokap.core.designsystem.adaptive

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lớp bề rộng cửa sổ (Material): < 600dp, < 840dp, còn lại. */
enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

/** Lớp chiều cao cửa sổ (Material): < 480dp, < 900dp, còn lại. */
enum class HeightClass { COMPACT, MEDIUM, EXPANDED }

/** Lớp bề rộng của cửa sổ rộng [widthDp]. */
fun widthClassOf(widthDp: Float): WidthClass = when {
    widthDp < 600f -> WidthClass.COMPACT
    widthDp < 840f -> WidthClass.MEDIUM
    else -> WidthClass.EXPANDED
}

/** Lớp chiều cao của cửa sổ cao [heightDp]. */
fun heightClassOf(heightDp: Float): HeightClass = when {
    heightDp < 480f -> HeightClass.COMPACT
    heightDp < 900f -> HeightClass.MEDIUM
    else -> HeightClass.EXPANDED
}

/** Cỡ cửa sổ (dp) và các cờ bố cục tính sẵn; màn đọc qua LokapTheme.windowClass. */
@Immutable
data class WindowClass(val widthDp: Float, val heightDp: Float) {
    /** Lớp bề rộng. */
    val width: WidthClass = widthClassOf(widthDp)

    /** Lớp chiều cao. */
    val height: HeightClass = heightClassOf(heightDp)

    /** Rail thay thanh dưới: bề rộng không Compact, hoặc chiều cao Compact (điện thoại ngang). */
    val useRail: Boolean = width != WidthClass.COMPACT || height == HeightClass.COMPACT

    /** Đủ rộng cho hai cột (danh sách + chi tiết). */
    val isExpanded: Boolean = width == WidthClass.EXPANDED

    /** Màn thấp (< 480dp, thường là điện thoại ngang). */
    val isShort: Boolean = height == HeightClass.COMPACT

    /** Máy hẹp (< 360dp): bỏ chữ, dồn hàng nút. */
    val isNarrow: Boolean = widthDp < 360f
}

/** Chữ lớn khi người dùng phóng chữ hệ thống từ 1.3 lần. */
fun isLargeFontScale(scale: Float): Boolean = scale >= 1.3f

/** Cỡ chữ hệ thống hiện tại có phải chữ lớn không. */
@Composable
@ReadOnlyComposable
fun isLargeFont(): Boolean = isLargeFontScale(LocalDensity.current.fontScale)

// ---------- Lưới ảnh ----------

/** Bề rộng tối thiểu của một ô ảnh (dp). */
const val PhotoCellMinDp = 122f

/** Số cột lưới ảnh theo bề rộng thật của lưới: mỗi ô ≥ 122dp, kẹp 3–6 cột. */
fun photoGridColumns(availableWidthDp: Float): Int =
    (availableWidthDp / PhotoCellMinDp).toInt().coerceIn(3, 6)

/** Chia [availablePx] thành [columns] ô đều nhau; phần dư cộng 1px cho các ô đầu, không bao giờ âm. */
fun photoGridCellSizes(availablePx: Int, spacingPx: Int, columns: Int): List<Int> {
    val cols = columns.coerceAtLeast(1)
    val usable = (availablePx - spacingPx * (cols - 1)).coerceAtLeast(0)
    val base = usable / cols
    val extra = usable % cols
    return List(cols) { index -> if (index < extra) base + 1 else base }
}

/** GridCells cho lưới ảnh: tính theo bề rộng THẬT của lưới (đã trừ contentPadding), 3–6 cột. */
object PhotoGridCells : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> =
        photoGridCellSizes(availableSize, spacing, photoGridColumns(availableSize.toDp().value))
}

// ---------- Bề rộng tối đa ----------

/** Bề rộng tối đa của biểu mẫu (đăng nhập, cài đặt…). */
val FormMaxWidth = 480.dp

/** Bề rộng tối đa của thẻ, ảnh lớn. */
val CardMaxWidth = 560.dp

/** Bề rộng tối đa của danh sách một cột. */
val ListMaxWidth = 640.dp

/** Bề rộng cột danh sách khi chia hai cột (Hộp thư). */
val ListPaneWidth = 360.dp

/** Bề rộng khung chi tiết bên phải (Album cạnh Bản đồ). */
val DetailPaneWidth = 400.dp

/** Chiếm hết bề ngang nhưng không quá [max], căn giữa. */
fun Modifier.centeredMaxWidth(max: Dp): Modifier =
    this.fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = max)
        .fillMaxWidth()

// ---------- CompositionLocal ----------

/** Lớp cỡ cửa sổ hiện tại; LokapTheme cấp, màn đọc qua LokapTheme.windowClass. */
val LocalWindowClass = staticCompositionLocalOf { WindowClass(411f, 891f) }

/** Chỗ màn tab chừa cho thanh dưới, không gồm thanh hệ thống; 68dp khi có thanh dưới, 0 khi có rail. */
val LocalTabBarSpace = compositionLocalOf { 0.dp }

/** Đo cỡ cửa sổ thật (dp); chưa có số đo thì lấy cỡ màn trong Configuration. */
@Composable
fun rememberWindowClass(): WindowClass {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val fallbackWidth = configuration.screenWidthDp
    val fallbackHeight = configuration.screenHeightDp
    return remember(size, density, fallbackWidth, fallbackHeight) {
        if (size.width == 0 || size.height == 0) {
            WindowClass(fallbackWidth.toFloat(), fallbackHeight.toFloat())
        } else {
            with(density) { WindowClass(size.width.toDp().value, size.height.toDp().value) }
        }
    }
}

/** Cấp [LocalWindowClass] cho [content]; trong @Preview đo theo khung preview. */
@Composable
fun ProvideWindowClass(content: @Composable () -> Unit) {
    if (LocalInspectionMode.current) {
        // Layoutlib không chắc đặt containerSize theo widthDp/device nên đo thẳng khung preview
        val configuration = LocalConfiguration.current
        BoxWithConstraints {
            val w = if (constraints.hasBoundedWidth) maxWidth.value else configuration.screenWidthDp.toFloat()
            val h = if (constraints.hasBoundedHeight) maxHeight.value else configuration.screenHeightDp.toFloat()
            CompositionLocalProvider(LocalWindowClass provides WindowClass(w, h), content = content)
        }
    } else {
        CompositionLocalProvider(LocalWindowClass provides rememberWindowClass(), content = content)
    }
}
