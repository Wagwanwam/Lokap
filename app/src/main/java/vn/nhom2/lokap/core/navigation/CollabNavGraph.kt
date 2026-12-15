package vn.nhom2.lokap.core.navigation

import androidx.navigation.NavController
import androidx.navigation.toRoute
import vn.nhom2.lokap.feature.trip.TripDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

// Từ Bước 0 (14/12/2026) file này thuộc ChatGPT (Codex): thay PlaceholderScreen bằng màn thật của
// feature/trip, feature/studio, feature/twinshot. AppNavHost chỉ gọi collabGraph() và collabPushTarget().

fun NavGraphBuilder.collabGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    composable<StudioHomeRoute> { PlaceholderScreen(title = "Studio", onBack = back) }
    composable<StudioBookRoute> { PlaceholderScreen(title = "Sách ảnh", onBack = back) }
    val open: (String) -> Unit = { navController.navigateSingleTop(TripRoute(it)) }
    val join: (String) -> Unit = { navController.navigateSingleTop(TripJoinRoute(it)) }
    composable<TripsRoute> { TripDestination(back,open,join) }
    composable<TripRoute> { TripDestination(back,open,join,id=it.toRoute<TripRoute>().tripId) }
    // Vào thẳng xong thì thay màn lời mời bằng album: Quay lại không về lời mời đã dùng.
    val entered: (String) -> Unit = { id ->
        navController.navigate(TripRoute(id)) {
            popUpTo<TripJoinRoute> { inclusive = true }
            launchSingleTop = true
        }
    }
    composable<TripJoinRoute> { TripDestination(back,entered,join,token=it.toRoute<TripJoinRoute>().token) }
    composable<TripAddPhotoRoute> { TripDestination(back,open,join,image=it.toRoute<TripAddPhotoRoute>().imagePath) }
    composable<TwinShotRoute> { PlaceholderScreen(title = "TwinShot", onBack = back) }
    composable<TwinShotSessionRoute> { PlaceholderScreen(title = "Buổi hẹn", onBack = back) }
}

/**
 * Chạm thông báo đẩy của tính năng cộng tác thì mở màn nào. [type] là tên NotificationType,
 * [payload] là dữ liệu của thông báo. Trả null nghĩa là không phải thông báo cộng tác:
 * AppNavHost mở bài viết hoặc màn Thông báo như cũ.
 */
fun collabPushTarget(type: String, payload: Map<String, String>): Route? = null
