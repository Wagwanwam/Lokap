package vn.nhom2.lokap.feature.twinshot.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import vn.nhom2.lokap.domain.model.ConsentState
import vn.nhom2.lokap.domain.model.UsagePurpose
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.isOffline
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinJournalDoc
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinSentShot
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinShotRepository
import vn.nhom2.lokap.domain.twinshot.TwinStudio
import vn.nhom2.lokap.domain.twinshot.friendOk

/**
 * Nhật ký đôi (CONTRACT §5.6 JOURNAL, D9, D10′). Liên kết đang hoạt động: các buổi đã xong của thế hệ hiện tại, mới nhất
 * trước, kèm hai ảnh, hai giờ địa phương, hai lời nhắn và công tắc đồng ý in / xuất PDF cho khoá của chính mình.
 * Liên kết đã kết thúc: "Liên kết đã kết thúc" + ảnh mình đã gửi (bảng cục bộ) với "Lưu vào máy".
 * Listener chỉ chạy khi màn đang hiện (WhileSubscribed).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TwinJournalViewModel @Inject constructor(
    private val repo: TwinShotRepository,
    private val auth: AuthRepository,
    private val saver: TwinPhotoSaver
) : ViewModel() {

    /** Múi giờ máy (giờ của ảnh đã gửi). Test đặt cố định. */
    internal var deviceZone: () -> ZoneId = { ZoneId.systemDefault() }

    private val me: String? = auth.currentUser.value?.id

    /** Hai ảnh của một buổi, tải một lần (get, không listener — §2.8). */
    private data class Photos(val mine: TwinShot, val theirs: TwinShot)

    private data class Local(
        val photos: Map<String, Photos> = emptyMap(),
        val loading: Set<String> = emptySet(),
        val failed: Set<String> = emptySet(),
        /** Chỉ hiện tạm trong lúc ghi, sau đó dùng dữ liệu listener (kể cả khi đổi trên máy khác). */
        val pendingConsent: Map<Pair<String, UsagePurpose>, Boolean> = emptyMap(),
        val sending: Set<Pair<String, UsagePurpose>> = emptySet(),
        val saving: String? = null,
        val dialog: JournalDialog? = null,
        val isBusy: Boolean = false,
        val message: String? = null
    )

    private data class Journal(
        val pair: TwinPair? = null, val docs: List<TwinJournalDoc> = emptyList(), val ended: Boolean = false
    )

    private val local = MutableStateFlow(Local(message = if (me == null) "Bạn cần đăng nhập" else null))

    /** Cặp đang mở (để ghi đồng ý / rút ảnh). */
    private var openPair: TwinPair? = null
    private var lastDocs: List<TwinJournalDoc> = emptyList()
    private val photoReads = Semaphore(4)

    /** Khoá mất hoặc cặp đổi thế hệ thì đóng ngay, không chờ ảnh hay trạng thái của cặp cũ. */
    private val journalFlow: Flow<Journal?> = if (me == null) flowOf(Journal()) else
        repo.observeLock(me).catch { emit(TwinLoad.Gone) }.flatMapLatest { load ->
            val lock = (load as? TwinLoad.Loaded)?.value
            if (load is TwinLoad.Loading) return@flatMapLatest flowOf(null)
            if (lock == null) return@flatMapLatest flowOf(Journal(ended = true))
            combine(
                repo.observePair(lock.pairId).catch { emit(TwinLoad.Gone) },
                repo.observeFriendSince(lock.pairId).catch { emit(null) }
            ) { seen, friend ->
                val pair = (seen as? TwinLoad.Loaded)?.value
                when {
                    seen is TwinLoad.Loading -> null
                    pair == null || me !in pair.members || pair.generation != lock.generation ||
                        pair.status != TwinPairStatus.ACTIVE || !pair.friendOk(friend) -> Journal(ended = true)
                    else -> Journal(pair)
                }
            }.onStart { emit(null) }
        }.distinctUntilChanged().flatMapLatest { j ->
            val pair = j?.pair
            openPair = pair
            lastDocs = emptyList()
            local.update { Local(message = it.message, saving = it.saving) }
            if (pair == null) flowOf(j) else observeDone(pair).onStart<Journal?> { emit(null) }
        }

    private fun observeDone(pair: TwinPair): Flow<Journal> = combine(
        repo.observeJournal(pair.id, pair.generation).catch { emit(emptyList()) },
        repo.observeSessions(pair.id, pair.generation).catch { emit(emptyList()) }
    ) { docs, sessions ->
        val done = sessions.filter {
            it.pairId == pair.id && it.generation == pair.generation && it.status == TwinSessionStatus.DONE &&
                it.withdrawn.isEmpty() && it.submitted.containsAll(pair.members)
        }.associateBy { it.id }
        val sorted = docs.filter {
            it.pairId == pair.id && it.generation == pair.generation && it.members == pair.members && it.sessionId in done
        }.sortedWith(compareByDescending<TwinJournalDoc> { it.day }.thenByDescending { done[it.sessionId]?.startAt })
        Journal(pair, sorted)
    }.onEach { journal ->
        lastDocs = journal.docs
        val ids = lastDocs.mapTo(mutableSetOf()) { it.sessionId }
        local.update { l -> l.copy(
            photos = l.photos.filterKeys { it in ids }, failed = l.failed.intersect(ids), loading = l.loading.intersect(ids),
            dialog = l.dialog?.takeIf { it is JournalDialog.Withdraw && it.sessionId in ids }
        ) }
        loadPhotos(pair, lastDocs)
    }

    private val sentFlow: Flow<List<TwinSentShot>> = if (me == null) flowOf(emptyList()) else
        repo.observeSent(me).catch { emit(emptyList()) }
            .map { rows -> rows.filter { it.ownerUid == me && !it.withdrawn }.sortedByDescending { it.sentAt } }

    val uiState: StateFlow<TwinJournalUiState> = auth.currentUser.map { it?.id }.distinctUntilChanged()
        .flatMapLatest { uid ->
            if (uid != me) flowOf(TwinJournalUiState(status = JournalStatus.CLOSED))
            else combine(journalFlow, sentFlow, local, ::build)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), TwinJournalUiState())

    // ---------------------------------------------------------------- dựng UiState

    private fun build(j: Journal?, sent: List<TwinSentShot>, l: Local): TwinJournalUiState {
        val me = me
        val common = TwinJournalUiState(
            saving = l.saving, dialog = l.dialog, isBusy = l.isBusy, message = l.message
        )
        if (me == null) return common.copy(status = JournalStatus.CLOSED)
        if (j == null) return common.copy(status = JournalStatus.LOADING)
        val pair = j.pair
        if (pair == null || pair.status != TwinPairStatus.ACTIVE) {
            val zone = deviceZone()
            return common.copy(
                status = JournalStatus.CLOSED,
                ended = j.ended || sent.isNotEmpty(),
                sent = sent.map { TwinSentItem(it.sessionId, it.localPath, it.imageUrl, it.capturedAt.atZone(zone).format(SENT_TIME)) },
                dialog = null
            )
        }
        val other = pair.other(me)
        val entries = j.docs.map { doc ->
            val photos = l.photos[doc.sessionId]
            val mine = doc.consent[me].orEmpty()
            val theirs = doc.consent[other].orEmpty()
            TwinJournalEntry(
                sessionId = doc.sessionId,
                day = doc.day,
                activity = doc.activity,
                title = doc.title,
                mine = photos?.mine?.toPhoto(),
                theirs = photos?.theirs?.toPhoto(),
                photosFailed = doc.sessionId in l.failed,
                myConsent = JOURNAL_PURPOSES.associateWith { p ->
                    l.pendingConsent[doc.sessionId to p] ?: (mine[p]?.let { granted(it.state, it.scopeVersion) } == true)
                },
                partnerConsent = JOURNAL_PURPOSES.associateWith { p ->
                    theirs[p]?.let { c -> if (c.state == ConsentState.GRANTED && c.scopeVersion != TwinConst.SCOPE_VERSION) null else c.state }
                },
                sending = JOURNAL_PURPOSES.filter { (doc.sessionId to it) in l.sending }.toSet()
            )
        }
        return common.copy(status = JournalStatus.OPEN, entries = entries)
    }

    private fun granted(state: ConsentState, scopeVersion: Int) =
        state == ConsentState.GRANTED && scopeVersion == TwinConst.SCOPE_VERSION

    private fun TwinShot.toPhoto(): TwinJournalPhoto {
        val at = clockOffsetMs?.let { capturedAtDevice.plusMillis(it) } ?: capturedAtDevice
        return TwinJournalPhoto(imageUrl, TwinStudio.localTime(at, utcOffsetMin), message, cityLabel?.takeIf { it.isNotBlank() })
    }

    // ---------------------------------------------------------------- tải ảnh

    private fun loadPhotos(pair: TwinPair, docs: List<TwinJournalDoc>) {
        val me = me ?: return
        val other = pair.other(me)
        val todo = docs.map { it.sessionId }.filter { it !in local.value.photos && it !in local.value.loading && it !in local.value.failed }
        if (todo.isEmpty()) return
        local.update { it.copy(loading = it.loading + todo) }
        todo.forEach { sid ->
            viewModelScope.launch {
                val (mine, theirs) = photoReads.withPermit {
                    if (pair != openPair || auth.currentUser.value?.id != me || sid !in local.value.loading) return@launch
                    val myShot = attempt { repo.shot(pair.id, sid, me) }?.getOrNull()
                    if (pair != openPair || auth.currentUser.value?.id != me) return@launch
                    myShot to attempt { repo.shot(pair.id, sid, other) }?.getOrNull()
                }
                if (pair != openPair || auth.currentUser.value?.id != me || sid !in local.value.loading) return@launch
                local.update { l ->
                    if (mine?.uid == me && theirs?.uid == other && mine.sessionId == sid && theirs.sessionId == sid) {
                        l.copy(
                            loading = l.loading - sid, failed = l.failed - sid,
                            photos = l.photos + (sid to Photos(mine, theirs))
                        )
                    } else {
                        l.copy(loading = l.loading - sid, failed = l.failed + sid)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- hành động

    fun needsGalleryPermission(): Boolean = saver.requiresWritePermission()

    fun onAction(action: TwinJournalAction) {
        if (me == null || auth.currentUser.value?.id != me) return
        when (action) {
            is TwinJournalAction.SetConsent -> setConsent(action.sessionId, action.purpose, action.granted)
            is TwinJournalAction.AskWithdraw ->
                if (uiState.value.entries.any { it.sessionId == action.sessionId }) {
                    local.update { it.copy(dialog = JournalDialog.Withdraw(action.sessionId)) }
                }
            TwinJournalAction.DismissDialog -> local.update { if (it.isBusy) it else it.copy(dialog = null) }
            TwinJournalAction.ConfirmDialog -> confirm()
            is TwinJournalAction.Save -> save(action.sessionId)
            TwinJournalAction.SaveDenied -> local.update { it.copy(message = "Cần quyền lưu ảnh vào máy") }
            TwinJournalAction.RetryPhotos -> {
                val pair = openPair ?: return
                local.update { it.copy(failed = emptySet()) }
                loadPhotos(pair, lastDocs)
            }
            TwinJournalAction.MessageShown -> local.update { it.copy(message = null) }
        }
    }

    /** Ghi đồng ý cho KHOÁ CỦA MÌNH, một mục đích mỗi lần (§2.6). */
    private fun setConsent(sessionId: String, purpose: UsagePurpose, granted: Boolean) {
        val pair = openPair ?: return
        if (purpose !in JOURNAL_PURPOSES) return
        val key = sessionId to purpose
        if (key in local.value.sending) return
        val entry = uiState.value.entries.find { it.sessionId == sessionId } ?: return
        if (granted && (entry.mine == null || entry.theirs == null)) return
        local.update { it.copy(sending = it.sending + key, pendingConsent = it.pendingConsent + (key to granted)) }
        viewModelScope.launch {
            val result = attempt { repo.setConsent(pair.id, sessionId, purpose, granted) } ?: Result.failure(IllegalStateException())
            local.update { l ->
                l.copy(
                    sending = l.sending - key, pendingConsent = l.pendingConsent - key,
                    message = result.exceptionOrNull()?.let(::errorText) ?: l.message
                )
            }
        }
    }

    private fun confirm() {
        when (val dialog = local.value.dialog) {
            is JournalDialog.Withdraw -> {
                val pair = openPair ?: return local.update { it.copy(dialog = null) }
                if (local.value.isBusy) return
                local.update { it.copy(isBusy = true) }
                viewModelScope.launch {
                    val result = attempt { repo.withdraw(pair.id, dialog.sessionId) } ?: Result.failure(IllegalStateException())
                    local.update {
                        it.copy(
                            isBusy = false,
                            dialog = if (result.isSuccess) null else it.dialog,
                            message = if (result.isSuccess) "Đã rút ảnh" else errorText(result.exceptionOrNull())
                        )
                    }
                }
            }
            null -> Unit
        }
    }

    private fun save(sessionId: String) {
        val item = uiState.value.sent.firstOrNull { it.sessionId == sessionId } ?: return
        if (local.value.saving != null) return
        local.update { it.copy(saving = sessionId) }
        viewModelScope.launch {
            val result = attempt { saver.save(item.localPath, item.imageUrl) } ?: Result.failure(IllegalStateException())
            local.update {
                it.copy(saving = null, message = if (result.isSuccess) "Đã lưu vào máy" else errorText(result.exceptionOrNull()))
            }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    private fun errorText(e: Throwable?): String = when {
        e == null -> FALLBACK
        e.isOffline -> "Mất mạng"
        else -> e.message?.takeIf { it.isNotBlank() } ?: FALLBACK
    }

    private companion object {
        const val FALLBACK = "Chưa thực hiện được, thử lại sau"
        val SENT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy")
    }
}
