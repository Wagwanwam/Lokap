package vn.nhom2.lokap.feature.map

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/**
 * Khung lat/lng cần thấy trọn sau khi chạm một cụm (LK-07), và khoảng zoom được phép: dưới [minZoom] thì cụm gom
 * lại thành một bong bóng, trên [maxZoom] là mức phóng cũ (không phóng sâu hơn trước).
 */
data class MapCameraFit(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double,
    val minZoom: Float,
    val maxZoom: Float
)

/** Khung bao các điểm sẽ hiện sau khi phóng vào cụm; không có điểm hợp lệ thì null (chỉ bay tới tâm cụm như cũ). */
internal fun clusterCameraFit(points: List<Pair<Double, Double>>, minZoom: Float, maxZoom: Float): MapCameraFit? {
    val valid = points.filter { (lat, lng) -> lat.isFinite() && lng.isFinite() }
    if (valid.isEmpty()) return null
    return MapCameraFit(
        south = valid.minOf { it.first },
        west = valid.minOf { it.second },
        north = valid.maxOf { it.first },
        east = valid.maxOf { it.second },
        minZoom = minOf(minZoom, maxZoom),
        maxZoom = maxZoom
    )
}

/** Mức zoom mới và tâm camera, tâm đo bằng toạ độ màn hình ở mức zoom hiện tại. */
internal data class MapFitTarget(val zoom: Float, val centerX: Float, val centerY: Float)

/**
 * Chọn zoom và tâm camera để khung bong bóng ([boundsLeft]..[boundsBottom], pixel màn hình ở [currentZoom]) nằm
 * trọn trong [frameLeft]..[frameBottom]: phần không bị header, thanh tab, cụm nút nổi che, đã trừ nửa cỡ bong bóng
 * để nhãn không sát mép. Cả VietMap lẫn bản đồ vẽ tay: tăng 1 mức zoom thì mọi khoảng cách trên màn gấp đôi.
 * Camera vẽ tâm của nó tại ([contentCenterX], [contentCenterY]), tức giữa phần còn lại sau padding của bản đồ.
 * Không đủ chỗ ngay cả ở [minZoom] thì giữ [minZoom] và đặt giữa khung bong bóng vào giữa [frame].
 */
internal fun fitBoundsOnScreen(
    boundsLeft: Float,
    boundsTop: Float,
    boundsRight: Float,
    boundsBottom: Float,
    currentZoom: Float,
    frameLeft: Float,
    frameTop: Float,
    frameRight: Float,
    frameBottom: Float,
    contentCenterX: Float,
    contentCenterY: Float,
    minZoom: Float,
    maxZoom: Float
): MapFitTarget {
    val frameWidth = (frameRight - frameLeft).coerceAtLeast(1f)
    val frameHeight = (frameBottom - frameTop).coerceAtLeast(1f)
    val spanX = abs(boundsRight - boundsLeft)
    val spanY = abs(boundsBottom - boundsTop)
    val ratio = minOf(
        if (spanX > 0.5f) frameWidth / spanX else Float.POSITIVE_INFINITY,
        if (spanY > 0.5f) frameHeight / spanY else Float.POSITIVE_INFINITY
    )
    val low = minOf(minZoom, maxZoom)
    val zoom = (if (ratio.isInfinite()) maxZoom else currentZoom + log2(ratio)).coerceIn(low, maxZoom)
    val scale = 2f.pow(zoom - currentZoom)
    // Ở zoom mới, điểm p (đo ở zoom hiện tại) hiện tại contentCenter + (p - tâm) * scale.
    // Giữa khung bong bóng phải rơi vào giữa frame → tâm = giữa bong bóng - (giữa frame - contentCenter) / scale.
    val boundsMidX = (boundsLeft + boundsRight) / 2f
    val boundsMidY = (boundsTop + boundsBottom) / 2f
    val frameMidX = (frameLeft + frameRight) / 2f
    val frameMidY = (frameTop + frameBottom) / 2f
    return MapFitTarget(
        zoom = zoom,
        centerX = boundsMidX - (frameMidX - contentCenterX) / scale,
        centerY = boundsMidY - (frameMidY - contentCenterY) / scale
    )
}
