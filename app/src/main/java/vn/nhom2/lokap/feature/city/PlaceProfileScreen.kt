package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.GhostButton
import vn.nhom2.lokap.core.designsystem.component.GlassChip
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.component.PinkButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.PlaceName
import vn.nhom2.lokap.domain.city.PlaceProfile
import vn.nhom2.lokap.domain.city.PlaceStatus
import vn.nhom2.lokap.domain.model.Landmark
import vn.nhom2.lokap.domain.repository.LandmarkRepository

data class PlaceProfileUiState(
    val isLoading: Boolean = true,
    val isDenied: Boolean = false,
    val landmark: Landmark? = null,
    val profile: PlaceProfile = PlaceProfile(landmarkId = ""),
    val closedFromText: String = "",
    val closedToText: String = "",
    val radiusText: String = PlaceProfile.DEFAULT_RADIUS_M.toString(),
    val newName: String = "",
    val newFrom: String = "",
    val newTo: String = "",
    val note: String = "",
    val successorName: String = "",
    val isBusy: Boolean = false,
    val message: String? = null
)

/** Người duyệt sửa hồ sơ nơi: tình trạng, tên theo thời kỳ, bán kính gợi ý, nơi kế tiếp (A05). */
@HiltViewModel
class PlaceProfileViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val city: CityRepository,
    private val landmarks: LandmarkRepository
) : ViewModel() {
    private val landmarkId: String = savedState.get<String>("landmarkId").orEmpty()
    private val _uiState = MutableStateFlow(PlaceProfileUiState(profile = PlaceProfile(landmarkId)))
    val uiState: StateFlow<PlaceProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            if (!city.isReviewer()) {
                _uiState.update { it.copy(isLoading = false, isDenied = true) }
                return@launch
            }
            landmarks.refreshLandmark(landmarkId)
            val landmark = landmarks.observeLandmark(landmarkId).first()
            val profile = city.observeProfile(landmarkId).first() ?: PlaceProfile(landmarkId)
            _uiState.update {
                it.copy(isLoading = false, landmark = landmark, profile = profile,
                    closedFromText = profile.closedFrom?.toString().orEmpty(),
                    closedToText = profile.closedTo?.toString().orEmpty(),
                    radiusText = profile.radiusM.toString())
            }
        }
    }

    fun update(block: PlaceProfileUiState.() -> PlaceProfileUiState) = _uiState.update { it.block().copy(message = null) }

    fun addName() = _uiState.update { s ->
        val name = s.newName.trim()
        if (name.isEmpty() || s.profile.names.size >= PlaceProfile.MAX_NAMES) return@update s
        s.copy(profile = s.profile.copy(names = s.profile.names + PlaceName(name, s.newFrom.toIntOrNull(), s.newTo.toIntOrNull())),
            newName = "", newFrom = "", newTo = "")
    }

    fun removeName(name: PlaceName) = _uiState.update { it.copy(profile = it.profile.copy(names = it.profile.names - name)) }

    fun save() = run {
        val s = _uiState.value
        val profile = s.edited() ?: return@run Result.failure(IllegalArgumentException(problem(s)))
        city.saveProfile(profile, s.note).map { "Đã lưu hồ sơ nơi" }
    }

    fun createSuccessor() = run {
        val s = _uiState.value
        val landmark = s.landmark ?: return@run Result.failure(IllegalStateException("Chưa tải được địa danh"))
        val profile = s.edited() ?: return@run Result.failure(IllegalArgumentException(problem(s)))
        if (s.successorName.trim().length < 2) return@run Result.failure(IllegalArgumentException("Nhập tên nơi mới"))
        city.createSuccessor(landmark, profile, s.successorName).map { id ->
            _uiState.update { it.copy(profile = profile.copy(successorId = id), successorName = "") }
            "Đã tạo hồ sơ nơi kế tiếp"
        }
    }

    private fun run(block: suspend () -> Result<String>) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val result = block()
            _uiState.update { it.copy(isBusy = false, message = result.getOrElse { e -> e.message ?: "Chưa lưu được" }) }
        }
    }

    private fun PlaceProfileUiState.edited(): PlaceProfile? {
        val radius = radiusText.toIntOrNull() ?: return null
        if (radius !in PlaceProfile.MIN_RADIUS_M..PlaceProfile.MAX_RADIUS_M) return null
        val from = closedFromText.toIntOrNull()
        val to = closedToText.toIntOrNull()
        if (profile.status.isGone && to != null && (from == null || to < from)) return null
        return if (profile.status.isGone) profile.copy(closedFrom = from, closedTo = to, radiusM = radius)
        else profile.copy(closedFrom = null, closedTo = null, radiusM = radius)
    }

    private fun problem(s: PlaceProfileUiState): String = when {
        s.radiusText.toIntOrNull()?.let { it in PlaceProfile.MIN_RADIUS_M..PlaceProfile.MAX_RADIUS_M } != true ->
            "Bán kính từ ${PlaceProfile.MIN_RADIUS_M} tới ${PlaceProfile.MAX_RADIUS_M} m"
        else -> "Năm đóng cửa chưa đúng"
    }
}

@Composable
fun PlaceProfileRoute(onBack: () -> Unit, vm: PlaceProfileViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val p = state.profile
    Column(Modifier.fillMaxSize().background(colors.background).imePadding()) {
        CityTopBar("Hồ sơ nơi", subtitle = state.landmark?.name, onBack = onBack)
        when {
            state.isLoading -> Unit
            state.isDenied -> EmptyState("Chỉ người duyệt mới sửa được", modifier = Modifier.padding(spacing.lg))
            else -> Column(
                Modifier.verticalScroll(rememberScrollState()).centeredMaxWidth(560.dp).padding(horizontal = spacing.lg)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                Text("Tình trạng", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    PlaceStatus.entries.forEach { status ->
                        GlassChip(status.label, selected = p.status == status,
                            onClick = { vm.update { copy(profile = profile.copy(status = status)) } })
                    }
                }
                if (p.status.isGone) {
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        YearField("Từ năm", state.closedFromText, Modifier.weight(1f)) { v -> vm.update { copy(closedFromText = v) } }
                        YearField("Đến năm", state.closedToText, Modifier.weight(1f)) { v -> vm.update { copy(closedToText = v) } }
                    }
                }
                OutlinedTextField(state.radiusText, { v -> vm.update { copy(radiusText = v.filter(Char::isDigit).take(4)) } },
                    label = { Text("Bán kính gợi ý (m)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(p.source, { v -> vm.update { copy(profile = profile.copy(source = v.take(200))) } },
                    label = { Text("Nguồn xác minh") }, modifier = Modifier.fillMaxWidth())

                Text("Tên theo thời kỳ", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                p.names.forEach { name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${name.name} ${name.period}", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary,
                            modifier = Modifier.weight(1f))
                        LokapCircleIconButton(Icons.Rounded.DeleteOutline, "Xoá tên ${name.name}", { vm.removeName(name) }, size = 40.dp)
                    }
                }
                OutlinedTextField(state.newName, { v -> vm.update { copy(newName = v.take(60)) } },
                    label = { Text("Tên cũ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    YearField("Từ", state.newFrom, Modifier.weight(1f)) { v -> vm.update { copy(newFrom = v) } }
                    YearField("Đến", state.newTo, Modifier.weight(1f)) { v -> vm.update { copy(newTo = v) } }
                    GhostButton("Thêm", onClick = vm::addName, enabled = state.newName.isNotBlank())
                }

                OutlinedTextField(state.note, { v -> vm.update { copy(note = v.take(300)) } },
                    label = { Text("Ghi chú lần sửa") }, modifier = Modifier.fillMaxWidth())
                state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
                PinkButton("Lưu", onClick = vm::save, loading = state.isBusy, modifier = Modifier.fillMaxWidth())

                if (p.status.isGone && p.successorId == null) {
                    Text("Nơi kế tiếp ở cùng địa chỉ", style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    OutlinedTextField(state.successorName, { v -> vm.update { copy(successorName = v.take(60)) } },
                        label = { Text("Tên nơi mới") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    GhostButton("Tạo hồ sơ nơi kế tiếp", onClick = vm::createSuccessor, loading = state.isBusy,
                        enabled = state.successorName.isNotBlank(), modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun YearField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.filter(Char::isDigit).take(4)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = modifier)
}
