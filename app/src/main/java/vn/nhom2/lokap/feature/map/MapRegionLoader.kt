package vn.nhom2.lokap.feature.map

import kotlin.math.cos
import vn.nhom2.lokap.domain.model.Province

/** Số bài public tối đa tải cho một tỉnh khi phóng vào tỉnh đó trên bản đồ (mục 2). */
const val MAP_REGION_LIMIT = 200L

/** Từ mức zoom này bản đồ mới tải bài theo tỉnh; xa hơn là cả nước, không tải thêm. */
const val MAP_REGION_MIN_ZOOM = 8f

/** Camera đứng yên chừng này mới tải: lướt qua nhiều tỉnh không tốn lượt đọc Firestore. */
const val MAP_REGION_DEBOUNCE_MS = 600L

/**
 * Mã tỉnh có tâm gần tâm camera nhất khi đã phóng đủ gần ([MAP_REGION_MIN_ZOOM]); xa hơn trả null.
 * Khoảng cách xấp xỉ phẳng, kinh độ nhân cos(vĩ độ) — đủ để chọn tỉnh gần nhất.
 */
fun provinceInView(camera: MapCameraState, provinces: List<Province>): String? {
    if (camera.zoom < MAP_REGION_MIN_ZOOM) return null
    val lngScale = cos(Math.toRadians(camera.centerLat))
    return provinces.minByOrNull { province ->
        val dLat = province.lat - camera.centerLat
        val dLng = (province.lng - camera.centerLng) * lngScale
        dLat * dLat + dLng * dLng
    }?.code
}
