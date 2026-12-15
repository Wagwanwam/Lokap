package vn.nhom2.lokap.feature.city

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.centeredMaxWidth
import vn.nhom2.lokap.core.designsystem.component.EmptyState
import vn.nhom2.lokap.core.designsystem.component.LokapCircleIconButton
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.CityGhostRoute
import vn.nhom2.lokap.domain.city.CityRepository
import vn.nhom2.lokap.domain.city.GhostSearch
import vn.nhom2.lokap.domain.repository.LandmarkRepository

data class GhostPlacesUiState(val query: String = "", val hits: List<GhostSearch.Hit> = emptyList(), val isLoading: Boolean = true)

/** "Nơi cũ": địa danh đã đóng cửa, phá dỡ, chuyển đi hoặc từng có tên khác; tìm được bằng tên cũ (A05). */
@HiltViewModel
class GhostPlacesViewModel @Inject constructor(
    private val landmarks: LandmarkRepository,
    city: CityRepository
) : ViewModel() {
    private val query = MutableStateFlow("")

    val uiState: StateFlow<GhostPlacesUiState> = combine(query, landmarks.landmarks, city.observeProfiles()) { q, all, profiles ->
        GhostPlacesUiState(q, GhostSearch.search(q, all, profiles), isLoading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GhostPlacesUiState())

    init {
        viewModelScope.launch { landmarks.refresh(force = false) }
    }

    fun onQuery(text: String) {
        query.value = text.take(60)
    }
}

/** Nút tròn trên bản đồ mở danh sách "Nơi cũ". Màn không bọc [ProvideCityNavigator] thì không hiện. */
@Composable
fun CityGhostPlacesButton(modifier: Modifier = Modifier) {
    val navigate = LocalCityNavigator.current ?: return
    LokapCircleIconButton(Icons.Rounded.Storefront, "Nơi cũ", onClick = { navigate(CityGhostRoute) }, modifier = modifier)
}

@Composable
fun GhostPlacesRoute(onBack: () -> Unit, onOpen: (landmarkId: String) -> Unit, vm: GhostPlacesViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    Column(Modifier.fillMaxSize().background(colors.background)) {
        CityTopBar("Nơi cũ", onBack = onBack)
        OutlinedTextField(
            value = state.query, onValueChange = vm::onQuery, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text("Tìm cả tên cũ") },
            modifier = Modifier.centeredMaxWidth(640.dp).padding(horizontal = spacing.lg)
        )
        when {
            state.isLoading -> Unit
            state.hits.isEmpty() -> EmptyState(
                if (state.query.isBlank()) "Chưa có nơi cũ nào được xác minh" else "Không thấy nơi nào",
                modifier = Modifier.padding(spacing.lg)
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = spacing.md, bottom = spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                items(state.hits, key = { it.landmark.id }) { hit ->
                    Column(
                        Modifier.centeredMaxWidth(640.dp).clickable(role = Role.Button) { onOpen(hit.landmark.id) }
                            .padding(horizontal = spacing.lg, vertical = spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(hit.landmark.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                        hit.matchedName?.let { Text("Tên cũ: $it", style = MaterialTheme.typography.bodySmall, color = colors.accentYellowStrong) }
                        Text(
                            listOfNotNull(hit.profile.statusLabel.takeIf { hit.profile.status.isGone }, hit.landmark.provinceName.ifBlank { null })
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}
