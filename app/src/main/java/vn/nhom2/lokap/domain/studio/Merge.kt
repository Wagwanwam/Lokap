package vn.nhom2.lokap.domain.studio

enum class Side { MINE, THEIRS }

sealed interface Merge {
    data class Done(val book: Book) : Merge
    /** Mã các trang hai bên cùng sửa khác nhau. Rỗng là chỉ khác tên, khổ, mẫu hoặc thứ tự. */
    data class Clash(val pages: Set<String>) : Merge
}

/**
 * Gộp hai bản cùng sửa từ [base]. Mỗi bên sửa trang khác nhau thì giữ cả hai.
 * Cùng sửa một trang thì trả Clash, trừ khi người dùng đã chọn [prefer].
 */
fun merge(base: Book, mine: Book, theirs: Book, prefer: Side? = null): Merge {
    var clash = false
    fun <T> pick(b: T, m: T, t: T, onClash: () -> Unit = {}): T = when {
        m == t || t == b -> m
        m == b -> t
        else -> {
            if (prefer == null) clash = true
            onClash()
            if (prefer == Side.THEIRS) t else m
        }
    }
    val touched = mutableSetOf<String>()
    val ids = (mine.pages + theirs.pages).map { it.id }.distinct()
    val pages = ids.mapNotNull { id -> pick(base.page(id), mine.page(id), theirs.page(id)) { touched += id } }.associateBy { it.id }

    val shared = base.pages.map { it.id }.filter { mine.page(it) != null && theirs.page(it) != null }
    fun order(book: Book) = book.pages.map { it.id }.filter { it in shared }
    val mineLeads = pick(shared, order(mine), order(theirs)) == order(mine) && order(mine) != shared
    val (lead, other) = if (mineLeads) mine to theirs else theirs to mine
    val result = lead.pages.map { it.id }.filterTo(mutableListOf()) { it in pages }
    for ((i, page) in other.pages.withIndex()) {
        if (page.id !in pages || page.id in result) continue
        val before = other.pages.take(i).lastOrNull { it.id in result }
        result.add(if (before == null) 0 else result.indexOf(before.id) + 1, page.id)
    }

    val merged = Book(
        title = pick(base.title, mine.title, theirs.title), template = pick(base.template, mine.template, theirs.template),
        templateVersion = maxOf(mine.templateVersion, theirs.templateVersion),
        paper = pick(base.paper, mine.paper, theirs.paper), pages = result.map(pages::getValue),
        qr = pick(base.qr, mine.qr, theirs.qr)
    ).collect(mine.tray + theirs.tray + mine.photos() + theirs.photos())
    return if (clash) Merge.Clash(touched) else Merge.Done(merged)
}
