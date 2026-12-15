package vn.nhom2.lokap.domain.model

import java.time.Instant

/**
 * Bài mức Tỉnh không có vị trí cụ thể: bong bóng "Khắp <tỉnh>" đặt ở tâm tỉnh chỉ hiện khi zoom dưới mức này.
 * Zoom gần hơn (nhìn đường phố) thì ẩn, để không bị hiểu nhầm là ảnh chụp đúng ở tâm tỉnh (Đà Nẵng: gần sân bay).
 */
const val PROVINCE_WIDE_MAX_ZOOM = 11f

/** Dùng toạ độ hiển thị đã làm mờ của bài đăng; không suy ra dữ liệu từ danh mục mẫu. */
/**
 * Gom bài thành bong bóng theo mức zoom. Vị trí bong bóng (mục 30): tỉnh và "Khắp tỉnh" đặt ở tâm tỉnh
 * ([provinceCenter], null thì lấy trung bình); phường đặt ở trung bình toạ độ hiển thị của nhóm
 * (chưa có danh mục tâm phường); địa điểm giữ đúng toạ độ công khai của địa điểm.
 */
fun mapBubblesFromPosts(
    posts: List<Post>,
    zoom: Float,
    friendIds: Set<String>,
    provinceCenter: (String) -> Pair<Double, Double>? = { null }
): List<MapBubble> {
    val now = Instant.now()
    val groups = posts.groupBy { post ->
        val location = post.location
        when {
            zoom < 8f -> location.provinceCode?.let { MapBubbleType.PROVINCE to it }
            location.level == LocationLevel.PROVINCE ->
                location.provinceCode?.takeIf { zoom < PROVINCE_WIDE_MAX_ZOOM }?.let { MapBubbleType.PROVINCE_WIDE to it }
            zoom < 13f -> location.wardCode?.let { MapBubbleType.WARD to it }
            // Cùng địa điểm (cùng tên + cùng toạ độ công khai) gom một bong bóng, đếm đủ số ảnh
            location.level == LocationLevel.PLACE -> MapBubbleType.PLACE to placeKey(post)
            else -> null
        }
    }
    return groups.mapNotNull { (key, group) ->
        val (type, code) = key ?: return@mapNotNull null
        val cover = pickCover(group, now) ?: return@mapNotNull null
        val placed = group.filter { it.location.lat?.isFinite() == true && it.location.lng?.isFinite() == true }
        val location = placed.firstOrNull()?.location ?: return@mapNotNull null
        val (lat, lng) = when (type) {
            MapBubbleType.PROVINCE, MapBubbleType.PROVINCE_WIDE -> provinceCenter(code) ?: centroid(placed)
            MapBubbleType.WARD -> centroid(placed)
            else -> location.lat!! to location.lng!!
        }
        val label = when (type) {
            MapBubbleType.PROVINCE -> location.provinceName
            MapBubbleType.PROVINCE_WIDE -> location.provinceName?.let { "Khắp $it" }
            MapBubbleType.WARD -> location.wardName
            MapBubbleType.PLACE -> location.placeName
            MapBubbleType.LANDMARK -> null
        } ?: return@mapNotNull null
        MapBubble(
            // Bong bóng địa điểm: code = ảnh bìa để bấm vào mở đúng ảnh đó
            id = "${type.name}_$code", type = type, code = if (type == MapBubbleType.PLACE) cover.id else code, label = label,
            lat = lat, lng = lng, postCount = group.size,
            coverImageUrl = cover.imageUrl, hasFriendPosts = group.any { it.author.id in friendIds }
        )
    }
}

/** Trung bình toạ độ hiển thị (đã làm mờ) của các bài có toạ độ. */
private fun centroid(placed: List<Post>): Pair<Double, Double> =
    placed.sumOf { it.location.lat!! } / placed.size to placed.sumOf { it.location.lng!! } / placed.size

private fun placeKey(post: Post): String {
    val location = post.location
    return "${location.placeName.orEmpty().lowercase()}@${location.lat}:${location.lng}"
}

/** Địa danh suy ra từ bài đã tải (khi chưa có danh mục, hoặc ở bản đồ Hồ sơ). Ảnh bìa: nhiều cảm xúc nhất. */
fun landmarksFromPosts(posts: List<Post>, now: Instant = Instant.now()): List<Landmark> = posts
    .filter { it.location.level == LocationLevel.PLACE && it.sendState == PostSendState.SENT }
    .mapNotNull { post -> post.location.landmarkId?.let { it to post } }
    .groupBy({ it.first }, { it.second })
    .mapNotNull { (id, group) ->
        val cover = pickCover(group, now) ?: return@mapNotNull null
        val location = cover.location
        val name = location.placeName ?: return@mapNotNull null
        val province = location.provinceCode ?: return@mapNotNull null
        val lat = location.lat?.takeIf { it.isFinite() } ?: return@mapNotNull null
        val lng = location.lng?.takeIf { it.isFinite() } ?: return@mapNotNull null
        Landmark(
            id = id, name = name, provinceCode = province, wardCode = location.wardCode,
            lat = lat, lng = lng, coverUrl = cover.imageUrl,
            coverAttribution = cover.author.displayName, postCount = group.size,
            provinceName = location.provinceName.orEmpty(), wardName = location.wardName,
            coverPostId = cover.id, coverReactionCount = cover.reactionTotal
        )
    }
