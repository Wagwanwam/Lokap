package vn.nhom2.lokap.core.navigation

import kotlinx.serialization.Serializable

// Route của 3 tính năng cộng tác (Chuyến đi, Studio, TwinShot). Từ Bước 0 (14/12/2026) file này
// thuộc ChatGPT (Codex): thêm/sửa route ở đây, không sửa Route.kt. Cùng package nên vẫn là lớp con
// của sealed interface Route.

@Serializable
data object StudioHomeRoute : Route

@Serializable
data class StudioBookRoute(val bookId: String) : Route

@Serializable
data object TripsRoute : Route

@Serializable
data class TripRoute(val tripId: String) : Route

/** Mở từ link mời; [token] là mã mời, không phải id chuyến đi. */
@Serializable
data class TripJoinRoute(val token: String) : Route

/** Ảnh vừa chụp ở màn soạn, đưa vào một chuyến đi thay vì đăng bài. */
@Serializable
data class TripAddPhotoRoute(val imagePath: String) : Route

@Serializable
data object TwinShotRoute : Route

@Serializable
data class TwinShotSessionRoute(val sessionId: String) : Route
