package vn.nhom2.lokap.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vn.nhom2.lokap.domain.collab.TripAlbum
import vn.nhom2.lokap.domain.collab.TripRepository
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.studio.*
import vn.nhom2.lokap.domain.twinshot.TwinEntry
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.TwinStanding
import vn.nhom2.lokap.domain.twinshot.TwinUse
import vn.nhom2.lokap.domain.twinshot.shareable
import vn.nhom2.lokap.domain.twinshot.toPair
import vn.nhom2.lokap.domain.twinshot.urls

data class BookUi(
    val info: BookInfo? = null,
    val book: Book? = null,
    /** Bản trên máy chủ mà [book] đang dựa vào. */
    val base: Int = 0,
    val personal: Boolean = true,
    val canEdit: Boolean = false,
    /** Có vai trò biên tập, kể cả khi album đã đóng nên không sửa được nữa. */
    val editor: Boolean = false,
    /** Không có sách này, hoặc người này không được xem. Cố ý không phân biệt. */
    val missing: Boolean = false,
    val dirty: Boolean = false,
    val undo: Boolean = false,
    val trial: Book? = null,
    val old: Book? = null,
    /** Trang đang mở để sửa, chưa vào [book] cho tới khi xong. */
    val page: Page? = null,
    /** Các trang hai bên cùng sửa. Khác null là đang chờ chọn. */
    val clash: Set<String>? = null,
    val material: Material = Material(),
    val source: Source = Source(),
    /** Lần vào → tên hiển thị. */
    val names: Map<String, String> = emptyMap(),
    val purpose: UsagePurpose? = null,
    val verdicts: List<Verdict> = emptyList(),
    val issues: List<Issue> = emptyList(),
    /** PDF đã sẵn sàng để chọn chỗ lưu. */
    val file: Boolean = false,
    val busy: Boolean = false,
    val notice: String? = null
)

@HiltViewModel
class BookViewModel @Inject constructor(
    private val auth: AuthRepository, private val mine: MyStudio, private val group: GroupStudio,
    private val trips: TripRepository, private val press: Press,
    /** Nhật ký TwinShot (mẫu 05). None = sách không có ảnh TwinShot nào dùng được, như trước 5c. */
    private val twin: TwinJournalReader = TwinJournalReader.None
) : ViewModel() {
    private class Rival(val version: Int, val book: Book)

    private val uid = auth.currentUser.value?.id
    private val state = MutableStateFlow(BookUi())
    val ui = state.asStateFlow()

    private var id = ""
    private var trip: String? = null
    private var shelf: BookShelf? = null
    private var saved: Book? = null
    private var rival: Rival? = null
    private val past = ArrayDeque<Book>()
    private val pages = MutableStateFlow(1)

    private var album: TripAlbum? = null
    private var own: List<OwnPhoto> = emptyList()
    private var fetched = Fetched()
    private var asks: List<Ask> = emptyList()
    private val sizes = mutableMapOf<String, Pixels?>()
    /** Lần xuất gần nhất và đúng nội dung đã vẽ. Màn có thể nạp lại trong lúc chọn chỗ lưu. */
    private var exported: Pair<ExportJob, Book>? = null
    /** Buổi TwinShot của cặp đang mở, chỉ để hiện ảnh trong sách riêng. Quyền in/xuất luôn hỏi lại qua [standing]. */
    private var twinEntries: List<TwinEntry> = emptyList()
    private var twinAsked: Set<String> = emptySet()
    private data class TwinReview(
        val sessions: Set<String>, val purpose: UsagePurpose, val result: Map<String, TwinStanding>
    )
    private var twinChecked: TwinReview? = null

    private var watch: Job? = null
    private var follower: Job? = null
    private var fetching: Job? = null
    private var checking: Job? = null

    init {
        viewModelScope.launch {
            auth.currentUser.first { uid == null || it?.id != uid }
            listOf(watch, follower, fetching, checking).forEach { it?.cancel() }
            hold()
            forget()
            state.value = BookUi(missing = true)
        }
        // Nháp chỉ bỏ khi sách khớp lại bản đã lưu. Màn bị xoá vì mất quyền hay mất mạng thì nháp vẫn còn.
        viewModelScope.launch {
            var kept = false
            state.map { ui -> ui.book?.takeIf { ui.canEdit }?.let { Triple(ui.base, it, ui.dirty) } }
                .distinctUntilChanged().collect { current ->
                    val (base, book, dirty) = current ?: return@collect
                    if (dirty || kept) withContext(NonCancellable) {
                        guard { if (dirty) mine.keep(uid!!, BookDraft(id, base, book)) else mine.drop(uid!!, id) }
                    }
                    kept = dirty
                }
        }
    }

    private suspend fun guard(block: suspend () -> Unit) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        state.update { it.copy(notice = studioError(e)) }
    }

    /** Giữ phần đang sửa, kể cả trang đang gõ dở, trước khi màn bị xoá vì mất mạng hay đổi quyền. */
    private suspend fun hold() {
        val ui = state.value
        if (!ui.canEdit || ui.book == null) return
        val book = ui.page?.let(ui.book::replace) ?: ui.book
        if (book != saved) withContext(NonCancellable) { guard { mine.keep(uid!!, BookDraft(id, ui.base, book)) } }
    }

    private fun forget() {
        shelf = null; saved = null; rival = null; album = null
        own = emptyList(); fetched = Fetched(); asks = emptyList()
        twinEntries = emptyList(); twinAsked = emptySet(); twinChecked = null
        past.clear()
    }

    fun open(book: String, tripId: String?) {
        if (uid == null || id.isNotEmpty() || auth.currentUser.value?.id != uid) return
        id = book
        trip = tripId
        state.update { it.copy(personal = tripId == null) }
        watch = viewModelScope.launch {
            guard { if (tripId == null) openMine() else openShared(tripId) }
        }
    }

    private suspend fun CoroutineScope.openMine() {
        launch { guard { mine.photos(uid!!, id).collect { own = it; show() } } }
        guard { follow(mine.shelf(uid!!), editor = true, closed = false) }
    }

    private suspend fun CoroutineScope.openShared(t: String) {
        var access: Any? = null
        try {
            trips.observe(uid!!, t, pages).collect { next ->
                val key = next?.let { Triple(it.me.joinId, it.me.role, it.info.closed) }
                if (key != access) {
                    access = key
                    follower?.cancel()
                    fetching?.cancel()
                    hold()
                    forget()
                    state.update { BookUi(personal = false, purpose = it.purpose, busy = it.busy, notice = it.notice) }
                }
                album = next ?: return@collect
                if (next.more && pages.value < MAX_PAGES) pages.value++
                if (follower?.isActive != true) follower = launch {
                    if (next.me.canEdit) launch { guard { group.asks(uid, t, id).collect { asks = it; check() } } }
                    guard { follow(group.shelf(uid, t, next.me), next.me.canEdit, next.info.closed) }
                }
                refresh()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            follower?.cancel()
            hold()
            forget()
            // Không nói rõ sách có tồn tại hay không.
            state.value = BookUi(personal = false, missing = true, notice = if (denied(e)) null else studioError(e))
        }
    }

    private suspend fun follow(source: BookShelf, editor: Boolean, closed: Boolean) {
        val edit = editor && !closed
        shelf = source
        source.books().collect { list ->
            val info = list.find { it.id == id }
            state.update { it.copy(info = info, missing = info == null, canEdit = edit && info != null, editor = editor) }
            if (info == null) return@collect
            if (saved == null) load(source, if (editor) info.version else info.final, edit) else catchUp()
            check()
        }
    }

    private suspend fun load(source: BookShelf, number: Int, edit: Boolean) {
        val draft = if (edit) mine.draft(uid!!, id) else null
        val base = draft?.base ?: number
        val content = source.read(id, base)
        saved = content
        show(draft?.content ?: content, base)
        refresh()
    }

    /** Người khác vừa lưu mà mình chưa sửa gì thì chuyển sang bản mới luôn. */
    private suspend fun catchUp() {
        val info = state.value.info ?: return
        val source = shelf ?: return
        val editor = album?.me?.canEdit != false
        val number = if (editor) info.version else info.final
        // Danh sách có thể tới chậm hơn lệnh lưu của mình: không lùi về bản cũ.
        if (editor && number < state.value.base) return
        // Đang sửa dở một trang thì giữ nguyên bản gốc, lúc lưu sẽ gộp hoặc hỏi.
        if (state.value.dirty || state.value.busy || state.value.page != null || number == state.value.base) return
        val next = source.read(id, number)
        if (state.value.dirty || state.value.page != null || shelf !== source) return
        saved = next
        past.clear()
        show(next, number)
        refresh()
    }

    private fun show(book: Book? = state.value.book, base: Int = state.value.base) {
        val group = album
        val photos = group?.photos.orEmpty() + fetched.photos.values
        val words = fetched.words.mapValues { it.value.text }
        val books = if (trip == null) listOfNotNull(book, state.value.trial, state.value.old) else emptyList()
        val sessions = books.flatMapTo(mutableSetOf()) { it.twinSessions() }
        val twins = twinEntries.filter { it.sessionId in sessions }
        val visible = twins.mapTo(mutableSetOf()) { it.sessionId }
        val material = if (trip == null) Material(
            own.associate { it.shot.ref to it.path } + buildMap { twins.forEach { putAll(it.urls()) } },
            buildMap { books.forEach { putAll(it.twinWords(visible)) } }
        )
            else Material(photos.associate { PhotoRef(it.id, it.authorJoin) to it.url }, words, BookQr.text(trip!!, id))
        state.update { ui ->
            ui.copy(book = book, base = base, dirty = book != null && book != saved, undo = past.isNotEmpty(),
                material = material,
                source = group?.source(words.keys) ?: Source(shots = own.map { it.shot }, pairs = twins.map { it.toPair() }),
                names = group?.members?.associate { it.joinId to it.name } ?: twinNames(sessions))
        }
        check()
        if (trip == null) loadTwins(sessions)
    }

    /** Đọc nhật ký một lần cho các buổi mới xuất hiện trong sách, rồi vẽ lại với URL vừa đọc. */
    private fun loadTwins(sessions: Set<String>) {
        val missing = sessions - twinAsked
        if (missing.isEmpty()) return
        twinAsked += missing
        fetching?.cancel()
        fetching = viewModelScope.launch {
            twin.entries(uid!!).onSuccess { entries ->
                twinEntries = entries.filter { it.sessionId in twinAsked && it.shareable() }.sortedBy { it.day }
                show()
            }.onFailure {
                if (it is CancellationException) throw it
                twinAsked = twinEntries.mapTo(mutableSetOf()) { entry -> entry.sessionId }
                state.update { ui -> ui.copy(notice = "Chưa tải được nhật ký đôi. Kiểm tra kết nối mạng.") }
            }
        }
    }

    /** Quyền của các buổi TwinShot trên trang. [fresh] = hỏi lại máy chủ (lúc xuất); màn kiểm tra dùng lại kết quả cũ. */
    private suspend fun standing(book: Book, purpose: UsagePurpose, fresh: Boolean): Map<String, TwinStanding> {
        val sessions = book.twinPrinted()
        if (sessions.isEmpty()) return emptyMap()
        twinChecked?.takeIf { !fresh && it.sessions == sessions && it.purpose == purpose }?.let { return it.result }
        val now = twin.standing(uid!!, sessions, purpose).getOrElse {
            if (it is CancellationException) throw it
            return sessions.associateWith { TwinStanding(TwinUse.GONE) }
        }
        twinChecked = TwinReview(sessions, purpose, now)
        val gone = sessions.filterTo(mutableSetOf()) { now[it] == null || now[it]?.use == TwinUse.GONE }
        if (gone.isNotEmpty()) {
            // Không để ảnh, lời nhắn và nguồn thử mẫu cũ trên màn sau khi rút ảnh hoặc đóng liên kết.
            twinEntries = twinEntries.filterNot { it.sessionId in gone }
            state.update { it.withoutTwins(gone) }
        }
        return now
    }

    /** Ảnh ngoài phần album đã tải và câu kể được hỏi riêng theo quyền của chính người xem. */
    private fun refresh() {
        show()
        val t = trip ?: return
        val group = album ?: return
        val known = group.photos.map { it.id }.toSet()
        fetched = fetched.copy(photos = fetched.photos - known)
        val ui = state.value
        val needed = listOfNotNull(ui.book, ui.trial, ui.old).flatMap { it.photos() }.distinct()
            .filter { it.id !in known && it.join.isNotEmpty() }.map { Item(ItemKind.PHOTO, it.id, it.join) }
        val joins = group.members.filter { it.active }.map { Item(ItemKind.WORD, it.joinId, it.joinId) }
        fetching?.cancel()
        fetching = viewModelScope.launch {
            guard {
                fetched = this@BookViewModel.group.fetch(uid!!, t, needed + joins)
                show()
            }
        }
    }

    private fun recipients(): Set<String> {
        val active = album?.members.orEmpty().filter { it.active }.map { it.joinId }.toSet()
        val info = state.value.info ?: return active
        return if (info.final == state.value.base && !state.value.dirty) info.recipients intersect active else active
    }

    private fun live(): Live {
        val photos = album?.photos.orEmpty().associateBy { it.id } + fetched.photos
        return Fetched(photos, fetched.words).live()
    }

    private fun check() {
        val ui = state.value
        val book = ui.book ?: return
        val purpose = ui.purpose ?: return
        checking?.cancel()
        checking = viewModelScope.launch {
            val verdicts = if (trip == null) book.twinVerdicts(standing(book, purpose, fresh = false)) else book.verdicts(purpose, recipients(), live(), asks)
            val issues = inspect(book, verdicts, ui.material)
            state.update { it.copy(verdicts = verdicts, issues = issues) }
        }
    }

    private suspend fun inspect(book: Book, verdicts: List<Verdict>, material: Material): List<Issue> {
        for (ref in book.photos()) material.photos[ref]?.let { path ->
            if (path !in sizes) press.size(path)?.let { sizes[path] = it }
        }
        return book.check(verdicts, { sizes[material.photos[it]] }) { page, line -> press.overflows(book, page, line, material) }
    }

    private fun free() = !state.value.busy && uid != null && auth.currentUser.value?.id == uid

    private fun run(block: suspend () -> Unit) {
        if (!free()) return
        state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            try {
                guard(block)
            } finally {
                state.update { it.copy(busy = false) }
            }
            guard(::catchUp)
        }
    }

    private fun put(next: Book) {
        val now = state.value.book ?: return
        if (!state.value.canEdit || next == now) return
        past.addLast(now)
        if (past.size > MAX_UNDO) past.removeFirst()
        state.update { it.copy(file = false) }
        show(next)
    }

    fun change(edit: (Book) -> Book) {
        val ui = state.value
        if (ui.busy || ui.trial != null || ui.old != null || ui.clash != null) return
        put(edit(ui.book ?: return))
    }

    fun edit(page: String) = state.update { it.copy(page = if (it.canEdit && !it.busy) it.book?.page(page) else null) }
    fun sketch(page: Page) = state.update { if (it.page?.id == page.id) it.copy(page = page) else it }
    /** Đưa trang đang sửa vào sách. [close] false dùng khi app bị đẩy xuống nền. */
    fun keepPage(close: Boolean) {
        val page = state.value.page ?: return
        if (state.value.busy) return
        change { it.replace(page) }
        if (!close) return
        state.update { it.copy(page = null) }
        viewModelScope.launch { guard(::catchUp) }
    }

    fun undo() {
        if (state.value.busy || state.value.clash != null) return
        show(past.removeLastOrNull() ?: return)
    }

    fun save() = run { store() }

    private suspend fun store() {
        val source = shelf ?: return
        if (!state.value.canEdit) return
        repeat(MAX_TRIES) {
            val book = state.value.book ?: return
            if (book == saved) return
            val base = state.value.base
            val newer = source.save(id, base, book)
            if (newer == null) {
                saved = book
                show(book, base + 1)
                return
            }
            val theirs = source.read(id, newer)
            when (val result = merge(saved!!, book, theirs)) {
                is Merge.Clash -> {
                    rival = Rival(newer, theirs)
                    state.update { it.copy(clash = result.pages) }
                    return
                }
                is Merge.Done -> {
                    saved = theirs
                    past.clear()
                    show(result.book, newer)
                }
            }
        }
        error("Nhiều người đang lưu cùng lúc. Thử lại.")
    }

    /** Bản kia vẫn nằm trong Lịch sử dù chọn bên nào. */
    fun settle(prefer: Side) = run {
        val other = rival ?: return@run
        val result = merge(saved!!, state.value.book!!, other.book, prefer) as Merge.Done
        saved = other.book
        rival = null
        past.clear()
        state.update { it.copy(clash = null) }
        show(result.book, other.version)
        store()
    }

    fun tryTemplate(to: Template) {
        val ui = state.value
        if (!ui.canEdit || ui.busy || (!ui.personal && !to.forGroup)) return
        state.update { it.copy(trial = it.book?.retemplate(to, it.source)) }
        refresh()
    }
    fun cancelTrial() = state.update { it.copy(trial = null) }
    fun applyTrial() {
        val next = state.value.trial ?: return
        cancelTrial()
        change { next }
    }

    fun look(version: Int) = run {
        val old = shelf?.read(id, version)
        state.update { it.copy(old = old) }
        refresh()
    }
    fun closeOld() = state.update { it.copy(old = null) }
    /** Ảnh thêm sau bản cũ vào khay, không mất. */
    fun restore() {
        val old = state.value.old ?: return
        closeOld()
        change { old.collect(it.photos()) }
    }

    fun review(purpose: UsagePurpose) {
        twinChecked = null
        state.update { it.copy(purpose = purpose, file = false) }
        refresh()
    }

    private fun settled(): Boolean = state.value.run { canEdit && book != null && !dirty && clash == null }

    fun ask() = run {
        val t = trip ?: return@run
        val purpose = state.value.purpose ?: return@run
        check(settled()) { "Lưu sách trước khi xin duyệt" }
        val list = state.value.book!!.missing(id, purpose, recipients(), live(), asks, uid!!)
        if (list.isNotEmpty()) group.send(uid, t, list)
        state.update { it.copy(notice = if (list.isEmpty()) "Không còn mục nào cần xin" else "Đã gửi ${list.size} yêu cầu") }
    }

    /** Người nhận là thành viên đang ở trong nhóm lúc chốt. */
    fun finish() = run {
        val t = trip ?: return@run
        check(settled()) { "Lưu sách trước khi chốt" }
        val active = album!!.members.filter { it.active }.map { it.joinId }.toSet()
        group.finish(uid!!, t, id, state.value.base, active)
        state.update { it.copy(notice = "Đã chốt bản ${it.base}") }
    }

    /** Hỏi lại máy chủ mỗi lần gọi. Trả về cả ảnh và câu kể vừa đọc để vẽ đúng thứ đã kiểm. */
    private suspend fun gate(book: Book, version: Int, purpose: UsagePurpose): Pair<List<Issue>, Material> {
        val t = trip ?: return mineGate(book, purpose)
        val now = group.standing(uid!!, t, id, book.pages.flatMap { it.items() })
        check(now.info.final == version) { "Sách vừa được sửa. Chốt lại trước khi xuất." }
        val material = Material(now.fetched.photos.values.associate { PhotoRef(it.id, it.authorJoin) to it.url },
            now.fetched.words.mapValues { it.value.text }, BookQr.text(t, id))
        return inspect(book, book.verdicts(purpose, now.recipients, now.fetched.live(), now.asks), material) to material
    }

    /** Sách riêng: chỉ ảnh TwinShot cần hỏi. URL lấy từ đúng lần hỏi quyền này để in đúng thứ đã kiểm. */
    private suspend fun mineGate(book: Book, purpose: UsagePurpose): Pair<List<Issue>, Material> {
        val base = state.value.material
        if (book.twinPrinted().isEmpty()) return inspect(book, emptyList(), base) to base
        val now = standing(book, purpose, fresh = true)
        val verdicts = book.twinVerdicts(now)
        val allowed = now.filterValues { it.use == TwinUse.OK }
        val urls = buildMap { allowed.values.forEach { putAll(it.urls) } }
        val material = Material(base.photos.filterKeys { it.twinSession() == null } + urls, book.twinWords(allowed.keys))
        state.update { it.copy(verdicts = verdicts) }
        return inspect(book, verdicts, material) to material
    }

    private fun exporter(book: Book, target: ExportJob): BookExport {
        var material = Material()
        return BookExport(mine.exports(uid!!, id), {
            val (issues, fresh) = gate(book, target.version, target.purpose)
            material = fresh
            issues
        }) { file -> press.print(book, material, file) }
    }

    private fun report(result: Exported) {
        state.update { ui ->
            when (result) {
                is Exported.Ready -> ui.copy(file = true)
                is Exported.Blocked -> ui.copy(file = false, issues = result.issues.ifEmpty { ui.issues },
                    notice = if (result.issues.isEmpty()) "Xuất lại tệp rồi lưu" else "Chưa xuất được. Xem các trang cần sửa.")
            }
        }
    }

    fun export() = run {
        val ui = state.value
        val book = ui.book ?: return@run
        val purpose = ui.purpose ?: return@run
        state.update { it.copy(file = false) }
        check(!ui.dirty && ui.clash == null) { "Lưu sách trước khi xuất" }
        check(ui.personal || album?.me?.canEdit == true) { "Chỉ chủ và chủ biên xuất được" }
        check(ui.personal || ui.info?.final == ui.base) { "Chốt sách trước khi xuất" }
        // Lời nhắn TwinShot thuộc bản sách này. BookExport vẫn hỏi quyền trước và sau khi vẽ.
        val words = if (ui.personal) book.twinWords(book.twinPrinted()) else gate(book, ui.base, purpose).second.words
        val target = ExportJob(id, ui.base, purpose, words.toSortedMap().toString())
        exported = target to book
        report(exporter(book, target).run(target))
    }

    /** [uri] là tệp trống hệ thống vừa tạo: hoặc chép PDF vào, hoặc xoá đi. */
    fun deliver(uri: String) {
        val last = exported
        if (last != null && free()) return run { give(last.first, last.second, uri) }
        // App bị tắt khi hộp Lưu đang mở nên không còn lần xuất nào.
        state.update { it.copy(notice = "Xuất lại tệp rồi lưu") }
        viewModelScope.launch { press.discard(uri) }
    }

    private suspend fun give(target: ExportJob, book: Book, uri: String) {
        val result = try {
            // Máy có thể cắt mạng của app ở nền: đợi sách nạp lại rồi mới hỏi quyền.
            withTimeoutOrNull(RELOAD_WAIT) { state.first { it.book != null || it.missing } }
            // Sách nhóm: gate() so với bản đã chốt. Màn vừa nạp lại nên không dựa vào ui.file.
            val ui = state.value
            check(!ui.personal || (ui.file && ui.base == target.version && !ui.dirty && ui.purpose == target.purpose)) {
                "Sách vừa thay đổi. Xuất lại trước khi lưu."
            }
            exporter(book, target).deliver(target) { press.copy(it, uri) }
        } catch (e: Exception) {
            withContext(NonCancellable) { press.discard(uri) }
            throw e
        }
        if (result is Exported.Blocked) press.discard(uri)
        report(result)
        if (result is Exported.Ready) state.update { it.copy(notice = "Đã lưu PDF") }
    }

    private suspend fun bring(paths: List<String>, day: LocalDate? = null): List<OwnPhoto> =
        paths.mapNotNull { path ->
            try {
                mine.import(uid!!, id, path, day)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }.also { if (it.size < paths.size) state.update { ui -> ui.copy(notice = "${paths.size - it.size} ảnh không đọc được") } }

    fun add(paths: List<String>) = run {
        if (trip != null) return@run
        val photos = bring(paths)
        put(state.value.book!!.collect(photos.map { it.shot.ref }))
    }

    /** Chỉ đổi cho lần chụp sau. Trang đã có giữ ảnh mốc cũ. */
    fun anchor(photo: PhotoRef, every: Every?) = run {
        if (trip != null) return@run
        val day = own.find { it.shot.ref == photo }?.shot?.day.orEmpty()
        mine.plan(uid!!, id, Plan(photo, day, every, LocalDate.now().toString()))
    }

    fun retake(path: String) = run {
        val plan = state.value.info?.plan
        if (trip != null || plan == null) return@run
        val today = LocalDate.now()
        val photo = bring(listOf(path), today).firstOrNull() ?: return@run
        put(state.value.book!!.retake(plan.anchor, plan.anchorDay, photo.shot.ref, today))
    }

    private companion object {
        const val MAX_UNDO = 50
        const val RELOAD_WAIT = 10_000L
        const val MAX_TRIES = 3
        const val MAX_PAGES = 5
    }
}
