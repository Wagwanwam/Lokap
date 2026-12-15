package vn.nhom2.lokap.data.studio

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import com.google.firebase.firestore.Source
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import vn.nhom2.lokap.data.collab.ifAllowed
import vn.nhom2.lokap.data.collab.instant
import vn.nhom2.lokap.data.collab.photo
import vn.nhom2.lokap.data.collab.text
import vn.nhom2.lokap.data.collab.verified
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.studio.*

private fun DocumentSnapshot.joins(field: String) = (get(field) as? List<*>).orEmpty().filterIsInstance<String>().toSet()

private fun DocumentSnapshot.bookInfo() = BookInfo(id,text("title"),Template.entries[getLong("template")!!.toInt()-1],
    getLong("version")!!.toInt(),instant("updatedAt"),getLong("final")!!.toInt(),joins("recipients"))

/** Yêu cầu do bản app khác ghi mà máy này không đọc nổi thì coi như chưa có, tức là chưa được phép. */
private fun DocumentSnapshot.ask(): Ask? = runCatching {
    Ask(id,text("bookId"),text("title"),getLong("number")!!.toInt(),text("item"),ItemKind.valueOf(text("kind")),text("join"),
        text("ownerId"),UsagePurpose.valueOf(text("purpose")),Page.parse(text("page")),Paper.valueOf(text("paper")),
        joins("recipients"),ConsentState.valueOf(text("state")),instant("updatedAt"))
}.getOrNull()

class FirestoreStudio @Inject constructor(
    private val db: FirebaseFirestore, private val auth: FirebaseAuth
) : GroupStudio {
    private fun trip(id: String) = db.collection("trips").document(id)
    private val now get() = FieldValue.serverTimestamp()
    private fun requireSession(uid: String) = check(auth.currentUser?.uid == uid) { "Phiên đăng nhập đã thay đổi" }

    private suspend fun commit(uid: String, block: Transaction.() -> Unit) {
        requireSession(uid)
        db.runTransaction { tx ->
            requireSession(uid)
            tx.block()
        }.await()
    }

    private suspend fun DocumentReference.fresh() = get(Source.SERVER).await()

    override fun shelf(uid: String, trip: String, me: TripMember) = object : BookShelf {
        private val books = trip(trip).collection("books")
        private fun version(id: String, number: Int) = books.document(id).collection("versions").document(number.toString())

        override fun books(): Flow<List<BookInfo>> =
            (if (me.canEdit) books else books.whereArrayContains("recipients",me.joinId)).verified()
                .map { docs -> docs.map { it.bookInfo() } }

        override suspend fun read(id: String, version: Int): Book {
            requireSession(uid)
            return Book.parse(version(id,version).fresh().text("content"))
        }

        private fun data(book: Book) =
            mapOf("title" to book.title,"template" to book.template.code,"templateVersion" to book.templateVersion,"updatedAt" to now)
        private fun content(book: Book) = mapOf("content" to fit(book),"by" to uid,"at" to now)

        override suspend fun create(id: String, book: Book) = commit(uid) {
            set(books.document(id),data(book) + mapOf("version" to 1,"final" to 0,"recipients" to emptyList<String>(),"createdAt" to now))
            set(version(id,1),content(book))
        }

        override suspend fun save(id: String, base: Int, book: Book): Int? {
            val content = content(book)
            var current = base
            commit(uid) {
                current = get(books.document(id)).getLong("version")!!.toInt()
                if (current != base) return@commit
                update(books.document(id),data(book) + ("version" to base+1))
                set(version(id,base+1),content)
            }
            if (current == base) return null
            // Lần lưu trước mất phản hồi nhưng máy chủ đã nhận: đúng bản của mình thì coi như xong.
            val mine = current == base+1 && version(id,current).fresh().let { it.text("by") == uid && it.text("content") == content["content"] }
            return if (mine) null else current
        }
    }

    private fun fit(book: Book) = book.json().also { check(it.length <= MAX_BOOK) { "Sách quá dài. Bớt trang rồi lưu lại." } }

    override suspend fun fetch(uid: String, trip: String, items: List<Item>): Fetched {
        requireSession(uid)
        val found = items.distinct().chunked(PARALLEL).flatMap { part ->
            coroutineScope {
                part.map { item ->
                    async {
                        val ref = if (item.kind == ItemKind.WORD) trip(trip).collection("words").document(item.id)
                            else trip(trip).collection("tenures").document(item.join).collection("photos").document(item.id)
                        item to ifAllowed { ref.fresh() }?.takeIf { it.exists() }
                    }
                }.awaitAll()
            }
        }
        requireSession(uid)
        val (words,photos) = found.partition { it.first.kind == ItemKind.WORD }
        return Fetched(
            photos.mapNotNull { (item,doc) -> doc?.takeIf { it.text("state") == "active" }?.photo(item.join) }.associateBy { it.id },
            words.mapNotNull { (item,doc) -> doc?.let { item.id to Words(it.text("authorId"),it.text("text")) } }.toMap())
    }

    private fun requests(trip: String, book: String) = trip(trip).collection("printRequests").whereEqualTo("bookId",book)

    override fun asks(uid: String, trip: String, book: String?): Flow<List<Ask>> =
        (if (book == null) trip(trip).collection("printRequests").whereEqualTo("ownerId",uid) else requests(trip,book))
            .verified().map { docs -> docs.mapNotNull { it.ask() } }

    // Rules đọc thêm vài tài liệu cho mỗi yêu cầu, nên mỗi yêu cầu một giao dịch. Đứt giữa chừng thì lần sau gửi nốt.
    override suspend fun send(uid: String, trip: String, asks: List<Ask>) {
        for (part in asks.chunked(PARALLEL)) coroutineScope {
            part.map { ask ->
                async {
                    val ref = trip(trip).collection("printRequests").document(ask.id)
                    commit(uid) {
                        if (!get(ref).exists()) set(ref,mapOf("bookId" to ask.book,"title" to ask.title,"number" to ask.number,
                            "kind" to ask.kind.name,"item" to ask.item,"join" to ask.join,"ownerId" to ask.owner,
                            "purpose" to ask.purpose.name,"page" to ask.page.json(),"paper" to ask.paper.name,
                            "recipients" to ask.recipients.sorted(),"state" to ask.state.name,"updatedAt" to now))
                    }
                }
            }.awaitAll()
        }
    }

    override suspend fun answer(uid: String, trip: String, ask: String, state: ConsentState) = commit(uid) {
        update(trip(trip).collection("printRequests").document(ask),"state",state.name,"updatedAt",now)
    }

    override suspend fun finish(uid: String, trip: String, book: String, version: Int, recipients: Set<String>) = commit(uid) {
        val ref = trip(trip).collection("books").document(book)
        check(get(ref).getLong("version") == version.toLong()) { "Có bản mới hơn. Mở lại sách rồi chốt." }
        update(ref,"final",version,"recipients",recipients.sorted(),"updatedAt",now)
    }

    override suspend fun standing(uid: String, trip: String, book: String, items: List<Item>): Standing {
        requireSession(uid)
        val info = trip(trip).collection("books").document(book).fresh().bookInfo()
        val active = trip(trip).collection("members").get(Source.SERVER).await().documents
            .filter { it.getBoolean("active") == true }.map { it.text("joinId") }.toSet()
        val fetched = fetch(uid,trip,items)
        // Đọc câu trả lời sau cùng: tác giả rút trong lúc đang hỏi các phần trên vẫn bắt được.
        val asks = requests(trip,book).get(Source.SERVER).await().documents.mapNotNull { it.ask() }
        return Standing(info,active,asks,fetched)
    }

    override suspend fun say(uid: String, trip: String, join: String, text: String) = commit(uid) {
        val ref = trip(trip).collection("words").document(join)
        if (text.isBlank()) delete(ref) else set(ref,mapOf("authorId" to uid,"text" to text,"updatedAt" to now))
    }

    private companion object {
        const val PARALLEL = 8
        const val MAX_BOOK = 300_000
    }
}
