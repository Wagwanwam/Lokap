package vn.nhom2.lokap.core.navigation

import kotlinx.serialization.Serializable
sealed interface Route {

    @Serializable
    data object Camera : Route

    /** [landmarkId] có giá trị khi đưa ảnh lên một địa danh: Composer khoá Công khai và vị trí = địa danh. */
    @Serializable
    data class Composer(val imagePath: String, val landmarkId: String? = null) : Route

    /** Luồng từ chat luôn yêu cầu một người nhận, không dùng mặc định của tab Camera. */
    @Serializable
    data class DirectCamera(val recipientId: String, val recipientName: String) : Route

    @Serializable
    data class DirectComposer(val imagePath: String, val recipientId: String, val recipientName: String) : Route

    /** Camera mở từ màn Địa danh: chụp xong sang Composer đã chọn sẵn địa danh. */
    @Serializable
    data class LandmarkCamera(val landmarkId: String) : Route

    @Serializable
    data object Feed : Route

    @Serializable
    data object Map : Route

    @Serializable
    data class RegionAlbum(
        val level: String,
        val code: String,
        /** Bộ lọc đang chọn ở Bản đồ (ALL / FRIENDS / PUBLIC); null = Tất cả. */
        val filter: String? = null,
        /** Đang lọc ảnh của riêng một người bạn ở Bản đồ. */
        val friendId: String? = null,
        /** Mở từ hồ sơ: chỉ ảnh của người này trong vùng. */
        val userId: String? = null
    ) : Route

    @Serializable
    data class Landmark(val id: String) : Route

    @Serializable
    data class PostDetail(val id: String) : Route

    @Serializable
    data class Profile(val userId: String? = null) : Route

    @Serializable
    data object Friends : Route

    /** Hồ sơ → Dấu chân: đủ 34 tỉnh thành, đã đến / chưa đến (chỉ của mình). */
    @Serializable
    data object Footprints : Route

    /** Hồ sơ → Dấu mộc: mỗi địa danh mình từng chụp là một con dấu. */
    @Serializable
    data object Stamps : Route

    /** [username] có giá trị khi mở từ link mời `lokap://add/<username>`. */
    @Serializable
    data class AddFriend(val username: String? = null) : Route

    @Serializable
    data object ScanFriendCode : Route

    @Serializable
    data object Notifications : Route

    @Serializable
    data object Inbox : Route

    @Serializable
    data class Chat(val conversationId: String) : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data object Search : Route

    /** Đích rỗng của khung chi tiết lồng (Expanded). */
    @Serializable
    data object PaneEmpty : Route
}
