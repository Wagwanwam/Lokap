package vn.nhom2.lokap.feature.trip

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import vn.nhom2.lokap.domain.collab.*
import vn.nhom2.lokap.domain.repository.AuthRepository

/** [stage]: chặng của lần gửi gần nhất. Máy chủ đã giữ chỗ [id] cho chặng đó nên đổi chặng phải đổi mã. */
data class SelectedImage(val path: String, val id: String = tripId(), val stage: String? = null)
data class TripUi(
    val home: TripHome? = null,
    val album: TripAlbum? = null,
    val invite: TripInvite? = null,
    val busy: Boolean = false,
    val notice: String? = null,
    val qr: String? = null,
    val selection: List<SelectedImage> = emptyList()
)

sealed interface TripAction {
    data class Save(val info: TripInfo, val create: Boolean) : TripAction
    data class Stage(val item: TripStage, val create: Boolean) : TripAction
    data class Invite(val name: String?) : TripAction
    data class Decide(val applicant: Application, val allow: Boolean) : TripAction
    data class Role(val member: TripMember, val role: String?) : TripAction
    data class Photo(val item: TripPhoto, val keep: Boolean?) : TripAction
    data class Choose(val files: List<SelectedImage>) : TripAction
    data class Send(val stage: String, val date: String) : TripAction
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
    private val repository: TripRepository, private val auth: AuthRepository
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

    init {
        viewModelScope.launch {
            auth.currentUser.first { uid == null || it?.id != uid }
            watch?.cancel()
            work?.cancel()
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

    fun load(id: String? = null, key: String? = null) {
        val user = uid ?: return
        if (auth.currentUser.value?.id != user) return
        watch?.cancel()
        if (current != id) pages.value = 1
        current = id
        // 15/12: tải lại cùng album/danh sách (quay về từ bộ chọn ảnh, máy ảnh, app khác) thì giữ nguyên trên màn
        // trong lúc nghe lại, không hiện "Đang kiểm tra quyền xem…" lần nữa.
        state.update {
            it.copy(album=it.album?.takeIf { a -> a.info.id == id }, home=it.home?.takeIf { id == null && key == null },
                invite=it.invite?.takeIf { i -> i.key == key }, notice=null, qr=null)
        }
        watch = viewModelScope.launch {
            try {
                when {
                    id != null -> repository.observe(user,id,pages).collect { album ->
                        state.update { it.copy(album=album) }
                    }
                    key != null -> {
                        val ticket = repository.invitation(user,key)
                        state.update { it.copy(invite=ticket) }
                    }
                    else -> {
                        val result = repository.home(user)
                        val ids = result.albums.map { it.id }
                        // Hiện danh sách ngay, giữ ảnh bìa đã có; ảnh bìa mới về sau, lỗi thì để nền chuyển màu.
                        state.update { it.copy(home=result.copy(covers=it.home?.covers.orEmpty().filterKeys { k -> k in ids })) }
                        val covers = try {
                            repository.covers(user,ids)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                        if (covers != null) state.update { it.copy(home=it.home?.copy(covers=covers)) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.update { it.copy(album=null,notice=error(e)) }
                if (id != null && e is FirebaseFirestoreException &&
                    e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) events.send(TripEffect.Back)
            }
        }
    }

    /** Ngừng nghe khi màn bị che; giữ album để lúc quay lại hiện ngay. Mã QR thì ẩn. */
    fun pause() {
        watch?.cancel()
        state.update { it.copy(qr=null) }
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
            is TripAction.Choose -> { state.update { it.copy(selection=action.files) }; return }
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
                        val raw = TripQr.create()
                        repository.invite(user,t,checkNotNull(TripQr.digest(raw)),action.name.orEmpty())
                        if (action.name == null) state.update { it.copy(qr=raw) }
                        "Đã tạo lời mời"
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
                    is TripAction.Photo -> {
                        repository.updatePhoto(user,t,action.item,action.keep)
                        if (action.keep == null) "Đã rút ảnh" else "Đã cập nhật ảnh"
                    }
                    is TripAction.Send -> {
                        val opened = checkNotNull(album)
                        val taken = action.date.takeIf { it.isNotBlank() }?.let {
                            LocalDate.parse(it).atStartOfDay(ZoneId.of(opened.info.zone)).toInstant()
                        }
                        val files = state.value.selection
                        require(files.isNotEmpty() && opened.me.canSend)
                        // Album chưa có chặng: tạo chặng "Chung" (mã = mã album) rồi gửi vào đó.
                        val fallback = opened.info.defaultStage
                        val group = if (opened.stages.isEmpty() && action.stage == fallback.id) {
                            repository.ensureDefaultStage(user,opened)
                            opened.copy(stages=listOf(fallback))
                        } else opened
                        var earlier = 0
                        for ((index,image) in files.withIndex()) {
                            state.update { it.copy(notice="Đang gửi ${index + 1}/${files.size}") }
                            val moved = image.stage != null && image.stage != action.stage
                            // Lần trước có thể đã ghi xong mà chỉ mất phản hồi, đổi mã rồi gửi nữa là trùng ảnh
                            if (moved && repository.contributed(user,group,image.id)) {
                                earlier++
                                state.update { it.copy(selection=it.selection - image) }
                                continue
                            }
                            val item = image.copy(id=if (moved) tripId() else image.id,stage=action.stage)
                            state.update { ui -> ui.copy(selection=ui.selection.map { if (it == image) item else it }) }
                            repository.contribute(user,group,action.stage,item.path,item.id,taken)
                            state.update { it.copy(selection=it.selection - item) }
                        }
                        listOfNotNull(
                            (files.size - earlier).takeIf { it > 0 }?.let { "Đã gửi $it ảnh" },
                            earlier.takeIf { it > 0 }?.let { "$it ảnh đã ở chặng chọn lần trước" }
                        ).joinToString(" · ")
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
