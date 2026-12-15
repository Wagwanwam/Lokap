package vn.nhom2.lokap.domain.studio

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** [day] là ngày chụp theo giờ địa phương, yyyy-MM-dd. null = không rõ, không được tự gán ngày. [at] là giây. */
data class Shot(val ref: PhotoRef, val author: String, val day: String?, val leg: String = "", val at: Long? = null)
data class Leg(val id: String, val name: String, val day: String, val place: String = "")
/** Một buổi TwinShot đã hoàn tất và cả hai đã duyệt. Phần TwinShot nối vào đây. [myNote]/[theirNote] là hai lời nhắn. */
data class TwinPair(
    val activity: String, val mine: PhotoRef, val theirs: PhotoRef, val myTime: String, val theirTime: String,
    val myNote: String = "", val theirNote: String = ""
)

data class Source(
    val legs: List<Leg> = emptyList(), val shots: List<Shot> = emptyList(),
    /** Lần vào của những người đã viết câu kể. */
    val words: List<String> = emptyList(),
    val start: String = "", val end: String = "", val cover: PhotoRef? = null, val pairs: List<TwinPair> = emptyList()
)

/** Chỉ xếp ảnh đã chọn trong [source]. Ảnh chưa có chỗ vào khay. */
fun draftBook(template: Template, title: String, paper: Paper, source: Source): Book {
    val middle = when (template) {
        Template.LOVE -> when (source.shots.size) {
            0, 1 -> listOf(Page(newId(), Layout.PAIR, source.shots.map(Shot::ref).slots()))
            else -> pairs(source.shots)
        } + words(source.words, always = false)
        Template.YOUTH -> chapters(source.shots).ifEmpty { listOf(Page(newId(), Layout.CHAPTER)) } + words(source.words, always = true)
        Template.PASSPORT -> source.legs.map { stage(it, source.shots) }.ifEmpty {
            listOf(Page(newId(), Layout.STAGE, source.shots.take(4).map(Shot::ref).slots(), lines(title)))
        } + words(source.words, always = true)
        Template.DAYS -> months(source).ifEmpty {
            // Không tự gán ngày cho ảnh thiếu dữ liệu. Người dùng có thể xếp ảnh từ khay.
            val month = YearMonth.now()
            listOf(Page(newId(), Layout.MONTH, lines = lines("Tháng ${month.monthValue}/${month.year}"), month = month.toString()))
        } + highlight(source.shots)
        Template.DISTANCE -> source.pairs.map(::twin).ifEmpty { listOf(Page(newId(), Layout.TWIN)) }
        Template.PARALLEL -> parallel(source.shots)
    }
    val dates = listOf(source.start, source.end).filter { it.isNotEmpty() }.distinct().map(::readable).joinToString(" – ")
    val cover = source.cover ?: source.shots.firstOrNull()?.ref
    val pages = listOf(Page(newId(), Layout.COVER, listOfNotNull(cover).slots(), lines(title, dates))) +
        middle + Page(newId(), Layout.END)
    return Book(title, template, templateVersion = TEMPLATE_VERSION, paper = paper, pages = pages).collect(source.shots.map { it.ref })
}

/** Bản thử với mẫu khác, cùng những ảnh đang có trong sách. Sách cũ không đổi cho tới khi người dùng áp dụng. */
fun Book.retemplate(to: Template, source: Source): Book {
    val chosen = photos().toSet()
    val known = source.shots.filter { it.ref in chosen }
    val lost = chosen - known.map { it.ref }.toSet()
    return draftBook(to, title, paper, source.copy(shots = known, cover = source.cover?.takeIf { it in chosen }))
        .copy(qr = qr).collect(lost.toList())
}

private val dayFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
/** Ngày để người đọc xem. Chuỗi không phải ngày thì giữ nguyên. */
fun readable(day: String): String = runCatching { LocalDate.parse(day).format(dayFormat) }.getOrDefault(day)

private fun List<PhotoRef>.slots() = withIndex().associate { (i, ref) -> i to Placed(ref) }
private fun lines(vararg text: String) =
    text.withIndex().filter { it.value.isNotBlank() }.associate { (i, value) -> i to Line(value) }

private fun pairs(shots: List<Shot>): List<Page> {
    val left = shots.toMutableList()
    return buildList {
        while (left.isNotEmpty()) {
            val one = left.removeAt(0)
            val other = left.find { it.author != one.author } ?: left.firstOrNull()
            left.remove(other)
            add(Page(newId(), if (other == null) Layout.SOLO else Layout.PAIR, listOfNotNull(one.ref, other?.ref).slots()))
        }
    }
}

private fun chapters(shots: List<Shot>) =
    shots.groupBy { it.day?.take(4).orEmpty() }.toSortedMap(compareBy({ it.isEmpty() }, { it })).flatMap { (year, list) ->
        list.chunked(3).map { Page(newId(), Layout.CHAPTER, it.map(Shot::ref).slots(), lines(year)) }
    }

private fun stage(leg: Leg, shots: List<Shot>) = Page(newId(), Layout.STAGE,
    shots.filter { it.leg == leg.id }.take(4).map { it.ref }.slots(), lines(leg.name, leg.place, readable(leg.day)))

private fun words(joins: List<String>, always: Boolean): List<Page> {
    val groups = joins.chunked(WORDS_PER_PAGE).ifEmpty { if (always) listOf(emptyList()) else emptyList() }
    return groups.map { group ->
        Page(newId(), Layout.WORDS, lines = group.withIndex().associate { (i, join) -> i + 1 to Line(word = join) })
    }
}

private fun months(source: Source): List<Page> {
    val days = source.shots.mapNotNull { it.day }
    val from = (source.start.ifEmpty { days.minOrNull() } ?: return emptyList()).take(7)
    val to = (source.end.ifEmpty { days.maxOrNull() } ?: return emptyList()).take(7)
    return generateSequence(YearMonth.parse(from)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.parse(to) }.map { month ->
        val photos = source.shots.filter { it.day?.startsWith(month.toString()) == true }
            .distinctBy { it.day }.associate { LocalDate.parse(it.day).dayOfMonth - 1 to Placed(it.ref) }
        Page(newId(), Layout.MONTH, photos, lines("Tháng ${month.monthValue}/${month.year}"), month.toString())
    }.toList()
}

private fun highlight(shots: List<Shot>) =
    listOfNotNull(shots.firstOrNull { it.day != null }?.let { Page(newId(), Layout.SOLO, listOf(it.ref).slots(), lines(readable(it.day.orEmpty()))) })

private fun twin(pair: TwinPair): Page {
    // Giữ nguồn của lời nhắn để Studio vẫn hỏi quyền nếu cả hai ảnh được đưa về khay.
    val text = lines(pair.myTime, pair.theirTime, pair.activity, pair.myNote, pair.theirNote).mapValues { (i, line) ->
        if (i >= 3 && pair.mine.join.isNotEmpty()) line.copy(word = "${pair.mine.join}:$i") else line
    }
    return Page(newId(), Layout.TWIN, listOf(pair.mine, pair.theirs).slots(), text)
}

private fun parallel(shots: List<Shot>): List<Page> {
    val anchor = shots.firstOrNull() ?: return emptyList()
    return listOf(Page(newId(), Layout.SOLO, listOf(anchor.ref).slots(), lines("Ảnh mốc", readable(anchor.day.orEmpty())))) +
        shots.drop(1).map { compare(anchor.ref, anchor.day.orEmpty(), it.ref, it.day.orEmpty()) }
}

private fun compare(anchor: PhotoRef, anchorDay: String, photo: PhotoRef, day: String) =
    Page(newId(), Layout.COMPARE, listOf(anchor, photo).slots(), lines(readable(anchorDay), readable(day)))

/** Thêm lần chụp lại của mẫu 06 với ngày chụp thật. Trang cũ giữ ảnh mốc cũ. */
fun Book.retake(anchor: PhotoRef, anchorDay: String, photo: PhotoRef, day: LocalDate): Book {
    val at = pages.indexOfLast { it.layout == Layout.END }.let { if (it < 0) pages.size else it }
    return copy(pages = pages.toMutableList().apply { add(at, compare(anchor, anchorDay, photo, day.toString())) })
}

/** Ảnh cùng tác giả chụp cách nhau không quá một phút. Chỉ để gợi ý, không bỏ ảnh nào. */
fun similar(shots: List<Shot>): List<Set<PhotoRef>> = shots.filter { it.at != null }.groupBy { it.author }.values.flatMap { list ->
    val groups = mutableListOf<MutableList<Shot>>()
    for (shot in list.sortedBy { it.at }) {
        val last = groups.lastOrNull()
        if (last != null && shot.at!! - last.last().at!! <= 60) last += shot else groups += mutableListOf(shot)
    }
    groups.filter { it.size > 1 }.map { group -> group.map { it.ref }.toSet() }
}
