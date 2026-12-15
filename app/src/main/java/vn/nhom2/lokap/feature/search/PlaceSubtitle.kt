package vn.nhom2.lokap.feature.search

import vn.nhom2.lokap.domain.model.Place

/**
 * Dòng phụ dưới tên một địa điểm (Tìm kiếm chung, Thêm địa danh): địa chỉ, hoặc null khi địa chỉ
 * trống hay chỉ lặp lại tên. VietMap trả "Thành phố Đà Nẵng" cho cả tên lẫn địa chỉ: hai dòng
 * giống nhau không cho thêm thông tin nào.
 */
fun placeSubtitle(place: Place): String? = placeSubtitle(place.name, place.address)

fun placeSubtitle(name: String, address: String): String? {
    val shown = address.trim()
    if (shown.isEmpty()) return null
    return shown.takeIf { comparable(it) != comparable(name) }
}

/** So sánh không phân biệt hoa thường, khoảng trắng thừa và dấu phân cách ("Đà Nẵng," = "đà  nẵng"). */
private fun comparable(text: String): String =
    text.lowercase()
        .replace(SEPARATORS, " ")
        .trim()

private val SEPARATORS = Regex("[\\s,.;·–-]+")
