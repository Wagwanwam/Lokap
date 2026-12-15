package vn.nhom2.lokap.core.navigation

import kotlinx.serialization.Serializable

// Route của Đợt 4 · Thành phố đổi thay (bạn A giữ file này). Cùng package nên là lớp con của Route.

/** Thanh năm, so sánh hai năm và chuỗi thay đổi của một địa danh. */
@Serializable
data class CityTimeMapRoute(val landmarkId: String, val landmarkName: String) : Route

/** Góp tư liệu 3 bước. [draftId] mở lại nháp; [historyId] bổ sung tư liệu đang "Cần bổ sung". */
@Serializable
data class CityContributeRoute(
    val landmarkId: String,
    val landmarkName: String,
    val draftId: String? = null,
    val historyId: String? = null
) : Route

@Serializable
data class CityHistoryRoute(val landmarkId: String, val historyId: String) : Route

@Serializable
data object CityMineRoute : Route

@Serializable
data object CityReviewRoute : Route

/** "Nơi cũ": địa danh đã đóng cửa hoặc từng có tên khác (Đợt 4b). */
@Serializable
data object CityGhostRoute : Route

/** Người duyệt sửa hồ sơ nơi. */
@Serializable
data class CityPlaceProfileRoute(val landmarkId: String, val landmarkName: String) : Route

/** Đợt 4c: "Chụp tiếp góc này" của một tư liệu đã duyệt (Tự chụp / Nhờ bạn, hoặc chỉ nguồn). */
@Serializable
data class CityReshootStartRoute(val landmarkId: String, val historyId: String) : Route

/** Camera có ảnh cũ mờ phía trên. [requestId] khác null: trả lời lời nhờ, chỉ gửi cho người kia. */
@Serializable
data class CityReshootCameraRoute(val landmarkId: String, val historyId: String, val requestId: String? = null) : Route

/** Lời nhờ chụp tiếp gửi và nhận (từ Hộp thư). */
@Serializable
data object CityReshootInboxRoute : Route

@Serializable
data class CityReshootRoute(val requestId: String) : Route
