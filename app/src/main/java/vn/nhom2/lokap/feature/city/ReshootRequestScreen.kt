package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.ReshootLoad
import vn.nhom2.lokap.domain.city.ReshootReply
import vn.nhom2.lokap.domain.city.ReshootRequest
import vn.nhom2.lokap.domain.city.ReshootStatus
import vn.nhom2.lokap.domain.city.WallClock
import vn.nhom2.lokap.domain.repository.AuthRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

@Immutable
data class ReshootRequestUiState(
    val isLoading: Boolean = true,
    val isGone: Boolean = false,
    val request: ReshootRequest? = null,
    val original: HistoryItem? = null,
    val originalGone: Boolean = false,
    val replies: List<ReshootReply> = emptyList(),
    val me: String = "",
    val otherName: String = "",
    val now: Instant = Instant.EPOCH,
    val isBusy: Boolean = false,
    val message: String? = null
) {
    val incoming: Boolean get() = request?.toId == me
    val expired: Boolean get() = request?.isExpired(now) == true
    val canRespond: Boolean get() = request?.canRespond(me, now) == true
    val canReply: Boolean get() = original != null && request?.canReply(me, now, replies.map { it.authorId }.toSet()) == true
    val canCancel: Boolean get() = request?.fromId == me

    fun nameOf(uid: String): String = when (uid) {
        me -> "Bạn"
        request?.fromId -> request.fromName
        else -> otherName
    }
}

sealed interface ReshootRequestEffect {
    data object Closed : ReshootRequestEffect
}

@HiltViewModel
class ReshootRequestViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository,
    social: SocialRepository,
    auth: AuthRepository,
    private val clock: WallClock
) : ViewModel() {
    private val requestId: String = savedState.get<String>("requestId").orEmpty()
    private val me: String = auth.currentUser.value?.id.orEmpty()

    private val _uiState = MutableStateFlow(ReshootRequestUiState(me = me, now = clock.now()))
    val uiState: StateFlow<ReshootRequestUiState> = _uiState.asStateFlow()
    private val _effects = Channel<ReshootRequestEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        val request = repository.observeReshoot(requestId)
        viewModelScope.launch {
            request.collect { load ->
                _uiState.update {
                    when (load) {
                        ReshootLoad.Loading -> it.copy(isLoading = true)
                        ReshootLoad.Gone -> it.copy(isLoading = false, isGone = true, request = null, replies = emptyList())
                        is ReshootLoad.Loaded -> it.copy(isLoading = false, isGone = false, request = load.request, now = clock.now(),
                            otherName = if (load.request.toId == me) load.request.fromName
                                else social.graph.value.users[load.request.toId]?.displayName ?: "bạn")
                    }
                }
            }
        }
        @OptIn(ExperimentalCoroutinesApi::class)
        viewModelScope.launch {
            request.map { (it as? ReshootLoad.Loaded)?.request?.let { r -> r.landmarkId to r.historyId } }
                .filterNotNull().distinctUntilChanged()
                .flatMapLatest { (landmarkId, historyId) -> repository.observeItem(landmarkId, historyId) }
                .collect { load ->
                    _uiState.update {
                        when (load) {
                            HistoryLoad.Loading -> it
                            HistoryLoad.Gone -> it.copy(original = null, originalGone = true)
                            is HistoryLoad.Loaded -> it.copy(original = load.item, originalGone = false)
                        }
                    }
                }
        }
        viewModelScope.launch {
            repository.observeReplies(requestId).collect { list -> _uiState.update { it.copy(replies = list) } }
        }
    }

    fun respond(status: ReshootStatus) = run { r ->
        repository.respondReshoot(r, status).map { null }
    }

    fun cancel() = run { r ->
        repository.cancelReshoot(r).map { _effects.send(ReshootRequestEffect.Closed); null }
    }

    private fun run(block: suspend (ReshootRequest) -> Result<String?>) {
        val r = _uiState.value.request ?: return
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, message = null, now = clock.now()) }
            val result = block(r)
            _uiState.update { it.copy(isBusy = false, message = result.getOrElse { e -> e.message ?: "Chưa thực hiện được" }) }
        }
    }
}

@Composable
fun ReshootRequestRoute(
    onBack: () -> Unit,
    onShoot: (landmarkId: String, historyId: String, requestId: String) -> Unit,
    vm: ReshootRequestViewModel = hiltViewModel()
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.effects.collect { onBack() } }
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val r = state.request
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar("Nhờ chụp tiếp", subtitle = r?.landmarkName, onBack = onBack)
        when {
            state.isLoading -> Unit
            state.isGone || r == null -> EmptyState("Lời nhờ này không còn", modifier = Modifier.padding(spacing.lg))
            else -> Column(
                Modifier.verticalScroll(rememberScrollState()).centeredMaxWidth(720.dp).padding(horizontal = spacing.lg)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                Text(if (state.incoming) "${r.fromName} nhờ bạn chụp" else "Bạn nhờ ${state.otherName} chụp",
                    style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                if (r.message.isNotBlank()) {
                    Text("“${r.message}”", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                }
                Text(listOfNotNull(if (state.expired && r.status != ReshootStatus.DECLINED) "Đã hết hạn" else r.status.label,
                    r.createdAt?.let(::shortTime)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)

                val original = state.original
                when {
                    original != null -> {
                        val first = state.replies.firstOrNull()
                        if (first == null) {
                            HistoryPhoto(original.imageUrl, "Ảnh ${original.years.label}", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
                            HistoryLabels(original)
                        } else {
                            ReplyCompare(original, first, state.nameOf(first.authorId))
                        }
                        HistoryCredits(original)
                    }
                    state.originalGone -> Text("Tư liệu gốc không còn hiển thị", style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary)
                }
                // Hai ảnh cạnh nhau, mỗi ảnh có tác giả, thời điểm và nguồn riêng (A09)
                state.replies.forEach { reply ->
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        SidePhoto(original?.imageUrl, original?.let { "${it.years.label} · ${it.author.displayName}" } ?: "Ảnh gốc",
                            Modifier.weight(1f))
                        SidePhoto(reply.imageUrl, listOfNotNull(state.nameOf(reply.authorId), reply.createdAt?.let(::shortTime),
                            reply.angle.label).joinToString(" · "), Modifier.weight(1f))
                    }
                    if (reply.note.isNotBlank()) {
                        Text("${state.nameOf(reply.authorId)}: ${reply.note}", style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary)
                    }
                }

                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
                if (state.canReply) {
                    PinkButton(if (state.incoming) "Chụp" else "Nối ảnh thứ ba",
                        onClick = { onShoot(r.landmarkId, r.historyId, r.id) }, modifier = Modifier.fillMaxWidth())
                }
                if (state.canRespond) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        if (r.status != ReshootStatus.ACCEPTED) {
                            GhostButton("Nhận", onClick = { vm.respond(ReshootStatus.ACCEPTED) }, enabled = !state.isBusy,
                                modifier = Modifier.weight(1f))
                        }
                        if (r.status != ReshootStatus.LATER) {
                            GhostButton("Để sau", onClick = { vm.respond(ReshootStatus.LATER) }, enabled = !state.isBusy,
                                modifier = Modifier.weight(1f))
                        }
                        GhostButton("Từ chối", onClick = { vm.respond(ReshootStatus.DECLINED) }, enabled = !state.isBusy,
                            modifier = Modifier.weight(1f))
                    }
                }
                if (state.canCancel) {
                    GhostButton("Rút lời nhờ", onClick = vm::cancel, enabled = !state.isBusy, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Ảnh gốc và ảnh trả lời đầu tiên chồng lên nhau, kéo để so sánh. */
@Composable
private fun ReplyCompare(original: HistoryItem, reply: ReshootReply, replyName: String) {
    var split by remember(original.id, reply.imageUrl) { mutableFloatStateOf(0.5f) }
    Column(verticalArrangement = Arrangement.spacedBy(LokapTheme.spacing.xs)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f)) {
            HistoryPhoto(reply.imageUrl, "Ảnh của $replyName", Modifier.fillMaxSize(), crop = true)
            HistoryPhoto(original.imageUrl, "Ảnh ${original.years.label}",
                Modifier.fillMaxSize().drawWithContent { clipRect(right = size.width * split) { this@drawWithContent.drawContent() } },
                crop = true)
        }
        Slider(value = split, onValueChange = { split = it },
            modifier = Modifier.semantics { contentDescription = "Kéo để so sánh ảnh ${original.years.label} với ảnh của $replyName" })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(original.years.label, style = MaterialTheme.typography.labelMedium, color = LokapTheme.colors.textSecondary)
            Text("$replyName · ${reply.angle.label}", style = MaterialTheme.typography.labelMedium, color = LokapTheme.colors.textSecondary)
        }
    }
}
