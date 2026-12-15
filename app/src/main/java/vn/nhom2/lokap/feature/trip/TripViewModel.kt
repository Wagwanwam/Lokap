package vn.nhom2.lokap.feature.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.repository.AuthRepository

data class SelectedImage(val path: String, val id: String = tripId())
data class TripUi(
    val home: TripHome? = null,
    val album: TripAlbum? = null,
    val invite: TripInvite? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    val qr: String? = null,
    val qrUntil: Instant? = null,
    val offline: Boolean = false,
    val drafts: List<TripDraft> = emptyList(),
    val targets: List<TripTarget> = emptyList(),
    val selection: List<SelectedImage> = emptyList(),
    /** Bìa mình chọn mà máy chủ chưa nhận, hoặc bị người khác lưu trước. */
    val cover: CoverDraft? = null,
    /** null là chưa tải. */
    val votes: Map<String, String>? = null
)

sealed interface TripAction {
    data class Save(val info: TripInfo, val create: Boolean) : TripAction
    data class Stage(val item: TripStage, val create: Boolean) : TripAction
    /** [name] null là tạo mã QR. */
    data class Invite(val name: String?, val term: InviteTerm) : TripAction
    data class Revoke(val key: String) : TripAction
    data class Decide(val applicant: Application, val allow: Boolean) : TripAction
    data class Role(val member: TripMember, val role: String?) : TripAction
    data class History(val item: HistoryRequest, val recipient: String, val dismiss: Boolean) : TripAction
    data class Share(val photo: TripPhoto, val recipient: TripMember, val allow: Boolean) : TripAction
    data class Photo(val item: TripPhoto, val keep: Boolean?) : TripAction
    data class Choose(val files: List<SelectedImage>) : TripAction
    data class Send(val stage: String, val date: String) : TripAction
    data class Retry(val draft: TripDraft, val target: TripTarget, val stage: String) : TripAction
    data class Stop(val key: String, val discard: Boolean) : TripAction
    data class Withdraw(val item: KeptPhoto) : TripAction
    data object Toggle : TripAction
    /** null là rút đề nghị đang chờ. */
    data class Offer(val to: TripMember?) : TripAction
    data class Answer(val accept: Boolean) : TripAction
    data object Close : TripAction
    /** [base] là bản bìa người chọn thấy lúc mở màn, không phải bản mới nhất. */
    data class Cover(val photo: String, val authorJoin: String, val author: String, val base: Int) : TripAction {
        constructor(photo: TripPhoto, base: Int) : this(photo.id,photo.authorJoin,photo.author,base)
        constructor(draft: CoverDraft, base: Int) : this(draft.photo,draft.authorJoin,draft.author,base)
    }
    data object DropCover : TripAction
    data object Votes : TripAction
    /** Bầu lại đúng ảnh đang bầu là bỏ phiếu. */
    data class Vote(val photo: TripPhoto) : TripAction
    data object AskPrint : TripAction
    data class AnswerPrint(val state: ConsentState) : TripAction
    data object HideQr : TripAction
    data object Join : TripAction
    data object More : TripAction
}

sealed interface TripEffect {
    data class Open(val id: String) : TripEffect
    data object Back : TripEffect
}

@HiltViewModel
class TripViewModel @Inject constructor(
    private val repository: TripRepository, private val auth: AuthRepository,
    private val queue: TripQueue
) : ViewModel() {
    private val uid = auth.currentUser.value?.id
    private val state = MutableStateFlow(TripUi())
    val ui = state.asStateFlow()
    private val events = Channel<TripEffect>(Channel.BUFFERED)
    val effects = events.receiveAsFlow()
    private var watch: Job? = null
    private var work: Job? = null
    private val pages = MutableStateFlow(1)
    private var current: String? = null

    private var received: String? = null
    private var local: Job? = null
    private var ticketKey: String? = null
    private var resumed = false

    fun receiveComposer(path: String) {
        if (received == path || state.value.busy) return
        received = path
        onAction(TripAction.Choose(listOf(SelectedImage(path))))
    }

    fun network(online: Boolean) {
        if (auth.currentUser.value?.id != uid) return
        val wasOffline = state.value.offline
        if (!online) {
            watch?.cancel()
            state.update { it.copy(offline=true,album=null,home=null,invite=null,qr=null) }
        } else if (wasOffline) {
            state.update { it.copy(offline=false) }
            if (resumed) load(current,ticketKey)
        }
    }

    init {
        if (uid != null) local = viewModelScope.launch {
            combine(queue.drafts(uid),queue.targets(uid),::Pair)
                .catch { state.update { it.copy(notice="Chưa đọc được nháp trên máy") } }
                .collect { (rows,targets) ->
                    if (auth.currentUser.value?.id != uid) return@collect
                    val sent = rows.any { it.status == DraftStatus.SENT }
                    val byKey = rows.associateBy { it.key }
                    state.update { ui ->
                        // Room có thể chưa phát đủ các ảnh vừa chọn trong cùng một lượt.
                        val previous = ui.drafts.mapTo(mutableSetOf()) { it.key }
                        val selected = ui.selection.filter { image ->
                            val row = byKey[image.id]
                            if (row == null) image.id !in previous else row.status == DraftStatus.LOCAL
                        }
                        ui.copy(drafts=rows.filter { it.status != DraftStatus.SENT },selection=selected,
                            targets=targets,notice=if (sent) "Đã gửi ảnh" else ui.notice)
                    }
                }
        }
        viewModelScope.launch {
            auth.currentUser.first { uid == null || it?.id != uid }
            watch?.cancel()
            work?.cancel()
            local?.cancel()
            state.value = TripUi()
            events.send(TripEffect.Back)
        }
    }

    private fun error(e: Throwable): String = when {
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Không có quyền hoặc lời mời không còn hiệu lực"
        e is DateTimeParseException || e is java.time.DateTimeException -> "Kiểm tra ngày và múi giờ"
        e is IllegalStateException || e is IllegalArgumentException ->
            e.message?.takeIf { it.length < 80 && it.any { c -> c.code > 127 } } ?: "Kiểm tra thông tin đã nhập"
        else -> "Chưa kết nối được máy chủ. Thử lại sau."
    }

    /** Lần trước mất phản hồi nhưng máy chủ đã nhận: bỏ bản giữ trên máy, không hỏi lại. */
    private suspend fun settleCover(user: String, id: String) {
        val album = state.value.album ?: return
        val draft = state.value.cover ?: return
        if (draft.against(album.info.cover,album.cover) == CoverState.SAVED) try {
            queue.holdCover(user,id,null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Còn bản giữ thì lần mở sau dọn tiếp, không được làm hỏng việc xem album.
        }
    }

    fun load(id: String? = null, key: String? = null) {
        val user = uid ?: return
        if (auth.currentUser.value?.id != user) return
        watch?.cancel()
        if (current != id) pages.value = 1
        current = id
        ticketKey = key
        resumed = true
        state.update { it.copy(album=null,invite=null,home=null,notice=null,qr=null,cover=null,votes=null) }
        if (state.value.offline) return
        watch = viewModelScope.launch {
            try {
                when {
                    id != null -> {
                        launch {
                            queue.cover(user,id).catch { emit(null) }.collect { draft ->
                                state.update { it.copy(cover=draft) }
                                settleCover(user,id)
                            }
                        }
                        repository.observe(user,id,pages).collect { album ->
                            state.update { it.copy(album=album) }
                            if (album == null) return@collect
                            settleCover(user,id)
                            val target = album.takeIf { it.me.canSend && !it.info.locked }?.target()
                            if (state.value.targets.find { it.trip == id } != target) queue.remember(user,target,id)
                        }
                    }
                    key != null -> {
                        val ticket = repository.invitation(user,key)
                        state.update { it.copy(invite=ticket) }
                    }
                    else -> {
                        val result = repository.home(user)
                        state.update { it.copy(home=result) }
                        val covers = try {
                            repository.covers(user,result.albums)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            return@launch
                        }
                        state.update { it.copy(home=it.home?.copy(covers=covers)) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(album=null,notice=error(e)) }
                if (id != null && e is FirebaseFirestoreException &&
                    e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    queue.remember(user,null,id)
                    state.update { it.copy(notice="Bạn không còn trong chuyến đi này.") }
                }
            }
        }
    }

    fun pause() {
        resumed = false
        watch?.cancel()
        state.update { it.copy(album=null,home=null,invite=null,qr=null) }
    }

    fun onAction(action: TripAction) {
        val user = uid ?: return
        if (user != auth.currentUser.value?.id || state.value.busy) return
        val album = state.value.album
        val t = album?.info?.id.orEmpty()
        when (action) {
            TripAction.More -> {
                if (album?.more != true) return
                // Ẩn nút tới khi trang mới về, bấm liền tay không tải dư trang
                state.update { it.copy(album=it.album?.copy(more=false)) }
                pages.value++
                return
            }
            TripAction.HideQr -> { state.update { it.copy(qr=null) }; return }
            else -> Unit
        }
        state.update { it.copy(busy=true, notice=null) }
        work = viewModelScope.launch {
            try {
                val message = when (action) {
                    is TripAction.Save -> {
                        repository.save(user,action.info,action.create)
                        if (action.create) events.send(TripEffect.Open(action.info.id))
                        "Đã lưu album"
                    }
                    is TripAction.Stage -> {
                        repository.saveStage(user,t,action.item,action.create)
                        "Đã lưu chặng"
                    }
                    is TripAction.Invite -> {
                        val until = checkNotNull(checkNotNull(album).info.inviteUntil(action.term,Instant.now())) {
                            "Chuyến đi đã kết thúc, hãy chọn hạn khác"
                        }
                        val raw = TripQr.create()
                        repository.invite(user,t,checkNotNull(TripQr.digest(raw)),action.name.orEmpty(),until)
                        if (action.name == null) state.update { it.copy(qr=raw,qrUntil=until) }
                        "Đã tạo lời mời"
                    }
                    is TripAction.Revoke -> {
                        repository.revoke(user,action.key)
                        state.update { it.copy(qr=null) }
                        "Đã thu hồi"
                    }
                    TripAction.Join -> {
                        val ticket = checkNotNull(state.value.invite)
                        repository.join(user,ticket)
                        events.send(TripEffect.Open(ticket.tripId))
                        "Đã vào album"
                    }
                    is TripAction.Decide -> {
                        repository.decide(user,t,action.applicant,action.allow)
                        "Đã xử lý yêu cầu"
                    }
                    is TripAction.Role -> {
                        repository.change(user,t,action.member,action.role)
                        "Đã cập nhật thành viên"
                    }
                    is TripAction.History -> {
                        repository.history(user,t,action.item,action.recipient,action.dismiss)
                        if (action.dismiss) "Đã đóng yêu cầu" else "Đã hỏi, đang chờ"
                    }
                    is TripAction.Share -> {
                        repository.grant(user,t,action.photo,action.recipient,action.allow)
                        if (action.allow) "Đã cấp quyền xem ảnh" else "Đã rút quyền xem"
                    }
                    is TripAction.Photo -> {
                        repository.updatePhoto(user,t,action.item,action.keep)
                        if (action.keep == null) "Đã rút ảnh" else "Đã cập nhật ảnh"
                    }
                    is TripAction.Choose -> {
                        val target = album?.target() ?: state.value.targets.find { it.trip == current }
                        val ready = action.files.map { image ->
                            val local = queue.prepare(user,image.id,image.path,target)
                            SelectedImage(local.path,local.key)
                        }
                        state.update { it.copy(selection=ready) }
                        "Chỉ lưu trên máy này."
                    }
                    is TripAction.Send -> {
                        val opened = checkNotNull(album)
                        require(opened.me.canSend && !opened.info.locked)
                        val taken = action.date.takeIf { it.isNotBlank() }?.let {
                            LocalDate.parse(it).atStartOfDay(ZoneId.of(opened.info.zone)).toInstant().toEpochMilli()
                        }
                        val files = state.value.selection
                        require(files.isNotEmpty())
                        val common = opened.info.defaultStage
                        val group = if (opened.stages.isEmpty() && action.stage == common.id) {
                            repository.ensureDefaultStage(user,opened.info)
                            opened.copy(stages=listOf(common))
                        } else opened
                        val target = group.target()
                        val batch = tripId()
                        for ((index,image) in files.withIndex()) {
                            queue.enqueue(user,image.id,target,action.stage,taken,batch,index)
                            state.update { it.copy(selection=it.selection - image) }
                        }
                        "Sẽ gửi khi có mạng."
                    }
                    is TripAction.Retry -> {
                        val draft = action.draft
                        require(draft.uid == user)
                        queue.enqueue(user,draft.key,action.target,action.stage,null,draft.batch,draft.position)
                        state.update { it.copy(selection=it.selection.filterNot { img -> img.id == draft.key }) }
                        "Sẽ gửi khi có mạng."
                    }
                    is TripAction.Stop -> {
                        val stopped = queue.stop(user,action.key,action.discard)
                        state.update { it.copy(selection=it.selection.filterNot { img -> img.id == action.key }) }
                        if (!stopped) "Đã gửi ảnh"
                        else if (action.discard) "Đã xoá bản trên máy" else "Chỉ lưu trên máy này."
                    }
                    is TripAction.Withdraw -> {
                        val kept = action.item
                        repository.updatePhoto(user,kept.trip,kept.photo,null)
                        state.update { it.copy(home=it.home?.copy(kept=it.home.kept - kept)) }
                        "Đã rút ảnh"
                    }
                    TripAction.Toggle -> {
                        val info = checkNotNull(album).info
                        repository.toggle(user,info)
                        if (info.locked) "Đã mở đợt nhận mới" else "Đã dừng nhận ảnh"
                    }
                    is TripAction.Offer -> {
                        repository.offer(user,t,action.to)
                        if (action.to == null) "Đã rút đề nghị" else "Đã gửi đề nghị. Bạn vẫn là chủ tới khi được nhận."
                    }
                    is TripAction.Answer -> {
                        repository.answer(user,t,action.accept)
                        if (action.accept) "Bạn đã là chủ album" else "Đã từ chối"
                    }
                    TripAction.Close -> {
                        repository.close(user,t)
                        "Đã đóng album"
                    }
                    is TripAction.Cover -> {
                        val group = checkNotNull(album)
                        require(group.me.canEdit && !group.info.closed) { "Chỉ chủ và chủ biên chọn bìa" }
                        val draft = CoverDraft(t,action.base,action.photo,action.authorJoin,action.author)
                        queue.holdCover(user,t,draft)
                        if (repository.saveCover(user,draft) == CoverState.CONFLICT) "Có người vừa đổi bìa. Chọn một trong hai."
                        else {
                            queue.holdCover(user,t,null)
                            "Đã đổi bìa"
                        }
                    }
                    TripAction.DropCover -> {
                        queue.holdCover(user,t,null)
                        "Giữ bìa hiện tại"
                    }
                    TripAction.Votes -> {
                        val votes = repository.votes(user,checkNotNull(album))
                        state.update { it.copy(votes=votes) }
                        return@launch
                    }
                    is TripAction.Vote -> {
                        val group = checkNotNull(album)
                        val mine = group.me.joinId
                        val next = action.photo.takeIf { state.value.votes?.get(mine) != it.id }
                        repository.vote(user,group,next)
                        state.update {
                            val rest = it.votes.orEmpty() - mine
                            it.copy(votes=if (next == null) rest else rest + (mine to next.id))
                        }
                        if (next == null) "Đã bỏ phiếu bầu" else "Đã bầu"
                    }
                    TripAction.AskPrint -> {
                        repository.askPrint(user,t,checkNotNull(album?.cover))
                        "Đã xin quyền in"
                    }
                    is TripAction.AnswerPrint -> {
                        repository.answerPrint(user,t,checkNotNull(album?.cover).version,action.state)
                        if (action.state == ConsentState.GRANTED) "Đã cho in ảnh bìa" else "Ảnh này sẽ không vào bản in"
                    }
                    else -> return@launch
                }
                state.update { it.copy(notice=message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(notice=error(e)) }
            } finally {
                state.update { it.copy(busy=false) }
            }
        }
    }
}
