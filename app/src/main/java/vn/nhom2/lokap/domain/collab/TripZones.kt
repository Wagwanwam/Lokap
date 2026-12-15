package vn.nhom2.lokap.domain.collab

import java.text.Normalizer
import java.time.ZoneId

/**
 * Múi giờ của album: mã IANA như Asia/Ho_Chi_Minh, chỉ gồm chữ không dấu. Cùng điều kiện với [TripInfo.validate].
 * Bộ gõ tiếng Việt có thể biến "Minhx" thành "Mĩnh", nên so khớp gợi ý bỏ dấu và hoa thường.
 */
object TripZones {
    const val EXAMPLE = "Asia/Ho_Chi_Minh"
    /** Mã hợp lệ kèm khoá so khớp, tính một lần. */
    private val all by lazy { ZoneId.getAvailableZoneIds().sorted().map { it to key(it) } }

    /** Lý do múi giờ không dùng được, null khi hợp lệ. */
    fun problem(zone: String): String? {
        if (zone.isBlank()) return "Nhập múi giờ, ví dụ $EXAMPLE"
        if (zone.any { it.code > 127 }) return "Múi giờ không có dấu tiếng Việt. Ví dụ: $EXAMPLE"
        if (zone.any { it.isWhitespace() }) return "Múi giờ không có dấu cách. Ví dụ: $EXAMPLE"
        val id = runCatching { ZoneId.of(zone).id }.getOrNull()
        return when (id) {
            zone -> null
            null -> "Không có múi giờ \"$zone\". Chọn trong gợi ý hoặc nhập như $EXAMPLE"
            else -> "Viết đúng dạng $id"
        }
    }

    /** Bỏ dấu, hoa thường và dấu cách để "asia/ho chi mĩnh" vẫn khớp Asia/Ho_Chi_Minh. */
    internal fun key(text: String): String =
        Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd').replace('Đ', 'D').lowercase().replace(' ', '_')

    /**
     * Mã múi giờ hợp lệ gần với [query], tối đa [limit]; rỗng khi [query] đã hợp lệ. Trùng hẳn khi bỏ dấu đứng đầu,
     * rồi tới mã hoặc tên thành phố bắt đầu bằng [query], rồi mã chứa [query]. Không khớp thì bớt dần ký tự cuối
     * (gõ thừa hay sai một chữ), vẫn không có thì gợi ý [fallback] (múi giờ của máy và Việt Nam).
     */
    fun suggest(query: String, fallback: List<String> = listOf(EXAMPLE), limit: Int = 5): List<String> {
        if (problem(query) == null) return emptyList()
        // "GMT+7" là múi giờ thật nhưng phải viết GMT+07:00.
        val canonical = runCatching { ZoneId.of(query.trim()).id }.getOrNull()?.takeIf { problem(it) == null }
        var probe = key(query)
        var found = matches(probe)
        while (found.isEmpty() && probe.length > 3) {
            probe = probe.dropLast(1)
            found = matches(probe)
        }
        return (listOfNotNull(canonical) + found.ifEmpty { fallback.filter { problem(it) == null } })
            .distinct().take(limit)
    }

    private fun matches(wanted: String): List<String> = if (wanted.isEmpty()) emptyList() else all.mapNotNull { (id, name) ->
        val rank = when {
            name == wanted -> 0
            name.startsWith(wanted) || name.substringAfterLast('/').startsWith(wanted) -> 1
            wanted in name -> 2
            else -> return@mapNotNull null
        }
        rank to id
    }.sortedWith(compareBy({ it.first }, { it.second })).map { it.second }
}
