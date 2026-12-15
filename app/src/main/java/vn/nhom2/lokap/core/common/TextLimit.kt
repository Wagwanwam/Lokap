package vn.nhom2.lokap.core.common

import java.text.BreakIterator

/**
 * Độ dài theo code point: emoji 😀 (một cặp UTF-16) tính là 1 ký tự,
 * cùng cách đếm `size()` của chuỗi trong Firestore Security Rules.
 */
fun String.codePointLength(): Int = codePointCount(0, length)

/**
 * Giữ tối đa [max] code point đầu tiên. Không bao giờ cắt giữa một cặp UTF-16,
 * và lùi về ranh giới ký tự gần nhất để không tách emoji ghép hay dấu kết hợp.
 */
fun String.takeCodePoints(max: Int): String {
    require(max >= 0) { "max phải từ 0 trở lên" }
    if (codePointLength() <= max) return this
    val end = offsetByCodePoints(0, max)
    val boundaries = BreakIterator.getCharacterInstance().also { it.setText(this) }
    val boundary = if (boundaries.isBoundary(end)) end else boundaries.preceding(end)
    // Cả chuỗi là một cụm ký tự dài bất thường: vẫn cắt ở ranh giới code point
    val cut = if (boundary > 0 && !Character.isLowSurrogate(this[boundary])) boundary else end
    return substring(0, cut)
}
