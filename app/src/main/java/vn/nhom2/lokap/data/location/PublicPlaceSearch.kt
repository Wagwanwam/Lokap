package vn.nhom2.lokap.data.location

import vn.nhom2.lokap.domain.model.Place
import vn.nhom2.lokap.domain.repository.DeviceLocation

/**
 * Tìm địa điểm công khai (quán, cầu, chợ, tên đường…), bỏ kết quả là địa chỉ số nhà.
 * Màn Soạn bài dùng cho mức "Địa điểm": toạ độ địa điểm thành điểm hiển thị công khai của bài,
 * nên không được là nhà riêng. Màn Tìm kiếm vẫn dùng searchPlaces (cần cả phường, tỉnh, đường).
 */
interface PublicPlaceSearch {
    suspend fun searchPublicPlaces(query: String, near: DeviceLocation?): Result<List<Place>>
}

/** Số nhà / kiệt / hẻm đầu tên: "12 Đường Bạch Đằng", "K12/3 Lê Duẩn", "Hẻm 45 Trần Phú". */
private val HOUSE_ADDRESS = Regex(
    """^\s*((số|so|kiệt|kiet|hẻm|hem|ngõ|ngo|ngách|ngach|k|h)\s*)?\d+[a-z]?([/-]\d+[a-z]?)*(\s|,|$)""",
    RegexOption.IGNORE_CASE
)

/**
 * Kết quả VietMap là địa chỉ nhà riêng: không có mã loại POI và tên bắt đầu bằng số nhà / kiệt / hẻm.
 * Tên đường, cầu, chợ… (không số) vẫn giữ vì đó là chỗ công khai.
 */
internal fun isPrivateAddress(name: String, categories: List<String>): Boolean =
    categories.isEmpty() && HOUSE_ADDRESS.containsMatchIn(name)
