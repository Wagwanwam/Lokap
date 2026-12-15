package vn.nhom2.lokap.feature.passport

import androidx.compose.runtime.Immutable
import java.time.Instant
import vn.nhom2.lokap.domain.model.Audience
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.model.Post
import vn.nhom2.lokap.domain.model.PostSendState
import vn.nhom2.lokap.domain.model.Province

/** Một tỉnh trong màn Dấu chân; [postCount] = 0 là chưa đến. */
@Immutable
data class ProvinceFootprintUi(
    val code: String,
    val name: String,
    val postCount: Int,
    /** Ảnh mới nhất mình chụp ở tỉnh này. */
    val coverUrl: String?,
    val firstVisit: Instant?,
    val lastVisit: Instant?
) {
    val visited: Boolean get() = postCount > 0
}

/** Một dấu mộc: mỗi địa danh mình từng đăng ảnh có gắn địa danh. */
@Immutable
data class DiscoveryStampUi(
    val landmarkId: String,
    val name: String,
    val provinceName: String?,
    val postCount: Int,
    val coverUrl: String?,
    val firstVisit: Instant
)

/** Cùng cách lọc với tab Dấu chân của Hồ sơ: bài đã gửi xong và không phải bài gửi riêng. */
fun passportPosts(posts: List<Post>): List<Post> =
    posts.filter { it.sendState == PostSendState.SENT && it.audience != Audience.DIRECT }

/** Đủ mọi tỉnh trong [provinces]: đã đến ở trên (mới đến gần nhất trước), chưa đến giữ thứ tự danh mục. */
fun buildProvinceFootprints(posts: List<Post>, provinces: List<Province>): List<ProvinceFootprintUi> {
    val byProvince = passportPosts(posts).groupBy { it.location.provinceCode }
    val all = provinces.map { province ->
        val inProvince = byProvince[province.code].orEmpty()
        val latest = inProvince.maxByOrNull { it.takenAt }
        ProvinceFootprintUi(
            code = province.code,
            name = province.name,
            postCount = inProvince.size,
            coverUrl = latest?.imageUrl,
            firstVisit = inProvince.minOfOrNull { it.takenAt },
            lastVisit = latest?.takenAt
        )
    }
    val (visited, notVisited) = all.partition { it.visited }
    return visited.sortedByDescending { it.lastVisit } + notVisited
}

/**
 * Nhóm bài theo địa danh; dấu mới đóng (lần đầu đến gần nhất) ở trên. Danh sách địa danh trong máy có thể
 * chưa tải (mất mạng) hoặc thiếu (giới hạn danh mục), nên chỉ dùng để lấy tên: dấu nào cũng mở trang địa danh,
 * trang đó tự báo "Không tìm thấy" nếu địa danh đã bị gỡ.
 */
fun buildDiscoveryStamps(posts: List<Post>, landmarks: List<Landmark>): List<DiscoveryStampUi> {
    val landmarkById = landmarks.associateBy { it.id }
    return passportPosts(posts)
        .filter { !it.location.landmarkId.isNullOrBlank() }
        .groupBy { it.location.landmarkId!! }
        .map { (id, atLandmark) ->
            val landmark = landmarkById[id]
            val latest = atLandmark.maxBy { it.takenAt }
            DiscoveryStampUi(
                landmarkId = id,
                name = landmark?.name?.takeIf { it.isNotBlank() }
                    ?: atLandmark.firstNotNullOfOrNull { it.location.placeName?.takeIf(String::isNotBlank) }
                    ?: "Địa danh",
                provinceName = landmark?.provinceName?.takeIf { it.isNotBlank() }
                    ?: atLandmark.firstNotNullOfOrNull { it.location.provinceName },
                postCount = atLandmark.size,
                coverUrl = latest.imageUrl,
                firstVisit = atLandmark.minOf { it.takenAt }
            )
        }
        .sortedByDescending { it.firstVisit }
}
