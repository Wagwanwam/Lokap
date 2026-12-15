package vn.nhom2.lokap.core.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import vn.nhom2.lokap.feature.city.ContributeRoute
import vn.nhom2.lokap.feature.city.GhostPlacesRoute
import vn.nhom2.lokap.feature.city.PlaceProfileRoute
import vn.nhom2.lokap.feature.city.HistoryDetailRoute
import vn.nhom2.lokap.feature.city.MyHistoryRoute
import vn.nhom2.lokap.feature.city.ReviewRoute
import vn.nhom2.lokap.feature.city.TimeMapRoute

// Đồ thị điều hướng Đợt 4 · Thành phố đổi thay (bạn A giữ file này). AppNavHost chỉ gọi cityGraph().

fun NavGraphBuilder.cityGraph(navController: NavController) {
    val back: () -> Unit = { navController.popBackStackSafely() }
    val open: (String, String) -> Unit = { landmarkId, historyId -> navController.navigateSingleTop(CityHistoryRoute(landmarkId, historyId)) }

    composable<CityTimeMapRoute> { entry ->
        val route = entry.toRoute<CityTimeMapRoute>()
        TimeMapRoute(
            onBack = back,
            onContribute = { navController.navigateSingleTop(CityContributeRoute(route.landmarkId, route.landmarkName)) },
            onOpenItem = { open(it.landmarkId, it.id) },
            onMine = { navController.navigateSingleTop(CityMineRoute) },
            onReview = { navController.navigateSingleTop(CityReviewRoute) },
            onEditPlace = { navController.navigateSingleTop(CityPlaceProfileRoute(route.landmarkId, route.landmarkName)) }
        )
    }
    composable<CityContributeRoute> {
        ContributeRoute(
            onClose = back,
            // Gửi xong mở "Tư liệu của tôi" để thấy trạng thái Chờ duyệt
            onSubmitted = {
                navController.popBackStackSafely()
                navController.navigateSingleTop(CityMineRoute)
            }
        )
    }
    composable<CityHistoryRoute> {
        HistoryDetailRoute(
            onBack = back,
            onResubmit = { item ->
                navController.navigateSingleTop(CityContributeRoute(item.landmarkId, "", historyId = item.id))
            }
        )
    }
    composable<CityMineRoute> {
        MyHistoryRoute(
            onBack = back,
            onOpenDraft = { navController.navigateSingleTop(CityContributeRoute(it.landmarkId, it.landmarkName, draftId = it.id)) },
            onOpenItem = { open(it.landmarkId, it.id) },
            onReview = { navController.navigateSingleTop(CityReviewRoute) }
        )
    }
    composable<CityReviewRoute> { ReviewRoute(onBack = back, onOpenItem = open) }
    composable<CityGhostRoute> {
        GhostPlacesRoute(onBack = back, onOpen = { navController.navigateSingleTop(Route.Landmark(id = it)) })
    }
    composable<CityPlaceProfileRoute> { PlaceProfileRoute(onBack = back) }
}
