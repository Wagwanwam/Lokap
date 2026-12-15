package vn.nhom2.lokap.studio

import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import vn.nhom2.lokap.domain.collab.TripMember
import vn.nhom2.lokap.domain.collab.TripPhoto
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.studio.*

/** Giá sách trong bộ nhớ, cùng luật tăng số bản với máy chủ. */
class FakeShelf : BookShelf {
    val infos = MutableStateFlow<List<BookInfo>>(emptyList())
    val versions = mutableMapOf<Pair<String, Int>, Book>()

    override fun books(): Flow<List<BookInfo>> = infos
    override suspend fun read(id: String, version: Int) = versions.getValue(id to version)
    override suspend fun create(id: String, book: Book) = put(id, 1, book)
    override suspend fun save(id: String, base: Int, book: Book): Int? {
        val now = infos.value.first { it.id == id }.version
        if (now != base) return now
        put(id, base + 1, book)
        return null
    }
    fun put(id: String, version: Int, book: Book) {
        versions[id to version] = book
        val old = infos.value.find { it.id == id } ?: BookInfo(id, book.title, book.template, version, Instant.EPOCH)
        infos.value = infos.value.filterNot { it.id == id } + old.copy(title = book.title, version = version)
    }
    fun change(id: String, next: (BookInfo) -> BookInfo) {
        infos.value = infos.value.map { if (it.id == id) next(it) else it }
    }
}

class FakeMyStudio(private val dir: File) : MyStudio {
    val shelf = FakeShelf()
    val drafts = mutableMapOf<String, BookDraft>()
    private val photos = MutableStateFlow<Map<String, List<OwnPhoto>>>(emptyMap())
    var broken: String? = null

    override fun shelf(uid: String) = shelf
    override suspend fun draft(uid: String, book: String) = drafts[book]
    override suspend fun keep(uid: String, draft: BookDraft) { drafts[draft.book] = draft }
    override suspend fun drop(uid: String, book: String) { drafts -= book }
    override fun photos(uid: String, book: String) = photos.map { it[book].orEmpty() }
    override suspend fun import(uid: String, book: String, path: String, day: LocalDate?): OwnPhoto {
        check(path != broken) { "Không đọc được ảnh" }
        val photo = OwnPhoto(Shot(PhotoRef("own-$path"), "", day?.toString()), "/own/$path", Pixels(3000, 3000))
        photos.value += book to (photos.value[book].orEmpty() + photo)
        return photo
    }
    override suspend fun plan(uid: String, book: String, plan: Plan) = shelf.change(book) { it.copy(plan = plan) }
    override suspend fun delete(uid: String, book: String) {
        shelf.infos.value = shelf.infos.value.filterNot { it.id == book }
        photos.value -= book
    }
    override fun exports(uid: String, book: String) = File(dir, book)
    override suspend fun forget(uid: String) = Unit
}

class FakeGroupStudio : GroupStudio {
    val shelf = FakeShelf()
    val photos = mutableMapOf<String, TripPhoto>()
    val words = mutableMapOf<String, Words>()
    val asks = MutableStateFlow<List<Ask>>(emptyList())
    var active = setOf("j-an", "j-binh", "j-chi")
    var offline = false
    var opened = 0

    override fun shelf(uid: String, trip: String, me: TripMember): BookShelf {
        opened++
        return object : BookShelf by shelf {
            override fun books() = shelf.infos.map { all -> all.filter { me.canEdit || me.joinId in it.recipients } }
        }
    }
    override suspend fun fetch(uid: String, trip: String, items: List<Item>): Fetched {
        if (offline) throw java.io.IOException()
        val ids = items.map { it.id }.toSet()
        return Fetched(photos.filterKeys { it in ids }.toMap(), words.filterKeys { it in ids }.toMap())
    }
    override fun asks(uid: String, trip: String, book: String?): Flow<List<Ask>> =
        asks.map { all -> all.filter { if (book == null) it.owner == uid else it.book == book } }
    override suspend fun send(uid: String, trip: String, asks: List<Ask>) {
        check(asks.none { new -> this.asks.value.any { it.id == new.id } })
        this.asks.value += asks
    }
    override suspend fun answer(uid: String, trip: String, ask: String, state: ConsentState) {
        check(asks.value.single { it.id == ask }.owner == uid)
        asks.value = asks.value.map { if (it.id == ask) it.copy(state = state, updatedAt = it.updatedAt.plusSeconds(1)) else it }
    }
    override suspend fun finish(uid: String, trip: String, book: String, version: Int, recipients: Set<String>) =
        shelf.change(book) { check(it.version == version); it.copy(final = version, recipients = recipients) }
    override suspend fun standing(uid: String, trip: String, book: String, items: List<Item>) =
        Standing(shelf.infos.value.first { it.id == book }, active, asks.value.filter { it.book == book }, fetch(uid, trip, items))
    override suspend fun say(uid: String, trip: String, join: String, text: String) {
        if (text.isBlank()) words -= join else words[join] = Words(uid, text)
    }
}

class FakePress : Press {
    var tooLong: (Page, Int) -> Boolean = { _, _ -> false }
    var pixels = Pixels(5000, 5000)
    var during: suspend () -> Unit = {}
    val printed = mutableListOf<Pair<Book, Material>>()
    val given = mutableListOf<String>()
    val discarded = mutableListOf<String>()

    override suspend fun size(path: String) = pixels
    override fun overflows(book: Book, page: Page, line: Int, material: Material) = tooLong(page, line)
    override suspend fun print(book: Book, material: Material, out: File) {
        printed += book to material
        out.writeText("pdf")
        during()
    }
    override suspend fun copy(file: File, uri: String) {
        check(file.readText() == "pdf")
        given += uri
    }
    override suspend fun discard(uri: String) { discarded += uri }
}
