package vn.nhom2.lokap.feature.twinshot.session

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.PhotoGalleryRepository
import vn.nhom2.lokap.domain.repository.SocialRepository
import vn.nhom2.lokap.domain.repository.isOffline
import vn.nhom2.lokap.domain.twinshot.ClockEstimate
import vn.nhom2.lokap.domain.twinshot.FriendLink
import vn.nhom2.lokap.domain.twinshot.ShotTiming
import vn.nhom2.lokap.domain.twinshot.TwinConst
import vn.nhom2.lokap.domain.twinshot.TwinIds
import vn.nhom2.lokap.domain.twinshot.TwinLoad
import vn.nhom2.lokap.domain.twinshot.TwinLock
import vn.nhom2.lokap.domain.twinshot.TwinMode
import vn.nhom2.lokap.domain.twinshot.TwinPair
import vn.nhom2.lokap.domain.twinshot.TwinPairStatus
import vn.nhom2.lokap.domain.twinshot.TwinPendingShot
import vn.nhom2.lokap.domain.twinshot.TwinPendingState
import vn.nhom2.lokap.domain.twinshot.TwinPhase
import vn.nhom2.lokap.domain.twinshot.TwinSession
import vn.nhom2.lokap.domain.twinshot.TwinSessionStatus
import vn.nhom2.lokap.domain.twinshot.TwinShot
import vn.nhom2.lokap.domain.twinshot.TwinShotDraft
import vn.nhom2.lokap.domain.twinshot.TwinShotRepository
import vn.nhom2.lokap.domain.twinshot.TwinTime
import vn.nhom2.lokap.domain.twinshot.displayMode
import vn.nhom2.lokap.domain.twinshot.friendOk
import vn.nhom2.lokap.domain.twinshot.simultaneousLabel
import vn.nhom2.lokap.domain.twinshot.timing
import vn.nhom2.lokap.feature.twinshot.session.TwinRoomLogic.isLive
import vn.nhom2.lokap.feature.twinshot.session.TwinRoomLogic.timing

/**
 * Phòng chụp TwinShot (CONTRACT §2.4–2.5, §5.6). Mọi luật nằm ở repository (giao dịch Firestore + rules);
 * ViewModel chỉ gom dữ liệu, giữ nhịp "sẵn sàng" khi màn đang mở (resumed), chốt mốc khi hai người cùng tươi,
 * tính đếm ngược theo giờ máy + độ lệch đo được, và chặn bấm hai lần.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TwinShotSessionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: TwinShotRepository,
    private val social: SocialRepository,
    auth: AuthRepository,
    private val clock: WallClock,
    private val gallery: PhotoGalleryRepository,
    private val composer: TwinComposer
) : ViewModel() {

    /** Múi giờ của máy (giờ hiển thị + độ lệch UTC lúc chụp). Test đặt cố định. */
    internal var deviceZone: () -> ZoneId = { ZoneId.systemDefault() }

    private val sessionId: String = savedState.get<String>("sessionId").orEmpty()
    private val me: String? = auth.currentUser.value?.id

    private data class Raw(
        val lockLoaded: Boolean = false,
        val lock: TwinLock? = null,
        val pairLoaded: Boolean = false,
        val pair: TwinPair? = null,
        val friendKnown: Boolean = false,
        val friend: FriendLink? = null,
        val openError: String? = null,
        val sessionLoaded: Boolean = false,
        val session: TwinSession? = null,
        val estimate: ClockEstimate? = null,
        val clock: ClockState = ClockState.MEASURING,
        val pending: List<TwinPendingShot> = emptyList(),
        val shots: Map<String, TwinShot> = emptyMap(),
        val prompt: String? = null,
        val partnerName: String? = null
    )

    private data class Local(
        val resumed: Boolean = false,
        val cameraGranted: Boolean = false,
        val readyPressed: Boolean = false,
        val shutter: Int = 0,
        val shotAtMs: Long? = null,
        val capturePath: String? = null,
        val note: String = "",
        val city: String = "",
        val layout: CompositeLayout = CompositeLayout.VERTICAL,
        val compositePath: String? = null,
        val compositeKey: TwinCompositeSpec? = null,
        val dialog: SessionDialog? = null,
        val isBusy: Boolean = false,
        val isOffline: Boolean = false,
        val message: String? = null,
        val tick: Long = 0
    )

    private val raw = MutableStateFlow(Raw())
    private val local = MutableStateFlow(Local(message = if (me == null) "Bạn cần đăng nhập" else null))

    private var beatJob: Job? = null
    private var beatSent = false
    private var arming = false
    /** Mốc đã được chốt (bởi máy này hoặc máy kia): không thử lại dù snapshot cũ chưa có armedAt. */
    private var armed = false
    private var composing = false
    private val fetching = mutableSetOf<String>()

    val uiState: StateFlow<TwinSessionUiState> = combine(raw, local) { r, l -> build(r, l) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TwinSessionUiState())

    init {
        if (me != null && TwinIds.parseSessionId(sessionId) != null) start(me)
        else raw.update { it.copy(lockLoaded = true, sessionLoaded = true, openError = "Không tìm thấy buổi hẹn") }
    }

    // ------------------------------------------------------------------ nguồn dữ liệu

    private fun start(me: String) {
        viewModelScope.launch {
            repo.observeLock(me).catch { emit(TwinLoad.Gone) }.collect { load ->
                if (load is TwinLoad.Loading) return@collect
                raw.update { it.copy(lockLoaded = true, lock = (load as? TwinLoad.Loaded)?.value) }
            }
        }
        val pairIds = raw.map { it.lock?.pairId }.distinctUntilChanged()
        viewModelScope.launch {
            pairIds.flatMapLatest { id -> if (id == null) emptyFlow() else repo.observePair(id).catch { emit(TwinLoad.Gone) } }
                .collect { load ->
                    if (load is TwinLoad.Loading) return@collect
                    raw.update { it.copy(pairLoaded = true, pair = (load as? TwinLoad.Loaded)?.value) }
                }
        }
        viewModelScope.launch {
            pairIds.flatMapLatest { id -> if (id == null) emptyFlow() else repo.observeFriendSince(id).catch { emit(null) } }
                .collect { link -> raw.update { it.copy(friendKnown = true, friend = link) } }
        }
        viewModelScope.launch {
            val pairId = pairIds.filterNotNull().first()
            open(pairId)
            launch { follow(pairId) }
            val gen = raw.map { it.pair?.generation }.filterNotNull().first()
            val scheduleId = TwinIds.parseSessionId(sessionId)?.first
            repo.observeSchedules(pairId, gen).catch { emit(emptyList()) }.collect { list ->
                list.firstOrNull { it.id == scheduleId }?.let { s -> raw.update { it.copy(prompt = s.terms.prompt) } }
            }
        }
        viewModelScope.launch {
            repo.observePending(me, sessionId).catch { emit(emptyList()) }.collect { rows -> raw.update { it.copy(pending = rows) } }
        }
        viewModelScope.launch {
            val other = raw.map { it.pair?.members?.firstOrNull { m -> m != me } }.filterNotNull().first()
            social.graph.collect { g ->
                g.users[other]?.displayName?.let { name -> raw.update { it.copy(partnerName = name) } }
            }
        }
        viewModelScope.launch {
            val other = raw.map { it.pair?.members?.firstOrNull { m -> m != me } }.filterNotNull().first()
            if (social.graph.value.users[other] == null) {
                social.getUser(other).getOrNull()?.let { u -> raw.update { it.copy(partnerName = it.partnerName ?: u.displayName) } }
            }
        }
        probe()
        viewModelScope.launch { combine(raw, local) { r, l -> r to l }.collect { (r, l) -> react(r, l) } }
    }

    private suspend fun open(pairId: String) {
        val result = repo.openSession(pairId, sessionId)
        raw.update { it.copy(openError = result.exceptionOrNull()?.let(::errorText)) }
        result.exceptionOrNull()?.let { e -> if (e.isOffline) local.update { it.copy(isOffline = true) } }
    }

    private suspend fun follow(pairId: String) {
        repo.observeSession(pairId, sessionId).catch { emit(TwinLoad.Gone) }.collect { load ->
            when (load) {
                TwinLoad.Loading -> Unit
                TwinLoad.Gone -> raw.update { it.copy(sessionLoaded = true, session = null) }
                is TwinLoad.Loaded -> raw.update { it.copy(sessionLoaded = true, session = load.value, openError = null) }
            }
        }
    }

    private fun probe() {
        raw.update { it.copy(clock = ClockState.MEASURING) }
        viewModelScope.launch {
            val est = repo.probeClock().getOrNull()
            raw.update { it.copy(estimate = est ?: it.estimate, clock = if (est != null || it.estimate != null) ClockState.OK else ClockState.NONE) }
        }
    }

    // ------------------------------------------------------------------ suy ra

    private fun serverNow(r: Raw): Instant = clock.now().plusMillis(r.estimate?.offsetMs ?: 0)

    private fun other(r: Raw): String? = r.pair?.members?.firstOrNull { it != me }

    private fun ended(r: Raw): Boolean {
        if (me == null) return true
        if (!r.lockLoaded) return false
        val lock = r.lock ?: return true
        if (!r.pairLoaded) return false
        val pair = r.pair ?: return true
        if (pair.id != lock.pairId || pair.status != TwinPairStatus.ACTIVE || pair.generation != lock.generation) return true
        if (r.friendKnown && !pair.friendOk(r.friend)) return true
        val s = r.session
        return s != null && s.generation != pair.generation
    }

    private data class Derived(
        val stage: RoomStage,
        val now: Instant,
        val pending: TwinPendingShot?,
        val partnerVisible: Boolean,
        val canCapture: Boolean,
        val readyOpen: Boolean,
        val expired: Boolean
    )

    private fun derive(r: Raw, l: Local): Derived {
        val now = serverNow(r)
        val s = r.session
        val other = other(r)
        if (r.lockLoaded && ended(r)) return Derived(RoomStage.ENDED, now, null, false, false, false, false)
        if (s == null) {
            val stage = when {
                !r.lockLoaded || !r.pairLoaded -> RoomStage.LOADING
                r.openError != null -> RoomStage.UNAVAILABLE
                !r.sessionLoaded -> RoomStage.LOADING
                else -> RoomStage.UNAVAILABLE
            }
            return Derived(stage, now, null, false, false, false, false)
        }
        val mine = me!! in s.submitted && me !in s.withdrawn
        val pending = TwinRoomLogic.pendingFor(r.pending, sessionId, r.pair?.generation, me in s.submitted)
        val open = s.status == TwinSessionStatus.WAITING || s.status == TwinSessionStatus.ARMED
        val expired = open && now > s.deadline
        val partnerVisible = other != null && other in s.submitted && other !in s.withdrawn &&
            (s.mode != TwinMode.SECRET || me in s.submitted)
        val readyOpen = TwinTime.readyOpen(s.startAt, s.deadline, now)
        val camWindow = when (s.mode) {
            TwinMode.SIMULTANEOUS -> s.armedAt != null && now >= TwinTime.windowStart(s.armedAt)
            else -> readyOpen
        }
        val canCapture = l.cameraGranted && open && !expired && me !in s.submitted && pending == null && camWindow
        val stage = when {
            s.status == TwinSessionStatus.WITHDRAWN -> RoomStage.WITHDRAWN
            s.status == TwinSessionStatus.DONE -> RoomStage.DONE
            pending != null && !pending.isLive() -> RoomStage.EXPIRED
            pending != null -> RoomStage.PENDING
            mine -> if (expired) RoomStage.EXPIRED else RoomStage.SENT
            expired -> RoomStage.EXPIRED
            l.capturePath != null -> RoomStage.REVIEW
            s.mode == TwinMode.SIMULTANEOUS && s.armedAt != null && now < TwinTime.windowStart(s.armedAt) -> RoomStage.COUNTDOWN
            canCapture -> RoomStage.CAPTURE
            else -> RoomStage.WAITING
        }
        return Derived(stage, now, pending, partnerVisible, canCapture, readyOpen, expired)
    }

    private fun timings(r: Raw, d: Derived): Map<String, ShotTiming> = buildMap {
        r.shots.forEach { (uid, shot) -> put(uid, shot.timing()) }
        d.pending?.takeIf { it.isLive() }?.let { put(me!!, it.timing()) }
    }

    private fun build(r: Raw, l: Local): TwinSessionUiState {
        val d = derive(r, l)
        val s = r.session
        val zone = deviceZone()
        val name = r.partnerName ?: "Bạn cùng hẹn"
        val base = TwinSessionUiState(
            stage = d.stage, unavailable = r.openError ?: if (d.stage == RoomStage.UNAVAILABLE) "Buổi hẹn không còn mở" else null,
            partnerName = name, clock = r.clock, cameraGranted = l.cameraGranted, readyPressed = l.readyPressed,
            shutter = l.shutter, capturePath = l.capturePath, note = l.note, city = l.city, layout = l.layout,
            dialog = l.dialog, isBusy = l.isBusy, isOffline = l.isOffline, message = l.message
        )
        if (s == null || d.stage == RoomStage.ENDED) return base
        val members = r.pair?.members.orEmpty()
        val other = other(r)
        val mode = s.displayMode(members)
        val open = s.status == TwinSessionStatus.WAITING || s.status == TwinSessionStatus.ARMED
        val meReady = TwinTime.readyFresh(s.ready[me], d.now)
        val partnerReady = other != null && TwinTime.readyFresh(s.ready[other], d.now)
        val countdown = if (s.mode == TwinMode.SIMULTANEOUS && s.armedAt != null && open) {
            TwinRoomLogic.countdown(s.armedAt, s.windowSec, d.now)
        } else null
        val inWindow = countdown is TwinCountdown.Starting || countdown is TwinCountdown.Window
        val keepOn = inWindow && d.stage in setOf(RoomStage.COUNTDOWN, RoomStage.CAPTURE, RoomStage.REVIEW)
        val mineShot = r.shots[me]
        val theirShot = if (d.partnerVisible && other != null) r.shots[other] else null
        val simultaneous = s.status == TwinSessionStatus.DONE && mode == TwinMode.SIMULTANEOUS && mineShot != null &&
            theirShot != null && simultaneousLabel(s.armedAt, s.windowSec, mineShot.timing(), theirShot.timing())
        val choices = if (open && !d.expired) {
            TwinMode.entries.filter { it != s.mode && (it != TwinMode.SIMULTANEOUS || s.submitted.isEmpty()) }
        } else emptyList()
        val askRelay = other != null && TwinRoomLogic.askRelay(s, members, timings(r, d), d.now)
        val phase = when (d.stage) {
            RoomStage.DONE -> TwinPhase.DONE
            RoomStage.WITHDRAWN -> TwinPhase.WITHDRAWN
            RoomStage.EXPIRED -> if (s.submitted.isEmpty() && d.pending == null) TwinPhase.MISSED else TwinPhase.EXPIRED
            else -> if (s.status == TwinSessionStatus.ARMED) TwinPhase.ARMED else TwinPhase.WAITING
        }
        return base.copy(
            title = s.title,
            prompt = r.prompt ?: s.activity.prompt,
            activity = s.activity,
            mode = mode,
            startText = TwinTime.hm(s.startAt, zone),
            deadlineText = TwinTime.hm(s.deadline, zone) + if (s.deadline.atZone(zone).toLocalDate() != d.now.atZone(zone).toLocalDate()) {
                " " + s.deadline.atZone(zone).toLocalDate().let { "%02d/%02d".format(it.dayOfMonth, it.monthValue) }
            } else "",
            phaseLabel = phase.label,
            readyOpen = d.readyOpen,
            canReady = canReady(r, l, d),
            opensText = TwinTime.hm(s.startAt.minus(Duration.ofMinutes(TwinTime.READY_OPEN_MIN)), zone),
            meReady = meReady,
            partnerReady = partnerReady,
            countdown = countdown,
            keepScreenOn = keepOn,
            canCapture = d.canCapture,
            pendingState = d.pending?.state,
            partnerSubmitted = other != null && other in s.submitted && other !in s.withdrawn,
            partnerImage = theirShot?.imageUrl,
            myImage = mineShot?.imageUrl ?: d.pending?.filePath,
            keptOnDevice = d.pending != null || l.capturePath != null,
            askRelay = askRelay,
            myVote = s.switchVotes[me],
            partnerVote = other?.let { s.switchVotes[it] },
            voteChoices = choices,
            compositePath = if (d.stage == RoomStage.DONE) l.compositePath else null,
            simultaneous = simultaneous,
            canWithdraw = me in s.submitted && me !in s.withdrawn && s.status != TwinSessionStatus.WITHDRAWN && !d.expired
        )
    }

    private fun canReady(r: Raw, l: Local, d: Derived): Boolean {
        val s = r.session ?: return false
        return l.cameraGranted && r.estimate != null && d.readyOpen && s.status == TwinSessionStatus.WAITING &&
            me !in s.submitted && d.stage == RoomStage.WAITING
    }

    // ------------------------------------------------------------------ phản ứng theo trạng thái

    private fun react(r: Raw, l: Local) {
        val d = derive(r, l)
        reconcileBeat(r, l, d)
        maybeArm(r, d)
        fetchShots(r, d)
        maybeCompose(r, l, d)
    }

    /** Nhịp sẵn sàng chỉ chạy khi: đã bấm Sẵn sàng, màn đang resumed, có quyền camera (C04), có ước lượng giờ, cửa sổ mở. */
    private fun shouldBeat(r: Raw, l: Local, d: Derived): Boolean {
        val s = r.session ?: return false
        return d.stage != RoomStage.ENDED && l.readyPressed && l.resumed && l.cameraGranted && r.estimate != null &&
            s.status == TwinSessionStatus.WAITING && d.readyOpen && me !in s.submitted
    }

    private fun reconcileBeat(r: Raw, l: Local, d: Derived) {
        val want = shouldBeat(r, l, d)
        if (want && beatJob?.isActive != true) {
            val pairId = r.pair?.id ?: return
            beatJob = viewModelScope.launch {
                while (isActive) {
                    val ok = repo.readyBeat(pairId, sessionId)
                    beatSent = true
                    if (ok.isSuccess) {
                        val now = raw.value
                        maybeArm(now, derive(now, local.value), afterBeat = true)
                    } else if (ok.exceptionOrNull()?.isOffline == true) {
                        local.update { it.copy(isOffline = true) }
                    }
                    delay(TwinTime.READY_BEAT_SEC * 1_000)
                }
            }
        } else if (!want && beatJob != null) {
            beatJob?.cancel()
            beatJob = null
        }
    }

    /** Chỉ kiểu Đồng thời: chốt mốc khi cả hai nhịp còn tươi; nhiều máy cùng thử thì rules chỉ cho một lần ghi. */
    private fun maybeArm(r: Raw, d: Derived, afterBeat: Boolean = false) {
        val s = r.session ?: return
        val other = other(r) ?: return
        if (arming || armed || s.mode != TwinMode.SIMULTANEOUS || s.status != TwinSessionStatus.WAITING || s.armedAt != null) return
        if (beatJob?.isActive != true) return
        val mineFresh = afterBeat || TwinRoomLogic.fresh(s.ready[me], d.now)
        if (!mineFresh || !TwinRoomLogic.fresh(s.ready[other], d.now)) return
        val pairId = r.pair?.id ?: return
        arming = true
        viewModelScope.launch {
            // Từ chối = "chưa đủ hai người": vẫn giữ nhịp, không báo lỗi, lần sau thử lại.
            if (repo.arm(pairId, sessionId).isSuccess) armed = true
            arming = false
        }
    }

    /** Ảnh của bạn kia chỉ `get()` một lần khi được phép (Bí mật: cả hai đã gửi), không bao giờ listen (C05). */
    private fun fetchShots(r: Raw, d: Derived) {
        val s = r.session ?: return
        val pairId = r.pair?.id ?: return
        if (d.stage == RoomStage.ENDED || s.status == TwinSessionStatus.WITHDRAWN) return
        val wanted = buildList {
            if (me!! in s.submitted && me !in s.withdrawn) add(me)
            val other = other(r)
            if (d.partnerVisible && other != null) add(other)
        }
        wanted.filter { it !in r.shots && it !in fetching }.forEach { uid ->
            fetching += uid
            viewModelScope.launch {
                val shot = repo.shot(pairId, sessionId, uid).getOrNull()
                if (shot != null) {
                    raw.update { it.copy(shots = it.shots + (uid to shot)) }
                    fetching -= uid
                } else {
                    delay(RETRY_MS) // thử lại ở lần cập nhật kế tiếp (Tick mỗi giây khi màn mở)
                    fetching -= uid
                }
            }
        }
    }

    private fun maybeCompose(r: Raw, l: Local, d: Derived) {
        if (d.stage != RoomStage.DONE || composing) return
        val s = r.session ?: return
        val other = other(r) ?: return
        val mine = r.shots[me] ?: return
        val theirs = r.shots[other] ?: return
        val members = r.pair?.members.orEmpty()
        val label = s.displayMode(members) == TwinMode.SIMULTANEOUS &&
            simultaneousLabel(s.armedAt, s.windowSec, mine.timing(), theirs.timing())
        val spec = TwinCompositeSpec(side(mine), side(theirs), l.layout, label)
        if (spec == l.compositeKey) return
        composing = true
        viewModelScope.launch {
            val result = composer.compose(spec)
            composing = false
            result.onSuccess { path ->
                local.value.compositePath?.let(composer::discard)
                local.update { it.copy(compositePath = path, compositeKey = spec) }
            }.onFailure { e ->
                local.update { it.copy(compositeKey = spec, message = errorText(e)) }
            }
        }
    }

    private fun side(shot: TwinShot): TwinSide {
        val at = shot.timing().let { t -> t.clockOffsetMs?.let { t.capturedAtDevice.plusMillis(it) } ?: t.capturedAtDevice }
        return TwinSide(shot.imageUrl, TwinRoomLogic.localTime(at, shot.utcOffsetMin), shot.cityLabel)
    }

    // ------------------------------------------------------------------ vòng đời màn

    fun onResume() {
        local.update { it.copy(resumed = true) }
    }

    fun onPause() {
        local.update { it.copy(resumed = false) }
        beatJob?.cancel()
        beatJob = null
    }

    override fun onCleared() {
        beatJob?.cancel()
        val pairId = raw.value.pair?.id ?: raw.value.lock?.pairId
        if (beatSent && pairId != null) repo.leave(pairId, sessionId)
        local.value.capturePath?.let { runCatching { File(it).delete() } }
        local.value.compositePath?.let(composer::discard)
        super.onCleared()
    }

    fun needsGalleryPermission(): Boolean = gallery.requiresWritePermission()

    // ------------------------------------------------------------------ thao tác

    fun onAction(action: TwinSessionAction) {
        when (action) {
            TwinSessionAction.Tick -> local.update { it.copy(tick = it.tick + 1) }
            TwinSessionAction.MessageShown -> local.update { it.copy(message = null) }
            is TwinSessionAction.Network -> {
                local.update { it.copy(isOffline = !action.available) }
                if (action.available && raw.value.clock == ClockState.NONE) probe()
            }
            is TwinSessionAction.CameraPermission -> local.update { it.copy(cameraGranted = action.granted) }
            TwinSessionAction.RetryClock -> probe()
            TwinSessionAction.RetryOpen -> raw.value.lock?.pairId?.let { pid -> viewModelScope.launch { open(pid) } }
            TwinSessionAction.Ready -> ready()
            TwinSessionAction.Shoot -> {
                if (!derive(raw.value, local.value).canCapture) return
                local.update { it.copy(shotAtMs = clock.now().toEpochMilli(), shutter = it.shutter + 1) }
            }
            is TwinSessionAction.Captured -> local.update { l ->
                l.capturePath?.takeIf { it != action.path }?.let { runCatching { File(it).delete() } }
                l.copy(capturePath = action.path, shotAtMs = l.shotAtMs ?: clock.now().toEpochMilli())
            }
            is TwinSessionAction.CaptureFailed -> local.update { it.copy(message = action.message) }
            TwinSessionAction.Retake -> local.update { l ->
                l.capturePath?.let { runCatching { File(it).delete() } }
                l.copy(capturePath = null, shotAtMs = null)
            }
            is TwinSessionAction.SetNote -> local.update { it.copy(note = action.value.take(TwinConst.MESSAGE_MAX)) }
            is TwinSessionAction.SetCity -> local.update { it.copy(city = action.value.take(TwinConst.CITY_MAX)) }
            TwinSessionAction.Send -> send()
            TwinSessionAction.AskDiscard -> local.update { it.copy(dialog = SessionDialog.Discard) }
            is TwinSessionAction.AskVote -> askVote(action.mode)
            TwinSessionAction.RetractVote -> vote(null)
            TwinSessionAction.AskWithdraw -> local.update { it.copy(dialog = SessionDialog.Withdraw) }
            TwinSessionAction.DismissDialog -> local.update { if (it.isBusy) it else it.copy(dialog = null) }
            TwinSessionAction.ConfirmDialog -> confirm()
            is TwinSessionAction.SetLayout -> local.update { it.copy(layout = action.layout) }
            TwinSessionAction.Save -> save()
        }
    }

    private fun ready() {
        val r = raw.value
        val l = local.value
        when {
            !l.cameraGranted -> local.update { it.copy(message = "Cần quyền máy ảnh") }
            r.estimate == null -> local.update { it.copy(message = "Đang chờ kết nối") }
            !canReady(r, l, derive(r, l)) -> Unit
            else -> local.update { it.copy(readyPressed = true) } // bấm lại không đổi gì (C04)
        }
    }

    private fun send() {
        val r = raw.value
        val l = local.value
        val uid = me ?: return
        val path = l.capturePath ?: return
        val pair = r.pair ?: return
        val shotAt = l.shotAtMs ?: clock.now().toEpochMilli()
        val draft = TwinShotDraft(
            ownerUid = uid, pairId = pair.id, generation = pair.generation, sessionId = sessionId, capturePath = path,
            capturedAtDeviceMs = shotAt, clockOffsetMs = r.estimate?.offsetMs,
            utcOffsetMin = deviceZone().rules.getOffset(Instant.ofEpochMilli(shotAt)).totalSeconds / 60,
            message = l.note.trim().take(TwinConst.MESSAGE_MAX), cityLabel = l.city.trim().take(TwinConst.CITY_MAX).ifBlank { null }
        )
        run({ repo.queueShot(draft) }) { _ ->
            local.update {
                it.copy(capturePath = null, shotAtMs = null, note = "", city = "",
                    message = if (it.isOffline) "Sẽ gửi khi có mạng" else null)
            }
        }
    }

    private fun askVote(mode: TwinMode) {
        val s = raw.value.session ?: return
        val reveal = s.mode == TwinMode.SECRET && me in s.submitted && mode != TwinMode.SECRET
        if (reveal) local.update { it.copy(dialog = SessionDialog.Vote(mode, reveal = true)) } else vote(mode)
    }

    private fun vote(mode: TwinMode?) {
        val pairId = raw.value.pair?.id ?: return
        run({ repo.vote(pairId, sessionId, mode) }) { local.update { it.copy(dialog = null) } }
    }

    private fun confirm() {
        val pairId = raw.value.pair?.id
        when (val dialog = local.value.dialog) {
            SessionDialog.Withdraw -> if (pairId != null) run({ repo.withdraw(pairId, sessionId) }) {
                local.update { it.copy(dialog = null, message = "Đã rút ảnh") }
            }
            is SessionDialog.Vote -> vote(dialog.mode)
            SessionDialog.Discard -> {
                val requestId = derive(raw.value, local.value).pending?.requestId
                val uid = me
                if (requestId == null || uid == null) local.update { it.copy(dialog = null) }
                else run({ repo.discardPending(uid, requestId) }) { local.update { it.copy(dialog = null, message = "Đã huỷ ảnh") } }
            }
            null -> Unit
        }
    }

    private fun save() {
        val path = local.value.compositePath ?: return
        run({ gallery.savePhoto(path) }) { local.update { it.copy(message = "Đã lưu vào máy") } }
    }

    /** Chống bấm hai lần, đổi lỗi thành câu tiếng Việt. */
    private fun <T> run(block: suspend () -> Result<T>, onSuccess: (T) -> Unit) {
        if (local.value.isBusy) return
        local.update { it.copy(isBusy = true) }
        viewModelScope.launch {
            val result = block()
            local.update { it.copy(isBusy = false) }
            result.onSuccess(onSuccess).onFailure { e ->
                local.update { it.copy(message = errorText(e), isOffline = it.isOffline || e.isOffline) }
            }
        }
    }

    private fun errorText(e: Throwable): String = when {
        e.isOffline -> "Mất mạng"
        else -> e.message?.takeIf { it.isNotBlank() && e !is NotImplementedError } ?: "Chưa thực hiện được, thử lại sau"
    }

    private companion object {
        const val RETRY_MS = 5_000L
    }
}
