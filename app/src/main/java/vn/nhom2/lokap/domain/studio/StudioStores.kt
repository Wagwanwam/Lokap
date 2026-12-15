package vn.nhom2.lokap.domain.studio

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.model.ConsentState

/** [final] là số bản đã chốt, 0 là chưa. [recipients] là lần vào của người được xem bản chốt. */
data class BookInfo(
    val id: String, val title: String, val template: Template, val version: Int, val updatedAt: Instant,
    val final: Int = 0, val recipients: Set<String> = emptySet(), val plan: Plan? = null
)
/** Lịch chụp lại của mẫu 06. [every] null là không nhắc. */
data class Plan(val anchor: PhotoRef, val anchorDay: String, val every: Every?, val start: String)
/** Bản đang sửa trên máy, dựa trên bản [base]. Còn lại sau khi tắt app. */
data class BookDraft(val book: String, val base: Int, val content: Book)
/** Ảnh riêng đã chép vào máy. */
data class OwnPhoto(val shot: Shot, val path: String, val size: Pixels)

/** Nơi giữ các bản của sách, riêng trên máy hoặc chung của nhóm. Bản đã lưu không bao giờ đổi. */
interface BookShelf {
    fun books(): Flow<List<BookInfo>>
    suspend fun read(id: String, version: Int): Book
    suspend fun create(id: String, book: Book)
    /** null là đã lưu thành bản [base]+1. Khác null là bản mới hơn đang có trên máy chủ, chưa ghi gì. */
    suspend fun save(id: String, base: Int, book: Book): Int?
}

interface MyStudio {
    fun shelf(uid: String): BookShelf
    suspend fun draft(uid: String, book: String): BookDraft?
    suspend fun keep(uid: String, draft: BookDraft)
    suspend fun drop(uid: String, book: String)
    fun photos(uid: String, book: String): Flow<List<OwnPhoto>>
    /** [day] null thì đọc ngày chụp trong ảnh. Không có ngày thì để trống, không đoán. */
    suspend fun import(uid: String, book: String, path: String, day: LocalDate? = null): OwnPhoto
    suspend fun plan(uid: String, book: String, plan: Plan)
    suspend fun delete(uid: String, book: String)
    /** Thư mục giữ PDF đã xuất của một cuốn. */
    fun exports(uid: String, book: String): File
    /** Xoá hết dữ liệu Studio của [uid] trên máy này. */
    suspend fun forget(uid: String)
}

data class Words(val author: String, val text: String)
/** Những gì người hỏi thật sự đọc được lúc này, hỏi thẳng máy chủ. */
data class Fetched(val photos: Map<String, TripPhoto> = emptyMap(), val words: Map<String, Words> = emptyMap()) {
    fun live() = Live(photos.mapValues { it.value.author }, words.mapValues { it.value.author })
}
/** Trạng thái trên máy chủ ngay trước khi giao tệp. [active] là lần vào của thành viên còn trong nhóm. */
data class Standing(val info: BookInfo, val active: Set<String>, val asks: List<Ask>, val fetched: Fetched) {
    val recipients get() = info.recipients intersect active
}

interface GroupStudio {
    /** Người không biên tập chỉ thấy sách đã chốt cho mình. */
    fun shelf(uid: String, trip: String, me: TripMember): BookShelf
    suspend fun fetch(uid: String, trip: String, items: List<Item>): Fetched
    /** [book] null là những yêu cầu gửi cho [uid]. */
    fun asks(uid: String, trip: String, book: String?): Flow<List<Ask>>
    suspend fun send(uid: String, trip: String, asks: List<Ask>)
    /** Chỉ tác giả. [state] là GRANTED, DECLINED hoặc REVOKED. */
    suspend fun answer(uid: String, trip: String, ask: String, state: ConsentState)
    suspend fun finish(uid: String, trip: String, book: String, version: Int, recipients: Set<String>)
    suspend fun standing(uid: String, trip: String, book: String, items: List<Item>): Standing
    /** Câu kể của mình. Rỗng là xoá. */
    suspend fun say(uid: String, trip: String, join: String, text: String)
}

/** Những gì cần để vẽ sách. Thiếu mục nào thì chỗ đó để trống. */
data class Material(
    val photos: Map<PhotoRef, String> = emptyMap(), val words: Map<String, String> = emptyMap(), val qr: String = ""
)

/** Phần phụ thuộc Android: đo chữ, đọc cỡ ảnh, vẽ PDF, chép ra chỗ người dùng chọn. */
interface Press {
    suspend fun size(path: String): Pixels?
    fun overflows(book: Book, page: Page, line: Int, material: Material): Boolean
    suspend fun print(book: Book, material: Material, out: File)
    suspend fun copy(file: File, uri: String)
    /** Xoá tệp trống đã tạo ở chỗ người dùng chọn khi không được giao. */
    suspend fun discard(uri: String)
}

fun TripPhoto.shot(zone: ZoneId) = Shot(PhotoRef(id, authorJoin), author,
    takenAt?.atZone(zone)?.toLocalDate()?.toString(), stage, takenAt?.epochSecond)

/** Nguồn xếp sách từ album, theo thứ tự thời gian. [written] là lần vào của những người đã viết câu kể. */
fun TripAlbum.source(written: Collection<String>): Source {
    val zone = ZoneId.of(info.zone)
    val shots = photos.sortedWith(compareBy({ it.takenAt ?: it.submittedAt }, { it.position })).map { it.shot(zone) }
    return Source(stages.map { Leg(it.id, it.name, it.day, it.place) }, shots,
        members.filter { it.active && it.joinId in written }.map { it.joinId }, info.start, info.end,
        cover?.photo?.let { PhotoRef(it.id, it.authorJoin) })
}
