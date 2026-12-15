package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.HistoryItem
import vn.nhom2.lokap.domain.city.HistoryLoad
import vn.nhom2.lokap.domain.city.HistoryStatus
import vn.nhom2.lokap.domain.city.Reshoot
import vn.nhom2.lokap.domain.model.FriendStatus
import vn.nhom2.lokap.domain.model.User
import vn.nhom2.lokap.domain.repository.LandmarkRepository
import vn.nhom2.lokap.domain.repository.SocialRepository

@Immutable
data class ReshootStartUiState(
    val isLoading: Boolean = true,
    val isGone: Boolean = false,
    val item: HistoryItem? = null,
    val landmarkName: String = "",
    val friends: List<User> = emptyList(),
    val isAsking: Boolean = false,
    val friendId: String? = null,
    val text: String = "",
    val isBusy: Boolean = false,
    val message: String? = null
) {
    /** Chỉ tư liệu đã duyệt và người góp cho phép mới có Tự chụp / Nhờ bạn; còn lại chỉ hiện nguồn. */
    val canReshoot: Boolean get() = item?.status == HistoryStatus.APPROVED && item.content.allowReshoot
    val friendName: String? get() = friends.firstOrNull { it.id == friendId }?.displayName
}

@HiltViewModel
class ReshootStartViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CityRepository,
    landmarks: LandmarkRepository,
    social: SocialRepository
) : ViewModel() {
    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private val historyId: String = savedState.get<String>("historyId").orEmpty()

    private val _uiState = MutableStateFlow(ReshootStartUiState())
    val uiState: StateFlow<ReshootStartUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeItem(landmarkId, historyId).collect { load ->
                _uiState.update {
                    when (load) {
                        HistoryLoad.Loading -> it.copy(isLoading = true)
                        HistoryLoad.Gone -> it.copy(isLoading = false, isGone = true, item = null)
                        is HistoryLoad.Loaded -> it.copy(isLoading = false, isGone = false, item = load.item)
                    }
                }
            }
        }
        viewModelScope.launch {
            landmarks.observeLandmark(landmarkId).collect { lm -> if (lm != null) _uiState.update { it.copy(landmarkName = lm.name) } }
        }
        viewModelScope.launch { landmarks.refreshLandmark(landmarkId) }
        viewModelScope.launch {
            social.graph.collect { graph ->
                val friends = graph.usersWith(FriendStatus.FRIENDS).filterNot { it.id in graph.excludedUserIds }
                    .sortedBy { it.displayName }
                _uiState.update { s -> s.copy(friends = friends, friendId = s.friendId?.takeIf { id -> friends.any { it.id == id } }) }
            }
        }
    }

    fun ask() = _uiState.update { it.copy(isAsking = true, message = null) }
    fun pick(friendId: String) = _uiState.update { it.copy(friendId = friendId, message = null) }
    fun text(value: String) = _uiState.update { it.copy(text = value.take(Reshoot.MESSAGE_MAX)) }

    fun send() {
        val s = _uiState.value
        val item = s.item ?: return
        val to = s.friendId ?: return _uiState.update { it.copy(message = "Chọn một người bạn") }
        if (s.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val name = s.landmarkName.ifBlank { "Địa danh" }
            val result = repository.sendReshoot(item, name, to, s.text)
            _uiState.update {
                if (result.isSuccess) it.copy(isBusy = false, isAsking = false, friendId = null, text = "",
                    message = "Đã nhờ ${s.friendName ?: "bạn"}")
                else it.copy(isBusy = false, message = result.exceptionOrNull()?.message ?: "Chưa gửi được, thử lại sau")
            }
        }
    }
}

@Composable
fun ReshootStartRoute(onBack: () -> Unit, onSelfShoot: () -> Unit, vm: ReshootStartViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        CityTopBar("Chụp tiếp góc này", subtitle = state.landmarkName.ifBlank { null }, onBack = onBack)
        val item = state.item
        when {
            state.isLoading -> Unit
            state.isGone || item == null -> EmptyState("Tư liệu này không còn hiển thị", modifier = Modifier.padding(spacing.lg))
            else -> Column(
                Modifier.verticalScroll(rememberScrollState()).centeredMaxWidth(640.dp).padding(horizontal = spacing.lg)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                HistoryPhoto(item.imageUrl, "Ảnh ${item.years.label}", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
                HistoryLabels(item)
                Text("Người góp: ${item.author.displayName}", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                HistoryCredits(item)
                if (!state.canReshoot) {
                    Text("Người góp không cho chụp tiếp ảnh này", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    return@Column
                }
                Text("Cho phép chụp tiếp. Ảnh chụp tiếp chỉ gửi riêng, không tự đăng công khai.",
                    style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    PinkButton("Tự chụp", onClick = onSelfShoot, leadingIcon = Icons.Rounded.CameraAlt, modifier = Modifier.weight(1f))
                    GhostButton("Nhờ bạn", onClick = vm::ask, leadingIcon = Icons.Rounded.Group, modifier = Modifier.weight(1f))
                }
                if (state.isAsking) {
                    if (state.friends.isEmpty()) {
                        Text("Bạn chưa có bạn bè để nhờ", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            state.friends.forEach { friend ->
                                GlassChip(friend.displayName, selected = state.friendId == friend.id, onClick = { vm.pick(friend.id) })
                            }
                        }
                        OutlinedTextField(state.text, vm::text, label = { Text("Lời nhờ") },
                            placeholder = { Text("Cây bên bờ sông còn không?") }, modifier = Modifier.fillMaxWidth())
                        PinkButton(state.friendName?.let { "Nhờ $it" } ?: "Nhờ", onClick = vm::send, loading = state.isBusy,
                            enabled = state.friendId != null, modifier = Modifier.fillMaxWidth())
                    }
                }
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
            }
        }
    }
}
