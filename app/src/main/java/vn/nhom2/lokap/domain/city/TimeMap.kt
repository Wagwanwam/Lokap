package vn.nhom2.lokap.domain.city

/**
 * Thanh năm, bìa theo năm, so sánh hai năm và số đếm. Mọi phép tính chỉ nhận danh sách đã duyệt
 * ([ApprovedHistory]): tư liệu chờ duyệt hay đã rút không bao giờ vào bìa, so sánh hay số đếm.
 * Không lấp năm trống bằng ảnh năm khác (docx mục 03, ca A04).
 */
object TimeMap {

    /** Năm đang xem: ảnh phủ năm đó, hoặc rỗng kèm năm gần nhất có ảnh để gợi ý. */
    data class YearView(val year: Int, val items: List<HistoryItem>, val nearestYear: Int?) {
        val isEmpty: Boolean get() = items.isEmpty()
        val emptyMessage: String get() = "Chưa có ảnh năm $year"
    }

    data class Comparison(val older: HistoryItem?, val newer: HistoryItem?, val sameAngle: Boolean)

    /** Năm chính xác trước, rồi ước lượng một năm, rồi khoảng hẹp trước khoảng rộng; cùng loại thì gửi trước đứng trước. */
    private val precision = compareBy<HistoryItem>(
        { it.years.kind.ordinal },
        { (it.years.to ?: 0) - (it.years.from ?: 0) },
        { it.submittedAt },
        { it.id }
    )

    fun known(items: List<HistoryItem>): List<HistoryItem> = items.filter { it.years.isKnown }

    /** Nhóm "Chưa rõ năm": không bao giờ hiện ở một năm cụ thể. */
    fun unknown(items: List<HistoryItem>): List<HistoryItem> = items.filterNot { it.years.isKnown }.sortedWith(precision)

    /** Các năm có ít nhất một ảnh (khoảng năm phủ mọi năm trong khoảng). */
    fun yearsWithPhotos(items: List<HistoryItem>): List<Int> =
        known(items).flatMap { it.years.from!!..it.years.to!! }.distinct().sorted()

    /** Phạm vi thanh năm: từ năm sớm nhất có ảnh (hoặc 30 năm trước khi chưa có) tới năm nay. */
    fun bounds(items: List<HistoryItem>, thisYear: Int): IntRange {
        val first = known(items).minOfOrNull { it.years.from!! } ?: (thisYear - DEFAULT_SPAN)
        return minOf(first, thisYear)..thisYear
    }

    fun view(items: List<HistoryItem>, year: Int): YearView {
        val covering = known(items).filter { it.years.covers(year) }.sortedWith(precision)
        val nearest = if (covering.isEmpty()) nearestYear(items, year) else null
        return YearView(year, covering, nearest)
    }

    /** Năm gần [year] nhất có ảnh; bằng khoảng cách thì lấy năm trước. */
    fun nearestYear(items: List<HistoryItem>, year: Int): Int? =
        yearsWithPhotos(items).minWithOrNull(compareBy<Int>({ kotlin.math.abs(it - year) }, { it }))

    /** Bìa của năm: ưu tiên cùng góc với [preferAngle], rồi ảnh có năm chính xác nhất. */
    fun cover(items: List<HistoryItem>, year: Int, preferAngle: String? = null): HistoryItem? {
        val inYear = view(items, year).items
        val key = preferAngle?.angleKey()
        return inYear.firstOrNull { key != null && it.content.angle.angleKey() == key } ?: inYear.firstOrNull()
    }

    /**
     * So sánh hai năm: ưu tiên một cặp cùng góc (kéo thanh so sánh), không có thì lấy ảnh đầu của mỗi năm
     * và đặt cạnh nhau. Năm nào trống thì phía đó null, không lấy ảnh năm khác bù vào.
     */
    fun compare(items: List<HistoryItem>, yearA: Int, yearB: Int): Comparison {
        val (early, late) = if (yearA <= yearB) yearA to yearB else yearB to yearA
        val a = view(items, early).items
        val b = view(items, late).items
        for (x in a) {
            val key = x.content.angle.angleKey() ?: continue
            b.firstOrNull { it.id != x.id && it.content.angle.angleKey() == key }?.let { return Comparison(x, it, true) }
        }
        // Một ảnh có khoảng năm phủ cả hai năm thì không so với chính nó
        val older = a.firstOrNull()
        return Comparison(older, b.firstOrNull { it.id != older?.id }, false)
    }

    /** Chuỗi thay đổi: sắp theo thời gian chụp, ảnh chưa rõ năm tách riêng ([unknown]). */
    fun chain(items: List<HistoryItem>): List<HistoryItem> =
        known(items).sortedWith(compareBy<HistoryItem>({ it.years.from }, { it.years.to }).then(precision))

    /** "12 tư liệu"; tải chạm giới hạn thì "200+ tư liệu", không hiện số sai. */
    fun countLabel(approved: ApprovedHistory): String =
        if (approved.truncated) "${ApprovedHistory.LIMIT}+ tư liệu" else "${approved.items.size} tư liệu"

    private fun String.angleKey(): String? = trim().lowercase().takeIf { it.isNotEmpty() }

    private const val DEFAULT_SPAN = 30
}
