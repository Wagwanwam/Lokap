package vn.nhom2.lokap.domain.studio

import java.time.YearMonth
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

const val TEMPLATE_VERSION = 2

/** Sáu mẫu của docx mục 06. Chuyến đi là nguồn ảnh, không phải mẫu thứ bảy. */
enum class Template(val title: String, val hint: String) {
    LOVE("Đôi mình", "Hai ảnh, hai góc nhìn trên một trang"),
    YOUTH("Thanh xuân", "Chương theo năm và lưu bút"),
    PASSPORT("Hộ chiếu", "Mỗi chặng một trang, có tem"),
    DAYS("Mỗi ngày", "Lưới lịch theo tháng"),
    DISTANCE("Yêu xa", "Cặp ảnh từ buổi hẹn đã hoàn tất"),
    PARALLEL("Parallel Me", "Chụp lại một góc qua thời gian");

    val code get() = ordinal + 1
    /** Mẫu 05 cần buổi hẹn đôi, mẫu 06 là của riêng một người. */
    val forGroup get() = this != DISTANCE && this != PARALLEL
}

enum class Paper(val label: String, val width: Float, val height: Float) {
    SQUARE("Vuông 20 × 20 cm", 200f, 200f), A5("A5 dọc 14,8 × 21 cm", 148f, 210f)
}

enum class Layout(val label: String) {
    COVER("Bìa"), STAGE("Chặng"), PAIR("Hai ảnh"), SOLO("Một ảnh"), CHAPTER("Chương"), MONTH("Tháng"),
    WORDS("Lưu bút"), COMPARE("So sánh"), TWIN("Buổi hẹn"), END("Trang kết")
}

/** [join] là lần vào của tác giả trong album nhóm, rỗng với ảnh riêng trên máy. */
@Serializable data class PhotoRef(val id: String, val join: String = "")
/** Tâm vùng cắt theo tỉ lệ ảnh và độ phóng, 1 là vừa khít khung. */
@Serializable data class Crop(val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f)
@Serializable data class Placed(val photo: PhotoRef, val crop: Crop = Crop())
/** [word] là lần vào của người viết câu kể. Nội dung câu kể không chép vào sách, luôn đọc theo quyền hiện tại. */
@Serializable data class Line(val text: String = "", val word: String = "") {
    val blank get() = text.isBlank() && word.isEmpty()
}

@Serializable
data class Page(
    val id: String, val layout: Layout, val photos: Map<Int, Placed> = emptyMap(), val lines: Map<Int, Line> = emptyMap(),
    /** yyyy-MM, chỉ dùng cho trang tháng. */
    val month: String = "",
    val tint: Int = 0, val serif: Boolean = false, val stamp: Boolean = true,
    /** Chỉ dùng trên ảnh chụp nội dung trang gửi xin phép. */
    val proof: Template? = null
) {
    /** Nội dung để so quyền: không tính mã trang, không phụ thuộc thứ tự thêm ảnh và chữ. */
    fun content() = copy(id = "", photos = photos.toSortedMap(), lines = lines.toSortedMap())
    fun json() = format.encodeToString(this)

    companion object {
        fun parse(text: String) = format.decodeFromString<Page>(text)
    }
}

// JSON cũ bỏ trường trùng giá trị mặc định. Luôn giải mã trường bị thiếu thành 1.
@Serializable
data class Book(
    val title: String, val template: Template, val templateVersion: Int = 1,
    val paper: Paper = Paper.SQUARE, val pages: List<Page> = emptyList(),
    /** Khay "Chưa xếp". Không thao tác nào được làm mất ảnh: gỡ khỏi trang thì vào đây. */
    val tray: List<PhotoRef> = emptyList(),
    val qr: Boolean = false
) {
    fun json() = format.encodeToString(this)
    fun page(id: String) = pages.find { it.id == id }
    fun photos(): List<PhotoRef> = (placed() + tray).distinct()
    private fun placed() = pages.flatMap { page -> page.photos.toSortedMap().values.map { it.photo } }

    /** Cập nhật trang rồi đưa ảnh vừa hết chỗ vào khay. */
    private fun settle(next: List<Page>): Book {
        val changed = copy(pages = next)
        val used = changed.placed().toSet()
        return changed.copy(tray = (tray + placed()).distinct().filterNot { it in used })
    }
    private fun edit(id: String, change: (Page) -> Page) = settle(pages.map { if (it.id == id) change(it) else it })

    fun place(page: String, slot: Int, photo: PhotoRef) = edit(page) { it.copy(photos = it.photos + (slot to Placed(photo))) }
    fun replace(page: Page) = edit(page.id) { page }
    fun clear(page: String, slot: Int) = edit(page) { it.copy(photos = it.photos - slot) }
    fun crop(page: String, slot: Int, crop: Crop) = edit(page) {
        val old = it.photos[slot] ?: return@edit it
        it.copy(photos = it.photos + (slot to old.copy(crop = crop)))
    }
    fun write(page: String, index: Int, line: Line) = edit(page) {
        it.copy(lines = if (line.blank) it.lines - index else it.lines + (index to line))
    }
    fun style(page: String, tint: Int, serif: Boolean, stamp: Boolean) =
        edit(page) { it.copy(tint = tint, serif = serif, stamp = stamp) }

    fun move(page: String, by: Int): Book {
        val from = pages.indexOfFirst { it.id == page }
        val to = from + by
        if (from < 0 || to !in pages.indices) return this
        return copy(pages = pages.toMutableList().apply { add(to, removeAt(from)) })
    }
    fun duplicate(page: String): Book {
        val at = pages.indexOfFirst { it.id == page }
        if (at < 0) return this
        return copy(pages = pages.toMutableList().apply { add(at + 1, pages[at].copy(id = newId())) })
    }
    /** Trang tháng mới là tháng liền sau tháng cuối trong sách. */
    private fun nextMonth() = pages.mapNotNull { runCatching { YearMonth.parse(it.month) }.getOrNull() }.maxOrNull()?.plusMonths(1)
        ?: YearMonth.now()
    fun add(layout: Layout, after: String?): Book {
        val at = pages.indexOfFirst { it.id == after }.let { if (it < 0) pages.size else it + 1 }
        return copy(pages = pages.toMutableList().apply { add(at, Page(newId(), layout, month = if (layout == Layout.MONTH) nextMonth().toString() else "")) })
    }
    fun remove(page: String) = if (pages.size <= 1) this else settle(pages.filterNot { it.id == page })
    /** Thêm ảnh vừa nhập vào khay. */
    fun collect(photos: List<PhotoRef>) = copy(tray = (tray + (photos - placed().toSet())).distinct())

    companion object {
        fun parse(text: String) = format.decodeFromString<Book>(text)
    }
}

internal val format = Json { ignoreUnknownKeys = true }
internal fun newId() = UUID.randomUUID().toString()

/** QR chỉ chứa hai mã. Quét xong vẫn phải qua kiểm quyền của máy chủ. */
object BookQr {
    private const val uuid = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
    private val shape = Regex("lokap:book:($uuid):($uuid)")
    fun text(trip: String, book: String) = "lokap:book:$trip:$book"
    fun read(raw: String): Pair<String, String>? = shape.matchEntire(raw)?.destructured?.let { (trip, book) -> trip to book }
}
