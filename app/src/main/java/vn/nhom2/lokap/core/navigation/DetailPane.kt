package vn.nhom2.lokap.core.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import androidx.navigation.NavHostController

/**
 * Mở [route] trong khung chi tiết lồng (NavHost bắt đầu ở [Route.PaneEmpty]).
 * Đổi lựa chọn thì pop entry cũ, ViewModel và listener Firestore cũ bị huỷ.
 * Mở lại đúng mục đang mở cũng dựng lại màn: nơi gọi tự bỏ qua khi khoá trùng lựa chọn hiện tại.
 */
fun NavController.openInPane(route: Route) {
    navigate(route) {
        popUpTo<Route.PaneEmpty>()
        launchSingleTop = true
    }
}

/**
 * Trao màn đang mở ở khung chi tiết ra NavController ngoài khi rời Expanded (gập máy, thu cửa sổ).
 * - [selectedKey] luôn đọc từ back stack lồng (một nguồn sự thật), null khi khung đang rỗng.
 * - mirror chỉ để trao màn ra NavController ngoài khi rời Expanded: [onHandOff] nhận khoá và tự mở màn toàn màn.
 * - handedOff để khi quay lại Expanded thì dọn khung về PaneEmpty, không mở lại màn đã trao.
 * - Activity dựng lại ở lớp khác thì graph lồng chưa đặt, entry cũ chỉ được dọn khi quay lại Expanded.
 * - Đúng cả khi Activity dựng lại (state lưu bằng rememberSaveable) lẫn khi chỉ recompose.
 * Gọi cùng nhánh với NavHost lồng của [paneNav] để graph đã được đặt khi dọn khung.
 */
@Composable
fun PaneHandoffEffect(
    expanded: Boolean,
    paneNav: NavHostController,
    selectedKey: String?,
    onHandOff: (String) -> Unit
) {
    var mirror by rememberSaveable { mutableStateOf<String?>(null) }
    var handedOff by rememberSaveable { mutableStateOf(false) }
    if (expanded) {
        LaunchedEffect(selectedKey) { mirror = selectedKey }
        LaunchedEffect(Unit) {
            if (handedOff) {
                // NavHost lồng chưa dựng (chưa có graph) thì back stack rỗng, không có gì để dọn
                if (paneNav.currentBackStackEntry != null) {
                    paneNav.popBackStack<Route.PaneEmpty>(inclusive = false)
                }
                handedOff = false
            }
        }
    } else {
        LaunchedEffect(Unit) {
            mirror?.let { key ->
                mirror = null
                handedOff = true
                // Dọn khung ngay (chỉ khi chưa dựng lại Activity): lúc quay lại Expanded không nháy màn cũ
                if (paneNav.currentBackStackEntry != null) {
                    paneNav.popBackStack<Route.PaneEmpty>(inclusive = false)
                }
                onHandOff(key)
            }
        }
    }
}
