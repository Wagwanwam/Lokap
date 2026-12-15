package vn.nhom2.lokap.core.navigation

import androidx.navigation.NavController
import androidx.navigation.toRoute
import vn.nhom2.lokap.feature.studio.BookDestination
import vn.nhom2.lokap.feature.studio.StudioDestination
import vn.nhom2.lokap.feature.trip.TripDestination
import vn.nhom2.lokap.domain.twinshot.TwinNoticeIds
import vn.nhom2.lokap.domain.twinshot.TwinNoticeTarget
import vn.nhom2.lokap.feature.twinshot.TWIN_RETRY_SESSION
import vn.nhom2.lokap.feature.twinshot.TwinShotDestination
import vn.nhom2.lokap.feature.twinshot.session.TwinShotSessionDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

// Từ Bước 0 (14/12/2026) file này thuộc ChatGPT (Codex): thay PlaceholderScreen bằng màn thật của
// feature/trip, feature/studio, feature/twinshot. AppNavHost chỉ gọi collabGraph() và collabPushTarget().

fun NavGraphBuilder.collabGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStack() }
    val book: (String, String?) -> Unit = { id, trip -> navController.navigateSingleTop(StudioBookRoute(id, trip)) }
    composable<StudioHomeRoute> { StudioDestination(null, back, { book(it, null) }) }
    composable<StudioTripRoute> {
        val trip = it.toRoute<StudioTripRoute>().tripId
        StudioDestination(trip, back, { id -> book(id, trip) })
    }
    composable<StudioBookRoute> {
        val route = it.toRoute<StudioBookRoute>()
        BookDestination(route.bookId, route.tripId, back)
    }
    val studio: (String) -> Unit = { navController.navigateSingleTop(StudioTripRoute(it)) }
    val open: (String) -> Unit = { navController.navigateSingleTop(TripRoute(it)) }
    val join: (String) -> Unit = { navController.navigateSingleTop(TripJoinRoute(it)) }
    composable<TripsRoute> { TripDestination(back,open,join,scanBook={ trip, id -> book(id,trip) }) }
    composable<TripRoute> { TripDestination(back,open,join,id=it.toRoute<TripRoute>().tripId,studio=studio) }
    // Vào xong thì mở thẳng album, Back không quay lại màn lời mời đã dùng.
    val entered: (String) -> Unit = { id ->
        navController.navigate(TripRoute(id)) {
            popUpTo<TripJoinRoute> { inclusive = true }
            launchSingleTop = true
        }
    }
    composable<TripJoinRoute> { TripDestination(back,entered,join,token=it.toRoute<TripJoinRoute>().token) }
    composable<TripAddPhotoRoute> { TripDestination(back,open,join,image=it.toRoute<TripAddPhotoRoute>().imagePath) }
    composable<TwinShotRoute> { entry ->
        TwinShotDestination(back, { navController.navigateSingleTop(TwinShotSessionRoute(it)) },
            { navController.navigateSingleTop(StudioHomeRoute) }, results = entry.savedStateHandle)
    }
    composable<TwinShotSessionRoute> { entry ->
        val sid = entry.toRoute<TwinShotSessionRoute>().sessionId
        TwinShotSessionDestination(back, onRetry = {
            // Phòng có thể mở thẳng từ thông báo, không có màn TwinShot ở ngay phía dưới.
            navController.navigate(TwinShotRoute) {
                popUpTo<TwinShotSessionRoute> { inclusive = true }
                launchSingleTop = true
            }
            navController.currentBackStackEntry?.savedStateHandle?.set(TWIN_RETRY_SESSION, sid)
        })
    }
}

/**
 * Chạm thông báo đẩy của tính năng cộng tác thì mở màn nào. [type] là tên NotificationType,
 * [payload] là dữ liệu của thông báo. Trả null nghĩa là không phải thông báo cộng tác:
 * AppNavHost mở bài viết hoặc màn Thông báo như cũ.
 */
fun collabPushTarget(type: String, payload: Map<String, String>): Route? = when (type) {
    // Id thông báo TwinShot có dạng cố định (D3, D26): twin_ready_/twin_remind_<sessionId> mở thẳng phòng chụp, còn lại mở TwinShot.
    "TWINSHOT_INVITE", "TWINSHOT_SCHEDULE", "TWINSHOT_READY" ->
        (TwinNoticeIds.target(payload["notificationId"].orEmpty()) as? TwinNoticeTarget.Session)
            ?.let { TwinShotSessionRoute(it.sessionId) } ?: TwinShotRoute
    else -> null
}
