package vn.nhom2.lokap.domain.model

/**
 * Bài mức Tỉnh không có vị trí cụ thể: bong bóng "Khắp <tỉnh>" đặt ở tâm tỉnh chỉ hiện khi zoom dưới mức này.
 * Zoom gần hơn (nhìn đường phố) thì ẩn, để không bị hiểu nhầm là ảnh chụp đúng ở tâm tỉnh (Đà Nẵng: gần sân bay).
 */
const val PROVINCE_WIDE_MAX_ZOOM = 11f

/** Dùng toạ độ hiển thị đã làm mờ của bài đăng; không suy ra dữ liệu từ danh mục mẫu. */
fun mapBubblesFromPosts(posts: List<Post>, zoom: Float, friendIds: Set<String>): List<MapBubble> {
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
        val cover = group.maxByOrNull { it.takenAt } ?: return@mapNotNull null
        val location = group.firstOrNull {
            it.location.lat?.isFinite() == true && it.location.lng?.isFinite() == true
        }?.location ?: return@mapNotNull null
        val label = when (type) {
            MapBubbleType.PROVINCE -> location.provinceName
            MapBubbleType.PROVINCE_WIDE -> location.provinceName?.let { "Khắp $it" }
            MapBubbleType.WARD -> location.wardName
            MapBubbleType.PLACE -> location.placeName
            MapBubbleType.LANDMARK -> null
        } ?: return@mapNotNull null
        MapBubble(
            // Bong bóng địa điểm: code = ảnh mới nhất để bấm vào mở đúng ảnh đó
            id = "${type.name}_$code", type = type, code = if (type == MapBubbleType.PLACE) cover.id else code, label = label,
            lat = location.lat!!, lng = location.lng!!, postCount = group.size,
            coverImageUrl = cover.imageUrl, hasFriendPosts = group.any { it.author.id in friendIds }
        )
    }
}

private fun placeKey(post: Post): String {
    val location = post.location
    return "${location.placeName.orEmpty().lowercase()}@${location.lat}:${location.lng}"
}
