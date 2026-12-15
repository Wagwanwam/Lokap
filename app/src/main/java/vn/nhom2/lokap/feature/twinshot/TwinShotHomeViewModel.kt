package vn.nhom2.lokap.feature.twinshot

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.SocialGraph
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.repository.isOffline
import vn.nhom2.lokap.domain.twinshot.InviteOutcome
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinOverride
import vn.nhom2.lokap.domain.twinshot.TwinOverrideStatus
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinReplace
import vn.nhom2.lokap.domain.twinshot.TwinSchedule
import vn.nhom2.lokap.domain.twinshot.TwinScheduleStatus
import vn.nhom2.lokap.domain.twinshot.TwinShotRepository
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.domain.twinshot.friendOk
import vn.nhom2.lokap.domain.twinshot.phase
import vn.nhom2.lokap.domain.twinshot.twinId

/**
 * Màn TwinShot (phần 5a): ghép đôi bằng lời mời, lịch hẹn và đề xuất. Mọi quyết định nghiệp vụ nằm ở repository
 * (giao dịch Firestore + rules); ViewModel chỉ gom dữ liệu, giữ trạng thái màn con và chặn bấm hai lần.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TwinShotHomeViewModel @Inject constructor(
    private val repo: TwinShotRepository,
    private val social: SocialRepository,
    auth: AuthRepository,
    private val clock: WallClock
) : ViewModel() {

    /** Múi giờ của máy (lịch mới tạo theo múi giờ này). Test đặt cố định. */
    internal var deviceZone: () -> ZoneId = { ZoneId.systemDefault() }

    private val me: String? = auth.currentUser.value?.id

    /** Dữ liệu đọc từ repository. */
    private data class Raw(
        val lockLoaded: Boolean = false,
        val lock: TwinLock? = null,
        /** Cặp đang xem: theo khoá, giữ lại sau khi khoá bị xoá để còn hiện "Liên kết đã kết thúc". */
        val watched: String? = null,
        val pairLoaded: Boolean = true,
        val pair: TwinPair? = null,
        val incoming: List<TwinPair> = emptyList(),
        val graph: SocialGraph = SocialGraph(),
        val extraPeople: Map<String, User> = emptyMap(),
        val schedules: List<TwinSchedule> = emptyList(),
        val overrides: Map<String, List<TwinOverride>> = emptyMap(),
        val lead: Int = 15,
        val hasSent: Boolean = false,
        val tick: Long = 0
    )

    /** Trạng thái riêng của màn (màn con, hộp thoại, đang gửi). */
    private data class Local(
        val panel: TwinPanel = TwinPanel.HOME,
        val isPickerOpen: Boolean = false,
        val scope: TwinScope? = null,
        val editor: TwinEditorState? = null,
        val dialog: TwinDialog? = null,
        val isBusy: Boolean = false,
        val isOffline: Boolean = false,
        val message: String? = null
    )

    private val raw = MutableStateFlow(Raw(lockLoaded = me == null))
    private val local = MutableStateFlow(Local(message = if (me == null) "Bạn cần đăng nhập" else null))
    private val closing = mutableSetOf<Pair<String, Long>>()

    val uiState: StateFlow<TwinShotHomeUiState> = combine(raw, local, ::build)
        .stateIn(viewModelScope, SharingStarted.Eagerly, TwinShotHomeUiState(meId = me))

    init {
        if (me != null) start(me)
    }

    private fun start(me: String) {
        viewModelScope.launch { social.graph.collect { g -> raw.update { it.copy(graph = g) } } }
        viewModelScope.launch {
            repo.observeIncoming(me).catch { emit(emptyList()) }.collect { list -> raw.update { it.copy(incoming = list) } }
        }
        viewModelScope.launch {
            var healed = false
            repo.observeLock(me).catch { emit(TwinLoad.Gone) }.collect { load ->
                if (load is TwinLoad.Loading) return@collect
                val lock = (load as? TwinLoad.Loaded)?.value
                raw.update {
                    val changed = lock != null && lock.pairId != it.watched
                    it.copy(lockLoaded = true, lock = lock, watched = lock?.pairId ?: it.watched,
                        pairLoaded = !changed && it.pairLoaded, pair = if (changed) null else it.pair)
                }
                // Dọn khoá kẹt (D8) sau lần đọc đầu, để khoá trỏ tới cặp đã kết thúc vẫn kịp hiện "Liên kết đã kết thúc".
                if (!healed) {
                    healed = true
                    launch { attempt { repo.healLock() } }
                }
            }
        }
        viewModelScope.launch {
            raw.map { it.watched }.distinctUntilChanged().flatMapLatest { id ->
                if (id == null) flowOf(null) else repo.observePair(id).catch { emit(TwinLoad.Gone) }
            }.collect { load ->
                raw.update {
                    when (load) {
                        null, TwinLoad.Gone -> it.copy(pairLoaded = true, pair = null)
                        TwinLoad.Loading -> it.copy(pairLoaded = false)
                        is TwinLoad.Loaded -> it.copy(pairLoaded = true, pair = load.value)
                    }
                }
            }
        }
        viewModelScope.launch {
            raw.map { it.activeKey() }.distinctUntilChanged().flatMapLatest { key ->
                if (key == null) flowOf(emptyList()) else repo.observeSchedules(key.first, key.second).catch { emit(emptyList()) }
            }.collect { list -> raw.update { it.copy(schedules = list) } }
        }
        viewModelScope.launch {
            raw.map { r ->
                r.activeKey()?.let { key ->
                    key.first to r.schedules.filter { it.status == TwinScheduleStatus.AGREED }.map { it.id }.sorted()
                }
            }.distinctUntilChanged().flatMapLatest { key ->
                if (key == null || key.second.isEmpty()) {
                    flowOf(emptyMap())
                } else {
                    combine(key.second.map { id ->
                        repo.observeOverrides(key.first, id).catch { emit(emptyList()) }.map { id to it }
                    }) { it.toMap() }
                }
            }.collect { map -> raw.update { it.copy(overrides = map) } }
        }
        // Bạn kia huỷ bạn / chặn khi máy này offline: thấy friendships đổi thì tự đóng liên kết (§2.1 closeOnUnfriend).
        viewModelScope.launch {
            raw.map { r -> r.pair?.takeIf { it.status != TwinPairStatus.ENDED && r.lock?.pairId == it.id } }
                .distinctUntilChanged { a, b -> a?.id == b?.id && a?.generation == b?.generation && a?.status == b?.status }
                .flatMapLatest { pair ->
                    if (pair == null) emptyFlow() else repo.observeFriendSince(pair.id).catch { }.map { pair to it }
                }
                .collect { (pair, link) ->
                    val key = pair.id to pair.generation
                    if (!pair.friendOk(link) && closing.add(key)) {
                        // Thất bại (mất mạng) thì bỏ khoá để lần cập nhật kế tiếp thử đóng lại.
                        if (attempt { repo.closeIfUnfriended(pair.id) }?.isSuccess != true) closing.remove(key)
                    }
                }
        }
        viewModelScope.launch {
            raw.map { r -> r.neededPeople(me) - r.graph.users.keys - r.extraPeople.keys }.distinctUntilChanged().collect { ids ->
                ids.forEach { id ->
                    social.getUser(id).getOrNull()?.let { user -> raw.update { it.copy(extraPeople = it.extraPeople + (id to user)) } }
                }
            }
        }
        viewModelScope.launch {
            repo.observeSent(me).catch { emit(emptyList()) }.map { rows -> rows.any { !it.withdrawn } }.distinctUntilChanged()
                .collect { has -> raw.update { it.copy(hasSent = has) } }
        }
        viewModelScope.launch {
            attempt { repo.reminderLead(me) }?.let { lead -> raw.update { it.copy(lead = lead) } }
        }
    }

    private fun Raw.activeKey(): Pair<String, Long>? =
        pair?.takeIf { it.status == TwinPairStatus.ACTIVE }?.let { it.id to it.generation }

    private fun Raw.neededPeople(me: String): Set<String> =
        (incoming.map { it.other(me) } + listOfNotNull(pair?.other(me))).toSet()

    // ---------------------------------------------------------------- dựng UiState

    private fun build(r: Raw, l: Local): TwinShotHomeUiState {
        val me = me ?: return TwinShotHomeUiState(isLoading = false, message = l.message)
        val now = clock.now()
        val people = r.graph.users + r.extraPeople
        fun person(id: String) = TwinPerson.of(id, people[id])

        val pair = r.pair
        val link = when {
            pair == null -> TwinLinkView.None
            pair.status == TwinPairStatus.ENDED -> TwinLinkView.Ended(pair, person(pair.other(me)))
            pair.status == TwinPairStatus.ACTIVE -> TwinLinkView.Active(pair, person(pair.other(me)))
            pair.inviterId == me -> TwinLinkView.Pending(pair, person(pair.other(me)))
            else -> TwinLinkView.None
        }
        val incoming = r.incoming
            .filter { it.status == TwinPairStatus.INVITED && it.inviterId != me && it.id != (link as? TwinLinkView.Active)?.pair?.id }
            .map { TwinInviteCard(it, person(it.other(me))) }
        val friends = r.graph.usersWith(FriendStatus.FRIENDS)
            .filterNot { it.id in r.graph.excludedUserIds }
            .sortedBy { it.displayName.lowercase() }

        val active = link is TwinLinkView.Active
        val agenda = if (active) agenda(r, now) else emptyList()
        val (toAnswer, waiting) = if (active) proposals(r, me) else emptyList<TwinProposalItem>() to emptyList()

        // Màn con không còn hợp lệ (liên kết vừa đóng, lời mời vừa đổi) thì quay về trang chính.
        val panel = when {
            l.panel == TwinPanel.EDITOR && (!active || l.editor == null) -> TwinPanel.HOME
            l.panel == TwinPanel.SCOPE && l.scope == null -> TwinPanel.HOME
            else -> l.panel
        }
        return TwinShotHomeUiState(
            meId = me,
            isLoading = !r.lockLoaded || (r.watched != null && !r.pairLoaded),
            link = link,
            incoming = incoming,
            friends = friends,
            friendsLoaded = r.graph.isLoaded,
            agenda = agenda,
            toAnswer = toAnswer,
            waiting = waiting,
            leadMin = r.lead,
            hasSent = r.hasSent,
            panel = panel,
            isPickerOpen = l.isPickerOpen,
            scope = if (panel == TwinPanel.SCOPE) l.scope else null,
            editor = if (panel == TwinPanel.EDITOR) l.editor else null,
            dialog = l.dialog,
            isBusy = l.isBusy,
            isOffline = l.isOffline,
            message = l.message
        )
    }

    private fun agenda(r: Raw, now: Instant): List<TwinAgendaItem> {
        // Lần hẹn Tiếp nối còn mở tới 72 giờ sau giờ bắt đầu; lấy rộng rồi lọc theo hạn.
        val from = now.minus(Duration.ofHours(TwinConstUi.LOOKBACK_HOURS))
        val to = now.plus(Duration.ofDays(TwinConstUi.HORIZON_DAYS))
        return r.schedules.filter { it.status == TwinScheduleStatus.AGREED }.flatMap { s ->
            val overrides = r.overrides[s.id].orEmpty()
            TwinTime.occurrences(s, overrides.associateBy { it.day }, from, to)
                .filter { !it.deadline.isBefore(now) }
                .take(TwinConstUi.PER_SCHEDULE)
                .map { occ ->
                    TwinAgendaItem(
                        schedule = s,
                        occurrence = occ,
                        phase = phase(occ, null, now),
                        pendingOverride = overrides.firstOrNull { it.day == occ.day && it.status == TwinOverrideStatus.PROPOSED }
                    )
                }
        }.sortedBy { it.occurrence.startAt }
    }

    private fun proposals(r: Raw, me: String): Pair<List<TwinProposalItem>, List<TwinProposalItem>> {
        val toAnswer = mutableListOf<TwinProposalItem>()
        val waiting = mutableListOf<TwinProposalItem>()
        r.schedules.filter { it.status == TwinScheduleStatus.PROPOSED }.forEach { s ->
            val item = TwinProposalItem(s, null, s.startAt, canAgree = TwinTime.startMatches(s))
            if (s.awaiting == me) toAnswer += item else if (s.proposedBy == me) waiting += item
        }
        r.schedules.filter { it.status == TwinScheduleStatus.AGREED }.forEach { s ->
            r.overrides[s.id].orEmpty().filter { it.status == TwinOverrideStatus.PROPOSED && !it.cancelled }.forEach { o ->
                val start = o.startAt ?: return@forEach
                val item = TwinProposalItem(s, o, start)
                if (o.awaiting == me) toAnswer += item else if (o.proposedBy == me) waiting += item
            }
        }
        return toAnswer.sortedBy { it.startAt } to waiting.sortedBy { it.startAt }
    }

    // ---------------------------------------------------------------- hành động

    fun onAction(action: TwinShotHomeAction) {
        when (action) {
            TwinShotHomeAction.Back -> local.update {
                when {
                    it.isPickerOpen -> it.copy(isPickerOpen = false)
                    it.panel != TwinPanel.HOME -> it.copy(panel = TwinPanel.HOME, scope = null, editor = null)
                    else -> it
                }
            }
            TwinShotHomeAction.Tick -> raw.update { it.copy(tick = it.tick + 1) }
            TwinShotHomeAction.MessageShown -> local.update { it.copy(message = null) }

            TwinShotHomeAction.OpenPicker ->
                if (uiState.value.isLinked) say("Bạn đang có một liên kết TwinShot")
                else local.update { it.copy(isPickerOpen = true) }
            TwinShotHomeAction.ClosePicker -> local.update { it.copy(isPickerOpen = false) }
            is TwinShotHomeAction.PickFriend -> {
                val friend = uiState.value.friends.firstOrNull { it.id == action.friendId } ?: return
                local.update {
                    it.copy(isPickerOpen = false, panel = TwinPanel.SCOPE, scope = TwinScope.Invite(TwinPerson.of(friend.id, friend)))
                }
            }
            is TwinShotHomeAction.OpenInvite -> {
                val card = uiState.value.incoming.firstOrNull { it.pair.id == action.pairId } ?: return
                local.update { it.copy(panel = TwinPanel.SCOPE, scope = TwinScope.Accept(card)) }
            }
            TwinShotHomeAction.SendInvite -> sendInvite()
            TwinShotHomeAction.AcceptInvite -> {
                val card = (local.value.scope as? TwinScope.Accept)?.invite ?: return
                perform({ repo.accept(card.pair.id, card.pair.generation) }) {
                    raw.update { it.copy(watched = card.pair.id) }
                    home("Đã nhận lời mời")
                }
            }
            is TwinShotHomeAction.DeclineInvite -> {
                val pair = uiState.value.incoming.firstOrNull { it.pair.id == action.pairId }?.pair
                    ?: (local.value.scope as? TwinScope.Accept)?.invite?.pair?.takeIf { it.id == action.pairId }
                    ?: return
                perform({ repo.decline(pair.id, pair.generation) }) {
                    if ((local.value.scope as? TwinScope.Accept)?.invite?.pair?.id == pair.id) home("Đã từ chối") else say("Đã từ chối")
                }
            }
            TwinShotHomeAction.RevokeInvite -> {
                val pair = (uiState.value.link as? TwinLinkView.Pending)?.pair ?: return
                perform({ repo.revoke(pair.id, pair.generation) }) { say("Đã thu hồi lời mời") }
            }
            TwinShotHomeAction.DismissEnded -> raw.update { it.copy(watched = it.lock?.pairId?.takeIf { id -> id != it.watched }) }
            TwinShotHomeAction.OpenJournal ->
                local.update { it.copy(panel = TwinPanel.JOURNAL, isPickerOpen = false, scope = null, editor = null) }
            TwinShotHomeAction.AskStop ->
                if (uiState.value.link is TwinLinkView.Active) local.update { it.copy(dialog = TwinDialog(TwinDialogKind.STOP)) }

            TwinShotHomeAction.NewSchedule -> openEditor(newEditor())
            is TwinShotHomeAction.Repropose -> {
                val s = schedule(action.scheduleId) ?: return
                openEditor(editorFrom(s, TwinEditorMode.REPROPOSE).copy(seenVersion = s.version))
            }
            is TwinShotHomeAction.Answer -> answer(action.scheduleId, action.seenVersion, action.agree)
            is TwinShotHomeAction.AskCancelSchedule ->
                local.update { it.copy(dialog = TwinDialog(TwinDialogKind.CANCEL_SCHEDULE, action.scheduleId)) }
            is TwinShotHomeAction.OnceOnly -> {
                val s = schedule(action.scheduleId) ?: return
                val start = occurrenceStart(s, action.day) ?: return
                openEditor(
                    editorFrom(s, TwinEditorMode.ONCE, start).copy(day = action.day, scheduleZone = s.terms.zoneId)
                )
            }
            is TwinShotHomeAction.FromToday -> {
                val s = schedule(action.scheduleId) ?: return
                val start = occurrenceStart(s, action.day) ?: return
                val editor = editorFrom(s, TwinEditorMode.REPLACE, start)
                openEditor(editor.copy(day = action.day, date = maxOf(editor.date, action.day)))
            }
            is TwinShotHomeAction.AskCancelOccurrence ->
                local.update { it.copy(dialog = TwinDialog(TwinDialogKind.CANCEL_OCCURRENCE, action.scheduleId, action.day)) }
            is TwinShotHomeAction.AnswerOverride -> {
                val pairId = activePair()?.id ?: return
                val o = raw.value.overrides[action.scheduleId].orEmpty().firstOrNull { it.day == action.day } ?: return
                if (o.version != action.seenVersion) return say(NEWER_VERSION)
                perform({ repo.answerOverride(pairId, action.scheduleId, action.day, action.seenVersion, action.agree) }) {
                    say(if (action.agree) "Đã đồng ý" else "Đã từ chối")
                }
            }
            is TwinShotHomeAction.SetLead -> {
                val uid = me ?: return
                raw.update { it.copy(lead = action.minutes) }
                viewModelScope.launch { attempt { repo.setReminderLead(uid, action.minutes) } }
            }

            TwinShotHomeAction.ConfirmDialog -> confirmDialog()
            TwinShotHomeAction.DismissDialog -> local.update { if (it.isBusy) it else it.copy(dialog = null) }

            is TwinShotHomeAction.PickActivity -> edit {
                it.copy(
                    activity = action.activity, title = action.activity.title, prompt = action.activity.prompt,
                    durationText = action.activity.durationMin.toString()
                )
            }
            is TwinShotHomeAction.SetTitle -> edit { it.copy(title = action.value.take(TITLE_INPUT_MAX)) }
            is TwinShotHomeAction.SetPrompt -> edit { it.copy(prompt = action.value.take(PROMPT_INPUT_MAX)) }
            is TwinShotHomeAction.SetDate -> edit { it.copy(date = action.date) }
            is TwinShotHomeAction.SetTime -> edit { it.copy(time = action.time) }
            is TwinShotHomeAction.SetDuration -> edit { it.copy(durationText = action.value.filter(Char::isDigit).take(3)) }
            is TwinShotHomeAction.SetMode -> edit { it.copy(mode = action.mode) }
            is TwinShotHomeAction.SetRelayHours -> edit { it.copy(relayHoursText = action.value.filter(Char::isDigit).take(2)) }
            is TwinShotHomeAction.SetRepeat -> edit { it.copy(repeat = action.repeat) }
            TwinShotHomeAction.SubmitEditor -> submitEditor()
        }
    }

    private fun sendInvite() {
        val friend = (local.value.scope as? TwinScope.Invite)?.friend ?: return
        perform({ repo.invite(friend.id) }) { outcome ->
            when (outcome) {
                is InviteOutcome.Sent -> {
                    raw.update { it.copy(watched = outcome.pairId) }
                    home("Đã gửi lời mời")
                }
                // Lời mời trùng mở lại lời mời cũ (docx §11).
                is InviteOutcome.AlreadyInvited -> {
                    raw.update { it.copy(watched = outcome.pair.id) }
                    home("Bạn đã mời người này")
                }
                is InviteOutcome.Incoming -> local.update {
                    it.copy(scope = TwinScope.Accept(TwinInviteCard(outcome.pair, friend)), message = "${friend.name} đã mời bạn")
                }
                is InviteOutcome.AlreadyActive -> {
                    raw.update { it.copy(watched = outcome.pair.id) }
                    home(null)
                }
            }
        }
    }

    private fun answer(scheduleId: String, seenVersion: Int, agree: Boolean) {
        val pairId = activePair()?.id ?: return
        val s = schedule(scheduleId)?.takeIf { it.status == TwinScheduleStatus.PROPOSED } ?: return
        // Giao dịch cũng huỷ khi phiên bản đổi; chặn sớm để không gửi phiên bản người dùng chưa thấy.
        if (s.version != seenVersion) return say(NEWER_VERSION)
        if (agree && !TwinTime.startMatches(s)) {
            say("Giờ hẹn không khớp múi giờ, hãy đề xuất lại")
            return
        }
        perform({ repo.answer(pairId, s.id, seenVersion, agree) }) { say(if (agree) "Đã đồng ý" else "Đã từ chối") }
    }

    private fun confirmDialog() {
        val dialog = local.value.dialog ?: return
        val pair = activePair() ?: return local.update { it.copy(dialog = null) }
        when (dialog.kind) {
            TwinDialogKind.STOP -> perform({ repo.stop(pair.id, pair.generation) }) {
                local.update { it.copy(dialog = null, panel = TwinPanel.HOME, editor = null) }
                say("Đã ngừng liên kết")
            }
            TwinDialogKind.CANCEL_SCHEDULE -> {
                val id = dialog.scheduleId ?: return
                perform({ repo.cancelSchedule(pair.id, id) }) {
                    local.update { it.copy(dialog = null) }
                    say("Đã huỷ lịch")
                }
            }
            TwinDialogKind.CANCEL_OCCURRENCE -> {
                val id = dialog.scheduleId ?: return
                val day = dialog.day ?: return
                perform({ repo.cancelOccurrence(pair.id, id, day) }) {
                    local.update { it.copy(dialog = null) }
                    say("Đã huỷ lần này")
                }
            }
        }
    }

    private fun submitEditor() {
        val e = local.value.editor ?: return
        val pairId = activePair()?.id ?: return
        val zone = deviceZone()
        val terms = e.validate(zone, clock.now()).getOrElse { err ->
            edit { it.copy(error = err.message) }
            return
        }
        val call: suspend () -> Result<Unit> = when (e.kind) {
            TwinEditorMode.NEW -> ({ repo.propose(pairId, e.requestId, terms) })
            TwinEditorMode.REPROPOSE -> {
                val id = e.scheduleId ?: return
                val v = e.seenVersion ?: return
                ({ repo.repropose(pairId, id, v, terms) })
            }
            TwinEditorMode.REPLACE -> {
                val id = e.scheduleId ?: return
                val day = e.day ?: return
                ({ repo.propose(pairId, e.requestId, terms, TwinReplace(id, day)) })
            }
            TwinEditorMode.ONCE -> {
                val id = e.scheduleId ?: return
                val day = e.day ?: return
                // "Chỉ lần này": giờ mới ghi theo múi giờ của lịch gốc (§1.4), có thể khác ngày.
                val local = LocalDateTime.of(e.date, e.time).atZone(zone)
                    .withZoneSameInstant(e.scheduleZone ?: zone).toLocalDateTime()
                ({ repo.proposeOverride(pairId, id, day, local) })
            }
        }
        perform(call) { home("Đã gửi đề xuất") }
    }

    // ---------------------------------------------------------------- trình sửa lịch

    /** C09. Tạo đề xuất một lần với mã mới, không sửa lịch cũ hay gia hạn buổi hết hạn. */
    internal fun retrySession(sessionId: String) {
        val pair = activePair() ?: return
        val (id, _) = TwinIds.parseSessionId(sessionId) ?: return
        viewModelScope.launch {
            val original = schedule(id) ?: repo.observeSchedules(pair.id, pair.generation)
                .catch { emit(emptyList()) }.first().find { it.id == id }
            if (activePair() != pair) return@launch
            if (original == null) return@launch openEditor(newEditor())
            if (original.pairId != pair.id || original.generation != pair.generation) return@launch
            val terms = original.terms
            openEditor(newEditor().copy(
                activity = terms.activity, title = terms.title, prompt = terms.prompt, mode = terms.mode,
                durationText = terms.durationMin.toString(), relayHoursText = terms.relayHours.toString()
            ))
        }
    }

    private fun newEditor(): TwinEditorState {
        // Mặc định: đầu giờ kế tiếp sau ít nhất 1 giờ nữa, theo giờ của máy.
        val start = clock.now().atZone(deviceZone()).plusHours(2).truncatedTo(ChronoUnit.HOURS)
        return TwinEditorState(requestId = twinId(), date = start.toLocalDate(), time = start.toLocalTime())
    }

    /** Điền sẵn từ lịch có sẵn; ngày giờ đổi sang giờ của máy (người sửa nhập theo đồng hồ của mình). */
    private fun editorFrom(s: TwinSchedule, mode: TwinEditorMode, at: Instant = s.startAt): TwinEditorState {
        val start = at.atZone(deviceZone())
        val t = s.terms
        return TwinEditorState(
            kind = mode, requestId = twinId(), scheduleId = s.id, activity = t.activity, title = t.title, prompt = t.prompt,
            date = start.toLocalDate(), time = start.toLocalTime().truncatedTo(ChronoUnit.MINUTES),
            durationText = t.durationMin.toString(), mode = t.mode, relayHoursText = t.relayHours.toString(), repeat = t.repeat
        )
    }

    private fun openEditor(editor: TwinEditorState) {
        if (activePair() == null) return
        local.update { it.copy(panel = TwinPanel.EDITOR, editor = editor, isPickerOpen = false) }
    }

    private fun edit(block: (TwinEditorState) -> TwinEditorState) =
        local.update { l -> l.editor?.let { l.copy(editor = block(it.copy(error = null))) } ?: l }

    // ---------------------------------------------------------------- tiện ích

    private fun activePair(): TwinPair? = (uiState.value.link as? TwinLinkView.Active)?.pair

    private fun schedule(id: String): TwinSchedule? = raw.value.schedules.firstOrNull { it.id == id }

    private fun occurrenceStart(s: TwinSchedule, day: LocalDate): Instant? =
        TwinTime.occurrenceStart(s, day, raw.value.overrides[s.id].orEmpty().firstOrNull { it.day == day })

    private fun home(message: String?) =
        local.update { it.copy(panel = TwinPanel.HOME, scope = null, editor = null, message = message ?: it.message) }

    private fun say(message: String) = local.update { it.copy(message = message) }

    /** Chạy một thao tác ghi: chống bấm hai lần, lỗi thành câu tiếng Việt. */
    private fun <T> perform(block: suspend () -> Result<T>, onSuccess: (T) -> Unit) {
        if (local.value.isBusy) return
        local.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            val result = try {
                block()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
            local.update { it.copy(isBusy = false, isOffline = result.exceptionOrNull()?.isOffline == true) }
            result.fold(onSuccess) { e -> say(errorText(e)) }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Throwable) {
        null
    }

    private fun errorText(e: Throwable): String = when {
        e.isOffline -> "Mất mạng"
        e is NotImplementedError -> "Chưa hỗ trợ"
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Chưa thực hiện được, thử lại sau"
    }

    private companion object {
        const val TITLE_INPUT_MAX = 80
        const val PROMPT_INPUT_MAX = 240
        const val NEWER_VERSION = "Lịch đã có phiên bản mới"
    }
}

/** Cửa sổ hiển thị của mục "Lịch hẹn". */
internal object TwinConstUi {
    const val LOOKBACK_HOURS = 73L
    const val HORIZON_DAYS = 8L
    const val PER_SCHEDULE = 3
}
