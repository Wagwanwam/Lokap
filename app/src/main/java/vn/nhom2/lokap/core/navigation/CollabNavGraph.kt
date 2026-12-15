package vn.nhom2.lokap.core.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

// Từ Bước 0 (14/12/2026) file này thuộc ChatGPT (Codex): thay PlaceholderScreen bằng màn thật của
// feature/trip, feature/studio, feature/twinshot. AppNavHost chỉ gọi collabGraph() và collabPushTarget().

fun NavGraphBuilder.collabGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    composable<StudioHomeRoute> { PlaceholderScreen(title = "Studio", onBack = back) }
    composable<StudioBookRoute> { PlaceholderScreen(title = "Sách ảnh", onBack = back) }
    composable<TripsRoute> { PlaceholderScreen(title = "Chuyến đi", onBack = back) }
    composable<TripRoute> { PlaceholderScreen(title = "Chuyến đi", onBack = back) }
    composable<TripJoinRoute> { PlaceholderScreen(title = "Tham gia chuyến đi", onBack = back) }
    composable<TripAddPhotoRoute> { PlaceholderScreen(title = "Thêm vào chuyến đi", onBack = back) }
    composable<TwinShotRoute> { PlaceholderScreen(title = "TwinShot", onBack = back) }
    composable<TwinShotSessionRoute> { PlaceholderScreen(title = "Buổi hẹn", onBack = back) }
}

/**
 * Chạm thông báo đẩy của tính năng cộng tác thì mở màn nào. [type] là tên NotificationType,
 * [payload] là dữ liệu của thông báo. Trả null nghĩa là không phải thông báo cộng tác:
 * AppNavHost mở bài viết hoặc màn Thông báo như cũ.
 */
fun collabPushTarget(type: String, payload: Map<String, String>): Route? = null
