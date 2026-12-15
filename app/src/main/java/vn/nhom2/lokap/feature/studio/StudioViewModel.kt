package vn.nhom2.lokap.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripRepository
import vn.nhom2.lokap.domain.collab.canMakeBook
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.repository.AppException
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.shareable
import vn.nhom2.lokap.domain.twinshot.toPair

const val MAX_WORDS = 280

data class StudioUi(
    val trip: String? = null,
    val album: TripAlbum? = null,
    val books: List<BookInfo> = emptyList(),
    /** Yêu cầu dùng ảnh hoặc câu kể của mình. */
    val asks: List<Ask> = emptyList(),
    val material: Material = Material(),
    /** Câu kể của mình, rỗng là chưa viết. */
    val mine: String = "",
    val created: String? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    /** Mẫu Yêu xa: các buổi hẹn trong Nhật ký đôi. null là chưa kiểm. */
    val twin: TwinReadiness? = null
) {
    val canCreate get() = trip == null || album?.canMakeBook == true
    val canWrite get() = album != null && album.me.canSend && !album.info.closed
    /** Vì sao người này không làm sách mới được. null khi làm được hoặc album chưa tải. */
    val createBlocked: String? get() = when {
        canCreate || album == null -> null
        album.info.closed -> "Album đã đóng nên không làm sách mới được."
        else -> "Chỉ chủ album và chủ biên làm sách. Sách làm xong sẽ hiện ở đây để bạn xem." +
            if (canWrite) " Bạn có thể viết câu kể để đưa vào sách." else ""
    }
}

internal const val TWIN_CONSENT = "Cả hai cần đồng ý in hoặc xuất PDF trong Nhật ký đôi"

/**
 * Mẫu Yêu xa lấy trang đôi từ các buổi hẹn đã hoàn tất, ảnh máy không bắt buộc (làm bìa, xếp thêm).
 * [total] là số buổi đã xong, [usable] là số buổi cả hai đã cho in hoặc xuất PDF.
 */
data class TwinReadiness(val loading: Boolean = true, val total: Int = 0, val usable: Int = 0, val error: String? = null) {
    /** Tạo sách ngay từ các cặp ảnh, không cần chọn ảnh máy. */
    val fromPairs get() = !loading && error == null && usable > 0
    /** Chưa có buổi nào: chỉ còn cách chọn ảnh máy rồi tự xếp vào trang đôi, như trước khi có TwinShot. */
    val photosOnly get() = !loading && error == null && total == 0
    /** Có buổi hẹn nhưng chưa buổi nào dùng được, tạo sách sẽ bị từ chối. */
    val blocked get() = !loading && error == null && total > 0 && usable == 0
    val message: String get() = when {
        loading -> "Đang tìm buổi hẹn trong Nhật ký đôi…"
        error != null -> error
        total == 0 -> "Chưa có buổi hẹn nào hoàn tất trong Nhật ký đôi. Bạn vẫn có thể chọn ảnh từ máy và tự xếp vào trang đôi."
        usable == 0 -> TWIN_CONSENT
        else -> "$usable cặp ảnh từ buổi hẹn đã hoàn tất sẽ thành trang đôi. Ảnh từ máy không bắt buộc."
    }
}

internal fun denied(e: Throwable) =
    e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

internal fun studioError(e: Throwable): String = when {
    denied(e) -> "Không có quyền hoặc nội dung vừa thay đổi"
    e is IllegalStateException || e is IllegalArgumentException ->
        e.message?.takeIf { it.length < 80 && it.any { c -> c.code > 127 } } ?: "Không đọc được nội dung sách"
    e is FirebaseFirestoreException || e is java.io.IOException -> "Chưa kết nối được máy chủ. Thử lại sau."
    else -> "Có lỗi trên máy. Thử lại."
}

@HiltViewModel
class StudioViewModel @Inject constructor(
    private val auth: AuthRepository, private val mine: MyStudio, private val group: GroupStudio,
    private val trips: TripRepository,
    /** Nhật ký TwinShot cho mẫu 05. None = không có buổi nào, Studio chạy như cũ. */
    private val twin: TwinJournalReader = TwinJournalReader.None
) : ViewModel() {
    private val uid = auth.currentUser.value?.id
    private val state = MutableStateFlow(StudioUi())
    val ui = state.asStateFlow()
    private val pages = MutableStateFlow(1)
    private var watch: Job? = null
    private var follower: Job? = null
    private var fetching: Job? = null
    private var twinCheck: Job? = null

    init {
        viewModelScope.launch {
            auth.currentUser.first { uid == null || it?.id != uid }
            stop()
            state.value = StudioUi()
        }
    }

    private fun stop() = listOf(watch, follower, fetching, twinCheck).forEach { it?.cancel() }

    private suspend fun guard(block: suspend () -> Unit) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        state.update { it.copy(notice = studioError(e)) }
    }

    fun load(trip: String?) {
        if (uid == null || auth.currentUser.value?.id != uid) return
        stop()
        state.update { StudioUi(trip = trip, busy = it.busy) }
        watch = viewModelScope.launch {
            guard { if (trip == null) mine.shelf(uid).books().collect(::list) else observe(trip) }
        }
    }

    private fun list(books: List<BookInfo>) =
        state.update { it.copy(books = books.sortedByDescending { book -> book.updatedAt }) }

    private suspend fun observe(trip: String) {
        var access: Any? = null
        try {
            trips.observe(uid!!, trip, pages).collect { album ->
                val key = album?.let { it.me.joinId to it.me.role }
                if (key != access) {
                    access = key
                    follower?.cancel()
                    fetching?.cancel()
                    state.update { StudioUi(trip = trip, busy = it.busy) }
                }
                if (album == null) return@collect
                state.update { it.copy(album = album) }
                if (album.more && pages.value < 5) pages.value++
                if (follower?.isActive != true) follower = viewModelScope.launch {
                    launch { guard { group.asks(uid, trip, null).collect { asks -> state.update { it.copy(asks = asks) }; refresh() } } }
                    guard { group.shelf(uid, trip, album.me).books().collect(::list) }
                }
                refresh()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            follower?.cancel()
            fetching?.cancel()
            state.value = StudioUi(trip = trip,
                notice = if (denied(e)) "Bạn không còn trong chuyến đi này." else studioError(e))
        }
    }

    private suspend fun words(trip: String, album: TripAlbum): Map<String, Words> = group.fetch(uid!!, trip,
        album.members.filter { it.active }.map { Item(ItemKind.WORD, it.joinId, it.joinId) }).words

    private fun refresh() {
        val ui = state.value
        val album = ui.album ?: return
        fetching?.cancel()
        fetching = viewModelScope.launch {
            guard {
                val me = Item(ItemKind.WORD, album.me.joinId, album.me.joinId)
                val got = group.fetch(uid!!, ui.trip!!, (ui.asks.flatMap { it.page.items() } + me).distinct())
                state.update {
                    it.copy(mine = got.words[album.me.joinId]?.text.orEmpty(), material = Material(
                        got.photos.values.associate { photo -> PhotoRef(photo.id, photo.authorJoin) to photo.url },
                        got.words.mapValues { word -> word.value.text }))
                }
            }
        }
    }

    private fun run(block: suspend () -> Unit) {
        if (state.value.busy || uid == null || auth.currentUser.value?.id != uid) return
        state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            try {
                guard(block)
            } finally {
                state.update { it.copy(busy = false) }
            }
        }
    }

    /** [paths] chỉ dùng cho sách riêng. Sách nhóm lấy ảnh từ album. */
    fun create(template: Template, title: String, paper: Paper, paths: List<String>) = run {
        val ui = state.value
        val name = title.trim()
        require(name.isNotEmpty() && name.length <= 80) { "Đặt tên sách dưới 80 ký tự" }
        check(ui.canCreate) { "Chỉ chủ và chủ biên làm sách được" }
        val id = newId()
        if (ui.trip == null) {
            // Hỏi trước khi nhập ảnh máy để lỗi mạng không để lại ảnh trong một cuốn chưa được tạo.
            val pairs = if (template != Template.DISTANCE) emptyList() else {
                val entries = twin.entries(uid!!).getOrThrow()
                val eligible = entries.filter { it.shareable() }
                check(entries.isEmpty() || eligible.isNotEmpty()) { TWIN_CONSENT }
                eligible.sortedBy { it.day }.map { it.toPair() }
            }
            val shots = paths.mapNotNull { path ->
                try {
                    mine.import(uid!!, id, path).shot
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }.sortedBy { it.at ?: Long.MAX_VALUE }
            mine.shelf(uid!!).create(id, draftBook(template, name, paper, Source(shots = shots, pairs = pairs)))
            if (shots.size < paths.size) state.update { it.copy(notice = "${paths.size - shots.size} ảnh không đọc được") }
        } else {
            check(template.forGroup) { "Mẫu này chỉ dùng cho sách riêng" }
            val source = ui.album!!.source(words(ui.trip, ui.album).keys)
            group.shelf(uid!!, ui.trip, ui.album.me).create(id, draftBook(template, name, paper, source))
        }
        state.update { it.copy(created = id) }
    }

    /** Đọc lại Nhật ký đôi khi mở form mẫu Yêu xa, để form nói trước có bao nhiêu cặp ảnh. */
    fun checkTwin() {
        val me = uid ?: return
        if (auth.currentUser.value?.id != me) return
        twinCheck?.cancel()
        state.update { it.copy(twin = TwinReadiness()) }
        twinCheck = viewModelScope.launch {
            val found = try {
                val entries = twin.entries(me).getOrThrow()
                TwinReadiness(loading = false, total = entries.size, usable = entries.count { it.shareable() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Lỗi đọc nhật ký đã có câu tiếng Việt (ví dụ "Mất mạng").
                TwinReadiness(loading = false, error = (e as? AppException)?.message?.takeIf { it.isNotBlank() } ?: studioError(e))
            }
            state.update { it.copy(twin = found) }
        }
    }

    fun opened() = state.update { it.copy(created = null) }

    fun delete(book: String) = run { if (state.value.trip == null) mine.delete(uid!!, book) }

    fun answer(ask: String, reply: ConsentState) = run { group.answer(uid!!, state.value.trip!!, ask, reply) }

    fun say(text: String) = run {
        val ui = state.value
        if (!ui.canWrite) return@run
        group.say(uid!!, ui.trip!!, ui.album!!.me.joinId, text.trim().take(MAX_WORDS))
        refresh()
    }
}
