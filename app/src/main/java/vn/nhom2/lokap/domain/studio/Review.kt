package vn.nhom2.lokap.domain.studio

import java.security.MessageDigest
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose

enum class ItemKind { PHOTO, WORD }
data class Item(val kind: ItemKind, val id: String, val join: String)

/**
 * Yêu cầu gửi tác giả [owner] cho một ảnh hoặc câu kể, trên đúng trang [page]. [number] là số trang lúc gửi.
 * Chứa nguyên trang để tác giả thấy đúng thứ mình duyệt và app so lại được khi xuất.
 */
data class Ask(
    val id: String, val book: String, val title: String, val number: Int, val item: String, val kind: ItemKind,
    val join: String, val owner: String, val purpose: UsagePurpose, val page: Page, val paper: Paper,
    val recipients: Set<String>, val state: ConsentState, val updatedAt: Instant
)

/** Những gì người làm sách đang thực sự đọc được: mã ảnh → tác giả, lần vào → người viết câu kể. */
data class Live(val photos: Map<String, String> = emptyMap(), val words: Map<String, String> = emptyMap()) {
    fun owner(item: Item) = if (item.kind == ItemKind.PHOTO) photos[item.id] else words[item.id]
}

enum class Permit(val label: String) {
    OK("Được phép"), NOT_ASKED("Chưa xin"), WAITING("Đang chờ"), REFUSED("Không được phép"), GONE("Không còn xem được")
}
data class Verdict(val page: Int, val item: Item, val state: Permit)

/** Ảnh riêng trên máy và chữ do người làm sách gõ thì không cần hỏi ai. */
fun Page.items(): List<Item> =
    photos.toSortedMap().values.map { it.photo }.filter { it.join.isNotEmpty() }.map { Item(ItemKind.PHOTO, it.id, it.join) }.distinct() +
        lines.toSortedMap().values.map { it.word }.filter { it.isNotEmpty() }.map { Item(ItemKind.WORD, it, it) }.distinct()

private fun Book.proof(page: Page) = page.content().copy(proof = template.takeIf { page.design(this) != null })

private fun Book.permit(page: Page, item: Item, purpose: UsagePurpose, to: Set<String>, live: Live, asks: List<Ask>): Permit {
    val owner = live.owner(item) ?: return Permit.GONE
    val answer = asks.filter {
        it.owner == owner && it.kind == item.kind && it.item == item.id && it.join == item.join && it.purpose == purpose &&
            it.paper == paper && it.page.content() == proof(page) && it.recipients.containsAll(to)
    }.maxByOrNull { it.updatedAt } ?: return Permit.NOT_ASKED
    return when (answer.state) {
        ConsentState.GRANTED -> Permit.OK
        ConsentState.PENDING -> Permit.WAITING
        ConsentState.DECLINED, ConsentState.REVOKED -> Permit.REFUSED
    }
}

/** [to] là lần vào của những người sẽ nhận sách. Thêm người thì phải xin lại, bớt người thì không. */
fun Book.verdicts(purpose: UsagePurpose, to: Set<String>, live: Live, asks: List<Ask>): List<Verdict> =
    pages.flatMapIndexed { i, page -> page.items().map { Verdict(i, it, permit(page, it, purpose, to, live, asks)) } }

/** Chỉ những mục chưa từng hỏi trong đúng phạm vi này. Mục của chính [me] tính là đồng ý vì họ là người gửi. */
fun Book.missing(book: String, purpose: UsagePurpose, to: Set<String>, live: Live, asks: List<Ask>, me: String): List<Ask> =
    verdicts(purpose, to, live, asks).filter { it.state == Permit.NOT_ASKED }.map { (index, item) ->
        val page = proof(pages[index])
        val owner = live.owner(item)!!
        Ask(digest(book, item.kind, item.id, item.join, purpose, paper, page.json(), to.sorted()), book, title, index + 1,
            item.id, item.kind, item.join, owner, purpose, page, paper, to,
            if (owner == me) ConsentState.GRANTED else ConsentState.PENDING, Instant.now())
    }.distinctBy { it.id }

internal fun digest(vararg parts: Any): String = MessageDigest.getInstance("SHA-256")
    .digest(parts.joinToString("\u0000").toByteArray()).joinToString("") { "%02x".format(it) }

data class Pixels(val width: Int, val height: Int)
const val PRINT_PPI = 300
private const val MM_PER_INCH = 25.4f

fun pixelsFor(mm: Float) = ceil(mm / MM_PER_INCH * PRINT_PPI).toInt()
/** Số điểm ảnh thật trên mỗi inch sau khi cắt và phóng cho kín khung. */
fun ppi(image: Pixels, width: Float, height: Float, crop: Crop): Int {
    val mmPerPixel = max(width / image.width, height / image.height) * crop.zoom
    return (MM_PER_INCH / mmPerPixel).roundToInt()
}

sealed interface Issue {
    val page: Int
    /** true thì không cho xuất. */
    val blocks: Boolean

    data class Empty(override val page: Int, val slot: Int) : Issue { override val blocks = false }
    data class Blurry(override val page: Int, val slot: Int, val ppi: Int, val need: Int) : Issue { override val blocks = false }
    data class Overflow(override val page: Int, val line: Int) : Issue { override val blocks = true }
    data class Denied(override val page: Int, val item: String, val state: Permit) : Issue { override val blocks = true }
}

/** [size] null là chưa biết cỡ ảnh. [overflows] do phần vẽ trả lời, vì chỉ nó biết chữ xuống dòng ra sao. */
fun Book.check(verdicts: List<Verdict>, size: (PhotoRef) -> Pixels?, overflows: (Page, Int) -> Boolean): List<Issue> =
    pages.flatMapIndexed { i, page ->
        val denied = verdicts.filter { it.page == i && it.state != Permit.OK }.map { Issue.Denied(i, it.item.id, it.state) }
        val text = page.texts(this).indices.filter { page.lines[it] != null && overflows(page, it) }.map { Issue.Overflow(i, it) }
        val photos = page.frames(this).withIndex().mapNotNull { (slot, box) ->
            val placed = page.photos[slot]
                ?: return@mapNotNull if (page.layout == Layout.MONTH) null else Issue.Empty(i, slot)
            val image = size(placed.photo) ?: return@mapNotNull null
            val width = box.w * paper.width
            val real = ppi(image, width, box.h * paper.height, placed.crop)
            if (real < PRINT_PPI) Issue.Blurry(i, slot, real, pixelsFor(width)) else null
        }
        denied + text + photos
    }
